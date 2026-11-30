package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.FileProvider
import com.example.data.model.AttachmentKind
import com.example.data.model.PendingAttachment
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AttachmentHelper {
    const val MAX_IMAGE_DIMENSION = 1280
    const val MAX_IMAGE_FILE_BYTES = 20 * 1024 * 1024 // 20 Mo max avant décodage
    const val MAX_PDF_BYTES = 10 * 1024 * 1024 // 10 Mo max pour rester sous la limite multimodale sans OOM
    const val MAX_TEXT_BYTES = 1024 * 1024 // 1 Mo max pour les fichiers texte/code
    private const val MAX_TEXT_CHARS = 24000

    fun createCameraCaptureUri(context: Context): Uri {
        val capturesDir = File(context.cacheDir, "captures").apply { mkdirs() }
        val file = File(capturesDir, "radja_cam_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    suspend fun loadImageAttachment(context: Context, uri: Uri): Result<PendingAttachment> =
        withContext(Dispatchers.IO) {
            try {
                val reportedSize = queryFileSize(context, uri)
                if (reportedSize != null && reportedSize > MAX_IMAGE_FILE_BYTES) {
                    return@withContext Result.failure(
                        IllegalArgumentException("L'image dépasse la limite de 20 Mo.")
                    )
                }
                val name = queryDisplayName(context, uri) ?: "image_${System.currentTimeMillis()}.jpg"
                val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                val bitmap = decodeScaledBitmap(context, uri, MAX_IMAGE_DIMENSION)
                    ?: return@withContext Result.failure(
                        IllegalArgumentException("Impossible de lire cette image (fichier corrompu ou format non supporté).")
                    )
                Result.success(
                    PendingAttachment(
                        id = UUID.randomUUID().toString(),
                        name = name,
                        mimeType = mime,
                        kind = AttachmentKind.IMAGE,
                        bitmap = bitmap
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun loadDocumentAttachment(context: Context, uri: Uri): Result<PendingAttachment> =
        withContext(Dispatchers.IO) {
            try {
                val name = queryDisplayName(context, uri) ?: "document"
                val mime = context.contentResolver.getType(uri) ?: guessMimeFromName(name)
                val reportedSize = queryFileSize(context, uri)
                if (mime.startsWith("image/")) {
                    return@withContext loadImageAttachment(context, uri)
                }
                if (mime == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: return@withContext Result.failure(IllegalStateException("Impossible d'ouvrir le fichier PDF."))
                    val pdfResult = stream.use { validateAndReadPdfBytes(it, reportedSize) }
                    return@withContext pdfResult.map { bytes ->
                        PendingAttachment(
                            id = UUID.randomUUID().toString(),
                            name = name,
                            mimeType = "application/pdf",
                            kind = AttachmentKind.PDF,
                            rawBytes = bytes
                        )
                    }
                }

                // Documents texte / code / markdown / CSV / JSON avec lecture bornée en mémoire
                val stream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext Result.failure(IllegalStateException("Impossible de lire ce document."))
                val textResult = stream.use { readSafeTextDocument(it, reportedSize) }
                textResult.map { cleanText ->
                    PendingAttachment(
                        id = UUID.randomUUID().toString(),
                        name = name,
                        mimeType = mime,
                        kind = AttachmentKind.TEXT_DOCUMENT,
                        extractedText = cleanText
                    )
                }
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    internal fun validateAndReadPdfBytes(stream: InputStream, reportedSize: Long?): Result<ByteArray> {
        if (reportedSize != null && reportedSize > MAX_PDF_BYTES) {
            return Result.failure(
                IllegalArgumentException("Le PDF dépasse la limite de 10 Mo.")
            )
        }
        val bytes = readBytesLimited(stream, MAX_PDF_BYTES)
            ?: return Result.failure(
                IllegalArgumentException("Le PDF dépasse la limite de 10 Mo.")
            )
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Le fichier PDF est vide."))
        }
        val header = String(bytes, 0, minOf(bytes.size, 8), Charsets.US_ASCII)
        if (!header.startsWith("%PDF-")) {
            return Result.failure(
                IllegalArgumentException("Ce fichier PDF semble invalide ou corrompu.")
            )
        }
        return Result.success(bytes)
    }

    internal fun readSafeTextDocument(stream: InputStream, reportedSize: Long?): Result<String> {
        if (reportedSize != null && reportedSize > MAX_TEXT_BYTES) {
            return Result.failure(
                IllegalArgumentException("Le document texte dépasse la limite de 1 Mo.")
            )
        }
        val bytes = readBytesLimited(stream, MAX_TEXT_BYTES)
            ?: return Result.failure(
                IllegalArgumentException("Le document texte dépasse la limite de 1 Mo.")
            )
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Le document est vide."))
        }
        val sampleLimit = minOf(bytes.size, 2048)
        for (i in 0 until sampleLimit) {
            if (bytes[i].toInt() == 0) {
                return Result.failure(
                    IllegalArgumentException("Format binaire non supporté. Utilisez un fichier PDF, texte ou une image.")
                )
            }
        }
        val textContent = bytes.toString(Charsets.UTF_8)
        if (textContent.isBlank()) {
            return Result.failure(IllegalArgumentException("Le document est vide."))
        }
        return Result.success(textContent.take(MAX_TEXT_CHARS))
    }

    internal fun readBytesLimited(stream: InputStream, maxBytes: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                return null
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    suspend fun encodeAvatarDataUrl(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val bitmap = decodeScaledBitmap(context, uri, 256)
                    ?: return@withContext Result.failure(IllegalArgumentException("Image invalide."))
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
                val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                val dataUrl = "data:image/jpeg;base64,$b64"
                if (dataUrl.length > 180000) {
                    return@withContext Result.failure(IllegalArgumentException("Photo trop volumineuse."))
                }
                Result.success(dataUrl)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun compressGeneratedBitmapToBase64(bitmap: Bitmap): String? {
        return try {
            val scaled = scaleBitmapIfNeeded(bitmap, 768)
            var quality = 80
            var bytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                bytes = out.toByteArray()
                quality -= 15
            } while (bytes.size > 240_000 && quality >= 35)

            if (bytes.size > 250_000) null
            else Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private const val HOME_PREFS_NAME = "radja_home_prefs"
    private const val KEY_HOME_BANNER_PATH = "home_banner_path"
    private const val HOME_BANNER_FILENAME = "radja_home_banner.jpg"

    suspend fun saveHomeBannerImage(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            try {
                val reportedSize = queryFileSize(context, uri)
                if (reportedSize != null && reportedSize > MAX_IMAGE_FILE_BYTES) {
                    return@withContext Result.failure(
                        IllegalArgumentException("L'image dépasse la limite de 20 Mo.")
                    )
                }
                val bitmap = decodeScaledBitmap(context, uri, 1600)
                    ?: return@withContext Result.failure(
                        IllegalArgumentException("Impossible de lire cette image.")
                    )
                saveHomeBannerBitmap(context, bitmap)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun saveHomeBannerBitmap(context: Context, bitmap: Bitmap): Result<String> {
        return try {
            val scaled = scaleBitmapIfNeeded(bitmap, 1600)
            val targetFile = File(context.filesDir, HOME_BANNER_FILENAME)
            val tmpFile = File(context.filesDir, "$HOME_BANNER_FILENAME.tmp")
            tmpFile.outputStream().use { out ->
                if (!scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)) {
                    return Result.failure(IllegalStateException("Échec de l'enregistrement de l'image."))
                }
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tmpFile.renameTo(targetFile)) {
                tmpFile.copyTo(targetFile, overwrite = true)
                tmpFile.delete()
            }
            context.getSharedPreferences(HOME_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_HOME_BANNER_PATH, targetFile.absolutePath)
                .apply()
            Result.success(targetFile.absolutePath)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun loadSavedHomeBannerPath(context: Context): String? {
        val prefs = context.getSharedPreferences(HOME_PREFS_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_HOME_BANNER_PATH, null)
        if (!saved.isNullOrBlank()) {
            val file = File(saved)
            if (file.exists() && file.length() > 0L) {
                return saved
            }
        }
        val fallbackFile = File(context.filesDir, HOME_BANNER_FILENAME)
        return if (fallbackFile.exists() && fallbackFile.length() > 0L) {
            fallbackFile.absolutePath
        } else {
            null
        }
    }

    fun decodeFileBitmap(path: String?): Bitmap? {
        if (path.isNullOrBlank()) return null
        return try {
            val file = File(path)
            if (!file.exists() || file.length() == 0L) return null
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    fun decodeBase64Bitmap(base64: String?): Bitmap? {
        if (base64.isNullOrBlank()) return null
        return try {
            val clean = base64.substringAfter("base64,", base64)
            val bytes = Base64.decode(clean, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeScaledBitmap(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

            var sampleSize = 1
            while (boundsOpts.outWidth / sampleSize > maxDim * 2 ||
                boundsOpts.outHeight / sampleSize > maxDim * 2
            ) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val oriented = applyExifOrientation(context, uri, decoded)
            scaleBitmapIfNeeded(oriented, maxDim)
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    private fun applyExifOrientation(context: Context, uri: Uri, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            }
        }.getOrNull() ?: return bitmap

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            else -> return bitmap
        }
        return runCatching {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated != bitmap) bitmap.recycle()
            rotated
        }.getOrElse { bitmap }
    }

    internal fun scaleBitmapIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= maxDim && h <= maxDim) return bitmap
        val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
        val matrix = Matrix().apply { postScale(ratio, ratio) }
        return Bitmap.createBitmap(bitmap, 0, 0, w, h, matrix, true)
    }

    private fun queryFileSize(context: Context, uri: Uri): Long? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) {
                        cursor.getLong(0).takeIf { it >= 0L }
                    } else null
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (_: Exception) {
            null
        }
    }

    private fun guessMimeFromName(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".pdf") -> "application/pdf"
            lower.endsWith(".txt") || lower.endsWith(".md") -> "text/plain"
            lower.endsWith(".json") -> "application/json"
            lower.endsWith(".csv") -> "text/csv"
            else -> "text/plain"
        }
    }
}

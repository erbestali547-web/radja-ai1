package com.example.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.media.AttachmentHelper
import com.example.data.model.Conversation
import com.example.data.model.UserProfile
import com.example.ui.theme.GoldBright
import com.example.ui.theme.GoldPrimary
import com.example.ui.theme.NoirBackground
import com.example.ui.theme.NoirOutline
import com.example.ui.theme.NoirSurface
import com.example.ui.theme.NoirSurfaceElevated
import com.example.ui.theme.NoirSurfaceVariant
import com.example.ui.theme.VioletPrimary
import com.example.ui.theme.VioletPrimaryBright
import com.example.ui.theme.VioletPrimaryDeep

internal data class PromptSuggestion(
    val icon: ImageVector,
    val title: String,
    val prompt: String,
    val enableWeb: Boolean = false,
    val enableImage: Boolean = false
)

internal val DefaultSuggestions = listOf(
    PromptSuggestion(
        icon = Icons.Rounded.Lightbulb,
        title = "Expliquer simplement",
        prompt = "Explique-moi la physique quantique de façon simple avec des exemples du quotidien."
    ),
    PromptSuggestion(
        icon = Icons.Rounded.Code,
        title = "Assistant code",
        prompt = "Écris une fonction Kotlin propre avec coroutines pour télécharger et mettre en cache des données JSON."
    ),
    PromptSuggestion(
        icon = Icons.Rounded.School,
        title = "Aide aux devoirs",
        prompt = "Aide-moi à résoudre étape par étape l'équation : 2x² - 5x + 2 = 0."
    ),
    PromptSuggestion(
        icon = Icons.Rounded.Public,
        title = "Actualités Web",
        prompt = "Quelles sont les dernières avancées technologiques en intelligence artificielle cette semaine ?",
        enableWeb = true
    ),
    PromptSuggestion(
        icon = Icons.Rounded.AutoAwesome,
        title = "Créer une image",
        prompt = "Une ville futuriste africaine la nuit avec des lumières violettes et néon, style cinéma ultra détaillé.",
        enableImage = true
    ),
    PromptSuggestion(
        icon = Icons.Rounded.Description,
        title = "Rédiger & corriger",
        prompt = "Rédige un e-mail professionnel clair et convaincant pour présenter un nouveau projet."
    )
)

@Composable
internal fun HomeWelcomeEmptyState(
    bannerBitmap: Bitmap?,
    userProfile: UserProfile?,
    conversations: List<Conversation>,
    onPickBannerImage: () -> Unit,
    onNewChat: () -> Unit,
    onOpenLiveVoice: () -> Unit,
    onOpenMemory: () -> Unit,
    onSelectConversation: (String) -> Unit,
    onSelectSuggestion: (PromptSuggestion) -> Unit
) {
    val bannerShadow = remember {
        Shadow(
            color = Color.Black.copy(alpha = 0.85f),
            offset = Offset(0f, 2f),
            blurRadius = 6f
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1 & 2: Full-width 220dp Hero Banner + Overlapping 80dp Gold-Bordered Profile Avatar
        Box(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .background(NoirSurface)
                    .testTag("home_banner_container")
            ) {
                if (bannerBitmap != null) {
                    Image(
                        bitmap = bannerBitmap.asImageBitmap(),
                        contentDescription = "Bannière d'accueil Ninho Deben's",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("home_banner_image")
                    )
                } else {
                    Image(
                        painter = painterResource(id = R.drawable.img_radja_aura),
                        contentDescription = "Bannière d'accueil Ninho Deben's",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("home_banner_image")
                    )
                }

                // Dégradé noir et violet en bas par-dessus la photo
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(136.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    VioletPrimaryDeep.copy(alpha = 0.68f),
                                    NoirBackground.copy(alpha = 0.96f)
                                )
                            )
                        )
                )

                // Texte blanc et doré sur la bannière (décalé pour ne pas toucher l'avatar rond)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 112.dp, end = 16.dp, bottom = 14.dp)
                ) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.ExtraBold)) {
                                append("Ninho Deben's ")
                            }
                            withStyle(SpanStyle(color = GoldBright, fontWeight = FontWeight.Bold)) {
                                append("👑")
                            }
                        },
                        style = MaterialTheme.typography.titleLarge.copy(shadow = bannerShadow),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "RADJA AI - Lubumbashi",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            shadow = bannerShadow
                        ),
                        color = GoldBright,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Photo de profil ronde 80dp avec bordure dorée 4dp qui chevauche la bannière + texte à côté
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 180.dp, start = 16.dp, end = 16.dp)
            ) {
                RoyalProfileAvatar(
                    photoUrl = userProfile?.photoUrl,
                    modifier = Modifier.testTag("home_profile_avatar")
                )

                Spacer(modifier = Modifier.width(14.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(top = 46.dp)
                ) {
                    Text(
                        text = "Ninho Deben's",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Roi de Radja",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = GoldPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 3. Bouton pour changer la photo d'accueil via la galerie
            OutlinedButton(
                onClick = onPickBannerImage,
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(
                    width = 1.2.dp,
                    brush = Brush.horizontalGradient(listOf(GoldPrimary, VioletPrimaryBright))
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = NoirSurfaceElevated,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("change_home_banner_button")
            ) {
                Text(
                    text = "📸 Changer ma photo d'accueil",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
            }

            // 4a. Bouton violet "+ Nouvelle conversation"
            Button(
                onClick = onNewChat,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = VioletPrimary,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("home_new_chat_button")
            ) {
                Text(
                    text = "+ Nouvelle conversation",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                )
            }

            // 4b. "Conversation vocale en direct" (en français)
            HomeFeatureActionRow(
                icon = Icons.Rounded.GraphicEq,
                title = "Conversation vocale en direct",
                subtitle = "Parler en français en temps réel avec Radja AI",
                accentColor = VioletPrimaryBright,
                testTag = "home_live_voice_button",
                onClick = onOpenLiveVoice
            )

            // 4c. "Mémoire intelligente"
            HomeFeatureActionRow(
                icon = Icons.Rounded.Psychology,
                title = "Mémoire intelligente",
                subtitle = "Préférences et informations mémorisées",
                accentColor = GoldPrimary,
                testTag = "home_memory_button",
                onClick = onOpenMemory
            )

            Spacer(modifier = Modifier.height(4.dp))

            // 4d. L'historique
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = NoirSurfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, NoirOutline, RoundedCornerShape(18.dp))
                    .testTag("home_history_section")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = VioletPrimaryBright,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Historique",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (conversations.isNotEmpty()) {
                            Text(
                                text = "${conversations.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = VioletPrimaryBright
                            )
                        }
                    }

                    if (conversations.isEmpty()) {
                        Text(
                            text = "Aucune conversation enregistrée pour le moment.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    } else {
                        conversations.take(8).forEach { conv ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(NoirSurface.copy(alpha = 0.65f))
                                    .clickable { onSelectConversation(conv.id) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                                    .heightIn(min = 36.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChatBubbleOutline,
                                    contentDescription = null,
                                    tint = VioletPrimaryBright,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = conv.title,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (conv.lastMessagePreview.isNotBlank()) {
                                        Text(
                                            text = conv.lastMessagePreview,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "Ouvrir la conversation",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            // Quick prompt ideas kept accessible below History
            Text(
                text = "Idées rapides",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 2.dp)
            )
            DefaultSuggestions.chunked(2).forEach { pair ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    pair.forEach { suggestion ->
                        SuggestionCard(
                            suggestion = suggestion,
                            onClick = { onSelectSuggestion(suggestion) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun RoyalProfileAvatar(
    photoUrl: String?,
    modifier: Modifier = Modifier
) {
    val decodedBitmap = remember(photoUrl) {
        if (photoUrl != null && photoUrl.startsWith("data:image")) {
            AttachmentHelper.decodeBase64Bitmap(photoUrl)
        } else {
            null
        }
    }
    val goldBorder = remember {
        Brush.linearGradient(listOf(GoldBright, GoldPrimary, GoldBright))
    }

    Box(
        modifier = modifier
            .size(80.dp)
            .clip(CircleShape)
            .background(NoirSurface)
            .border(width = 4.dp, brush = goldBorder, shape = CircleShape)
            .padding(4.dp)
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        when {
            decodedBitmap != null -> {
                Image(
                    bitmap = decodedBitmap.asImageBitmap(),
                    contentDescription = "Photo de profil Ninho Deben's",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            !photoUrl.isNullOrBlank() -> {
                AsyncImage(
                    model = photoUrl,
                    contentDescription = "Photo de profil Ninho Deben's",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            else -> {
                Image(
                    painter = painterResource(id = R.drawable.img_radja_logo),
                    contentDescription = "Photo de profil Ninho Deben's",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
    }
}

@Composable
private fun HomeFeatureActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = NoirSurfaceVariant.copy(alpha = 0.85f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, NoirOutline, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SuggestionCard(
    suggestion: PromptSuggestion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .border(
                1.dp,
                SolidColor(MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)),
                RoundedCornerShape(18.dp)
            )
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(VioletPrimary.copy(alpha = 0.2f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = suggestion.icon,
                    contentDescription = null,
                    tint = VioletPrimaryBright,
                    modifier = Modifier.size(18.dp)
                )
            }
            Text(
                text = suggestion.title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = suggestion.prompt,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

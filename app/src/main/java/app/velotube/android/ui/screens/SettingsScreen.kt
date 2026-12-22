package app.velotube.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.velotube.android.data.PreferencesStore
import app.velotube.android.data.SettingsState
import app.velotube.android.theme.ThemeMode

@Composable
fun SettingsScreen(
    settings: SettingsState,
    preferencesStore: PreferencesStore,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SettingsGroup(title = "Appearance") {
                    Text(
                        text = "Theme",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            val selected = settings.themeMode == mode
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        preferencesStore.update { it.copy(themeMode = mode) }
                                    },
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    SettingsToggle(
                        title = "Dynamic color (Material You)",
                        subtitle = "Adapt palette to your wallpaper on Android 12+",
                        checked = settings.dynamicColor,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(dynamicColor = v) } },
                    )
                    SettingsToggle(
                        title = "AMOLED pure black",
                        subtitle = "True #000000 backgrounds in dark mode",
                        checked = settings.amoledDark,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(amoledDark = v) } },
                    )
                    SettingsToggle(
                        title = "Show Shorts tab",
                        subtitle = "Show vertical Shorts feed in bottom bar",
                        checked = settings.showShortsTab,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(showShortsTab = v) } },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Home recommendations source",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        app.velotube.android.data.HomeFeedSource.entries.forEach { src ->
                            val selected = settings.homeFeedSource == src
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        com.liskovsoft.youtubeapi.browse.v2.BrowseConfig.setUseWebHome(
                                            src == app.velotube.android.data.HomeFeedSource.WEB
                                        )
                                        preferencesStore.update { it.copy(homeFeedSource = src) }
                                    },
                            ) {
                                Text(
                                    text = src.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            item {
                SettingsGroup(title = "SponsorBlock & DeArrow") {
                    SettingsToggle(
                        title = "SponsorBlock auto-skip",
                        subtitle = "Automatically skip sponsors, self-promos & reminders",
                        checked = settings.sponsorBlockEnabled,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(sponsorBlockEnabled = v) } },
                    )
                    SettingsToggle(
                        title = "Skip intros, outros & previews",
                        subtitle = "Includes intro/outro/recap segments when available",
                        checked = settings.skipIntroOutro,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(skipIntroOutro = v) } },
                    )
                    SettingsToggle(
                        title = "DeArrow clean titles & thumbnails",
                        subtitle = "Replace clickbait titles with community alternatives",
                        checked = settings.deArrowEnabled,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(deArrowEnabled = v) } },
                    )
                }
            }

            item {
                SettingsGroup(title = "Playback & Performance") {
                    Text(
                        text = "Preferred stream quality",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(360, 480, 720, 1080).forEach { q ->
                            val selected = settings.preferredQualityHeight == q
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        preferencesStore.update { it.copy(preferredQualityHeight = q) }
                                    },
                            ) {
                                Text(
                                    text = "${q}p",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Preferred video codec",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        app.velotube.android.data.VideoCodec.entries.forEach { codec ->
                            val selected = settings.preferredCodec == codec
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer,
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        preferencesStore.update { it.copy(preferredCodec = codec) }
                                    },
                            ) {
                                Text(
                                    text = codec.shortLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 10.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    SettingsToggle(
                        title = "Background audio playback",
                        subtitle = "Keep playing when switching apps or locking screen",
                        checked = settings.backgroundPlayback,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(backgroundPlayback = v) } },
                    )
                    SettingsToggle(
                        title = "Auto Picture-in-Picture",
                        subtitle = "Enter PiP when pressing Home while watching",
                        checked = settings.autoPip,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(autoPip = v) } },
                    )
                    SettingsToggle(
                        title = "Autoplay next video",
                        subtitle = "Queue the next suggested video automatically",
                        checked = settings.autoplayNext,
                        onCheckedChange = { v -> preferencesStore.update { it.copy(autoplayNext = v) } },
                    )
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Text(
                            text = "VeloTube 1.0.0",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Material 3 Expressive YouTube client powered by SmartTube MediaServiceCore. Built with zero real-time blurs for smooth performance on every device.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 10.dp, bottom = 6.dp),
        )
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(vertical = 8.dp), content = content)
        }
    }
}

@Composable
private fun SettingsToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

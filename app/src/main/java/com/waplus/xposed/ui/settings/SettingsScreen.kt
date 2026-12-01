package com.waplus.xposed.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.waplus.xposed.BuildConfig
import com.waplus.xposed.R
import com.waplus.xposed.data.settings.AppSettings
import com.waplus.xposed.data.settings.ThemeMode
import com.waplus.xposed.ui.LocalAppSettings
import com.waplus.xposed.ui.LocalFeatureRepo
import com.waplus.xposed.ui.components.GlobalHeader

@Composable
fun SettingsScreen() {
    val settings = LocalAppSettings.current
    val repo = LocalFeatureRepo.current
    val snapshot by settings.observe().collectAsState(initial = AppSettings.Snapshot(settings.themeMode, settings.dynamicColor))
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    var showThemeDialog by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset, bottom = 24.dp),
    ) {
        item {
            GlobalHeader(
                title = stringResource(R.string.settings_title),
                subtitle = stringResource(R.string.about_description),
                onSearch = null,
            )
        }
        item {
            SettingCard {
                SettingRow(
                    icon = Icons.Outlined.DarkMode,
                    title = stringResource(R.string.settings_theme),
                    subtitle = when (snapshot.themeMode) {
                        ThemeMode.System -> stringResource(R.string.settings_theme_system)
                        ThemeMode.Light -> stringResource(R.string.settings_theme_light)
                        ThemeMode.Dark -> stringResource(R.string.settings_theme_dark)
                    },
                    onClick = { showThemeDialog = true },
                )
                SettingRow(
                    icon = Icons.Outlined.Palette,
                    title = stringResource(R.string.settings_dynamic_color),
                    subtitle = stringResource(R.string.settings_dynamic_color_sub),
                    trailing = {
                        Switch(
                            checked = snapshot.dynamicColor,
                            onCheckedChange = { settings.dynamicColor = it },
                        )
                    },
                    onClick = { settings.dynamicColor = !snapshot.dynamicColor },
                )
            }
        }
        item {
            SettingCard {
                SettingRow(
                    icon = Icons.Outlined.DeleteOutline,
                    title = stringResource(R.string.settings_reset),
                    subtitle = stringResource(R.string.settings_reset_sub),
                    onClick = { showResetConfirm = true },
                )
            }
        }
        item {
            SettingCard {
                SettingRow(
                    icon = Icons.Outlined.Info,
                    title = stringResource(R.string.settings_about),
                    subtitle = stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                    onClick = {},
                )
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("OK") }
            },
            title = { Text(stringResource(R.string.settings_theme)) },
            text = {
                Column {
                    ThemeMode.entries.forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { settings.themeMode = mode }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = snapshot.themeMode == mode,
                                onClick = { settings.themeMode = mode },
                            )
                            Spacer(Modifier.size(4.dp))
                            Text(
                                text = when (mode) {
                                    ThemeMode.System -> stringResource(R.string.settings_theme_system)
                                    ThemeMode.Light -> stringResource(R.string.settings_theme_light)
                                    ThemeMode.Dark -> stringResource(R.string.settings_theme_dark)
                                },
                            )
                        }
                    }
                }
            },
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            confirmButton = {
                TextButton(onClick = {
                    repo.resetAll()
                    showResetConfirm = false
                }) { Text(stringResource(R.string.settings_reset)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
            },
            title = { Text(stringResource(R.string.settings_reset)) },
            text = { Text(stringResource(R.string.settings_reset_sub)) },
        )
    }
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(0.dp),
    ) {
        Column(Modifier.padding(vertical = 4.dp)) { content() }
    }
}

@Composable
private fun SettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

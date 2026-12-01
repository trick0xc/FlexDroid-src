package com.waplus.xposed.ui.home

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.waplus.xposed.R
import com.waplus.xposed.data.features.Feature
import com.waplus.xposed.data.features.FeatureCategory
import com.waplus.xposed.data.module.ModuleStatus
import com.waplus.xposed.data.module.probeModuleStatus
import com.waplus.xposed.ui.LocalFeatureRepo
import com.waplus.xposed.ui.components.AppScopePill
import com.waplus.xposed.ui.components.GlobalHeader
import com.waplus.xposed.ui.theme.WAplusPalette

@Composable
fun HomeScreen(onJumpToFeatures: () -> Unit) {
    val repo = LocalFeatureRepo.current
    val enabledMap by repo.observeAll().collectAsState(initial = emptyMap())
    val status = probeModuleStatus()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset, bottom = 12.dp),
    ) {
        item { GlobalHeader(onSearch = {}) }
        item { ModuleStatusCard(status = status, enabled = enabledMap.count { it.value }, total = Feature.entries.size) }
        item { Spacer(Modifier.height(8.dp)) }
        items(FeatureCategory.entries) { cat ->
            CategoryRow(
                category = cat,
                enabledCount = enabledMap.count { it.key.category == cat && it.value },
                totalCount = Feature.forCategory(cat).size,
                onClick = onJumpToFeatures,
            )
        }
        item { Spacer(Modifier.height(12.dp)) }
        item { AppScopePill() }
    }
}

@Composable
private fun ModuleStatusCard(status: ModuleStatus, enabled: Int, total: Int) {
    val (bgColor, accent, iconVec, title, hint) = when (status) {
        ModuleStatus.Enabled -> Quint(
            MaterialTheme.colorScheme.primaryContainer,
            WAplusPalette.Ok,
            Icons.Outlined.CheckCircle,
            stringResource(R.string.home_status_enabled),
            stringResource(R.string.home_status_enabled_hint),
        )
        ModuleStatus.Disabled -> Quint(
            MaterialTheme.colorScheme.surface,
            WAplusPalette.Danger,
            Icons.Outlined.ErrorOutline,
            stringResource(R.string.home_status_disabled),
            stringResource(R.string.home_status_disabled_hint),
        )
        ModuleStatus.Unknown -> Quint(
            MaterialTheme.colorScheme.surface,
            WAplusPalette.Warn,
            Icons.Outlined.ErrorOutline,
            stringResource(R.string.home_status_unknown),
            stringResource(R.string.home_status_unknown_hint),
        )
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = bgColor),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(iconVec, contentDescription = null, tint = accent, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.home_enabled_count, enabled, total),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun CategoryRow(
    category: FeatureCategory,
    enabledCount: Int,
    totalCount: Int,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(category.titleRes),
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = stringResource(category.subtitleRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (enabledCount > 0) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = "$enabledCount/$totalCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private data class Quint<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

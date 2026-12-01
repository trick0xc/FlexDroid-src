package app.djzrevamp.wa.app.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.djzrevamp.wa.R
import app.djzrevamp.wa.data.features.FeaturePage
import app.djzrevamp.wa.data.module.ModuleStatus

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToPage: (FeaturePage) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenAbout: () -> Unit,
    vm: HomeViewModel = hiltViewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings_title))
                    }
                },
            )
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner),
            contentPadding = PaddingValues(vertical = 12.dp),
        ) {
            item { ModuleStatusCard(state.moduleStatus, state.enabledCount) }
            if (state.detectedLoaders.isNotEmpty()) {
                item { RootLoadersCard(state.detectedLoaders.map { it.displayName }) }
            }
            item { Spacer(Modifier.height(8.dp)) }
            items(state.pages, key = { it.route }) { page ->
                ListItem(
                    headlineContent = { Text(stringResource(page.titleRes)) },
                    supportingContent = { Text(stringResource(page.summaryRes)) },
                    trailingContent = {
                        Icon(
                            Icons.AutoMirrored.Default.KeyboardArrowRight,
                            contentDescription = null,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onNavigateToPage(page) },
                )
            }
            item { Spacer(Modifier.height(8.dp)) }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.supported_apps_title)) },
                    leadingContent = { Icon(Icons.Default.Apps, contentDescription = null) },
                    trailingContent = {
                        Icon(
                            Icons.AutoMirrored.Default.KeyboardArrowRight,
                            contentDescription = null,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenApps() },
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_about)) },
                    supportingContent = { Text(stringResource(R.string.settings_about_summary)) },
                    leadingContent = { Icon(Icons.Default.Info, contentDescription = null) },
                    trailingContent = {
                        Icon(
                            Icons.AutoMirrored.Default.KeyboardArrowRight,
                            contentDescription = null,
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenAbout() },
                )
            }
        }
    }
}

@Composable
private fun ModuleStatusCard(status: ModuleStatus, enabledCount: Int) {
    val color by animateColorAsState(
        targetValue = when (status) {
            ModuleStatus.Enabled -> MaterialTheme.colorScheme.primaryContainer
            ModuleStatus.Disabled -> MaterialTheme.colorScheme.errorContainer
            ModuleStatus.Unavailable -> MaterialTheme.colorScheme.surfaceVariant
        },
        label = "statusColor",
    )
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = color),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (status) {
                        ModuleStatus.Enabled -> Icons.Default.CheckCircle
                        ModuleStatus.Disabled -> Icons.Default.Error
                        ModuleStatus.Unavailable -> Icons.Default.Warning
                    },
                    contentDescription = null,
                )
                Spacer(Modifier.size(12.dp))
                Text(
                    text = stringResource(
                        when (status) {
                            ModuleStatus.Enabled -> R.string.module_enabled
                            ModuleStatus.Disabled -> R.string.module_disabled
                            ModuleStatus.Unavailable -> R.string.module_unavailable
                        },
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.module_enabled_count, enabledCount),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun RootLoadersCard(names: List<String>) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = stringResource(R.string.root_loaders_detected),
                style = MaterialTheme.typography.titleSmall,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = names.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

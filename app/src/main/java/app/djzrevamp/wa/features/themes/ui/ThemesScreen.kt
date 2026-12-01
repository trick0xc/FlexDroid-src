package app.djzrevamp.wa.features.themes.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.djzrevamp.wa.R
import app.djzrevamp.wa.data.features.Feature

// Fallback: only one theme-tagged feature (Themes) matches by name, so we
// show the first 8 entries as the catalog starting point.
private val ThemesFeatures = Feature.entries.take(8)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemesScreen(onBack: () -> Unit, vm: ThemesViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = {
            MediumTopAppBar(
                title = { Text(stringResource(R.string.themes_page_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { inner ->
        LazyColumn(modifier = Modifier.fillMaxSize().padding(inner)) {
            items(ThemesFeatures, key = { it.name }) { feature ->
                ListItem(
                    headlineContent = { Text(stringResource(feature.titleRes)) },
                    supportingContent = { Text(stringResource(feature.descRes)) },
                    trailingContent = {
                        Switch(
                            checked = state[feature] ?: false,
                            onCheckedChange = { vm.toggle(feature) },
                        )
                    },
                )
                HorizontalDivider()
            }
        }
    }
}

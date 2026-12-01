package com.waplus.xposed.ui.features

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.waplus.xposed.data.features.Feature
import com.waplus.xposed.data.features.FeatureCategory
import com.waplus.xposed.ui.LocalFeatureRepo
import com.waplus.xposed.ui.components.AppScopePill
import com.waplus.xposed.ui.components.CategoryChipsRow
import com.waplus.xposed.ui.components.FeatureToggleRow
import com.waplus.xposed.ui.components.GlobalHeader
import com.waplus.xposed.ui.components.SectionCard

/**
 * The main features page — matches the first screenshot:
 *   Global header → category chips → per-section cards → bottom app pill.
 *
 * All state driven by [LocalFeatureRepo]. Flipping a switch persists via
 * SharedPreferences, so a hooked WhatsApp process picks the change up on
 * its next read (or next launch for one-shot hooks).
 */
@Composable
fun FeaturesScreen() {
    val repo = LocalFeatureRepo.current

    var selectedCategory by rememberSaveable { mutableStateOf(FeatureCategory.Customization) }
    val enabledMap by repo.observeAll().collectAsState(initial = emptyMap())

    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val grouped = Feature.groupedByCategory(selectedCategory)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = topInset, bottom = 12.dp),
    ) {
        item { GlobalHeader(onSearch = {}) }
        item {
            CategoryChipsRow(
                categories = FeatureCategory.entries,
                selected = selectedCategory,
                onSelect = { selectedCategory = it },
            )
        }
        item { Spacer(Modifier.height(4.dp)) }

        grouped.forEach { (section, features) ->
            item(key = "section-${section.key}") {
                SectionCard(
                    title = stringResource(section.titleRes),
                    rowCount = features.size,
                ) { index ->
                    val feature = features[index]
                    FeatureToggleRow(
                        feature = feature,
                        checked = enabledMap[feature] == true,
                        onCheckedChange = { newValue ->
                            repo.set(feature, newValue)
                        },
                    )
                }
            }
        }

        item { Spacer(Modifier.height(8.dp)) }
        item { AppScopePill() }
    }
}

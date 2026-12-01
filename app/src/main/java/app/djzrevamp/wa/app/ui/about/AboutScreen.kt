package app.djzrevamp.wa.app.ui.about

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.djzrevamp.wa.BuildConfig
import app.djzrevamp.wa.R

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_about)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Default.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
            )
        },
    ) { inner ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(inner),
        ) {
            item {
                Column(modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = BuildConfig.VERSION_NAME,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { HorizontalDivider() }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.about_section_creator)) },
                    supportingContent = { Text(stringResource(R.string.about_creator_name)) },
                )
            }
            item { HorizontalDivider() }
            item {
                Text(
                    stringResource(R.string.about_section_community),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.about_telegram_channel)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Default.OpenInNew, contentDescription = null) },
                    modifier = Modifier.clickableOpenUrl(ctx, "https://t.me/darkerzap"),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.about_telegram_group)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Default.OpenInNew, contentDescription = null) },
                    modifier = Modifier.clickableOpenUrl(ctx, "https://t.me/darkerzapgroup"),
                )
            }
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.about_source_label)) },
                    supportingContent = { Text(stringResource(R.string.about_source_value)) },
                    trailingContent = { Icon(Icons.AutoMirrored.Default.OpenInNew, contentDescription = null) },
                    modifier = Modifier.clickableOpenUrl(ctx, "https://github.com/dhg0x/wa"),
                )
            }
        }
    }
}

private fun Modifier.clickableOpenUrl(ctx: android.content.Context, url: String): Modifier =
    this.clickable {
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }

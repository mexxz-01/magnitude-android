package dev.magnitude.android.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.magnitude.android.BuildConfig
import dev.magnitude.android.ui.MagnitudeViewModel
import dev.magnitude.android.ui.theme.MagnitudeAmber
import dev.magnitude.android.ui.theme.MagnitudeGreen
import dev.magnitude.android.ui.theme.MagnitudeMuted
import dev.magnitude.android.ui.theme.MagnitudePrimary
import dev.magnitude.android.ui.theme.MagnitudeRed
import dev.magnitude.android.ui.theme.MagnitudeSurface
import dev.magnitude.android.update.UpdateCheckResult
import dev.magnitude.android.update.UpdateChecker

@Composable
fun SettingsScreen(vm: MagnitudeViewModel, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val autoCheck by vm.autoCheckUpdates.collectAsState()
    val checkingUpdate by vm.checkingUpdate.collectAsState()
    val installingUpdate by vm.installingUpdate.collectAsState()
    val updateResult by vm.updateResult.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Card(colors = CardDefaults.cardColors(containerColor = MagnitudeSurface)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("App Updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text("Current version: v${BuildConfig.VERSION_NAME}", color = MagnitudeMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Button(
                        onClick = { vm.checkForUpdates() },
                        enabled = !checkingUpdate && !installingUpdate
                    ) {
                        Text(if (checkingUpdate) "Checking..." else "Check Now")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Auto-check on startup", style = MaterialTheme.typography.bodyMedium)
                        Text("Check GitHub Releases automatically", color = MagnitudeMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = autoCheck,
                        onCheckedChange = { vm.setAutoCheckUpdates(it) }
                    )
                }

                if (checkingUpdate || installingUpdate) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator()
                        Text(
                            if (installingUpdate) "Downloading APK update..." else "Checking GitHub Releases...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                when (val res = updateResult) {
                    is UpdateCheckResult.UpToDate -> {
                        Text("You are on the latest version (v${res.currentVersion}).", color = MagnitudeGreen, style = MaterialTheme.typography.bodySmall)
                    }
                    is UpdateCheckResult.UpdateAvailable -> {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Update available: v${res.latestVersion}", color = MagnitudePrimary, fontWeight = FontWeight.SemiBold)
                            Text(res.releaseNotes, color = MagnitudeMuted, style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (res.apkDownloadUrl != null) {
                                    Button(
                                        onClick = { vm.installUpdate(res.apkDownloadUrl) },
                                        enabled = !installingUpdate
                                    ) {
                                        Text("Download & Install")
                                    }
                                }
                                OutlinedButton(onClick = { openUrl(context, res.releasePageUrl) }) {
                                    Text("View Release")
                                }
                            }
                        }
                    }
                    is UpdateCheckResult.Error -> {
                        Text("Update check error: ${res.message}", color = MagnitudeRed, style = MaterialTheme.typography.bodySmall)
                    }
                    null -> {}
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MagnitudeSurface)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Credits & Support", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Surface(color = MagnitudePrimary.copy(alpha = 0.18f), shape = MaterialTheme.shapes.small) {
                        Text(
                            text = UpdateChecker.WATERMARK_TEXT,
                            color = MagnitudePrimary,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Text(
                    text = "Magnitude Android — on-device GGUF inference with automatic phone capability detection.",
                    color = MagnitudeMuted,
                    style = MaterialTheme.typography.bodySmall
                )

                Button(
                    onClick = { openUrl(context, UpdateChecker.BUY_ME_A_COFFEE_URL) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MagnitudeAmber,
                        contentColor = Color(0xFF1F1600)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Buy Me a Coffee • buymeacoffee.com/mexxz", fontWeight = FontWeight.SemiBold)
                }

                OutlinedButton(
                    onClick = { openUrl(context, UpdateChecker.REPO_URL) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("GitHub: mexxz-01/magnitude-android")
                }
            }
        }
    }
}

private fun openUrl(context: android.content.Context, url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    context.startActivity(intent)
}

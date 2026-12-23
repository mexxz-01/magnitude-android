package dev.magnitude.android.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.magnitude.android.engine.EngineState
import dev.magnitude.android.ui.MagnitudeViewModel
import dev.magnitude.android.ui.theme.MagnitudeGreen
import dev.magnitude.android.ui.theme.MagnitudeMuted
import dev.magnitude.android.ui.theme.MagnitudePrimary
import dev.magnitude.android.ui.theme.MagnitudeSurface

@Composable
fun ServerScreen(vm: MagnitudeViewModel, modifier: Modifier = Modifier) {
    val running by vm.serverRunning.collectAsState()
    val endpoint by vm.serverEndpoint.collectAsState()
    val engineState by vm.engineState.collectAsState()
    val context = LocalContext.current
    var allowLan by remember { mutableStateOf(false) }

    val activeModel = (engineState as? EngineState.Ready)?.modelName ?: "your-loaded-model"

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Local OpenAI API & Agents", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)

        Card(colors = CardDefaults.cardColors(containerColor = MagnitudeSurface)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (running) "Server Running" else "Server Stopped",
                            fontWeight = FontWeight.SemiBold,
                            color = if (running) MagnitudeGreen else MagnitudeMuted
                        )
                        Text(
                            text = "$endpoint/v1",
                            color = MagnitudePrimary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Button(onClick = { vm.toggleServer(port = 11434, allowLan = allowLan) }) {
                        Text(if (running) "Stop" else "Start")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Allow LAN Access (0.0.0.0)", style = MaterialTheme.typography.bodyMedium)
                        Text("Expose API to other devices on Wi-Fi (off = localhost only)", color = MagnitudeMuted, style = MaterialTheme.typography.bodySmall)
                    }
                    Switch(
                        checked = allowLan,
                        onCheckedChange = { allowLan = it },
                        enabled = !running
                    )
                }
            }
        }

        val curlSnippet = """
            curl http://127.0.0.1:11434/v1/chat/completions \
              -H "Content-Type: application/json" \
              -d '{"model":"$activeModel","messages":[{"role":"user","content":"Hello!"}],"stream":true}'
        """.trimIndent()

        val agentEnvSnippet = """
            export OPENAI_BASE_URL=http://127.0.0.1:11434/v1
            export OPENAI_API_KEY=magnitude-local
        """.trimIndent()

        SnippetCard(
            title = "Connect Termux / OpenCode / Pi / Codex",
            code = agentEnvSnippet,
            onCopy = { copyText(context, "Agent Env", agentEnvSnippet) }
        )

        SnippetCard(
            title = "Test with curl",
            code = curlSnippet,
            onCopy = { copyText(context, "curl", curlSnippet) }
        )
    }
}

@Composable
private fun SnippetCard(title: String, code: String, onCopy: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MagnitudeSurface)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                OutlinedButton(onClick = onCopy) { Text("Copy") }
            }
            Text(
                text = code,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MagnitudePrimary
            )
        }
    }
}

private fun copyText(context: Context, label: String, text: String) {
    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cb.setPrimaryClip(ClipData.newPlainText(label, text))
}

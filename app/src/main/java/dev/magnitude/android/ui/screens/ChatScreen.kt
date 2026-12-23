package dev.magnitude.android.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.magnitude.android.engine.EngineState
import dev.magnitude.android.ui.MagnitudeViewModel
import dev.magnitude.android.ui.theme.MagnitudeMuted
import dev.magnitude.android.ui.theme.MagnitudePrimary
import dev.magnitude.android.ui.theme.MagnitudeSurface
import dev.magnitude.android.ui.theme.MagnitudeSurfaceVariant
import java.util.Locale

@Composable
fun ChatScreen(
    vm: MagnitudeViewModel,
    modifier: Modifier = Modifier,
    onOpenModels: () -> Unit
) {
    val engineState by vm.engineState.collectAsState()
    val messages by vm.messages.collectAsState()
    var input by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, messages.lastOrNull()?.content?.length) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(color = MagnitudeSurface, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    when (val st = engineState) {
                        is EngineState.Ready -> {
                            Text(st.modelName, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
                            Text("ctx ${st.nCtx} • ${st.nThreads} threads • mmap=${st.mmapEnabled}", color = MagnitudePrimary, style = MaterialTheme.typography.bodySmall)
                        }
                        is EngineState.Generating -> {
                            Text("${st.modelName} (Generating...)", fontWeight = FontWeight.SemiBold, color = MagnitudePrimary)
                        }
                        is EngineState.Loading -> Text("Loading ${st.modelName}...", color = MagnitudePrimary)
                        is EngineState.Error -> Text("Error: ${st.message}")
                        EngineState.Idle -> Text("No model loaded", color = MagnitudeMuted)
                    }
                }
                if (messages.isNotEmpty()) {
                    TextButton(onClick = { vm.clearChat() }) { Text("Clear") }
                }
                if (engineState is EngineState.Idle) {
                    OutlinedButton(onClick = onOpenModels) { Text("Select Model") }
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                val isUser = msg.role == "user"
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isUser) MagnitudePrimary.copy(alpha = 0.16f) else MagnitudeSurfaceVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = if (isUser) "You" else "Magnitude",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isUser) MagnitudePrimary else MagnitudeMuted
                        )
                        Text(
                            text = msg.content.ifEmpty { "..." },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        msg.stats?.let { st ->
                            if (st.generatedTokens > 0) {
                                Text(
                                    text = "${st.generatedTokens} tokens • ${String.format(Locale.US, "%.1f", st.tokensPerSec)} tok/s",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MagnitudeMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        val isGenerating = engineState is EngineState.Generating
        val isReady = engineState is EngineState.Ready

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                placeholder = { Text(if (isReady) "Message local model..." else "Load a model first") },
                enabled = isReady && !isGenerating,
                modifier = Modifier.weight(1f),
                maxLines = 4
            )
            if (isGenerating) {
                Button(onClick = { vm.stopGeneration() }) { Text("Stop") }
            } else {
                Button(
                    onClick = {
                        val txt = input
                        input = ""
                        vm.sendMessage(txt)
                    },
                    enabled = isReady && input.isNotBlank()
                ) {
                    Text("Send")
                }
            }
        }
    }
}

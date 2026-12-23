package dev.magnitude.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.magnitude.android.ui.MagnitudeViewModel
import dev.magnitude.android.ui.screens.ChatScreen
import dev.magnitude.android.ui.screens.HardwareScreen
import dev.magnitude.android.ui.screens.ModelsScreen
import dev.magnitude.android.ui.screens.ServerScreen
import dev.magnitude.android.ui.screens.SettingsScreen
import dev.magnitude.android.ui.theme.MagnitudeSurface
import dev.magnitude.android.ui.theme.MagnitudeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MagnitudeTheme {
                MagnitudeAppRoot()
            }
        }
    }
}

@Composable
fun MagnitudeAppRoot(vm: MagnitudeViewModel = viewModel()) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val tabs = listOf(
        "Hardware" to Icons.Default.Memory,
        "Models" to Icons.Default.Storage,
        "Chat" to Icons.Default.ChatBubbleOutline,
        "API" to Icons.Default.Dns,
        "Settings" to Icons.Default.Settings
    )

    Scaffold(
        bottomBar = {
            NavigationBar(containerColor = MagnitudeSurface) {
                tabs.forEachIndexed { index, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        val modifier = Modifier.padding(innerPadding)
        when (selectedTab) {
            0 -> HardwareScreen(vm = vm, modifier = modifier)
            1 -> ModelsScreen(vm = vm, modifier = modifier, onOpenChat = { selectedTab = 2 })
            2 -> ChatScreen(vm = vm, modifier = modifier, onOpenModels = { selectedTab = 1 })
            3 -> ServerScreen(vm = vm, modifier = modifier)
            4 -> SettingsScreen(vm = vm, modifier = modifier)
        }
    }
}

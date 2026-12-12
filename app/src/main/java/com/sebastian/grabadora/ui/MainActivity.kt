package com.sebastian.grabadora.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GrabadoraTheme {
                val vm: MainViewModel = viewModel()
                var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
                Scaffold(
                    bottomBar = {
                        NavigationBar {
                            Tab.entries.forEach { t ->
                                NavigationBarItem(
                                    selected = tab == t,
                                    onClick = { tab = t },
                                    icon = { Icon(t.icon, contentDescription = null) },
                                    label = { Text(t.label) },
                                )
                            }
                        }
                    }
                ) { padding ->
                    val modifier = Modifier.padding(padding)
                    when (tab) {
                        Tab.HOME -> HomeScreen(vm, modifier)
                        Tab.TIMETABLE -> TimetableScreen(vm, modifier)
                        Tab.RECORDINGS -> RecordingsScreen(vm, modifier)
                    }
                }
            }
        }
    }

    private enum class Tab(val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
        HOME("Grabar", Icons.Filled.Home),
        TIMETABLE("Horario", Icons.Filled.DateRange),
        @Suppress("DEPRECATION") RECORDINGS("Grabaciones", Icons.Filled.List),
    }
}

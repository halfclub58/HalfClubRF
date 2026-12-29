package com.halfclub.rf

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.halfclub.rf.apps.CaptureScreen
import com.halfclub.rf.apps.RoadmapCategoryScreen
import com.halfclub.rf.apps.SettingsScreen
import com.halfclub.rf.apps.SpectrumScreen
import com.halfclub.rf.apps.UtilitiesScreen
import com.halfclub.rf.apps.rx.RxHubScreen
import com.halfclub.rf.core.registry.ToolCategory
import com.halfclub.rf.core.ui.HalfClubTheme

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            HalfClubRoot(vm)
        }
    }
}

private data class NavTab(val category: ToolCategory, val icon: ImageVector)

private val HubTabs = listOf(
    NavTab(ToolCategory.Spectrum, Icons.Default.GraphicEq),
    NavTab(ToolCategory.Capture, Icons.Default.FiberManualRecord),
    NavTab(ToolCategory.Rx, Icons.Default.Radio),
    NavTab(ToolCategory.Tx, Icons.Default.CellTower),
    NavTab(ToolCategory.Utilities, Icons.Default.Build),
    NavTab(ToolCategory.Settings, Icons.Default.Settings),
)

@Composable
private fun HalfClubRoot(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val selected by vm.selectedCategory.collectAsStateWithLifecycle()

    HalfClubTheme(mode = settings.themeMode) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    HubTabs.forEach { tab ->
                        NavigationBarItem(
                            selected = selected == tab.category,
                            onClick = { vm.selectCategory(tab.category) },
                            icon = { Icon(tab.icon, contentDescription = tab.category.label) },
                            label = { Text(tab.category.label, maxLines = 1) },
                        )
                    }
                }
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                when (selected) {
                    ToolCategory.Spectrum -> SpectrumScreen(vm)
                    ToolCategory.Capture -> CaptureScreen(vm)
                    ToolCategory.Rx -> RxHubScreen(vm)
                    ToolCategory.Tx -> com.halfclub.rf.apps.batchd.TxHubScreen(vm)
                    ToolCategory.Utilities -> UtilitiesScreen(vm)
                    ToolCategory.Settings -> SettingsScreen(vm)
                }
            }
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.ios

import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import com.juul.kable.CentralManager
import dev.zacsweers.metro.createGraph
import dev.zacsweers.metrox.viewmodel.metroViewModel
import org.meshtastic.appshell.MeshServiceLifecycle
import org.meshtastic.appshell.MeshtasticMainScreen
import org.meshtastic.core.common.di.AppGraphHolder
import org.meshtastic.core.navigation.rememberMultiBackstack
import org.meshtastic.core.ui.di.MeshtasticDiRoot
import org.meshtastic.core.ui.navigation.startDestination
import org.meshtastic.core.ui.theme.AppTheme
import org.meshtastic.core.ui.theme.ProvideEventTheme
import org.meshtastic.core.ui.theme.isDarkTheme
import org.meshtastic.core.ui.viewmodel.UIViewModel
import org.meshtastic.feature.intro.AppIntroGate
import org.meshtastic.feature.map.maplibre.MapLibreMapViewProvider
import org.meshtastic.feature.map.maplibre.layers.rememberImportedRenderableLayers
import org.meshtastic.feature.map.maplibre.mapLibreProviders
import org.meshtastic.ios.di.IosAppGraph
import org.meshtastic.ios.map.IosSitePlannerSlot
import platform.UIKit.UIViewController

// A reconnected scene must reuse the same database and preference stores.
private val graph by lazy {
    CentralManager.configure { stateRestoration = true }
    createGraph<IosAppGraph>().also { AppGraphHolder.graph = it }
}

fun mainViewController(): UIViewController {
    val app = graph
    return ComposeUIViewController {
        MeshtasticDiRoot(app.metroViewModelFactory) {
            MeshServiceLifecycle()
            LaunchedEffect(app) { app.unreadBadgeSync.run() }
            MantisShell()
        }
    }
}

@Suppress("ViewModelForwarding")
@Composable
private fun MantisShell(ui: UIViewModel = metroViewModel()) {
    val theme by ui.theme.collectAsState()
    val edition by ui.eventEdition.collectAsState()
    val useEventTheme by ui.eventThemeEnabled.collectAsState()
    val onboarded by ui.appIntroCompleted.collectAsState()
    val stacks = rememberMultiBackstack(startDestination(ui.currentDeviceAddressFlow.value))
    val maps = remember {
        mapLibreProviders(
            MapLibreMapViewProvider(
                customLayers = { rememberImportedRenderableLayers() },
                sitePlanner = { IosSitePlannerSlot(it) },
            ),
        )
    }
    CompositionLocalProvider(*maps) {
        ProvideEventTheme(edition, useEventTheme, ui::setEventThemeEnabled) {
            AppTheme(darkTheme = isDarkTheme(theme)) {
                Surface {
                    AppIntroGate(onboarded, ui::onAppIntroCompleted) {
                        MeshtasticMainScreen(multiBackstack = stacks, uiViewModel = ui)
                    }
                }
            }
        }
    }
}

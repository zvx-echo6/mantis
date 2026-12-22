// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.ios

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.uikit.OnFocusBehavior
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.coroutineScope
import com.juul.kable.CentralManager
import dev.zacsweers.metro.createGraph
import dev.zacsweers.metrox.viewmodel.metroViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.meshtastic.appshell.MeshtasticMainScreen
import org.meshtastic.appshell.di.AppShellCommonAccessors
import org.meshtastic.core.common.di.AppGraphHolder
import org.meshtastic.core.common.di.graphAccessor
import org.meshtastic.core.common.util.CommonUri
import org.meshtastic.core.common.util.ioDispatcher
import org.meshtastic.core.navigation.NotificationDeepLinks
import org.meshtastic.core.navigation.rememberMultiBackstack
import org.meshtastic.core.ui.component.LocalDismissSnackbarOnTap
import org.meshtastic.core.ui.di.MeshtasticDiRoot
import org.meshtastic.core.ui.navigation.startDestination
import org.meshtastic.core.ui.theme.AppTheme
import org.meshtastic.core.ui.theme.ProvideEventTheme
import org.meshtastic.core.ui.theme.isDarkTheme
import org.meshtastic.core.ui.util.BarcodeScanner
import org.meshtastic.core.ui.util.LocalBarcodeScannerProvider
import org.meshtastic.core.ui.util.LocalBarcodeScannerSupported
import org.meshtastic.core.ui.util.LocalDismissKeyboardOnBackgroundTap
import org.meshtastic.core.ui.util.dismissKeyboardOnBackgroundTap
import org.meshtastic.core.ui.viewmodel.UIViewModel
import org.meshtastic.feature.intro.AppIntroGate
import org.meshtastic.feature.map.maplibre.MapLibreMapViewProvider
import org.meshtastic.feature.map.maplibre.layers.rememberImportedRenderableLayers
import org.meshtastic.feature.map.maplibre.mapLibreProviders
import org.meshtastic.ios.di.AppLifecycle
import org.meshtastic.ios.di.IosAppGraph
import org.meshtastic.ios.map.IosSitePlannerSlot
import platform.UIKit.UIViewController

// A reconnected scene must reuse the same database and preference stores.
private val graph by lazy {
    CentralManager.configure { stateRestoration = true }
    createGraph<IosAppGraph>().also { AppGraphHolder.graph = it }
}

// A Bluetooth restoration launch can precede the first scene. Keep services process-scoped.
private val services by lazy {
    val app = graph
    val shell = graphAccessor<AppShellCommonAccessors>()
    shell.meshServiceOrchestrator.start()
    val scope = AppLifecycle.lifecycle.coroutineScope
    scope.launch { app.unreadBadgeSync.run() }
    scope.launch { withContext(ioDispatcher) { shell.meshLogCleanup.runHourly() } }
    app
}

fun startServices() {
    services
}

private val notificationPaths = Channel<String>(Channel.CONFLATED)

fun openNotification(path: String) {
    notificationPaths.trySend(path)
}

interface QrPresenter {
    fun scan()
}

private var pendingScan: ((String?) -> Unit)? = null

fun finishScan(result: String?) {
    val callback = pendingScan
    pendingScan = null
    callback?.invoke(result)
}

@Composable
private fun rememberScanner(presenter: QrPresenter?, consume: (String?) -> Unit): BarcodeScanner {
    val current by rememberUpdatedState(consume)
    return remember(presenter) {
        object : BarcodeScanner {
            override fun startScan() {
                if (presenter == null || pendingScan != null) return
                pendingScan = { current(it) }
                presenter.scan()
            }
        }
    }
}

fun mainViewController(scanner: QrPresenter?, demo: Boolean): UIViewController {
    val app = services
    // The shared display consumes the IME inset. Panning the whole controller as well moves the
    // conversation toolbar and navigation out of the safe area while the composer has focus.
    return ComposeUIViewController(configure = { onFocusBehavior = OnFocusBehavior.DoNothing }) {
        MeshtasticDiRoot(app.metroViewModelFactory) {
            CompositionLocalProvider(
                LocalDismissKeyboardOnBackgroundTap provides true,
                LocalDismissSnackbarOnTap provides true,
                LocalBarcodeScannerSupported provides (scanner != null),
                LocalBarcodeScannerProvider provides { result -> rememberScanner(scanner, result) },
            ) {
                MantisShell(demo)
            }
        }
    }
}

@Suppress("ViewModelForwarding")
@Composable
private fun MantisShell(demo: Boolean, ui: UIViewModel = metroViewModel()) {
    val theme by ui.theme.collectAsState()
    val edition by ui.eventEdition.collectAsState()
    val useEventTheme by ui.eventThemeEnabled.collectAsState()
    val onboarded by ui.appIntroCompleted.collectAsState()
    val startAddress = if (demo) "mshowcase" else ui.currentDeviceAddressFlow.value
    val stacks = rememberMultiBackstack(startDestination(startAddress))
    LaunchedEffect(ui, demo) {
        if (demo) {
            ui.onAppIntroCompleted()
            ui.setDeviceAddress("mshowcase")
        }
        for (path in notificationPaths) {
            ui.handleDeepLink(CommonUri.parse(NotificationDeepLinks.uri(path)))
        }
    }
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
                Surface(modifier = Modifier.dismissKeyboardOnBackgroundTap()) {
                    AppIntroGate(onboarded, ui::onAppIntroCompleted) {
                        MeshtasticMainScreen(
                            multiBackstack = stacks,
                            uiViewModel = ui,
                            // Account for the space already taken by the navigation bar. Keep the full
                            // message field above the keyboard even before its formatting row appears.
                            displayModifier = Modifier.recalculateWindowInsets().imePadding(),
                        )
                    }
                }
            }
        }
    }
}

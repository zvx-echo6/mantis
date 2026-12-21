// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.ios.di

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.DependencyGraph
import dev.zacsweers.metro.Named
import dev.zacsweers.metro.Provides
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metrox.viewmodel.ViewModelGraph
import io.ktor.client.HttpClient
import io.ktor.client.engine.darwin.Darwin
import kotlinx.serialization.json.Json
import org.meshtastic.core.common.BuildConfigProvider
import org.meshtastic.core.common.di.PROCESS_LIFECYCLE
import org.meshtastic.core.network.installApiDefaults
import org.meshtastic.core.network.service.ApiService
import org.meshtastic.core.network.service.ApiServiceImpl
import org.meshtastic.core.service.UnreadBadgeSync
import org.meshtastic.ios.IosBuildConfig
import platform.Foundation.NSBundle
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationDidBecomeActiveNotification
import platform.UIKit.UIApplicationDidEnterBackgroundNotification
import platform.UIKit.UIApplicationState
import platform.UIKit.UIApplicationWillEnterForegroundNotification
import platform.UIKit.UIApplicationWillResignActiveNotification

@DependencyGraph(AppScope::class)
internal interface IosAppGraph : ViewModelGraph {
    val unreadBadgeSync: UnreadBadgeSync
}

internal object AppLifecycle : LifecycleOwner {
    private val registry = LifecycleRegistry(this)
    override val lifecycle: Lifecycle
        get() = registry

    init {
        registry.currentState =
            when (UIApplication.sharedApplication.applicationState) {
                UIApplicationState.UIApplicationStateActive -> Lifecycle.State.RESUMED
                UIApplicationState.UIApplicationStateBackground -> Lifecycle.State.CREATED
                else -> Lifecycle.State.STARTED
            }
        observe(UIApplicationWillEnterForegroundNotification, Lifecycle.State.STARTED)
        observe(UIApplicationDidBecomeActiveNotification, Lifecycle.State.RESUMED)
        observe(UIApplicationWillResignActiveNotification, Lifecycle.State.STARTED)
        observe(UIApplicationDidEnterBackgroundNotification, Lifecycle.State.CREATED)
    }

    private fun observe(name: String?, state: Lifecycle.State) {
        NSNotificationCenter.defaultCenter.addObserverForName(name, null, NSOperationQueue.mainQueue) {
            registry.currentState = state
        }
    }
}

@BindingContainer
@ContributesTo(AppScope::class)
object IosPlatformBindings {
    @Provides
    @SingleIn(AppScope::class)
    fun buildConfig(): BuildConfigProvider = object : BuildConfigProvider {
        private val info = NSBundle.mainBundle
        override val applicationId = IosBuildConfig.APPLICATION_ID
        override val versionCode =
            (info.objectForInfoDictionaryKey("CFBundleVersion") as? String)?.toIntOrNull() ?: IosBuildConfig.VERSION_CODE
        override val versionName =
            info.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String ?: IosBuildConfig.VERSION_NAME
        override val isDebug = info.objectForInfoDictionaryKey("MantisConfiguration") == "Debug"
        override val absoluteMinFwVersion = IosBuildConfig.ABS_MIN_FW_VERSION
        override val minFwVersion = IosBuildConfig.MIN_FW_VERSION
    }

    @Provides
    @Named(PROCESS_LIFECYCLE)
    @SingleIn(AppScope::class)
    fun processLifecycle(): Lifecycle = AppLifecycle.lifecycle

    @Provides
    @SingleIn(AppScope::class)
    fun httpClient(json: Json, config: BuildConfigProvider): HttpClient = HttpClient(Darwin) {
        installApiDefaults(json, userAgent = "MANTIS/${config.versionName}", logRequests = false)
    }

    @Provides
    @SingleIn(AppScope::class)
    fun api(client: HttpClient): ApiService = ApiServiceImpl(client)
}

// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.ios.di

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.BindingContainer
import dev.zacsweers.metro.Binds
import dev.zacsweers.metro.ContributesTo
import dev.zacsweers.metro.Provides
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import org.meshtastic.core.repository.TakCertificateMaterial
import org.meshtastic.core.repository.TakCertificateStore
import org.meshtastic.feature.discovery.ai.AlgorithmicSummaryProvider
import org.meshtastic.feature.discovery.ai.DiscoverySummaryAiProvider
import org.meshtastic.feature.discovery.export.DiscoveryExporter
import org.meshtastic.feature.discovery.export.TextDiscoveryExporter
import org.meshtastic.feature.docs.ai.AIDocAssistant
import org.meshtastic.feature.docs.ai.KeywordFallbackAssistant
import org.meshtastic.feature.docs.translation.DocTranslationService
import org.meshtastic.feature.docs.translation.NoOpDocTranslator
import org.meshtastic.feature.firmware.FirmwareUsbManager
import org.meshtastic.feature.firmware.NoMaintenanceFirmwareUsbManager
import org.meshtastic.feature.map.hud.CameraPoseProvider
import org.meshtastic.feature.map.hud.CameraPoseState
import org.meshtastic.feature.map.hud.PhonePressureProvider
import org.meshtastic.feature.messaging.translation.MessageTranslationService
import org.meshtastic.feature.messaging.translation.NoOpMessageTranslator

@BindingContainer
@ContributesTo(AppScope::class)
interface IosFeatureBindings {
    @Binds val KeywordFallbackAssistant.bindDocAssistant: AIDocAssistant

    @Binds val AlgorithmicSummaryProvider.bindDiscoverySummary: DiscoverySummaryAiProvider

    companion object {
        @Provides fun discoveryExporter(): DiscoveryExporter = TextDiscoveryExporter()

        @Provides fun usbManager(): FirmwareUsbManager = NoMaintenanceFirmwareUsbManager()

        @Provides fun messageTranslation(): MessageTranslationService = NoOpMessageTranslator()

        @Provides fun docTranslation(): DocTranslationService = NoOpDocTranslator()

        // The iOS HUD has no camera preview or pose pipeline yet. Let the UI display its fallback.
        @Provides
        fun cameraPose(): CameraPoseProvider = object : CameraPoseProvider {
            override fun poseUpdates() = flowOf(CameraPoseState(hasSensor = false))
        }

        @Provides
        fun pressure(): PhonePressureProvider = object : PhonePressureProvider {
            override fun pressureUpdates() = emptyFlow<Float>()
        }

        // core/takserver reports isSupported=false on iOS and never issues credentials.
        @Provides
        fun takStore(): TakCertificateStore = object : TakCertificateStore {
            override fun load(): TakCertificateMaterial? = null

            override fun save(material: TakCertificateMaterial) = error("The iOS TAK server is unavailable")

            override fun clear() = Unit
        }
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.ios.di

import org.meshtastic.core.common.BuildConfigProvider
import org.meshtastic.core.model.DeviceVersion
import org.meshtastic.ios.IosBuildConfig

// Firmware encodes MyNodeInfo.min_app_version as (major + 1) * 10000 + minor * 100 + patch.
private const val RADIO_MAJOR_OFFSET = 10_000

internal class IosBuildConfigProvider(
    clientVersion: String = IosBuildConfig.VERSION_NAME,
    bundleValue: (String) -> String?,
) : BuildConfigProvider {
    override val applicationId = IosBuildConfig.APPLICATION_ID
    override val versionName = bundleValue("CFBundleShortVersionString") ?: clientVersion
    override val isDebug = bundleValue("MantisConfiguration") == "Debug"

    // AppVersionCheck needs the shared client's capability. CFBundleVersion counts MANTIS uploads from 1.
    override val versionCode = DeviceVersion(clientVersion).asInt.let { if (it > 0) it + RADIO_MAJOR_OFFSET else 0 }

    override val absoluteMinFwVersion = IosBuildConfig.ABS_MIN_FW_VERSION
    override val minFwVersion = IosBuildConfig.MIN_FW_VERSION
}

// SPDX-License-Identifier: GPL-3.0-or-later
package org.meshtastic.ios

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.coroutines.suspendCancellableCoroutine
import org.meshtastic.core.repository.AppIconBadge
import org.meshtastic.core.repository.Notification
import org.meshtastic.core.repository.NotificationManager
import org.meshtastic.core.repository.NotificationPrefs
import org.meshtastic.core.repository.allows
import platform.Foundation.NSUUID
import platform.UserNotifications.UNAuthorizationStatusAuthorized
import platform.UserNotifications.UNAuthorizationStatusProvisional
import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter
import kotlin.coroutines.resume

private val center
    get() = UNUserNotificationCenter.currentNotificationCenter()

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosNotifications(private val prefs: NotificationPrefs) : NotificationManager {
    override suspend fun dispatch(notification: Notification): Boolean {
        if (!prefs.allows(notification.category) || !canNotify()) return false
        val tag = notification.tag ?: NSUUID.UUID().UUIDString
        val content =
            UNMutableNotificationContent().apply {
                setTitle(notification.title)
                setBody(notification.message)
                setCategoryIdentifier(notification.category.name)
                notification.deepLink?.let { setUserInfo(mapOf("route" to it)) }
                if (!notification.isSilent && (!notification.onlyAlertOnce || !isDelivered(tag))) {
                    setSound(UNNotificationSound.defaultSound())
                }
            }
        val request = UNNotificationRequest.requestWithIdentifier(tag, content, null)
        return suspendCancellableCoroutine { continuation ->
            center.addNotificationRequest(request) { error -> continuation.resume(error == null) }
        }
    }

    private suspend fun canNotify(): Boolean = suspendCancellableCoroutine { continuation ->
        center.getNotificationSettingsWithCompletionHandler { settings ->
            continuation.resume(
                settings?.authorizationStatus == UNAuthorizationStatusAuthorized ||
                    settings?.authorizationStatus == UNAuthorizationStatusProvisional,
            )
        }
    }

    private suspend fun isDelivered(tag: String): Boolean = suspendCancellableCoroutine { continuation ->
        center.getDeliveredNotificationsWithCompletionHandler { delivered ->
            continuation.resume(
                delivered.orEmpty().filterIsInstance<platform.UserNotifications.UNNotification>().any {
                    it.request.identifier == tag
                },
            )
        }
    }

    override fun cancel(category: Notification.Category, id: Int) {
        val identifiers = listOf(Notification.tagFor(category, id))
        center.removePendingNotificationRequestsWithIdentifiers(identifiers)
        center.removeDeliveredNotificationsWithIdentifiers(identifiers)
    }

    override fun cancelAll() {
        center.removeAllPendingNotificationRequests()
        center.removeAllDeliveredNotifications()
    }
}

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosAppBadge : AppIconBadge {
    override fun show(count: Int) {
        center.setBadgeCount(count.coerceAtLeast(0).toLong(), null)
    }
}

// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(kotlinx.cinterop.BetaInteropApi::class, kotlinx.cinterop.ExperimentalForeignApi::class)

package org.meshtastic.ios

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.SingleIn
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.meshtastic.core.repository.LockdownPassphraseStore
import org.meshtastic.core.repository.SecurityKeyBackupStore
import org.meshtastic.core.repository.StoredPassphrase
import org.meshtastic.core.repository.StoredSecurityKeys
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFRetain
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRefVar
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Foundation.getBytes
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecDuplicateItem
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitAll
import platform.Security.kSecReturnAttributes
import platform.Security.kSecReturnData
import platform.Security.kSecValueData

private fun key(value: CFStringRef?): String = CFBridgingRelease(CFRetain(value)) as String

private inline fun <T> Map<String, Any>.withDictionary(block: (CFDictionaryRef) -> T): T {
    val dictionary = checkNotNull(CFBridgingRetain(this))
    return try {
        block(dictionary.reinterpret())
    } finally {
        CFRelease(dictionary)
    }
}

/** Device-only items stay available for reconnection after the first unlock. */
private class Keychain(service: String) {
    private val base =
        mapOf(
            key(kSecClass) to key(kSecClassGenericPassword),
            key(kSecAttrService) to "com.echo6.mantis.$service",
        )

    private fun item(account: String) = base + (key(kSecAttrAccount) to account)

    private fun query(attributes: Map<String, Any>): Any? = memScoped {
        val result = alloc<CFTypeRefVar>()
        val status = attributes.withDictionary { SecItemCopyMatching(it, result.ptr) }
        if (status == errSecSuccess) CFBridgingRelease(result.value) else null
    }

    private fun text(data: NSData): String? {
        if (data.length == 0uL || data.length > Int.MAX_VALUE.toULong()) return null
        val bytes = ByteArray(data.length.toInt())
        bytes.usePinned { data.getBytes(it.addressOf(0), length = data.length) }
        return bytes.decodeToString()
    }

    fun read(account: String): String? = (query(item(account) + (key(kSecReturnData) to true)) as? NSData)?.let(::text)

    fun readAll(): Map<String, String> {
        val request =
            base +
                mapOf(
                    key(kSecReturnAttributes) to true,
                    key(kSecReturnData) to true,
                    key(kSecMatchLimit) to key(kSecMatchLimitAll),
                )
        val results = query(request) as? List<*> ?: return emptyMap()
        return buildMap {
            for (entry in results.filterIsInstance<Map<*, *>>()) {
                val account = entry[key(kSecAttrAccount)] as? String ?: continue
                val data = entry[key(kSecValueData)] as? NSData ?: continue
                put(account, text(data) ?: continue)
            }
        }
    }

    fun put(account: String, value: String) {
        val bytes = value.encodeToByteArray()
        val payload =
            mapOf(
                key(kSecValueData) to
                    bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) },
                key(kSecAttrAccessible) to key(kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly),
            )
        val query = item(account)
        val added = (query + payload).withDictionary { SecItemAdd(it, null) }
        val status =
            if (added == errSecDuplicateItem) {
                query.withDictionary { match -> payload.withDictionary { SecItemUpdate(match, it) } }
            } else {
                added
            }
        check(status == errSecSuccess) { "Cannot store this item in the iOS Keychain ($status)" }
    }

    fun remove(account: String) {
        val status = item(account).withDictionary { SecItemDelete(it) }
        check(status == errSecSuccess || status == errSecItemNotFound) { "Cannot remove iOS Keychain item ($status)" }
    }
}

private inline fun <reified T> decode(text: String): T? = try {
    Json.decodeFromString<T>(text)
} catch (_: IllegalArgumentException) {
    null
}

@Serializable
private class RadioKeys(val publicKey: String, val privateKey: String, val timestamp: Long, val name: String?) {
    fun asKeys() = StoredSecurityKeys(publicKey, privateKey, timestamp, name)
}

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosRadioKeys : SecurityKeyBackupStore {
    private val keychain = Keychain("radio-keys")

    override fun get(nodeNum: Int) = keychain.read(nodeNum.toString())?.let {
        decode<RadioKeys>(it)?.asKeys()
    }

    override fun all(): Map<Int, StoredSecurityKeys> = keychain
        .readAll()
        .mapNotNull { (account, json) ->
            val node = account.toIntOrNull() ?: return@mapNotNull null
            decode<RadioKeys>(json)?.let { node to it.asKeys() }
        }
        .toMap()

    override fun save(
        nodeNum: Int,
        publicKeyBase64: String,
        privateKeyBase64: String,
        timestamp: Long,
        longName: String?,
    ) {
        val keys = RadioKeys(publicKeyBase64, privateKeyBase64, timestamp, longName)
        keychain.put(nodeNum.toString(), Json.encodeToString(keys))
    }

    override fun delete(nodeNum: Int) = keychain.remove(nodeNum.toString())
}

@Serializable private class Passphrase(val value: String, val boots: Int, val hours: Int, val maxSessionSeconds: Int)

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class)
class IosPassphrases : LockdownPassphraseStore {
    private val keychain = Keychain("lockdown")

    override fun getPassphrase(deviceAddress: String) = keychain.read(deviceAddress)?.let { json ->
        val item = decode<Passphrase>(json) ?: return@let null
        StoredPassphrase(item.value, item.boots, item.hours, item.maxSessionSeconds)
    }

    override fun savePassphrase(
        deviceAddress: String,
        passphrase: String,
        boots: Int,
        hours: Int,
        maxSessionSeconds: Int,
    ) {
        val item = Passphrase(passphrase, boots, hours, maxSessionSeconds)
        keychain.put(deviceAddress, Json.encodeToString(item))
    }

    override fun clearPassphrase(deviceAddress: String) = keychain.remove(deviceAddress)
}

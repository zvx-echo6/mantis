// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package org.meshtastic.core.network.repository

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.atomicfu.atomic
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import okio.Buffer
import okio.IOException
import org.meshtastic.mqtt.MqttEndpoint
import org.meshtastic.mqtt.MqttTransport
import platform.Network.NW_CONNECTION_DEFAULT_MESSAGE_CONTEXT
import platform.Network.NW_PARAMETERS_DEFAULT_CONFIGURATION
import platform.Network.nw_connection_cancel
import platform.Network.nw_connection_create
import platform.Network.nw_connection_receive
import platform.Network.nw_connection_send
import platform.Network.nw_connection_set_queue
import platform.Network.nw_connection_set_state_changed_handler
import platform.Network.nw_connection_start
import platform.Network.nw_connection_state_cancelled
import platform.Network.nw_connection_state_failed
import platform.Network.nw_connection_state_ready
import platform.Network.nw_connection_state_waiting
import platform.Network.nw_connection_t
import platform.Network.nw_endpoint_create_host
import platform.Network.nw_parameters_create_secure_tcp
import platform.darwin.dispatch_data_apply
import platform.darwin.dispatch_data_create
import platform.darwin.dispatch_data_get_size
import platform.darwin.dispatch_data_t
import platform.darwin.dispatch_queue_create
import platform.posix.memcpy

/** Network.framework performs TLS and hostname verification using the system trust store. */
internal class IosMqttTlsTransport : MqttTransport {
    private val session = atomic<Session?>(null)

    override val isConnected: Boolean get() = session.value?.ready?.value == true

    override suspend fun connect(endpoint: MqttEndpoint) {
        require(endpoint is MqttEndpoint.Tcp && endpoint.tls)
        require(endpoint.host.isNotBlank() && '\u0000' !in endpoint.host && endpoint.port in 1..65535)
        val address = checkNotNull(nw_endpoint_create_host(endpoint.host, endpoint.port.toString()))
        val defaults = checkNotNull(NW_PARAMETERS_DEFAULT_CONFIGURATION)
        val parameters = checkNotNull(nw_parameters_create_secure_tcp(defaults, defaults))
        val connection = checkNotNull(nw_connection_create(address, parameters))
        val current = Session(connection)
        check(session.compareAndSet(null, current)) { "Already connected" }
        try {
            // The handler must not retain the connection via the session.
            val ready = current.ready
            val handshake = CompletableDeferred<Unit>()
            nw_connection_set_queue(connection, networkQueue)
            nw_connection_set_state_changed_handler(connection) { state, _ ->
                when (state) {
                    nw_connection_state_ready -> {
                        ready.value = true
                        handshake.complete(Unit)
                    }
                    nw_connection_state_waiting, nw_connection_state_failed, nw_connection_state_cancelled -> {
                        ready.value = false
                        handshake.completeExceptionally(IOException("MQTT TLS connection unavailable"))
                    }
                }
            }
            nw_connection_start(connection)
            withTimeoutOrNull(CONNECT_TIMEOUT_MS) { handshake.await() }
                ?: throw IOException("MQTT TLS connection timed out")
        } catch (failure: Throwable) {
            disconnect(current)
            throw failure
        }
    }

    override suspend fun send(bytes: ByteArray) = onConnection { active ->
        active.writes.withLock {
            require(bytes.isNotEmpty())
            // The default (null) destructor copies the bytes before the pin is released.
            val content = bytes.copyMqttData()
            suspendCancellableCoroutine<Unit> { done ->
                nw_connection_send(active.connection, content, NW_CONNECTION_DEFAULT_MESSAGE_CONTEXT, true) { error ->
                    if (error == null) done.resume(Unit)
                    else done.resumeWithException(IOException("MQTT TLS write failed"))
                }
            }
        }
    }

    override suspend fun receive(): ByteArray = onConnection { active ->
        active.reads.withLock {
            var packet = active.inbox.takeMqttPacket()
            while (packet == null) {
                if (active.endOfStream) throw IOException("MQTT TLS stream ended")
                val chunk = suspendCancellableCoroutine<Pair<dispatch_data_t, Boolean>> { done ->
                    nw_connection_receive(active.connection, 1u, RECEIVE_CHUNK_BYTES) { bytes, _, end, error ->
                        if (bytes == null || dispatch_data_get_size(bytes) == 0uL) {
                            done.resumeWithException(IOException("MQTT TLS stream closed"))
                        } else {
                            done.resume(bytes to (end || error != null))
                        }
                    }
                }
                active.endOfStream = chunk.second
                active.inbox.write(chunk.first.copyMqttBytes())
                packet = active.inbox.takeMqttPacket()
            }
            packet
        }
    }

    override suspend fun close() {
        session.value?.let { disconnect(it) }
    }

    private suspend inline fun <T> onConnection(operation: (Session) -> T): T {
        val active = session.value ?: throw IOException("MQTT TLS is disconnected")
        return try {
            operation(active)
        } catch (failure: Throwable) {
            // A cancelled or failed read may have consumed a partial frame. Never reuse this stream.
            disconnect(active)
            throw failure
        }
    }

    private fun disconnect(active: Session) {
        if (session.compareAndSet(active, null)) nw_connection_cancel(active.connection)
    }

    private class Session(val connection: nw_connection_t) {
        val ready = atomic(false)
        val writes = Mutex()
        val reads = Mutex()
        val inbox = Buffer()
        var endOfStream = false
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 20_000L
        const val RECEIVE_CHUNK_BYTES = 64u * 1024u
        val networkQueue by lazy { checkNotNull(dispatch_queue_create("com.echo6.mantis.mqtt", null)) }
    }
}

internal fun ByteArray.copyMqttData(): dispatch_data_t =
    usePinned { checkNotNull(dispatch_data_create(it.addressOf(0), size.toULong(), null, null)) }

internal fun dispatch_data_t.copyMqttBytes(): ByteArray {
    val bytes = ByteArray(dispatch_data_get_size(this).toInt())
    bytes.usePinned { pinned ->
        val copied = dispatch_data_apply(this) { _, offset, buffer, count ->
            if (count > 0uL) memcpy(pinned.addressOf(offset.toInt()), buffer, count)
            true
        }
        check(copied)
    }
    return bytes
}

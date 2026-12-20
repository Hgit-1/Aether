package com.zhousl.aether.termux

import android.content.Context
import com.termux.terminal.TerminalSession
import com.zhousl.aether.runtime.AlpineTerminalLaunchSpec
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val BrokerTimeoutMillis = 12_000L
private const val IoChunkBytes = 4096

internal enum class TermuxInlineFailure { PythonMissing, Setup, Timeout }

internal class TermuxInlineTerminalException(val failure: TermuxInlineFailure) : IOException()

/** Establishes the terminal only through the already-authorized Termux RUN_COMMAND service. */
internal suspend fun openTermuxInlineTerminal(
    context: Context,
    tool: TermuxBashTool,
): AlpineTerminalLaunchSpec = coroutineScope {
    val bridge = withContext(Dispatchers.IO) {
        context.assets.open("terminal/termux_inline_pty.py").bufferedReader().use { it.readText() }
    }
    val token = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val pending = AtomicReference<Socket?>()
    val pendingListener = AtomicReference<ServerSocket?>()
    val listener = try {
        withContext(Dispatchers.IO) {
            ServerSocket().apply {
                pendingListener.set(this)
                bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 1)
                soTimeout = 250
            }
        }
    } catch (error: Exception) {
        runCatching { pendingListener.get()?.close() }
        token.fill(0)
        throw error
    }
    var handedOff = false
    val launch = async(Dispatchers.IO) {
        tool.startInlineTerminalHelper(listener.localPort, token, bridge)
    }
    try {
        val socket = withContext(Dispatchers.IO) {
            val deadline = System.nanoTime() + BrokerTimeoutMillis * 1_000_000
            while (System.nanoTime() < deadline) {
                ensureActive()
                if (launch.isCompleted) {
                    val result = runCatching { JSONObject(launch.await()) }.getOrNull()
                    throw TermuxInlineTerminalException(
                        if (result?.optInt("exit_code", -1) == 73 ||
                            result?.optInt("exitCode", -1) == 73 ||
                            result?.optString("stderr")?.contains("AETHER_TERMUX_PYTHON_MISSING") == true)
                            TermuxInlineFailure.PythonMissing else TermuxInlineFailure.Setup,
                    )
                }
                val client = try {
                    listener.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                val authorized = try {
                    client.soTimeout = 400
                    authenticateTermuxInlinePeer(client, token)
                } catch (_: IOException) {
                    false
                }
                if (authorized) {
                    pending.set(client)
                    client.soTimeout = 0
                    client.tcpNoDelay = true
                    return@withContext client
                }
                client.close()
            }
            throw TermuxInlineTerminalException(TermuxInlineFailure.Timeout)
        }
        val transport = TermuxInlineTransport(socket)
        AlpineTerminalLaunchSpec(
            executable = "", arguments = emptyArray(), environment = emptyArray(), workingDirectory = "",
            guestWorkingDirectory = "${TermuxContract.HomeDirectory}/.aether/workspace",
            remoteTerminal = transport,
        ).also { handedOff = true }
    } finally {
        listener.close()
        launch.cancel()
        if (!handedOff) pending.get()?.close()
        token.fill(0)
    }
}

internal fun authenticateTermuxInlinePeer(socket: Socket, token: ByteArray): Boolean {
    socket.getOutputStream().apply {
        write(termuxInlineProof(token, "aether-termux-server-v1"))
        flush()
    }
    val remote = ByteArray(32)
    val input = socket.getInputStream()
    var offset = 0
    while (offset < remote.size) {
        val count = input.read(remote, offset, remote.size - offset)
        if (count < 0) return false
        if (count > 0) offset += count
    }
    return MessageDigest.isEqual(remote, termuxInlineProof(token, "aether-termux-client-v1"))
}

internal fun termuxInlineProof(token: ByteArray, domain: String): ByteArray =
    Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(token, "HmacSHA256"))
        doFinal(domain.encodeToByteArray())
    }

private class TermuxInlineTransport(private val socket: Socket) : TerminalSession.RemoteTransport {
    private data class Frame(val kind: Int, val payload: ByteArray)
    private val alive = AtomicBoolean(true)
    private val outgoing = ArrayBlockingQueue<Frame>(128)
    private val worker = Thread({
        try {
            val output = DataOutputStream(socket.getOutputStream())
            while (alive.get()) {
                val frame = outgoing.take()
                output.writeByte(frame.kind)
                output.writeShort(frame.payload.size)
                output.write(frame.payload)
                output.flush()
            }
        } catch (_: IOException) {
            close()
        } catch (_: InterruptedException) {
            close()
        }
    }, "AetherTermuxPtyWriter").apply { isDaemon = true }

    init { worker.start() }

    override fun input(): InputStream = socket.getInputStream()

    override fun send(bytes: ByteArray, offset: Int, count: Int) {
        require(count in 1..IoChunkBytes)
        if (alive.get()) enqueue(Frame(1, bytes.copyOfRange(offset, offset + count)))
    }

    override fun resize(columns: Int, rows: Int, cellWidthPixels: Int, cellHeightPixels: Int) {
        if (!alive.get()) return
        val dimensions = intArrayOf(columns.coerceIn(1, 1000), rows.coerceIn(1, 1000),
            (columns.toLong() * cellWidthPixels).coerceIn(0, 65_535).toInt(),
            (rows.toLong() * cellHeightPixels).coerceIn(0, 65_535).toInt())
        val bytes = ByteArray(8)
        dimensions.forEachIndexed { index, value ->
            bytes[2 * index] = (value ushr 8).toByte()
            bytes[2 * index + 1] = value.toByte()
        }
        enqueue(Frame(2, bytes))
    }

    private fun enqueue(frame: Frame) {
        if (!outgoing.offer(frame)) close()
    }

    override fun close() {
        if (alive.compareAndSet(true, false)) {
            runCatching { socket.close() }
            outgoing.clear()
            worker.interrupt()
        }
    }
}

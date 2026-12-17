package com.minipass.core.platform

import java.io.Closeable
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

sealed interface InstanceAcquireResult {
    data class Acquired(val lock: SingleInstanceLock) : InstanceAcquireResult
    data object FocusedExistingInstance : InstanceAcquireResult
    data object AlreadyRunningUnreachable : InstanceAcquireResult
}

/**
 * Enforces a single MiniPass instance per OS user via an OS kernel [FileLock], and listens on a
 * local Unix domain socket (JDK 25 `StandardProtocolFamily.UNIX`, zero TCP ports / zero native JARs)
 * so a second launch brings the running window to the front and exits silently.
 */
class SingleInstanceLock private constructor(
    private val fileChannel: FileChannel,
    private val fileLock: FileLock,
    private val socketPath: Path,
    private val serverChannel: ServerSocketChannel?,
    private val closed: AtomicBoolean,
    private val onFocusHandler: AtomicReference<(() -> Unit)?>,
) : Closeable {

    fun setOnFocusRequested(handler: (() -> Unit)?) {
        onFocusHandler.set(handler)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        onFocusHandler.set(null)
        closeQuietly { serverChannel?.close() }
        closeQuietly { Files.deleteIfExists(socketPath) }
        closeQuietly { fileLock.release() }
        closeQuietly { fileChannel.close() }
    }

    private inline fun closeQuietly(action: () -> Unit) {
        try {
            action()
        } catch (_: Throwable) {
            // Best-effort cleanup on shutdown.
        }
    }

    companion object {
        private const val FOCUS_COMMAND = "FOCUS"

        fun tryAcquireOrFocusExisting(
            lockFile: Path = AppPaths.lockFile(),
            socketFile: Path = AppPaths.ipcSocketFile(),
        ): InstanceAcquireResult {
            lockFile.parent?.let(AppPaths::ensureOwnerOnlyDir)
            socketFile.parent?.let(AppPaths::ensureOwnerOnlyDir)

            val fileChannel = runCatching {
                FileChannel.open(
                    lockFile,
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                )
            }.getOrNull() ?: return InstanceAcquireResult.AlreadyRunningUnreachable

            AppPaths.applyOwnerOnlyFilePermissions(lockFile)
            val fileLock = runCatching { fileChannel.tryLock() }.getOrNull()
            if (fileLock == null) {
                try {
                    fileChannel.close()
                } catch (_: Throwable) {
                    // Ignore close error.
                }
                return if (sendFocusSignal(socketFile)) {
                    InstanceAcquireResult.FocusedExistingInstance
                } else {
                    InstanceAcquireResult.AlreadyRunningUnreachable
                }
            }

            val closed = AtomicBoolean(false)
            val focusHandler = AtomicReference<(() -> Unit)?>(null)
            val server = startIpcServer(socketFile, closed, focusHandler)
            return InstanceAcquireResult.Acquired(
                SingleInstanceLock(
                    fileChannel = fileChannel,
                    fileLock = fileLock,
                    socketPath = socketFile,
                    serverChannel = server,
                    closed = closed,
                    onFocusHandler = focusHandler,
                ),
            )
        }

        private fun startIpcServer(
            socketFile: Path,
            closed: AtomicBoolean,
            focusHandler: AtomicReference<(() -> Unit)?>,
        ): ServerSocketChannel? = runCatching {
            Files.deleteIfExists(socketFile)
            val address = UnixDomainSocketAddress.of(socketFile)
            val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX)
            server.bind(address)
            AppPaths.applyOwnerOnlyFilePermissions(socketFile)

            val listener = Thread(
                {
                    val buf = ByteBuffer.allocate(64)
                    while (!closed.get() && server.isOpen) {
                        try {
                            val client = server.accept() ?: continue
                            client.use { ch ->
                                buf.clear()
                                val bytesRead = ch.read(buf)
                                if (bytesRead > 0) {
                                    buf.flip()
                                    val msg = StandardCharsets.UTF_8.decode(buf).toString().trim()
                                    if (msg == FOCUS_COMMAND) {
                                        focusHandler.get()?.invoke()
                                    }
                                }
                            }
                        } catch (_: Throwable) {
                            if (closed.get() || !server.isOpen) break
                        }
                    }
                },
                "minipass-ipc-listener",
            )
            listener.isDaemon = true
            listener.start()
            server
        }.getOrNull()

        private fun sendFocusSignal(socketFile: Path): Boolean {
            repeat(5) { attempt ->
                val sent = runCatching {
                    val address = UnixDomainSocketAddress.of(socketFile)
                    SocketChannel.open(StandardProtocolFamily.UNIX).use { client ->
                        client.connect(address)
                        val bytes = "$FOCUS_COMMAND\n".toByteArray(StandardCharsets.UTF_8)
                        val buf = ByteBuffer.wrap(bytes)
                        while (buf.hasRemaining()) {
                            client.write(buf)
                        }
                    }
                    true
                }.getOrDefault(false)
                if (sent) return true
                if (attempt < 4) {
                    try {
                        Thread.sleep(50)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
            }
            return false
        }
    }
}

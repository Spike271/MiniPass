package com.minipass.core.platform

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import java.nio.charset.StandardCharsets

interface SystemClipboardAdapter {
    val supportsConcealedCopy: Boolean get() = false

    fun readText(): String?
    fun writeText(text: String, concealed: Boolean = false)
    fun clear() = writeText("", concealed = false)
}

object AwtSystemClipboardAdapter : SystemClipboardAdapter {
    override fun readText(): String? = runCatching {
        Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
    }.getOrNull()

    override fun writeText(text: String, concealed: Boolean) {
        try {
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        } catch (_: Throwable) {
            // Clipboard may be unavailable in headless environments.
        }
    }
}

object PlatformClipboardFactory {
    fun create(): SystemClipboardAdapter = when (AppPaths.currentOs) {
        DesktopOs.WINDOWS -> WindowsFfmClipboardAdapter.tryCreate() ?: AwtSystemClipboardAdapter
        DesktopOs.MACOS -> MacOsFfmClipboardAdapter.tryCreate() ?: AwtSystemClipboardAdapter
        DesktopOs.LINUX -> AwtSystemClipboardAdapter
    }
}

/**
 * Windows Win32 clipboard adapter using JDK 25 Foreign Function & Memory (FFM) API
 * with zero third-party native binaries.
 *
 * When [concealed] is true, sets:
 * - `ExcludeClipboardContentFromMonitorProcessing` = 1
 * - `CanIncludeInClipboardHistory` = 0 (blocks Windows Win+V history)
 * - `CanUploadToCloudClipboard` = 0 (blocks Microsoft Cloud Clipboard sync)
 */
internal class WindowsFfmClipboardAdapter private constructor(
    private val openClipboard: MethodHandle,
    private val closeClipboard: MethodHandle,
    private val emptyClipboard: MethodHandle,
    private val isClipboardFormatAvailable: MethodHandle,
    private val getClipboardData: MethodHandle,
    private val setClipboardData: MethodHandle,
    private val registerClipboardFormatW: MethodHandle,
    private val globalAlloc: MethodHandle,
    private val globalLock: MethodHandle,
    private val globalUnlock: MethodHandle,
    private val globalFree: MethodHandle,
    private val globalSize: MethodHandle,
    private val fmtExcludeMonitor: Int,
    private val fmtCanHistory: Int,
    private val fmtCanCloud: Int,
) : SystemClipboardAdapter {
    override val supportsConcealedCopy: Boolean = true

    override fun readText(): String? = runCatching {
        if (!openClipboardWithRetry()) return null
        try {
            val available = (isClipboardFormatAvailable.invokeExact(CF_UNICODETEXT) as Int) != 0
            if (!available) return null
            val handle = getClipboardData.invokeExact(CF_UNICODETEXT) as MemorySegment
            if (handle == MemorySegment.NULL) return null
            val byteSize = (globalSize.invokeExact(handle) as Long).coerceAtMost(MAX_READ_BYTES)
            if (byteSize < 2L) return ""
            val ptr = globalLock.invokeExact(handle) as MemorySegment
            if (ptr == MemorySegment.NULL) return null
            try {
                val raw = ptr.reinterpret(byteSize).toArray(ValueLayout.JAVA_BYTE)
                decodeNullTerminatedUtf16Le(raw)
            } finally {
                @Suppress("UNUSED_VARIABLE")
                val ignored = globalUnlock.invokeExact(handle) as Int
            }
        } finally {
            @Suppress("UNUSED_VARIABLE")
            val ignored = closeClipboard.invokeExact() as Int
        }
    }.getOrElse { AwtSystemClipboardAdapter.readText() }

    override fun writeText(text: String, concealed: Boolean) {
        val succeeded = runCatching {
            if (!openClipboardWithRetry()) return@runCatching false
            try {
                val emptied = (emptyClipboard.invokeExact() as Int) != 0
                if (!emptied) return@runCatching false

                val utf16 = text.toByteArray(StandardCharsets.UTF_16LE)
                val nullTerminated = ByteArray(utf16.size + 2)
                System.arraycopy(utf16, 0, nullTerminated, 0, utf16.size)
                if (!putGlobalBytes(CF_UNICODETEXT, nullTerminated)) {
                    return@runCatching false
                }

                if (concealed) {
                    if (fmtExcludeMonitor != 0) putDword(fmtExcludeMonitor, 1)
                    if (fmtCanHistory != 0) putDword(fmtCanHistory, 0)
                    if (fmtCanCloud != 0) putDword(fmtCanCloud, 0)
                }
                true
            } finally {
                @Suppress("UNUSED_VARIABLE")
                val ignored = closeClipboard.invokeExact() as Int
            }
        }.getOrDefault(false)

        if (!succeeded) {
            AwtSystemClipboardAdapter.writeText(text, concealed)
        }
    }

    override fun clear() {
        val cleared = runCatching {
            if (!openClipboardWithRetry()) return@runCatching false
            try {
                (emptyClipboard.invokeExact() as Int) != 0
            } finally {
                @Suppress("UNUSED_VARIABLE")
                val ignored = closeClipboard.invokeExact() as Int
            }
        }.getOrDefault(false)

        if (!cleared) {
            AwtSystemClipboardAdapter.writeText("")
        }
    }

    private fun openClipboardWithRetry(): Boolean {
        repeat(5) { attempt ->
            val ok = (openClipboard.invokeExact(MemorySegment.NULL) as Int) != 0
            if (ok) return true
            if (attempt < 4) {
                try {
                    Thread.sleep(10)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
        return false
    }

    private fun putDword(format: Int, value: Int): Boolean {
        val bytes = byteArrayOf(
            (value and 0xFF).toByte(),
            ((value ushr 8) and 0xFF).toByte(),
            ((value ushr 16) and 0xFF).toByte(),
            ((value ushr 24) and 0xFF).toByte(),
        )
        return putGlobalBytes(format, bytes)
    }

    private fun putGlobalBytes(format: Int, bytes: ByteArray): Boolean {
        val hMem = globalAlloc.invokeExact(GMEM_MOVEABLE, bytes.size.toLong()) as MemorySegment
        if (hMem == MemorySegment.NULL) return false
        val ptr = globalLock.invokeExact(hMem) as MemorySegment
        if (ptr == MemorySegment.NULL) {
            @Suppress("UNUSED_VARIABLE")
            val ignored = globalFree.invokeExact(hMem) as MemorySegment
            return false
        }
        try {
            MemorySegment.copy(bytes, 0, ptr.reinterpret(bytes.size.toLong()), ValueLayout.JAVA_BYTE, 0, bytes.size)
        } finally {
            @Suppress("UNUSED_VARIABLE")
            val ignored = globalUnlock.invokeExact(hMem) as Int
        }
        val result = setClipboardData.invokeExact(format, hMem) as MemorySegment
        if (result == MemorySegment.NULL) {
            @Suppress("UNUSED_VARIABLE")
            val ignored = globalFree.invokeExact(hMem) as MemorySegment
            return false
        }
        return true
    }

    private fun decodeNullTerminatedUtf16Le(bytes: ByteArray): String {
        var end = 0
        while (end + 1 < bytes.size) {
            if (bytes[end].toInt() == 0 && bytes[end + 1].toInt() == 0) break
            end += 2
        }
        return String(bytes, 0, end, StandardCharsets.UTF_16LE)
    }

    companion object {
        private const val CF_UNICODETEXT = 13
        private const val GMEM_MOVEABLE = 0x0002
        private const val MAX_READ_BYTES = 8L * 1024L * 1024L

        fun tryCreate(): WindowsFfmClipboardAdapter? = runCatching {
            val linker = Linker.nativeLinker()
            val globalArena = Arena.global()
            val user32 = SymbolLookup.libraryLookup("user32", globalArena)
            val kernel32 = SymbolLookup.libraryLookup("kernel32", globalArena)

            fun downcall(lookup: SymbolLookup, name: String, desc: FunctionDescriptor): MethodHandle =
                linker.downcallHandle(lookup.find(name).orElseThrow(), desc)

            val openClipboard = downcall(
                user32,
                "OpenClipboard",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
            )
            val closeClipboard = downcall(
                user32,
                "CloseClipboard",
                FunctionDescriptor.of(ValueLayout.JAVA_INT),
            )
            val emptyClipboard = downcall(
                user32,
                "EmptyClipboard",
                FunctionDescriptor.of(ValueLayout.JAVA_INT),
            )
            val isClipboardFormatAvailable = downcall(
                user32,
                "IsClipboardFormatAvailable",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT),
            )
            val getClipboardData = downcall(
                user32,
                "GetClipboardData",
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
            )
            val setClipboardData = downcall(
                user32,
                "SetClipboardData",
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
            )
            val registerClipboardFormatW = downcall(
                user32,
                "RegisterClipboardFormatW",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
            )
            val globalAlloc = downcall(
                kernel32,
                "GlobalAlloc",
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG),
            )
            val globalLock = downcall(
                kernel32,
                "GlobalLock",
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS),
            )
            val globalUnlock = downcall(
                kernel32,
                "GlobalUnlock",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
            )
            val globalFree = downcall(
                kernel32,
                "GlobalFree",
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS),
            )
            val globalSize = downcall(
                kernel32,
                "GlobalSize",
                FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS),
            )

            fun registerFormat(name: String): Int = Arena.ofConfined().use { arena ->
                val wide = (name + "\u0000").toByteArray(StandardCharsets.UTF_16LE)
                val seg = arena.allocate(wide.size.toLong())
                MemorySegment.copy(wide, 0, seg, ValueLayout.JAVA_BYTE, 0, wide.size)
                registerClipboardFormatW.invokeExact(seg) as Int
            }

            WindowsFfmClipboardAdapter(
                openClipboard = openClipboard,
                closeClipboard = closeClipboard,
                emptyClipboard = emptyClipboard,
                isClipboardFormatAvailable = isClipboardFormatAvailable,
                getClipboardData = getClipboardData,
                setClipboardData = setClipboardData,
                registerClipboardFormatW = registerClipboardFormatW,
                globalAlloc = globalAlloc,
                globalLock = globalLock,
                globalUnlock = globalUnlock,
                globalFree = globalFree,
                globalSize = globalSize,
                fmtExcludeMonitor = registerFormat("ExcludeClipboardContentFromMonitorProcessing"),
                fmtCanHistory = registerFormat("CanIncludeInClipboardHistory"),
                fmtCanCloud = registerFormat("CanUploadToCloudClipboard"),
            )
        }.getOrNull()
    }
}

/**
 * macOS Apple Silicon (ARM64) NSPasteboard adapter using JDK 25 FFM API
 * with zero third-party native binaries.
 *
 * When [concealed] is true, tags pasteboard items with:
 * - `org.nspasteboard.ConcealedType`
 * - `org.nspasteboard.TransientType`
 * - `org.nspasteboard.AutoGeneratedType`
 */
internal class MacOsFfmClipboardAdapter private constructor(
    private val objcGetClass: MethodHandle,
    private val selRegisterName: MethodHandle,
    private val msgSend0: MethodHandle,
    private val msgSend1: MethodHandle,
    private val msgSend1Long: MethodHandle,
    private val msgSend2Bool: MethodHandle,
    private val nsPasteboardClass: MemorySegment,
    private val nsStringClass: MemorySegment,
    private val nsDataClass: MemorySegment,
    private val selGeneralPasteboard: MemorySegment,
    private val selClearContents: MemorySegment,
    private val selStringWithUtf8: MemorySegment,
    private val selUtf8String: MemorySegment,
    private val selStringForType: MemorySegment,
    private val selSetStringForType: MemorySegment,
    private val selSetDataForType: MemorySegment,
    private val selData: MemorySegment,
) : SystemClipboardAdapter {
    override val supportsConcealedCopy: Boolean = true

    override fun readText(): String? = runCatching {
        Arena.ofConfined().use { arena ->
            val pb = msgSend0.invokeExact(nsPasteboardClass, selGeneralPasteboard) as MemorySegment
            if (pb == MemorySegment.NULL) return null
            val typeStr = nsString(arena, TYPE_UTF8_STRING)
            val nsText = msgSend1.invokeExact(pb, selStringForType, typeStr) as MemorySegment
            if (nsText == MemorySegment.NULL) return null
            val cStr = msgSend0.invokeExact(nsText, selUtf8String) as MemorySegment
            if (cStr == MemorySegment.NULL) return null
            cStr.reinterpret(MAX_READ_BYTES).getString(0, StandardCharsets.UTF_8)
        }
    }.getOrElse { AwtSystemClipboardAdapter.readText() }

    override fun writeText(text: String, concealed: Boolean) {
        val succeeded = runCatching {
            Arena.ofConfined().use { arena ->
                val pb = msgSend0.invokeExact(nsPasteboardClass, selGeneralPasteboard) as MemorySegment
                if (pb == MemorySegment.NULL) return@runCatching false

                @Suppress("UNUSED_VARIABLE")
                val ignoredCount = msgSend1Long.invokeExact(pb, selClearContents) as Long

                val nsText = nsString(arena, text)
                val nsType = nsString(arena, TYPE_UTF8_STRING)
                val ok = (msgSend2Bool.invokeExact(pb, selSetStringForType, nsText, nsType) as Byte).toInt() != 0
                if (!ok) return@runCatching false

                if (concealed) {
                    val emptyData = msgSend0.invokeExact(nsDataClass, selData) as MemorySegment
                    if (emptyData != MemorySegment.NULL) {
                        for (marker in CONCEALED_MARKERS) {
                            val markerType = nsString(arena, marker)
                            @Suppress("UNUSED_VARIABLE")
                            val ignored = msgSend2Bool.invokeExact(pb, selSetDataForType, emptyData, markerType) as Byte
                        }
                    }
                }
                true
            }
        }.getOrDefault(false)

        if (!succeeded) {
            AwtSystemClipboardAdapter.writeText(text, concealed)
        }
    }

    override fun clear() {
        val cleared = runCatching {
            val pb = msgSend0.invokeExact(nsPasteboardClass, selGeneralPasteboard) as MemorySegment
            if (pb == MemorySegment.NULL) return@runCatching false
            @Suppress("UNUSED_VARIABLE")
            val ignored = msgSend1Long.invokeExact(pb, selClearContents) as Long
            true
        }.getOrDefault(false)

        if (!cleared) {
            AwtSystemClipboardAdapter.writeText("")
        }
    }

    private fun nsString(arena: Arena, value: String): MemorySegment {
        val cStr = arena.allocateFrom(value, StandardCharsets.UTF_8)
        return msgSend1.invokeExact(nsStringClass, selStringWithUtf8, cStr) as MemorySegment
    }

    companion object {
        private const val TYPE_UTF8_STRING = "public.utf8-plain-text"
        private const val MAX_READ_BYTES = 8L * 1024L * 1024L
        private val CONCEALED_MARKERS = listOf(
            "org.nspasteboard.ConcealedType",
            "org.nspasteboard.TransientType",
            "org.nspasteboard.AutoGeneratedType",
        )

        fun tryCreate(): MacOsFfmClipboardAdapter? = runCatching {
            val linker = Linker.nativeLinker()
            val globalArena = Arena.global()
            // Ensure AppKit is loaded so NSPasteboard class is registered with ObjC runtime.
            SymbolLookup.libraryLookup("/System/Library/Frameworks/AppKit.framework/AppKit", globalArena)
            val objc = SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib", globalArena)

            val objcGetClass = linker.downcallHandle(
                objc.find("objc_getClass").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS),
            )
            val selRegisterName = linker.downcallHandle(
                objc.find("sel_registerName").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS),
            )
            val msgSendSym = objc.find("objc_msgSend").orElseThrow()
            val msgSend0 = linker.downcallHandle(
                msgSendSym,
                FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
            )
            val msgSend1 = linker.downcallHandle(
                msgSendSym,
                FunctionDescriptor.of(
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                ),
            )
            val msgSend1Long = linker.downcallHandle(
                msgSendSym,
                FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
            )
            val msgSend2Bool = linker.downcallHandle(
                msgSendSym,
                FunctionDescriptor.of(
                    ValueLayout.JAVA_BYTE,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                ),
            )

            fun getClass(name: String): MemorySegment = Arena.ofConfined().use { arena ->
                val cls = objcGetClass.invokeExact(arena.allocateFrom(name)) as MemorySegment
                require(cls != MemorySegment.NULL) { "ObjC class not found: $name" }
                cls
            }

            fun getSel(name: String): MemorySegment = Arena.ofConfined().use { arena ->
                selRegisterName.invokeExact(arena.allocateFrom(name)) as MemorySegment
            }

            MacOsFfmClipboardAdapter(
                objcGetClass = objcGetClass,
                selRegisterName = selRegisterName,
                msgSend0 = msgSend0,
                msgSend1 = msgSend1,
                msgSend1Long = msgSend1Long,
                msgSend2Bool = msgSend2Bool,
                nsPasteboardClass = getClass("NSPasteboard"),
                nsStringClass = getClass("NSString"),
                nsDataClass = getClass("NSData"),
                selGeneralPasteboard = getSel("generalPasteboard"),
                selClearContents = getSel("clearContents"),
                selStringWithUtf8 = getSel("stringWithUTF8String:"),
                selUtf8String = getSel("UTF8String"),
                selStringForType = getSel("stringForType:"),
                selSetStringForType = getSel("setString:forType:"),
                selSetDataForType = getSel("setData:forType:"),
                selData = getSel("data"),
            )
        }.getOrNull()
    }
}

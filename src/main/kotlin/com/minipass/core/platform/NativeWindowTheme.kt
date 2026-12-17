package com.minipass.core.platform

import java.awt.Window
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import java.nio.charset.StandardCharsets

/**
 * Applies native dark/light title bar styling on Windows 10/11 via JDK 25 FFM
 * (`user32.dll` + `dwmapi.dll`), with zero `--add-opens` and zero third-party native JARs.
 */
object NativeWindowTheme {
    private val windowsBridge: WindowsDwmBridge? by lazy {
        if (AppPaths.currentOs == DesktopOs.WINDOWS) WindowsDwmBridge.tryCreate() else null
    }

    fun applyTitleBarTheme(window: Window, isDark: Boolean, title: String) {
        windowsBridge?.apply(window, isDark, title)
    }

    internal fun isAvailableOnCurrentOs(): Boolean = windowsBridge != null
}

private class WindowsDwmBridge private constructor(
    private val findWindowExW: MethodHandle,
    private val getWindowThreadProcessId: MethodHandle,
    private val dwmSetWindowAttribute: MethodHandle,
    private val currentPid: Int,
) {
    fun apply(window: Window, isDark: Boolean, title: String) {
        if (!window.isDisplayable) return
        val hwnd = findProcessWindowByTitle(title) ?: return

        Arena.ofConfined().use { arena ->
            val darkFlag = arena.allocateFrom(ValueLayout.JAVA_INT, if (isDark) 1 else 0)
            // Windows 11 / Windows 10 20H1+ uses attribute 20; older Win10 builds used 19.
            val hr20 = dwmSetWindowAttribute.invokeExact(hwnd, DWMWA_USE_IMMERSIVE_DARK_MODE, darkFlag, 4) as Int
            if (hr20 != 0) {
                @Suppress("UNUSED_VARIABLE")
                val hr19 = dwmSetWindowAttribute.invokeExact(
                    hwnd,
                    DWMWA_USE_IMMERSIVE_DARK_MODE_LEGACY,
                    darkFlag,
                    4,
                ) as Int
            }

            // On Windows 11, tint the caption bar to match MiniPass's #0E1118 dark window background.
            val captionColor = if (isDark) COLORREF_DARK_BG else DWMWA_COLOR_DEFAULT
            val colorSeg = arena.allocateFrom(ValueLayout.JAVA_INT, captionColor)
            @Suppress("UNUSED_VARIABLE")
            val hrCaption = dwmSetWindowAttribute.invokeExact(hwnd, DWMWA_CAPTION_COLOR, colorSeg, 4) as Int
        }
    }

    private fun findProcessWindowByTitle(title: String): MemorySegment? = Arena.ofConfined().use { arena ->
        val wideTitle = (title + "\u0000").toByteArray(StandardCharsets.UTF_16LE)
        val titleSeg = arena.allocate(wideTitle.size.toLong())
        MemorySegment.copy(wideTitle, 0, titleSeg, ValueLayout.JAVA_BYTE, 0, wideTitle.size)

        val pidOut = arena.allocate(ValueLayout.JAVA_INT)
        var candidate = MemorySegment.NULL
        while (true) {
            candidate = findWindowExW.invokeExact(
                MemorySegment.NULL,
                candidate,
                MemorySegment.NULL,
                titleSeg,
            ) as MemorySegment
            if (candidate == MemorySegment.NULL) return@use null

            @Suppress("UNUSED_VARIABLE")
            val tid = getWindowThreadProcessId.invokeExact(candidate, pidOut) as Int
            val windowPid = pidOut.get(ValueLayout.JAVA_INT, 0)
            if (windowPid == currentPid) {
                return@use candidate
            }
        }
        null
    }

    companion object {
        private const val DWMWA_USE_IMMERSIVE_DARK_MODE_LEGACY = 19
        private const val DWMWA_USE_IMMERSIVE_DARK_MODE = 20
        private const val DWMWA_CAPTION_COLOR = 35
        private const val DWMWA_COLOR_DEFAULT = -1 // 0xFFFFFFFF
        private const val COLORREF_DARK_BG = 0x0018110E // RGB(0x0E, 0x11, 0x18) in 0x00BBGGRR

        fun tryCreate(): WindowsDwmBridge? = runCatching {
            val linker = Linker.nativeLinker()
            val arena = Arena.global()
            val user32 = SymbolLookup.libraryLookup("user32", arena)
            val dwmapi = SymbolLookup.libraryLookup("dwmapi", arena)

            val findWindowExW = linker.downcallHandle(
                user32.find("FindWindowExW").orElseThrow(),
                FunctionDescriptor.of(
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                ),
            )
            val getWindowThreadProcessId = linker.downcallHandle(
                user32.find("GetWindowThreadProcessId").orElseThrow(),
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
            )
            val dwmSetWindowAttribute = linker.downcallHandle(
                dwmapi.find("DwmSetWindowAttribute").orElseThrow(),
                FunctionDescriptor.of(
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                ),
            )

            WindowsDwmBridge(
                findWindowExW = findWindowExW,
                getWindowThreadProcessId = getWindowThreadProcessId,
                dwmSetWindowAttribute = dwmSetWindowAttribute,
                currentPid = ProcessHandle.current().pid().toInt(),
            )
        }.getOrNull()
    }
}

package com.minipass.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.minipass.core.di.miniPassModule
import com.minipass.core.platform.ClipboardController
import com.minipass.core.platform.InstanceAcquireResult
import com.minipass.core.platform.NativeWindowTheme
import com.minipass.core.platform.SingleInstanceLock
import com.minipass.core.ui.components.DesktopDialogButton
import com.minipass.core.ui.theme.LocalMiniPassPalette
import com.minipass.core.ui.theme.MiniPassTheme
import com.minipass.feature.settings.domain.repository.SettingsRepository
import com.minipass.feature.unlock.presentation.UnlockScreen
import com.minipass.feature.vault.domain.model.ThemePreference
import com.minipass.feature.vault.domain.repository.VaultRepository
import com.minipass.feature.vault.presentation.VaultScreen
import com.minipass.resources.Res
import com.minipass.resources.logo
import java.awt.Frame
import java.awt.SystemTray
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.util.concurrent.atomic.AtomicReference
import javax.swing.SwingUtilities
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.painterResource
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin

fun main(args: Array<String>) {
    if ("--smoke-test" in args) {
        runSmokeTest()
        return
    }

    val instanceLock = when (val acquired = SingleInstanceLock.tryAcquireOrFocusExisting()) {
        is InstanceAcquireResult.Acquired               -> acquired.lock
        InstanceAcquireResult.FocusedExistingInstance   -> return
        InstanceAcquireResult.AlreadyRunningUnreachable -> {
            showAlreadyRunningFallbackWindow()
            return
        }
    }

    val activeWindowRef = AtomicReference<java.awt.Window?>(null)
    val focusAutoLockCheckRef = AtomicReference<(() -> Unit)?>(null)
    val trayHideHandlerRef = AtomicReference<(() -> Unit)?>(null)
    val restoreWindowRef = AtomicReference<(() -> Unit)?>(null)
    instanceLock.setOnFocusRequested {
        val restore = restoreWindowRef.get()
        if (restore != null) {
            SwingUtilities.invokeLater { restore() }
        } else {
            bringWindowToFront(activeWindowRef.get())
        }
    }

    if (GlobalContext.getOrNull() == null) {
        startKoin {
            modules(miniPassModule)
        }
    }

    application {
        val vaultRepository = remember {
            GlobalContext.get()
                .get<VaultRepository>()
        }
        val settingsRepository = remember {
            GlobalContext.get()
                .get<SettingsRepository>()
        }
        val clipboardController = remember {
            GlobalContext.get()
                .get<ClipboardController>()
        }
        val isUnlocked by vaultRepository.isUnlocked.collectAsState()
        val closeToTray by settingsRepository.observeCloseToTray()
            .collectAsState(initial = true)
        val traySupported = remember { SystemTray.isSupported() }
        var isMainWindowVisible by remember { mutableStateOf(true) }
        val themePreference by settingsRepository.observeTheme()
            .collectAsState(initial = ThemePreference.SYSTEM)
        val systemDark = isSystemInDarkTheme()
        val isDarkTheme = when (themePreference) {
            ThemePreference.SYSTEM -> systemDark
            ThemePreference.LIGHT  -> false
            ThemePreference.DARK   -> true
        }
        val appIcon = painterResource(Res.drawable.logo)
        val isCreateMode = remember(isUnlocked) { !vaultRepository.vaultExists() }

        remember(
            clipboardController,
            instanceLock
        ) {
            Runtime.getRuntime()
                .addShutdownHook(
                    Thread {
                        clipboardController.clearIfOwned()
                        instanceLock.close()
                    },
                )
            true
        }

        val closeApp = {
            clipboardController.clearIfOwned()
            runBlocking { vaultRepository.lock() }
            instanceLock.close()
            exitApplication()
        }

        val restoreMainWindow: () -> Unit = {
            isMainWindowVisible = true
            bringWindowToFront(activeWindowRef.get())
            focusAutoLockCheckRef.get()
                ?.invoke()
        }

        LaunchedEffect(isUnlocked) {
            if (isUnlocked) {
                isMainWindowVisible = true
            }
        }

        DisposableEffect(Unit) {
            restoreWindowRef.set(restoreMainWindow)
            onDispose { restoreWindowRef.set(null) }
        }

        if (traySupported && isUnlocked) {
            Tray(
                icon = appIcon,
                tooltip = "MiniPass (Unlocked)",
                onAction = restoreMainWindow,
            ) {
                Item(
                    "Open MiniPass",
                    onClick = restoreMainWindow
                )
                Item(
                    "Lock Vault",
                    onClick = {
                        clipboardController.clearIfOwned()
                        runBlocking { vaultRepository.lock() }
                        isMainWindowVisible = true
                    },
                )
                Separator()
                Item(
                    "Quit MiniPass",
                    onClick = closeApp
                )
            }
        }

        if (!isUnlocked) {
            val unlockWindowState = rememberWindowState(
                width = if (isCreateMode) 500.dp else 480.dp,
                height = if (isCreateMode) 340.dp else 250.dp,
                position = WindowPosition.Aligned(Alignment.Center),
            )
            val unlockTitle = if (isCreateMode) "Create MiniPass Vault" else "Unlock MiniPass Vault"
            Window(
                onCloseRequest = closeApp,
                state = unlockWindowState,
                resizable = false,
                title = unlockTitle,
                icon = appIcon,
            ) {
                DisposableEffect(window) {
                    activeWindowRef.set(window)
                    onDispose {
                        activeWindowRef.compareAndSet(
                            window,
                            null
                        )
                    }
                }
                LaunchedEffect(
                    window,
                    isDarkTheme,
                    unlockTitle
                ) {
                    NativeWindowTheme.applyTitleBarTheme(
                        window,
                        isDarkTheme,
                        unlockTitle
                    )
                }
                MiniPassTheme(themePreference = themePreference) {
                    UnlockScreen(onCancel = closeApp)
                }
            }
        } else {
            val mainWindowState = rememberWindowState(
                width = 960.dp,
                height = 620.dp,
                position = WindowPosition.Aligned(Alignment.Center),
            )
            val mainTitle = "MiniPass"
            Window(
                visible = isMainWindowVisible,
                onCloseRequest = {
                    if (closeToTray && traySupported) {
                        trayHideHandlerRef.get()
                            ?.invoke()
                        isMainWindowVisible = false
                    } else {
                        closeApp()
                    }
                },
                state = mainWindowState,
                title = mainTitle,
                icon = appIcon,
            ) {
                DisposableEffect(window) {
                    activeWindowRef.set(window)
                    val focusListener = object: WindowFocusListener {
                        override fun windowGainedFocus(e: WindowEvent?) {
                            focusAutoLockCheckRef.get()
                                ?.invoke()
                        }

                        override fun windowLostFocus(e: WindowEvent?) = Unit
                    }
                    window.addWindowFocusListener(focusListener)
                    onDispose {
                        window.removeWindowFocusListener(focusListener)
                        activeWindowRef.compareAndSet(
                            window,
                            null
                        )
                    }
                }
                LaunchedEffect(
                    window,
                    isDarkTheme,
                    isMainWindowVisible
                ) {
                    if (isMainWindowVisible) {
                        NativeWindowTheme.applyTitleBarTheme(
                            window,
                            isDarkTheme,
                            mainTitle
                        )
                    }
                }
                MiniPassTheme(themePreference = themePreference) {
                    VaultScreen(
                        onRegisterFocusAutoLockCheck = { check ->
                            focusAutoLockCheckRef.set(check)
                        },
                        onRegisterTrayHideHandler = { handler ->
                            trayHideHandlerRef.set(handler)
                        },
                    )
                }
            }
        }
    }
}

private fun bringWindowToFront(window: java.awt.Window?) {
    if (window == null) return
    SwingUtilities.invokeLater {
        if (window is Frame && (window.extendedState and Frame.ICONIFIED) != 0) {
            window.extendedState = window.extendedState and Frame.ICONIFIED.inv()
        }
        window.isVisible = true
        val wasAlwaysOnTop = window.isAlwaysOnTop
        if (!wasAlwaysOnTop) {
            try {
                window.isAlwaysOnTop = true
            } catch (_: Throwable) { // Ignore if platform restricts always-on-top.
            }
        }
        window.toFront()
        window.requestFocus()
        if (!wasAlwaysOnTop) {
            try {
                window.isAlwaysOnTop = false
            } catch (_: Throwable) { // Ignore if platform restricts always-on-top.
            }
        }
    }
}

private fun showAlreadyRunningFallbackWindow() {
    application {
        val appIcon = painterResource(Res.drawable.logo)
        Window(
            onCloseRequest = ::exitApplication,
            state = rememberWindowState(
                width = 400.dp,
                height = 170.dp,
                position = WindowPosition.Aligned(Alignment.Center),
            ),
            resizable = false,
            title = "MiniPass Already Running",
            icon = appIcon,
        ) {
            MiniPassTheme(themePreference = ThemePreference.SYSTEM) {
                (val windowBg, val textPrimary, val textMuted) = LocalMiniPassPalette.current
                Column(
                    modifier = Modifier.fillMaxSize()
                        .background(windowBg)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "MiniPass is already running",
                            color = textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Switch to the existing MiniPass window to access your vault.",
                            color = textMuted,
                            fontSize = 12.5.sp,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        DesktopDialogButton(
                            text = "OK",
                            isPrimary = true,
                            onClick = ::exitApplication
                        )
                    }
                }
            }
        }
    }
}

private fun runSmokeTest() {
    val engine = com.minipass.core.security.JvmCryptoEngine(
        defaultArgon2Params = com.minipass.core.security.Argon2Params(
            memoryKiB = 4096,
            iterations = 1,
            parallelism = 1
        ),
    )
    val codec = com.minipass.core.security.VaultFileCodec(engine)
    val salt = engine.randomBytes(com.minipass.core.security.JvmCryptoEngine.SALT_LEN)
    val key = engine.deriveKeyArgon2id(
        "SmokeTest#2026".toCharArray(),
        salt
    )
    val payload = "{\"ok\":true}".toByteArray()
    val sealed = codec.encryptWithDerivedKey(
        payload,
        key,
        salt,
        engine.defaultArgon2Params
    )
    val opened = codec.decryptWithDerivedKey(
        sealed,
        key
    )
    require(opened.payloadBytes.contentEquals(payload)) { "Smoke test roundtrip failed." }
    com.minipass.core.platform.PlatformClipboardFactory.create()
    println("MiniPass v2.0 smoke test passed (JDK ${System.getProperty("java.version")}).")
}

package com.minipass.core.platform

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

enum class DesktopOs {
    WINDOWS,
    MACOS,
    LINUX,
}

object AppPaths {
    val currentOs: DesktopOs by lazy {
        val os = System.getProperty("os.name", "").lowercase()
        when {
            os.contains("win") -> DesktopOs.WINDOWS
            os.contains("mac") || os.contains("darwin") -> DesktopOs.MACOS
            else -> DesktopOs.LINUX
        }
    }

    fun dataDir(
        os: DesktopOs = currentOs,
        env: Map<String, String> = System.getenv(),
        userHome: String = System.getProperty("user.home"),
    ): Path = when (os) {
        DesktopOs.WINDOWS -> {
            val appData = env["APPDATA"]?.takeIf { it.isNotBlank() }
                ?: Path.of(userHome, "AppData", "Roaming").toString()
            Path.of(appData, "MiniPass")
        }

        DesktopOs.MACOS -> Path.of(userHome, "Library", "Application Support", "MiniPass")

        DesktopOs.LINUX -> {
            val xdgData = env["XDG_DATA_HOME"]?.takeIf { it.isNotBlank() }
                ?: Path.of(userHome, ".local", "share").toString()
            Path.of(xdgData, "minipass")
        }
    }

    fun configDir(
        os: DesktopOs = currentOs,
        env: Map<String, String> = System.getenv(),
        userHome: String = System.getProperty("user.home"),
    ): Path = when (os) {
        DesktopOs.WINDOWS -> dataDir(os, env, userHome)
        DesktopOs.MACOS -> dataDir(os, env, userHome)
        DesktopOs.LINUX -> {
            val xdgConfig = env["XDG_CONFIG_HOME"]?.takeIf { it.isNotBlank() }
                ?: Path.of(userHome, ".config").toString()
            Path.of(xdgConfig, "minipass")
        }
    }

    fun vaultFile(): Path = dataDir().resolve("vault.mpass")

    fun backupsDir(): Path = dataDir().resolve("backups")

    fun lockFile(): Path = dataDir().resolve("minipass.lock")

    fun ipcSocketFile(): Path = dataDir().resolve("minipass.sock")

    fun settingsFile(): File {
        val dir = configDir()
        ensureOwnerOnlyDir(dir)
        return dir.resolve("settings.preferences_pb").toFile()
    }

    fun ensureOwnerOnlyDir(dir: Path) {
        Files.createDirectories(dir)
        try {
            Files.setPosixFilePermissions(dir, PosixFilePermissions.fromString("rwx------"))
        } catch (_: UnsupportedOperationException) {
            // Non-POSIX filesystem (Windows).
        } catch (_: Throwable) {
            // Best-effort permission hardening.
        }
    }

    fun applyOwnerOnlyFilePermissions(file: Path) {
        try {
            Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"))
        } catch (_: UnsupportedOperationException) {
            // Non-POSIX filesystem (Windows).
        } catch (_: Throwable) {
            // Best-effort permission hardening.
        }
    }
}

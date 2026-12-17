<div align="center">
  <a href="https://github.com/Spike271/MiniPass" target="_blank">
    <img width="180" src="src/main/composeResources/drawable/logo.png" alt="MiniPass logo">
  </a>
</div>

<h1 align="center">MiniPass</h1>

<div align="center">

[![Building](https://github.com/Spike271/MiniPass/actions/workflows/gradle.yml/badge.svg)](https://github.com/Spike271/MiniPass/actions/workflows/gradle.yml)

</div>

## Description

MiniPass v2.0 is a **100% offline, zero-network** desktop password manager built with **Kotlin**, **Compose Multiplatform for Desktop**, and **JDK 25**.

### Security & Architecture

- **Pure-JVM Authenticated Vault (`vault.mpass`)** — Zero third-party native database binaries. Master keys are derived via **Argon2id** and encrypted with **AES-256-GCM** using the versioned binary header (`MPASS`) as Additional Authenticated Data, padded to 4 KB blocks to mask entry counts.
- **Corruption-Resistant Atomic Persistence** — Writes to a temporary file with `fsync` and atomic rename, detects external file modifications before overwriting, keeps rolling encrypted `.mpass` backups, and enforces a single-instance file lock.
- **In-Memory Protection & Auto-Lock** — Entry passwords stay sealed in RAM under an ephemeral per-session AES-256-GCM key until revealed/copied, revealed passwords auto-hide after 30 seconds, and the vault auto-locks after configurable inactivity (default: 5 minutes).
- **JDK 25 FFM Concealed Clipboard** — Uses Java's Foreign Function & Memory API with zero extra native JARs:
- **Vault Lifecycle** — First-run vault creation with password confirmation & entropy meter, live search (`Ctrl/Cmd+F`) & category filtering, custom categories, per-entry password history, master-password rotation, encrypted `.mpass` backup export, and JSON import/export.

### Vault & Settings Storage Locations

MiniPass stores user data in standard OS application directories so native installers can upgrade or uninstall without ever touching your vault:

- **Windows (`.msi`):** `%APPDATA%\MiniPass\vault.mpass`
- **macOS (`.dmg`):** `~/Library/Application Support/MiniPass/vault.mpass`
- **Linux (`.deb`):** `$XDG_DATA_HOME/minipass/vault.mpass` (default `~/.local/share/minipass/vault.mpass`) and `$XDG_CONFIG_HOME/minipass/` for settings

## Screenshots

<div align="center">

![app screenshot](GitVisuals/AppScreenshot-01.png "Lock Screen")
![app screenshot](GitVisuals/AppScreenshot-02.png "Main window (light mode)")
![app screenshot](GitVisuals/AppScreenshot-03.png "Main window (dark mode)")

</div>

## Requirements

- **JDK 25** (for building from source; native `.msi`, `.deb`, and `.dmg` installers bundle a minimal offline JRE).

## Running, Testing & Packaging from Source

Run the desktop application directly:

```bash
./gradlew run
```

Run all unit and encrypted-vault integration tests:

```bash
./gradlew test
```

Package a native installer for the current OS:

```bash
# Windows (.msi)
./gradlew packageMsi

# Linux (.deb)
./gradlew packageDeb

# macOS Apple Silicon (.dmg)
./gradlew packageDmg
```

Build and smoke-test the standalone `jlink` app image without packaging an installer:

```bash
./gradlew createDistributable
```

### Installing Unsigned Native Releases

Release artifacts include `SHA256SUMS-*.txt` checksums for verification and are currently **unsigned**:

- **Windows (`.msi`):** If SmartScreen prompts, choose **More info → Run anyway** after verifying the SHA-256 checksum.
- **macOS Apple Silicon (`.dmg`):** After dragging `MiniPass.app` to `/Applications`, clear the quarantine attribute if Gatekeeper blocks it:
  ```bash
  xattr -cr /Applications/MiniPass.app
  ```

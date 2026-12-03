# VaultReel — Private TikTok-Style Offline Android Video Player

VaultReel is a 100% offline Android video player built with Kotlin, Jetpack Compose, Media3 ExoPlayer, Room, Hilt, Coil, BiometricPrompt, and AES-256-GCM encryption backed by Android Keystore.

## Features
- **Offline Folder Browser**: Automatically detects device video folders via `MediaStore` (`ContentObserver` updates) and supports linking custom folders with Android Storage Access Framework (`OpenDocumentTree`).
- **Pinned Private Folder**: Always pinned at the very top of the Home Screen with a red folder icon and lock symbol, never exposing private thumbnails, filenames, or counts.
- **TikTok-Style Vertical Player**: `VerticalPager` + bounded 2-player `ExoPlayerPool` (`TextureView` + `RESIZE_MODE_FIT`) with instant next-video preloading, tap/double-tap play/pause, interactive progress seekbar, mute toggle, fullscreen immersive mode, orientation toggle, and per-folder / per-video resume.
- **Genuinely Encrypted Private Vault**:
  - **Key Hierarchy**: `PBKDF2WithHmacSHA256` (150,000 iterations) + hardware `AndroidKeyStore` AES-256-GCM wrapping key + volatile RAM-only Vault Master Key (`VMK`) + per-file 256-bit Data Encryption Keys (`DEK`).
  - **No-Backdoor Recovery Key**: 160-bit locally generated Recovery Key shown once on setup to reset a forgotten PIN without any developer backdoor.
  - **Seekable Chunked AES-256-GCM (`VRENC001`)**: Encrypts videos in 512 KiB authenticated chunks so ExoPlayer streams & seeks purely in RAM via `EncryptedVaultDataSource` with zero unencrypted files on disk.
  - **Safe Verified Import**: Verifies both full GCM authentication tags across every chunk AND decoded video frame playback via `EncryptedMediaDataSource` before offering to delete original source files with explicit confirmation.
  - **Biometrics & Throttling**: `BIOMETRIC_STRONG` `CryptoObject` binding, exponential lockout after repeated wrong PINs, configurable background auto-lock, `.nomedia`, `allowBackup=false`, and `FLAG_SECURE`.
- **Library Features**: Filename search, multi-criteria sorting, favorites, custom playlists, video metadata inspection sheet, dark/light themes, and graceful missing/corrupt file handling.

## Platform Security Notes & Limitations
- `FLAG_SECURE` prevents standard Android screenshots, MediaProjection screen recording, and Recents previews on Private Folder screens, but cannot block external cameras, hardware HDMI capture, or privileged/rooted frameworks (`Magisk`/`Xposed`).
- On Android 10+, deleting original media files after verified vault import triggers Android's system confirmation prompt (`MediaStore.createDeleteRequest` / `RecoverableSecurityException`).

## Building & Running Tests
```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat assembleRelease
```
Signed release APK output: `app/build/outputs/apk/release/app-release.apk`.

## Installing the APK on a Physical Android Smartphone
1. Copy `app-release.apk` to your Android phone via USB cable, Bluetooth, Nearby Share, or local file transfer.
2. Open the `.apk` file in your phone's **Files** app.
3. If prompted, tap **Settings** and allow **Install unknown apps** for your file manager.
4. Tap **Install**, then launch **VaultReel**.

# File Pocket

File Pocket is a local file manager for Android 8.0 and newer. Its interface is in Russian. It works offline without an account, ads, or network permissions.

## Install

Download [File-Pocket-1.3.apk](../../releases/download/v1.3/File-Pocket-1.3.apk) and open it on your phone. Allow installation from the source you used, if Android prompts you. Grant file access on first launch. On Android 11 and newer, this is the system's **All files access** setting.

Version 1.3 uses the same package ID and signing key as the previously distributed APK, so it can be installed over it.

## Features

- Browse shared storage and jump directly to common folders such as Camera, Downloads, and Documents.
- Choose a two- or three-column grid, preview photos and videos, and search or filter the current folder.
- Move, copy, rename, share, or archive files. Long-press to select several items.
- Create and extract ZIP archives. Other archive formats require a compatible external app.
- Restore items from the trash or permanently delete them after confirmation.
- View photos with zoom, swipe navigation, and file actions. Open media and documents in compatible installed apps.
- See newly detected files in Recents. Version 1.3 starts a fresh history on first launch and retains up to 30 days of additions. Android-indexed additions and events in monitored folders are tracked. Unindexed files added while the app is closed may be missed.

Android restricts access to other apps' private directories. File Pocket currently targets the phone's primary shared storage.

## Build

Use Android Studio with Android SDK 37 installed. This project includes the Gradle wrapper.

```sh
./gradlew :app:assembleDebug :app:lintDebug
```

On Windows, use `gradlew.bat`. The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. A locally rebuilt APK needs the original signing key to update an existing installation of the distributed APK.

The 1.3 build, signing checks, Android lint, and 52 JVM checks passed. The UI has yet to be verified on a phone.

# Voice Admin (Android)

Android Kotlin + Jetpack Compose prototype for voice/text requests to Claude and reviewed shell commands through Shizuku (no root).

## Build
GitHub Actions runs `gradle assembleDebug` on pushes and manual dispatch. The debug APK is attached as an artifact. Tag a commit `v1.0` to publish a GitHub Release APK.

## Setup
1. Install Android 9+ and Shizuku (official instructions: https://shizuku.rikka.app/).
2. Start Shizuku using the supported wireless debugging or USB setup; grant Voice Admin permission when prompted.
3. Create an Anthropic API key and enter it in app settings. It is stored using Android EncryptedSharedPreferences.
4. Type or dictate a task in Russian, review Claude's returned shell command(s), then press the execute button. Destructive/system-sensitive commands trigger an additional warning.

## Important
- Prototype; generated commands may be wrong or unsupported on a device. Review before execution.
- Shizuku permissions and Android/Samsung restrictions apply; not every system operation is available.
- API requests send your prompt and command feedback to Anthropic.
- Never paste your API key into public issues or logs.
- The app does not use root or execute commands automatically in the background.

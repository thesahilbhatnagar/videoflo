# AbstractForge
Offline abstract text-to-video for Android 10+ with OpenGL ES 3.1. No internet permission.
A Windows .exe cannot run on an Android phone; phones install .apk files.

## Build on GitHub
1. Create a repository and upload the contents of this folder (settings.gradle.kts at the root).
   Include the hidden `.github` folder. If web upload skips it, use "Add file > Create new file",
   name it `.github/workflows/android.yml` and paste the contents.
2. Open Actions > Android APK > Run workflow.
3. Success: green check, and an `app-debug` artifact (a zip holding app-debug.apk).
4. Copy the APK to the phone, open it and allow installation from that source.

## Verify on the phone
Turn on airplane mode, export 5 s at 30 fps, then play it from Gallery.
The same prompt, seed and settings give the same visual design.

## Troubleshooting
- Read the FIRST line starting with `e:` or "What went wrong" in the log.
- No workflow listed: the .github folder is missing or not at the root.
- SDK licence or "platform not found": add `- uses: android-actions/setup-android@v3` after setup-java.
- "requires Java 17": keep java-version 17.
- Compose compiler error: its plugin version must equal the Kotlin version.
- NDK errors: this project has no native code and needs no NDK.
- "Signatures do not match" on reinstall: each CI run has a new debug key; uninstall first.
- Crash or export failure: run `adb logcat -s AbstractForge AndroidRuntime`.

## Limits
- Debug APK only. A release APK needs your own signing key.
- FrameGenerator (Params.kt) is an interface only; no diffusion model is included.
- Very slow phones: try 480p-friendly settings (24 fps, lower intensity).
- After reinstalling, older videos stay in Movies but may not show in the in-app Gallery.

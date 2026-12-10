# Jarvis for Android (round floating bubble)

A small round, Siri-style bubble floats over all your apps when you leave Jarvis.
Tap it to come back, drag it anywhere (it snaps to the edge), long-press it to mute or unmute.

## Build the APK (no coding)

### Option A: GitHub (free)
1. Make a free GitHub account and a new empty repository.
2. On a computer, unzip this folder and drag its contents (including the hidden .github folder) into the repo page, then commit.
3. Open the repo's Actions tab, pick "Build APK", wait about 5 minutes.
4. Open the finished run, download the artifact "Jarvis-APK", unzip it, and send app-debug.apk to your phone.

### Option B: Android Studio
1. File > Open, choose this folder, wait for Gradle to sync.
2. Build > Build Bundle(s) / APK(s) > Build APK(s). The file is in app/build/outputs/apk/debug/.

## Install and first run
1. Open app-debug.apk on the phone and allow "install unknown apps" for your file manager or browser.
2. Open Jarvis. Allow microphone, camera and notifications.
3. A dialog asks to "display over other apps". Tap Allow, then switch Jarvis on in the list and go back.
4. Tap the orb once so Jarvis starts listening, then leave the app. The bubble appears.

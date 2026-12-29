# Surf

Surf is an Android privacy browser with a media downloader built into it: tabs, a media sniffer that
finds video and audio URLs on the page, direct-file and HLS downloads, live HLS capture, screen
recording, a saved-files list, an ad blocker, a Flush button that wipes browsing data, and protected
sites whose data survives a Flush.

- Package: `com.vidgrab.app`
- Language: plain Java, no Gradle, no AndroidX, no third-party libraries
- minSdk 24, targetSdk 34, compiled against the android-35 platform jar, Java 11 source level

## Build

The build is a shell script, not Gradle. It needs an Android SDK (build-tools + platform 35) and a
JDK 11+:

```bash
SDK=/path/to/android-sdk \
BT=$SDK/build-tools/34.0.0 \
PLAT=$SDK/platforms/android-35/android.jar \
JDK=/path/to/jdk \
P=$PWD \
./build.sh
```

That produces `Surf-<version>.apk`, signed with a debug keystore (generated on first run if
`debug.keystore` is absent). CI does the same on every push to `main` and uploads the APK as a build
artifact; see `.github/workflows/build.yml`.

## Status

Work in progress. The Android app is the active target; the Windows desktop build has no source in
this repository yet.

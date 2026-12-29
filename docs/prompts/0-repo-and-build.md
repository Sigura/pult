Set up a new Android project in this repo. It holds only docs/ and build-apk.sh so far.

Run `git init` first and commit on a feature branch, not on main.

Layout:
- :protocol, a plain Kotlin/JVM library with no Android imports
- :app, an Android app with Jetpack Compose. minSdk 34, targetSdk 36, compileSdk 36,
  namespace and applicationId com.tvcontrol (build-apk.sh has the same id in APP_PKG)
- Gradle Kotlin DSL with a version catalog

Start from /home/sigura/media_viewer (read-only here), which builds in this devbox:
- Gradle wrapper 8.12, and the versions of AGP, Kotlin, coroutines, Compose BOM, activity, lifecycle
  and DataStore from its gradle/libs.versions.toml. Its dependencies are already in the Gradle cache.
- settings.gradle.kts repositories, gradle.properties settings (including
  android.suppressUnsupportedCompileSdk) and .gitignore. Also ignore release/.
- versionName stamped from -PgitHash and the release block that uses the debug key when
  -Ptvcontrol.debugKey=true, as in its app/build.gradle.kts. Release stays unsigned otherwise;
  build-apk.sh signs it. Do not read any keystore or signing file.
Copy only what this project uses; leave out its desktop module, media and test libraries.

Allowed dependencies: Compose BOM, androidx.window, androidx.datastore-preferences,
kotlinx-coroutines, protobuf-javalite with the protobuf Gradle plugin. Ask before adding anything
else.

No automated tests in this project, here or in later sessions. I test by hand on the phone.

The Android SDK is mounted read-only at $ANDROID_HOME (/usr/lib/android-sdk) with platform 36 and
build-tools 36.0.0. Do not install or download an SDK. If a build needs a missing SDK package, stop
and give me the sdkmanager command to run on the host.

build-apk.sh (copied from media_viewer and renamed for this app) builds the APK into release/.
Keep it as is unless the build needs a change; tell me what you changed. Add scripts/check.sh. It
starts with `set -euo pipefail`, prints each step, runs `./gradlew :protocol:build`, then
`./build-apk.sh --ci --lint`, and prints the full path of release/tvcontrol-debug.apk as its last
line. I copy that APK to the phone myself.

No CI workflow. Builds run only in this devbox.

Done when scripts/check.sh exits 0 here and prints the APK path. Show me the last 20 lines of its
output. If a download is blocked by the network, stop and tell me the host name. Do not work around
it.

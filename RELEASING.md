# Releasing HnessLink

Notes for the project owner. Do not publish this file as rider documentation.

## Release key and signing

Create `keystore.properties` in the project root. It is ignored by git:

```properties
storeFile=keystore/hnesslink-release.jks
storePassword=your-password
keyAlias=hnesslink
keyPassword=your-password
```

Then run `./gradlew assembleRelease`. The signed APK is written to `app/build/outputs/apk/release/app-release.apk`.

`keystore.properties` and the `keystore/` folder are ignored by git and are not tracked in the repository. Never commit them.

Keep the release signing key the same for every release. Never change or replace `keystore/hnesslink-release.jks`. A different key or a lower or equal `versionCode` makes Android refuse the update.

## Release steps

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` (for example `6` and `1.0.3`). Also update the version and "What's new" text in `app/src/main/res/values/strings.xml`.
2. Keep `keystore.properties` and the `keystore/` folder in place. They are not tracked in git.
3. Run a clean release build and the unit tests with JDK 17:

```sh
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew clean :app:assembleRelease :app:testDebugUnitTest
```

4. Print the APK SHA-256:

```sh
sha256sum app/build/outputs/apk/release/app-release.apk
```

5. Keep the previous APK. Copy the new APK to a safe place with the version in its name, for example `hnesslink-1.0.3.apk`, and keep the old one.
6. Install the new APK on the phone.
7. Tag the version in git, for example `git tag v1.0.3`. Push only when you want the tag on GitHub.

## Local debug install

```sh
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions CI

The workflow is in `.github/workflows/android.yml`. It runs on each push with JDK 17 and uses the Android SDK already installed on GitHub's Ubuntu runner at `/usr/local/lib/android/sdk`. It sets `ANDROID_HOME` and `ANDROID_SDK_ROOT` to that path, accepts SDK licenses, and installs `platforms;android-36` and `build-tools;36.0.0` with `sdkmanager`.

CI runs only the debug build and unit tests:

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest --no-daemon
```

CI needs no signing key, keystore files or passwords. The signing config in `app/build.gradle.kts` is optional and only uses the release key when `keystore.properties` and the key file exist.

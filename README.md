# MovieLinkBD CloudStream plugin

This repository contains a [CloudStream](https://github.com/recloudstream) extension for MovieLinkBD. It provides a paginated homepage and search, movie and series details, episode listings, FSL-first playback and download links, and HLS/MP4 fallback streams with subtitles when available.

The configured URL is `https://movielinkbd.com/`. That address is a guide; the plugin discovers the current catalog domain from its links and falls back to `https://movielinkbd.cx/`.

FSL links are resolved from the selected movie or episode in this order: **1080P → 2160P → 720P**. Missing qualities are skipped; the existing player streams remain available as fallback. Series that publish only a combined video are shown as **All Episodes (Combined)**; individual episodes are not invented when the site does not provide them. Links labeled **Best Quality** are also checked, and their resolution is shown only when the site identifies it. CloudStream sorts links by numeric quality, so 2160P and 720P are explicitly labeled in their names and share its unspecified-quality sort value to preserve the requested order. The 1080P link retains CloudStream’s normal 1080p quality.

## Build and test

Requirements: JDK 17, Android SDK platform 35, Android build-tools 34.0.0, and an internet connection for the first Gradle build. The Gradle wrapper is included.

Linux/macOS:

```sh
./gradlew test make makePluginsJson
```

Windows:

```powershell
.\gradlew.bat test make makePluginsJson
```

The plugin package is written to `ExampleProvider/build/ExampleProvider.cs3`; the repository index is written to `build/plugins.json`. To deploy directly to a connected Android device, run `./gradlew ExampleProvider:deployWithAdb` (or `.\gradlew.bat ExampleProvider:deployWithAdb` on Windows).

The GitHub Actions workflow runs tests and packaging and publishes the generated files to the `builds` branch. It can also be started manually from the Actions tab.

## Granting All Files Access on Newer Android Devices

For local plugin testing, you need to grant the app "All Files Access" on newer Android devices (Android 11 and above). Here’s how to do it:

### Using ADB

* `adb shell appops set --uid PACKAGE_NAME MANAGE_EXTERNAL_STORAGE allow`
* Replace `PACKAGE_NAME` with the name of the package for the Cloudstream3 version you are using:
   - debug: `com.lagradost.cloudstream3.prerelease.debug`
   - prerelease: `com.lagradost.cloudstream3.prerelease`
   - stable: `com.lagradost.cloudstream3`

### Manually

1. **Open Settings**: Go to your device’s Settings menu.

2. **Navigate to Special Access**:
   - Tap on "Apps & notifications" or "Apps".
   - Select "Special app access" or "Special access".

3. **Select All Files Access**:
   - Tap on "All files access".
   - It may be under the three vertical dots menu towards the top of the screen.

4. **Grant Access to the App**: Find the app in the list and tap on it to toggle it, if it is not already enabled.

6. **Restart the App**: Close and reopen the app to apply the changes.


## License

Everything in this repo is released into the public domain. You may use it however you want with no conditions whatsoever


## Attribution

This template as well as the gradle plugin and the whole plugin system is **heavily** based on [Aliucord](https://github.com/Aliucord).
*Go use it, it's a great mobile discord client mod!*

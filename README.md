# Iyal TV Home · இயல்

A launcher for **Android TV and Google TV** built around the D-pad. Pin your favorite apps to the dock, switch local profiles, and open TV controls from a single settings grid.

Developed and maintained by [Elvan Parthasarathy](https://github.com/ElvanParthasarathy) · [Releases](https://github.com/ElvanParthasarathy/IyalTVHome/releases) · [Build from source](#build-from-source) · [License](LICENSE)

![Iyal TV Home with the Home tab selected, pinned apps in the dock and the apps shelf below](docs/screenshots/home.png)

## Explore the launcher

Move **Left** and **Right** across the dock. Press **Down** to enter the shelf below it. Select a tile with **OK** and press **Back** to return.

| App focus | More Apps |
|---|---|
| ![YouTube selected with a red background tint and an App info shortcut](docs/screenshots/app-focus.png) | ![More Apps selected with the installed apps shelf below the dock](docs/screenshots/more-apps.png) |
| Focus an app to reveal its shortcuts and a matching background color. | Browse installed apps without changing your pinned shortcuts. |

## Settings

Select the gear and press **Down** to reach the settings grid. Choose **Home language** to change the launcher language, **Profiles** to manage local profiles, or **Sound output** to choose where audio plays.

![Ten settings tiles including Network, System settings, Profiles, Applications, Sound output, Button remapper, Home language, Software update, About and Special access](docs/screenshots/settings-grid.png)

All four screenshots were captured on a Tata Play Binge+ running Android 11 at 1920 × 1080. Installed apps and available system controls vary by device.

## Build from source

Use JDK 17 and Android SDK Platform 34. The launcher targets Android 8.0 (API 26) and later. From the repository root in Windows PowerShell, run

```powershell
Set-Location launcher
.\gradlew.bat --no-daemon -PgoogleAccountsEnabled=false testReleaseUnitTest lintRelease assembleRelease
```

The Android TV build produces `app/build/outputs/apk/release/app-release.apk` inside the launcher directory. The default application ID is `com.iyal.tv.launcher`.

## Install and verify Home

With one authorized TV connected over ADB, run these commands from the launcher directory.

```powershell
adb install -r app/build/outputs/apk/release/app-release.apk
adb shell am start -n com.iyal.tv.launcher/.MainActivity
```

Create a local profile if prompted. A matching signing key is required to update an existing installation in place. Once you have confirmed the launcher opens, choose it in the TV’s default Home settings or use the following command on supported devices.

```powershell
adb shell cmd package set-home-activity com.iyal.tv.launcher/.MainActivity
```

Press the physical **Home** button and check that Iyal opens. Keep the stock launcher available until you have verified Home and your recovery path.

## Performance and privacy

Iyal waits for focus to settle before animating the background tint. On Tata Play Binge+, rapid navigation improved in repeated tests, while individual key presses varied. See the [device measurements and test method](https://github.com/ElvanParthasarathy/tataplay-bingeplus-androidtv/blob/main/RAM-REPORT.md#navigation-tests-on-android-11).

Profiles are local. The launcher requests internet access for features including software updates. Before sharing screenshots or diagnostic logs, remove network names, account details and device identifiers.

## Customization and device tools

- [Launcher configuration](launcher/app/src/main/res/values/config.xml) controls the default dock and layout.
- [Themes](themes/README.md) describes the available appearance settings.
- [Device setup guide](PROMPT.md) covers backups and reversible package changes. Installing Iyal does not require removing system apps.

## License

[MIT License](LICENSE) · [Font license](launcher/FONT-LICENSE-OFL.txt)

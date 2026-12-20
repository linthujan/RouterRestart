<p align="center">
  <img src="Wi-Fi%20Router%20Restart%20Icon.png" alt="Router Restart icon" width="128">
</p>

<h1 align="center">Router Restart</h1>

<p align="center">Restart your Wi-Fi router in one tap, without opening its web page.</p>

> **This is a vibe-coded project.** It was built by chatting with an AI coding assistant ([Claude Code](https://claude.com/claude-code)). It works for the routers its author has, but it has not had a thorough human code review. Read the code before you rely on it, and expect rough edges.

## Features

- **Restart from anywhere:** Quick Settings tile, home screen button, long-press shortcut or the app icon.
- **Safe by default:** the tile, button and shortcut ask first. The app icon can restart after a 5-second countdown with **Cancel**, and you can turn that off.
- **Several routers:** save a profile for each one. The tile, button and app use the router you are connected to, so there is nothing to choose.
- **Update check:** the app tells you when a newer release is on GitHub.
- **Hard to hit the wrong router:** each profile remembers the model, Wi-Fi name and access point.
- **Auto-detect:** fills in the router's address and name from your connection.
- **No tracking:** no accounts, ads or analytics. The only internet request is the update check to GitHub.

## Supported routers

The model is the title of the router's web page.

| Model | Type | Sign-in |
|---|---|---|
| `UFI-JZ_V3.0.0` | 4G USB / pocket router | Not needed |
| `4G MIFI` | HiMILink pocket router | Account and password |
| `4G UFI` | HiMILink router | Account and password |

Other models are detected and shown as **Not supported yet**, with a button that opens the router's web page. No password is sent to them. You can [add your model](#add-your-router).

## Requirements

- Android 7.0 (API 24) or newer
- To build: [Flutter](https://docs.flutter.dev/get-started/install) 3.29 or newer, the Android SDK and NDK `27.0.12077973`

There is no iOS, web or desktop version.

## Install

Download the APK from [Releases](https://github.com/linthujan/RouterRestart/releases), open it on your phone and allow the install.

Or build it yourself:

```bash
git clone https://github.com/linthujan/RouterRestart.git
cd RouterRestart
flutter pub get
flutter build apk --release
```

The APK is written to `build/app/outputs/flutter-apk/app-release.apk`. Copy it to your phone and open it, or connect the phone with USB debugging on and run `flutter install`.

The release build is signed with your local debug key. Set up your own signing key before you share an APK with others.

## Use

1. Connect your phone to the router's Wi-Fi.
2. Open the app. It finds the router's address and model.
3. Enter the account and password if asked, then save.
4. Tap the large button to restart.
5. Optional: use **Add Quick Settings button** or **Add home screen button**.

Your internet drops for a minute or two while the router restarts.

### Permissions

| Permission | Why |
|---|---|
| Internet, network state | To reach the router over Wi-Fi, and to check GitHub for updates |
| Wi-Fi state, location | Android only reveals the Wi-Fi name and access point with location access |

Location is used only to tell your routers apart. If you refuse it, or location is switched off, the app can check only the router's address and model.

## Troubleshooting

| Message or problem | What to do |
|---|---|
| "Connect to the Wi-Fi ... first" | Join that router's Wi-Fi, or pick another profile. |
| "Different access point" | The other band (2.4 / 5 GHz) or a mesh node can cause this. Edit the profile and save it again, or add it as a new router. |
| Router name is not filled in | Allow the location permission and switch location on. |
| Sign-in fails | Check the account on the router's web page. It is often `admin`. |

## Security

- Router passwords are encrypted with a key held in Android Keystore and are not included in backups.
- The app only connects to private network addresses, over the Wi-Fi connection.
- Router web pages use plain HTTP, so your router password is not encrypted between the phone and the router. Use a Wi-Fi network you trust.
- **`UFI-JZ_V3.0.0` accepts a restart request without any sign-in.** Anyone connected to its Wi-Fi can restart it, with or without this app. Use a strong Wi-Fi password.

## Add your router

Only add routers that you own or are allowed to manage.

1. On the router's web page, open your browser's developer tools (**Network** tab), sign in and restart once. Note the requests that are sent.
2. Add the model to `MODELS` in `RouterModels.kt`.
3. If its API differs from the existing ones, add a new `ApiType` and handle it in `RouterApi.kt`.
4. Add a test with a fake router in `RouterApiTest.kt`.

Router APIs often use the same request for factory reset as for restart, with a different value. Hard-code the restart value and never make it configurable.

Do not post passwords, session tokens or serial numbers in issues or pull requests.

## Project layout

```
lib/main.dart                  Screens (Flutter)
android/app/src/main/kotlin/   Router APIs, saved profiles, tile, widget
test/                          Screen tests
android/app/src/test/          Router API tests
tools/test_router.ps1          Try a UFI router from a Windows PC
```

## Test

```bash
flutter analyze
flutter test
cd android
./gradlew :app:testDebugUnitTest
```

The tests use fake routers, so nothing real is restarted. Run `flutter build apk` once first so that the Gradle wrapper exists.

## Publish a release

1. Raise `version` in `pubspec.yaml`, for example `1.0.0+1` to `1.0.1+2`. The number after `+` must go up every time.
2. Run the tests, then `flutter build apk --release`.
3. Commit and push.
4. On GitHub, open [New release](https://github.com/linthujan/RouterRestart/releases/new), create a tag such as `v1.0.1`, attach `app-release.apk`, describe the changes and publish.

The app compares the release tag with `version`, so the tag must be `v` followed by that version. Attach the APK so **Update** can download it.

Build every release with the same signing key. Android will not install an update signed with a different one.

## Contributing

Anyone can use, change and share this project. Fork it, open an issue or send a pull request. Support for more router models is especially welcome.

## Disclaimer

This project is not affiliated with or endorsed by any router maker. It is provided as is, without warranty. Use it at your own risk.

## License

[MIT](LICENSE)

## Developer

Developed by **Linthujan**: [GitHub](https://github.com/linthujan) · [LinkedIn](https://www.linkedin.com/in/linthujan/) · [Instagram](https://www.instagram.com/linthujan_v/)

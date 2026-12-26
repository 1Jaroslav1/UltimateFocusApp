# UltimateFocus

A minimalist, text-only Android launcher that helps you use your phone on purpose. It replaces the home screen with a short list of favorite apps, and can block distracting apps, limit how long you spend in them, and silence their notifications.

## Features

### Launcher
- Text-only home screen with a clock, battery level, favorites, and Phone and Camera shortcuts
- App drawer with search; the keyboard can open automatically so you search instead of browse
- Dark and light themes

| Gesture on the home screen | Action |
| --- | --- |
| Swipe left | Open the app drawer |
| Swipe up | Open web search (provider is configurable) |
| Swipe down | Open the notification shade |
| Two-finger double-tap | Lock the screen (optional) |

### Blocking
- **Manual blocks:** block an app for 1 hour to 30 days. A block cannot be undone.
- **Schedules:** block selected apps during recurring time windows on chosen days.
- **Tags:** group apps under up to 10 color-coded tags and block a whole tag at once. Tags can be created from Android's app categories.
- **Quick check:** a rationed way through a block when something is important. You give a reason, wait 30 seconds (2 minutes for the second pass), and get 5 minutes. There are two passes a day across all apps, resetting at 05:00, and individual apps can be excluded.

### In-app time reminder
Choose how long you want to spend in an app before it opens (1 to 240 minutes). You get a warning one minute before the end, and then one of these happens:

- **Mindful extension delay:** a full-screen countdown before you can extend
- **Exit app:** return to the home screen
- **Exit app and block:** also block the app for the length of the session
- **Only reminder:** show a reminder and leave the app open

With "Block together" enabled on a tag, *Exit app and block* also blocks the rest of the tag: 15 minutes at first, then 30, then 60 if you keep coming back within an hour.

An optional mindful launch delay adds a short pause before a selected app opens.

## Permissions

UltimateFocus does not request internet access. The special access below is granted in Android settings, and each one enables a specific feature.

| Access | Used for |
| --- | --- |
| Accessibility service | Detecting which app is on screen so blocks apply everywhere, not only from the launcher |
| Notification access | Silencing notifications from blocked apps |
| Usage access | Sorting apps by how much you use them |
| Device admin (screen lock only) | Two-finger double-tap to lock |

## Getting started

Requirements: JDK 17 or newer, the Android SDK (platform 36), and a device or emulator running Android 8.0 (API 26) or later.

```powershell
git clone https://github.com/1Jaroslav1/UltimateFocusApp.git
cd UltimateFocusApp
.\gradlew.bat installDebug
```

You can also open the folder in Android Studio and run the `app` configuration. The repository only includes the Windows wrapper script; on macOS or Linux, use Android Studio or run `gradle wrapper` once to generate `gradlew`.

After installing, open **Settings → Set as Default Launcher** in the app.

### Tests

```powershell
.\gradlew.bat testDebugUnitTest
.\gradlew.bat connectedDebugAndroidTest
```

The second command needs a connected device or running emulator.

## Project structure

Kotlin and Jetpack Compose in a single `app` module, using MVVM with Hilt, Room, DataStore and coroutines.

```
app/src/main/java/com/ultimatefocus/app/
├── data/       Room database, DataStore preferences, repository implementations
├── di/         Hilt modules
├── domain/     Models, repository interfaces, blocking and session logic
├── receiver/   Boot, package change and device admin receivers
├── service/    Accessibility and notification services, session expiry
├── ui/         Compose screens, view models, navigation, theme
└── util/       Permission, battery and formatting helpers
```

## Known limitations

- The **Precision Mode** switch is saved but does not do anything yet.
- The Phone and Camera shortcuts cannot be changed from the UI yet.

## License

[GNU General Public License v3.0](LICENSE)

Your lists and reminders on the home screen, now fed from a private endpoint instead of a
public file in this repository.

**What changed in 0.2.0**

- The widget reads from a private endpoint, not from `data/lists.json`. The file and the
  issue-based updater that wrote it are gone.
- This phone pairs itself: the app makes its own device id and device secret on first run,
  shows a short code like `ABC-123`, and starts reading its own list once that code is claimed.
  Nothing secret is built into the APK.
- The pairing code lasts 15 minutes and works once. Tap **Refresh now** in the app for a new one.
- A write only reaches a phone that has been paired, and only with the master key, which lives
  on the assistant's side and in the endpoint's secret store.
- The footer time now shows in the phone's own timezone.
- Still refreshes every 15 minutes, on boot, when the widget is added, when you tap refresh,
  and when the app is opened. The last good copy stays on the phone, so it works offline.

**Install**

1. Download `instinct-widget-0.2.0-debug.apk` below.
2. Open it. It installs straight over 0.1.0: both are signed with the standard Android debug
   key, so there is nothing to uninstall and the saved copy on the phone is kept.
3. Open **Instinct Widget** once and send the pairing code it shows to Instinct in the chat.
4. Long-press an empty spot on the home screen, tap Widgets, find Instinct Widget, drag it on.

**Good to know**

- Until the code is claimed the widget shows "Open the Instinct Widget app to pair this phone."
- Built for Android 8.0 and newer (minSdk 26).

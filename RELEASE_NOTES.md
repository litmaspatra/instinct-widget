A home-screen widget with your lists and reminders.

**What it does**

- Shows one list at a time: title, then rows. Done items are struck through and dimmed.
- Shows a reminders section underneath.
- Tap the title (or the `1/2 ›` control) to switch lists. Tap the refresh arrow to fetch the latest copy.
- Reads `data/lists.json` from this repository. No account, no server, nothing to sign in to.
- Refreshes every 15 minutes in the background, on boot, and when you tap refresh. Keeps the last good copy on the phone, so it still shows content offline.

**Install**

1. Download `instinct-widget-0.1.0-debug.apk` below.
2. Open it on the phone and allow installing from this source if Android asks.
3. Long-press an empty spot on the home screen, tap Widgets, find Instinct Widget, drag it on.

**Good to know**

- The APK is signed with the standard Android debug key, so a later version signed with a real release key will need this one uninstalled first.
- Read-only for now: the widget shows what is in `data/lists.json`. To change it, tell Instinct in the chat and it commits a new file.
- Built for Android 8.0 and newer (minSdk 26).

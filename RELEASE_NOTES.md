Your lists and reminders on the home screen, now editable from the home screen itself and fed
from a private endpoint instead of a public file in this repository.

**What changed in 0.2.0**

- **Editable from the widget.** Tap **+** to add a task, tap the circle to strike one off and
  tap it again to put it back, tap the text to rename or delete it. Tap a reminder to change it.
- **It scrolls and resizes.** The tasks sit in a scrolling list inside the widget, so a long
  list is no longer cut off at eight rows. Resize the widget by dragging its handle.
- The widget reads and writes a private endpoint, not `data/lists.json`. The file and the
  issue-based updater that wrote it are gone.
- This phone pairs itself: the app makes its own device id and device secret on first run,
  shows a short code like `ABC-123`, and starts working once that code is claimed. Nothing
  secret is built into the APK.
- The pairing code lasts 15 minutes and works once. Tap **Refresh now** in the app for a new one.
- Instinct keeps writing to the same list with its own key, and every write carries a revision,
  so an edit on the phone and a write from the chat cannot silently erase each other.
- The footer time now shows in the phone's own timezone.
- An edit you make on the widget shows up straight away, and goes to the endpoint in the
  background. What Instinct writes reaches the widget on the next refresh: every 15 minutes in
  the background (Android may stretch that while the phone is idle), or immediately when you tap
  the refresh arrow or open the app.
- The last good copy stays on the phone, so it works offline, and an edit made offline is sent
  when the network comes back.

**Install**

1. Download `instinct-widget-0.2.0-debug.apk` below.
2. Uninstall 0.1.0 first if you have it. Each build here is signed with a fresh debug key, so
   Android will refuse to update over the old one. Nothing on the server is lost: pair again in
   a moment. Later builds will behave the same way until the app gets a fixed signing key.
3. Open **Instinct Widget** once and send the pairing code it shows to Instinct in the chat.
4. Long-press an empty spot on the home screen, tap Widgets, find Instinct Widget, drag it on.

**Good to know**

- Until the code is claimed the widget shows "Open the Instinct Widget app to pair this phone."
- Built for Android 8.0 and newer (minSdk 26).
- Uninstalling 0.1.0 loses only what was cached on the phone; the list itself lives on the
  endpoint.

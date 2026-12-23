Your lists and reminders on the home screen, editable from the home screen, and now a proper
little list app: several lists, reordering, undo, and a widget that resizes from one row to a
full column.

**What changed in 0.3.0**

- **Resizes properly.** Drag the widget from a single row to a tall column. It adapts: the
  footer time and the reminders section drop away when there is no room, the text gets smaller,
  and the list scrolls inside the widget when it has more rows than fit.
- **Lists are yours to manage.** Open the app: add a list, rename one, delete one. Tapping the
  title on the widget still switches lists; **⋯** opens the app.
- **Reorder.** Tapping a row's text opens it with **Move up** and **Move down**.
- **Undo.** Delete something and the widget shows "Deleted "…" · Undo" at the bottom of the list
  until the next delete.
- **Empty states.** An empty list says so and points at **+**; with no lists at all the widget
  says so and points at the app.
- **Last updated** is always in the widget footer when there is room for it, in the phone's own
  timezone.
- Everything else is unchanged: the same endpoint, the same pairing, the same data, no account
  and no new permissions.

**Install**

1. Install the APK from the chat. It is signed with a fixed key that every later build reuses,
   so from here on a new version installs over the old one. If you already installed the earlier
   0.3.0 (signed with a throwaway debug key), uninstall that one time.
2. Open the app and send the pairing code it shows to Instinct in the chat.
3. Long-press the home screen, tap Widgets, find Instinct Widget, drag it on, then drag its
   handle to size it.

**Good to know**

- Edits made on the widget show immediately; what Instinct writes arrives on the next refresh
  (every 15 minutes, or at once when you tap the refresh arrow or open the app).
- Built for Android 8.0 and newer (minSdk 26).

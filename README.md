# Instinct Widget

A home-screen widget for lists and reminders that you edit from the home screen itself. The
data comes from a private endpoint, not from this repository: the app registers itself with the
endpoint once, shows a short pairing code, and after that code is claimed the widget reads and
writes only that phone's own list. Nothing secret is compiled into the APK and nothing here is
public data.

## Add the widget

1. Install the APK Instinct sends you in the chat.
2. Open **Instinct Widget** once. It shows a pairing code like `ABC-123`.
3. Send that code to Instinct in the chat. It works for 15 minutes and only once.
4. Long-press an empty spot on the home screen, tap **Widgets**, find **Instinct Widget**, and
   drag it onto the screen. It starts at about four cells wide and three tall, and resizes and
   scrolls.

## Use it

- **+** on the widget opens a small box to type a new task.
- **Tap a row's circle** to strike it off, and tap it again to put it back.
- **Tap the row's text** to rename it, move it up or down, or delete it.
- **Tap the title** to switch lists when there is more than one.
- **⋯** opens the app, where lists are added, renamed and deleted.
- **Tap the refresh arrow** to fetch the latest copy.
- **Drag the widget's handle** to resize it. Small sizes drop the footer and the reminders
  section and use smaller text; the list scrolls inside the widget at any size.

Reminders sit under the tasks, in their own section; tap one to change its text or its time.
Deleting a task leaves an "Undo" line at the bottom of the widget until the next delete.

## How the data gets in

The endpoint has a read route and a write route for this phone, and a write route for the
assistant. The phone authenticates with its own device id and device secret, both generated on
the phone on first run and kept in app-private storage. The assistant's route needs a master
key that exists only on its side and in the endpoint's secret store, and it can only write to a
phone that has been paired.

Every write carries a revision number. If the phone and the assistant write at the same moment,
the later write is refused with the current copy, the phone's queued edits are replayed on top
of it, and the write is retried, so neither side silently overwrites the other.

The payload is the same JSON shape the widget draws:

```json
{
  "rev": 3,
  "updated": "2026-12-22T09:30:00+05:30",
  "lists": [
    {
      "id": "shopping",
      "name": "Shopping",
      "items": [{ "id": "i1", "text": "Milk", "done": false }]
    }
  ],
  "reminders": [{ "id": "r1", "text": "Pay the electricity bill", "when": "Wed 23 Dec, 7:00 pm" }]
}
```

- `rev` - the revision the endpoint holds; it goes up by one on every write.
- `updated` - ISO timestamp, shown in the widget footer in the phone's own timezone.
- `lists[]` - `name` becomes the widget title, `id` and the item `id`s are stable handles.
- `items[]` - `text` and `done`.
- `reminders[]` - `text` plus a free-text `when`.

## How the widget refreshes

- every 15 minutes in the background (WorkManager),
- on device boot,
- when the widget is added to the home screen,
- when the refresh arrow is tapped,
- and when the app is opened.

The last good copy is cached on the phone, so the widget still shows content with no network,
and an edit made with no network is kept and pushed when the network comes back.

## Where the update path plugs in

The widget, the list view and the edit screen work on a `Snapshot` and know nothing about the
network. All of that lives behind one interface, `ListTransport` in
`Transport.kt` (`register`, `read`, `push`), with `HttpTransport` as the only implementation
today. A faster update path is a second implementation assigned to `Transports.current`: it can
wake the app when the list changes, and everything above the seam stays as it is. The endpoint's
contract does not change either.

## Builds

GitHub Actions builds the APK on every push to `main` and keeps it as a workflow artifact named
`instinct-widget-apk`. Nothing is published as a release: the app is not final, so builds go
straight to the phone through the chat. Builds are signed with a fixed key kept as a GitHub
Actions secret (and in the owner's vault), so a new version installs over the previous one.
Without that secret in a fork, the build falls back to the debug key and updates need an
uninstall first.

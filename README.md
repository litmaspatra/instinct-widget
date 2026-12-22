# Instinct Widget

A home-screen widget that shows lists and reminders. The data comes from a private endpoint,
not from this repository: the app registers itself with the endpoint once, shows a short
pairing code, and after that code is claimed the widget reads only that phone's own list.
Nothing secret is compiled into the APK and nothing here is public data.

## Add the widget

1. Install the APK from the [latest release](../../releases/latest).
2. Open **Instinct Widget** once. It shows a pairing code like `ABC-123`.
3. Send that code to Instinct in the chat. It works for 15 minutes and only once.
4. Long-press an empty spot on the home screen, tap **Widgets**, find **Instinct Widget**,
   and drag it onto the screen. Tap the title to switch lists, tap the refresh arrow for a
   fresh copy.

## How the data gets in

The endpoint has a read route for this phone and a write route for the assistant. The phone
authenticates with its own device id and device secret, both generated on the phone on first
run and kept in app-private storage. The write route needs a master key that exists only on
the assistant's side and in the endpoint's secret store; it can only write to a phone that has
been paired.

The payload is the same JSON shape the widget draws:

```json
{
  "updated": "2026-12-22T09:30:00+05:30",
  "lists": [
    {
      "id": "shopping",
      "name": "Shopping",
      "items": [{ "text": "Milk", "done": false }]
    }
  ],
  "reminders": [{ "text": "Pay the electricity bill", "when": "Wed 23 Dec, 7:00 pm" }]
}
```

- `updated` - ISO timestamp, shown in the widget footer in the phone's own timezone.
- `lists[]` - `name` becomes the widget title, `id` is optional, `items[]` have `text` and `done`.
- `reminders[]` - `text` plus a free-text `when`.

Done items are drawn struck through and dimmed. The widget draws the first 8 items of the
current list and the first 8 reminders.

## How the widget refreshes

- every 15 minutes in the background (WorkManager),
- on device boot,
- when the widget is added to the home screen,
- when the refresh arrow is tapped,
- and when the app is opened.

The last good copy is cached on the phone, so the widget still shows content with no network.

## Builds

GitHub Actions builds a debug APK on every push to `main` and attaches it to the `v0.2.0`
release. The APK is signed with the standard Android debug key, so a later version signed with
a proper release key would have to be installed over an uninstall. Two debug-signed versions
install over each other without one.

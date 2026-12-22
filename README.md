# Instinct Widget

A home-screen widget that shows lists and reminders. The data is one small JSON file in
this repository, so there is no server, no account and no backend: the widget fetches
`data/lists.json` and draws it.

## Add the widget

1. Install the APK from the [latest release](../../releases/latest).
2. Long-press an empty spot on the home screen, tap **Widgets**, find **Instinct Widget**.
3. Drag it onto the screen. Tap the title to switch lists, tap the refresh arrow for a fresh copy.

## The data file

`data/lists.json`:

```json
{
  "updated": "2026-12-22T09:30:00+05:30",
  "lists": [
    {
      "id": "shopping",
      "name": "Shopping",
      "items": [
        { "text": "Milk", "done": false }
      ]
    }
  ],
  "reminders": [
    { "text": "Pay the electricity bill", "when": "Wed 23 Dec, 7:00 pm" }
  ]
}
```

- `updated` - ISO timestamp, shown in the widget footer.
- `lists[]` - `name` becomes the widget title, `id` is optional, `items[]` have `text` and `done`.
- `reminders[]` - `text` plus a free-text `when`.

Done items are drawn struck through and dimmed. The widget draws the first 8 items of the
current list and the first 8 reminders.

## Updating it

Open an issue whose title starts with `lists:` and put the new JSON in the body, inside a
```json fence or bare. Only issues opened by the repository owner are used: the workflow
rewrites `data/lists.json`, commits it, and closes the issue.

Editing the file by hand works too. Every push to `main` builds a new APK.

## How the widget refreshes

- every 15 minutes in the background (WorkManager),
- on device boot,
- when the widget is added to the home screen,
- and when the refresh arrow is tapped.

The last good copy is cached on the phone, so the widget still shows content with no network.

## Builds

GitHub Actions builds a debug APK on every push to `main` and attaches it to the `v0.1.0`
release. The APK is signed with the standard Android debug key, so a future version signed
with a proper release key would have to be installed over an uninstall.

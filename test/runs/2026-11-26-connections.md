# Run 2026-11-26, batch connections

- **App:** the debug APK of `main` at `675ecd2` (pull request 9's merge), SHA-256
  `d7f26ebbdf8153ad9d400b20585d69ff1a845fdb02dcc41f9b343f6c7fc936e6`, 11,421,102 bytes, from
  CI's artifact `app-675ecd2…`. Installed with `adb install -r` over the build of batch `app-1`,
  whose data it upgraded on first start: `desk` and `cy` kept their conversations, and the
  conversation of `bench`, removed in the run of `app-1`, was gone.
- **Phone:** OPPO Find X5 Lite (CPH2371), Android 13, ColorOS build `CPH2371_13.1.0.625(EX01)`,
  locked by a PIN; on Wi-Fi at 192.168.1.76 throughout, and on USB.
- **Desktop:** adb 1.0.41 over USB, for the screens (`uiautomator dump`, taps), the
  notification (`dumpsys notification`) and the state directory (`run-as panorama.app`, the
  APK being a debug build). The connections' calls went over Wi-Fi to
  `http://192.168.1.76:8770/mcp`.
- **Who:** the coordinating session (Panorama Android app design), with the owner, who unlocked
  the phone, confirmed one removal, switched Wi-Fi off and on, and restarted the phone.

Every token was kept in a file outside the repository and never printed; no screenshot here
shows one.

## Scenarios

| Scenario | Result | By | What was seen |
|---|---|---|---|
| BS-21 | seen | adb, the owner | see below |
| BS-22 | seen, but for the 30 minutes | adb, the owner | see below |
| BS-26 | seen | adb | see below |
| BS-33 | seen | adb | see below |

BS-1 to BS-18 and BS-32 passed on CI for `675ecd2` (linux / suite). Part 1's suite was not run
against the phone in this run.

**BS-21.** From the main screen, "Add connection" asked for a name and, given `ana`, said it
was added and showed its token once, with a copy button, the endpoint and how the token is
sent. A call of `messages` with that token was answered 200 (`{"entries": []}`). After "Done",
the token was searched for on the main screen (`uiautomator dump`) and was not found. Holding
`ana` asked "Remove ana?"; the owner's tap on "Remove" confirmed it before the question was
read over adb. Then `eve` was added the same way and held: the question read "Remove eve? Its
messages and photos go with it, from this phone, for good, and its token stops working at once.
A connection added again as eve starts an empty conversation." (`bs-21-remove-asks.png`).
"Cancel" kept `eve` in the list and its call answered 200; held again and "Remove" confirmed,
`eve` left the list and the same call got 401.
After `ana` was removed, its call got 401, and neither of its texts ("first from ana", "second
from ana") was in any file of panorama's (`run-as panorama.app grep -r`), where before the
removal `panorama.db` held them. `desk` was removed and added again: its `messages` from 0 was
answered with no entry, and the main screen said "No messages yet" beside it.

**BS-33.** The main screen listed the connections newest first: `ana`, just added, above
`desk` (07:29) and `cy` (07:21), with "No messages yet". After `ana` posted "first from ana" and
"second from ana", it showed `ana` first with "second from ana", "11:48" and a mark "2" (read
by the screen reader as "ana, 2 not seen"; `bs-33-marked.png`). Opening it showed both entries
in order (`bs-33-conversation.png`); back on the main screen the mark was gone and the row
still showed "second from ana". The screen with no connection was not seen: `cy` stayed.

**BS-26.** `desk`, added again with nothing posted, was opened, "hello first from the phone"
typed and sent. The screen showed it on the right as "You · 11:51 · 1"
(`bs-26-conversation.png`), and the desktop read, as `desk`, entry 1:
`{"seq": 1, "from": "person", "kind": "text", "text": "hello first from the phone"}`.

**BS-22.** The notification and the Wi-Fi address were read every 2 s while the owner switched
Wi-Fi off and on:

| Time | Wi-Fi address | Notification |
|---|---|---|
| 11:51:55 | 192.168.1.76 | panorama serves / At http://192.168.1.76:8770/mcp |
| 11:52:21 | none | panorama serves / No network: connections cannot reach the phone |
| 11:52:36 | 192.168.1.76 | panorama serves / At http://192.168.1.76:8770/mcp |

Each change was in the notification at the first reading that saw it, within 2 s. A post as
`desk` over Wi-Fi then was answered 200 in 0.24 s.
The owner restarted the phone, unlocked it and did not open panorama. The phone's log has the
unlock at 11:54:54 ("unlockUser finished") and panorama's process started "for broadcast
{panorama.app/panorama.app.BootReceiver}" at 11:55:44; a post tried every few seconds over
Wi-Fi was first answered at 11:55:47 (200 in 0.53 s), 53 s after the unlock. The notification
then read "panorama serves" and "At http://192.168.1.76:8770/mcp".

## Not seen, and why

**BS-22**, "after the screen has been off for 30 minutes": not done, by the owner's word ("do
not do the 30 min test"). The run of `app-1` did not do it either. What the scenario asks of a
phone left for 30 minutes is not known.

## Notes

- After the restart, ColorOS sent panorama's `BOOT_COMPLETED` 50 s after the unlock, and serving
  followed within 3 s. The minute FS-20 allows held with 7 s to spare; the delay is Android's,
  before panorama runs.
- Removing `ana` before the question was read was the owner's own tap on the question's
  "Remove", not the app removing without asking.
- The recorder for the restart posted "after a restart" as `desk` before the restart too, so
  `desk` holds entries 2 to 15 from this run.
- Battery optimisation: panorama was already exempt (`dumpsys deviceidle whitelist`), so no
  request opened when serving was switched on.

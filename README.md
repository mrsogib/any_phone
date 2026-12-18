# Any Phone

A simple Android phone app: a dial pad, call history (Recent), contacts, a call screen, dual-SIM calling, call blocking,
incoming-call vibration patterns, per-contact notes, backup and restore, and an optional call recording switch.
It is built to be the default phone app.

**Version:** 0.2.0-stage1 (versionCode 2)
**Supports:** Android 6.0 (API 23) and newer
**Language:** Kotlin, no third-party libraries (Android SDK only)

---

## 1. Requirements and build

| Item | Value | Why |
|---|---|---|
| minSdk | 23 (Android 6) | Widest reach for an app that must work on old phones |
| targetSdk / compileSdk | 34 | Latest stable platform the GitHub build uses |
| Kotlin | 1.9.24 | Works with AGP 8.5.2 and Java 17 |
| Android Gradle Plugin | 8.5.2 | Matches compileSdk 34 |
| Java (build) | 17 | Required by AGP 8.x |
| Gradle (CI) | 8.7 | Installed by the workflow, so no wrapper file is needed |

Build runs on GitHub Actions (`.github/workflows/build.yml`) and produces `app-debug.apk`.

**Upload and build:** unzip `any_phone.zip` into `~/any_phone` (files at the top level), push to GitHub `main`, then
**Actions → Build APK → Run workflow** and install the artifact. The workflow does not install the Android SDK itself;
the GitHub Ubuntu runner already has it.

---

## 2. Setup and restricted settings

On Android 13 and newer, an app installed from a file is blocked from sensitive permissions (default phone app, display
over other apps) until the user unlocks them once: Settings → Apps → Any Phone → ⋮ → **Allow restricted settings**, then
tap **Turn on** again in Any Phone's Setup screen. The Setup screen shows this instruction at the top, and both steps point to it.

---

## 3. Dial pad

**Keys:** large digits, English letters and, under them, the Bangla letters of a traditional feature-phone keypad. Thin
divider lines separate the keys.

| Key | English | Bangla |
|---|---|---|
| 1 | | ং ঃ ঁ |
| 2 | ABC | অ-ঋ (অ আ ই ঈ উ ঊ ঋ) |
| 3 | DEF | এ-ঔ (এ ঐ ও ঔ) |
| 4 | GHI | ক-ঙ (ক খ গ ঘ ঙ) |
| 5 | JKL | চ-ঞ (চ ছ জ ঝ ঞ) |
| 6 | MNO | ট-ণ (ট ঠ ড ঢ ণ) |
| 7 | PQRS | ত-ন (ত থ দ ধ ন) |
| 8 | TUV | প-ম (প ফ ব ভ ম) |
| 9 | WXYZ | য-স (য র ল শ ষ স) |
| 0 | + | হ-ৎ (হ ড় ঢ় য় ৎ) |

**Number box:** a real text field. Tap to move the cursor, long-press to select, and copy, cut and paste work from the
system menu. The on-screen keys are the only keyboard. A key inserts at the cursor (or replaces the selection); backspace
deletes the selection or the character before the cursor; **hold** backspace to clear everything. There is no character limit.
`digits` holds the raw keys (digits, `+`, `*`, `#`) and the box shows them formatted; the code maps the cursor between the two.

**Call buttons:** three round buttons, one design, told apart by colour. Picture a square inside each circle: the handset
icon fills it with its two ends touching two corners (top-left and bottom-right), and the SIM number sits in the fourth
corner (top-right). With two SIMs inserted:

| Position | Size | Colour | Calls |
|---|---|---|---|
| Left | a bit smaller | the non-default SIM's colour | the top match (or what is typed) through the **non-default** SIM |
| Middle | the biggest | the default SIM's colour | the top match (or what is typed) through the **default** SIM |
| Right | same as left, no number | its own colour | **exactly** what is typed, through the default SIM. Hold it for the other SIM |

With one SIM only a single call button is shown. There is no help text under the buttons. With an empty box a call
button fills in the most recent number so it can be edited first.

**Search:** digits match numbers and names, English and Bangla (vowel signs and the hasanta are skipped). `*` and `#`
count as search characters. Typed letters match the start of a name or of any word in it.

While the dial pad is open, the bottom tab bar and the header search icon are hidden.

---

## 4. Recent

- **Sub-tabs:** All, Dialed, Received, Missed, Rejected. "Connected" was merged into "Dialed" (Dialed is every call I made).
  **Rule:** with two or more sub-tabs switched on, the sub-tab bar shows and the heading is the selected sub-tab's name. With
  only one on, there is no sub-tab bar and the heading is "Recent". The same rule applies to Contacts.
- **Bottom bar:** icons only, no words. Row text is thin, not bold.
- **Call-type icons** (arrows only, no handset): arrow up-right for dialed, arrow down-left for received, the same arrow with a
  small cross, in red, for missed.
- **SIM badge** on the right of each row: a small card with its corner cut off, in that SIM's colour, with the slot number
  (1 or 2). A SIM that is no longer in the phone shows its **full number** instead.
- **Day heading** when the date changes. While the list is scrolled, a thin line under the title names the day of the entry
  at the top of the screen.
- **Lot:** consecutive calls form one row only when the SIM, the direction, the other number and the day all match.
  A call through a different SIM never joins a lot. A private number never forms a lot.
- **Call history screen** (tap a row): **every** call with that contact, across all its numbers and SIMs, newest first, in one
  list, **grouped under day headings** (Today, Yesterday, a date) like Recent. Each line has the call-type icon, the time,
  duration and SIM. The page also shows the favourite mark and groups of the contact.
- **Actions** (menu and history screen): Add to contacts or Edit contact, See notes, Edit notes (and Copy number in the menu).
  No Call and no Block there; blocking is in Settings.
- Favourite and group tags are **not** shown on Recent rows, only on the detail pages.
- **Blocked** calls (section 8) show a red "Blocked" mark. The scroll slider is wider on Android 10+.

### Notes
All notes of one contact are kept in **one file**, in `AnyApps/AnyPhone/Notes/` (the app's own folder without "All files
access"). A contact with several numbers still has one file. Each note starts with its **number, date and time**, newest
first. The file is rewritten each time a note is saved, and the notes also stay in the app's settings store, so a missing
folder never loses a note.

---

## 5. Contacts

- **Tag on the right of each row only:** the SIM badge for SIM 1 and SIM 2, and a text tag for Phone, Gmail, WhatsApp,
  Telegram, imo, Viber, ... Nothing extra is shown next to the name.
- **SIM contact tags:** a SIM account is always shown as plain **SIM 1** or **SIM 2**, whatever odd name the SIM brand gave it
  (for example "USIM5"). Order: the number is a subscription number of a SIM in the phone -> that slot; a plain "SIM1"/"SIM2"
  -> that slot; any other name is paired with a slot no clear name claimed.
- **Favourites** show a **★** after the name. **Groups** show their names after the number on the row.
- **Groups** live only inside Any Phone (not in Android's contact groups) and are managed in **Settings → Groups**: create,
  rename, delete, and choose members from a checklist. The Groups sub-tab lists them with their member counts.
- **Source list** (Settings → Contact sources): one entry per **account**: each Gmail address on its own, each SIM by its
  name, the phone's own storage once, each messaging app once. The phone's two internal names "Phone" and "Phone Account"
  are merged as "Phone". Sources with no contacts yet are listed too (shown as 0). A Google account is shown by its **account
  name only** (no "Gmail (...)"), with the number of contacts. **WhatsApp Business** is its own source, separate from WhatsApp.
- **Letter bar:** only letters that have contacts, English first and Bangla after. ONE rule: the group is anchored close to the
  bottom of the list (just above the tab rows) and may reach up to one third of the screen height counted from the top; each
  letter gets 14-30 dp. No scroll bar on Contacts.
- **Unnamed contacts** ARE listed: the first number stands in for the name, on screen only, never saved. **Avatar:** first-name
  initial only; the thumbnail circle is 54 dp.
- **Info page**, top to bottom: photo, name (★ if favourite, groups under it), **category - number** lines (tap to call),
  **Source**, then only what the contact has: email, work, birthday, address, its note, and the **call notes**. The ⋮ menu:
  Edit, Share, Favourite, Copy to..., Move to..., Delete.
- **Contact editor** (Any Phone's own, no other app needed): photo, first and last name, several numbers each with a type
  (Mobile / Home / Work / Other / custom), emails, company and job title, addresses, birthday (`1990-05-23`), note. **No
  source choice**: a new contact is saved on the phone. A SIM contact shows only name and number (a SIM holds nothing else).
  Contacts of messaging apps (WhatsApp...) cannot be edited; copy them to Phone first.
- **Select several contacts:** long-press the round picture of a row. The bar offers All, **Copy**, **Move**, Delete. Copy and
  Move ask for the place: Phone, each Gmail account, each SIM in the phone. A move deletes the original only after its copy
  was saved. Copying to a SIM keeps name and the first number only. Long-press on the name or number still copies it.
- **Google accounts in the source list:** the list also shows accounts that hold no contacts yet. To see Google accounts on the
  phone the app asks once for the optional "accounts" permission (GET_ACCOUNTS); without it only accounts that already hold
  contacts appear.

---

## 6. SIM labels and numbers

- While a SIM is inserted its calls show the SIM badge (1 or 2); when it is not inserted, they show its **full number**.
- The app remembers each SIM's own number (read from the phone, or typed). The call history backup stores it with every call.
- **Can the app find SIM numbers itself?** It tries three ways (Android 13+ number API, the SIM record, the line number of
  that SIM). Many operators never write the number on the card, so it can come back empty: only then does the app ask.
  Call history shows a removed SIM's full number, or the contact name when the number is in a current source.
- **New or swapped SIM:** the app tries to read the number by itself first. Only when the phone does not reveal it does a
  dialog ask for it, once per SIM ("New SIM detected"). Numbers can also be typed any time in Settings → SIM numbers.
- **Default SIM** (Settings → Calling) decides which SIM the middle dial pad button and list calls use. The "SIM for calls"
  mode setting was removed.
- **Colours:** each SIM uses the colour the phone gives it (Android Settings → SIM). Settings → **SIM cards** overrides
  either SIM from a menu without leaving the page.

---

## 7. Incoming-call vibration

Settings → Incoming call vibration: pick a pattern from a menu; each vibrates a preview when picked. Patterns: Phone's own
vibration (the app adds none), Heartbeat, Double tap, Sequential repeats (rising), Continuous, Long pulses, SOS. The pattern
repeats while the phone rings and stops when the call is answered, declined or missed.

## 8. Blocking

Settings → Blocked numbers, each rule with its own switch: *Block listed numbers* (on by default), *Block private numbers*,
*Block numbers not in my contacts*, *Show blocked calls in Recent* (on by default). A blocked call is **rejected at once**
(no ring, no screen, no notification) and appears in Recent with a red **Blocked** mark. `01XXXXXXXXX`, `8801XXXXXXXXX`,
`+8801XXXXXXXXX` and `008801XXXXXXXXX` are the same number. Add and remove numbers in **Manage blocked numbers**.

---

## 9. Call recording

**Switch:** Settings → *Record calls automatically*. **Off by default.** It records every call when the call becomes active.
Audio source, in order: `VOICE_CALL` (both voices; system apps only, so most phones refuse it), then `MIC` (your voice, and
the other person only when speaker is on). The app never switches speaker by itself. Files go to `AnyApps/AnyPhone/Calls/`
as `yyyymmddhhmmss_caller_receiver.m4a`; empty recordings are deleted; a red **● REC** marker and a notification show while
recording. Recording calls may need the other person's consent in your country.

---

## 10. Backup and restore

Settings → **Backup and restore**, four separate actions:
- **Back up contacts** → `contacts.vcf`: name, numbers with their type, and the source, for **every** source.
- **Back up call history** → `calls.json` (version 2). Each call has: `when` (a readable time), `kind` (dialed, received,
  missed, rejected), `number` (no name: names come from the current contacts), `duration` (seconds), `sim` (the owner's own number for the SIM that carried the
  call), and `date` / `type` (exact time in milliseconds and the Android type, used by restore).
- **`when` format `yyyyMMddiHHmmss`:** date, then **i** = weekday 1 to 7 with Monday = 1, then time. Example:
  `202612152195800` is Tuesday 15 December 2026, 19:58:00.
- **Restore contacts** / **Restore call history**: merge only. They add what is missing; nothing is removed or overwritten.

Both files go straight into `AnyApps/AnyPhone/` (no extra backup folder). Without "All files access" they go to the app's
own folder, and the message says where.

---

## 11. Permissions and why

| Permission | Used for |
|---|---|
| CALL_PHONE | Placing calls |
| READ_CALL_LOG / WRITE_CALL_LOG | Recent list, the most recent number, history backup and restore |
| READ_CONTACTS / WRITE_CONTACTS | Contacts, editor, copy / move, detail screen, backup and restore |
| GET_ACCOUNTS (optional) | Listing the Google accounts on the phone as places to copy contacts to |
| READ_PHONE_STATE, READ_PHONE_NUMBERS (Android 13+) | Finding SIMs and their numbers and colours |
| RECORD_AUDIO | Call recording (microphone source) |
| FOREGROUND_SERVICE, FOREGROUND_SERVICE_MICROPHONE | Recording in the background |
| POST_NOTIFICATIONS (Android 13+) | Call and recording notifications |
| USE_FULL_SCREEN_INTENT, SYSTEM_ALERT_WINDOW | Call alert on the lock screen and over other apps |
| MANAGE_EXTERNAL_STORAGE (Android 11+) | Writing to `AnyApps/AnyPhone` |
| WAKE_LOCK, VIBRATE | Screen during calls, vibration patterns |

Nothing is uploaded.

---

## 12. Compatibility (Android 6 and newer)

Each version-specific call sits behind a `Build.VERSION.SDK_INT` check: the default-app request (`RoleManager` on Android
10+, `ACTION_CHANGE_DEFAULT_DIALER` before), notification channels (Android 8+), lock-screen flags, the foreground-service
start, and the permissions requested. Adaptive icons need Android 8, so Android 6–7 may show a default icon. The wider scroll
slider needs Android 10. The code was checked by reading and by the GitHub build (compile only); it has not been run on a phone.

---

## 13. Code map

| File | Purpose |
|---|---|
| `MainActivity.kt` | Main screen: tabs, lists, letter bar wiring, scroll bars, the day line, Recent menu |
| `KeypadPanel.kt` | Dial pad: number box, matches, the three call buttons |
| `Widgets.kt` | Shared views: rows, avatars, letter bar, `CallCircle`, key grid |
| `SettingsActivity.kt` | Settings: keypad, sources, SIM cards, recording, vibration, blocking, backup |
| `SetupActivity.kt` | Setup checklist with the restricted-settings instruction |
| `InCallActivity.kt` / `CallService.kt` / `CallStore.kt` | Call screen, in-call service (blocks, vibrates, records), shared call state |
| `CallRecorder.kt` | Recording decisions, file names, `RecordService` |
| `CallNotifier.kt` / `CallPlacer.kt` | Call notifications; placing calls |
| `CallLogRepo.kt` | Reads call history, builds lots, day headings and blocked marks |
| `ContactsRepo.kt` | Contacts, per-account sources and tags, search cache |
| `ContactDetail.kt` / `RecentDetail.kt` | Contact info page; the full call history screen (grouped by day) |
| `ContactEdit.kt` | The contact editor (a new contact has a "Save to" source choice) |
| `Suggest.kt` | Dial pad suggestions: saved contacts + call-history numbers that are not saved; refreshed after every call |
| `ContactStore.kt` | Reads every detail of a contact; saves, copies, moves, deletes (one batch each) |
| `ContactActions.kt` | The Copy to / Move to / Delete dialogs shared by the list and the info page |
| `Groups.kt` / `GroupsActivity.kt` | Groups kept inside the app, and the Settings screen that manages them |
| `CallNotes.kt` / `NoteFiles.kt` | Notes store, and the one-file-per-contact notes folder |
| `Blocklist.kt` / `BlockedActivity.kt` | Block rules, number matching, the list screen |
| `Backup.kt` | Backup and merge-restore of contacts (.vcf) and call history (.json) |
| `Vibes.kt` | Vibration patterns, preview and stop |
| `Sims.kt` / `Storage.kt` / `Prefs.kt` / `Models.kt` | SIM detection and colours; folders; saved settings; data shapes |
| `Theme.kt`, `Icons.kt`, `Dialogs.kt`, `Util.kt` | Colours, icons, dialogs, formatting and search |

Every Kotlin file starts with a header (WHAT, WHY, TAGS) and a `USES` line. Choices made in the code are marked `DECISION:`
with the reason.

---

## 14. Comment tags

| Tag | Meaning |
|---|---|
| `[OWNER]` | A decision made by the owner |
| `[COMMON]` | Normal phone-app behaviour |
| `[PROPOSED]` | Recommended but not yet confirmed by the owner |
| `[ANDROID-LIMIT]` | An Android rule the app cannot change |
| `DECISION:` | A choice made in the code, with the reason |

To list every tagged line, search the code for the tag text (for example `[OWNER]`) with any editor.

---

## 15. Decided, not built yet

- **Richer call-history screens**, inspired by the owner's reference screenshots, built one element at a time after the owner
  confirms each.

## 16. Open

- Everything in section 18 is untested on a real phone.
- Not tested on a phone: expect small runtime issues on first use.

## 17. Changes of this round (version number unchanged: 0.2.0-stage1)

- Own contact editor (the system editor crashed), no source option; copy / move / delete for selected contacts.
- Contact info page redesigned; call history grouped by day.
- SIM contacts tagged properly ("USIM5" is no longer shown); automatic SIM number detection widened.
- Call history backup no longer stores a name; names always come from the current contacts.
- Google accounts listed as sources.
- Icons: the handset of the app icon everywhere; call-type icons are arrows only.
- Dial pad call buttons are 70% of their size and centred; the number box never raises the phone keyboard.
- Sub-tab bar stays hidden when only one sub-tab is on (the dial pad closing used to bring it back).
- The "Call ended" screen closes 2 seconds after EVERY call end (answered or not), without pressing Close.
- Groups are parsed once instead of once per row (smoother scrolling).
- Where the weekday comes from: the phone's own calendar and language (`Calendar` / `SimpleDateFormat`); the app does not
  calculate dates itself. Only the backup file name turns the calendar's Sunday = 1 into Monday = 1.

## 18. Owner rules - NEVER BREAK (strict; every item was asked for by the owner)

A future developer must keep all of these. If one has to change, the owner must say so first.

**Dial pad**
1. The number box never raises the phone keyboard, and always shows a blinking, visible cursor. (Do NOT make the box "not a text editor":
   that hides the cursor. It works by giving the keyboard no input connection and input type none.)
2. A divider line sits above the number box. Keys are 62 dp tall, and the number row is exactly as tall as a key row. On a key, the
   English and the Bangla letters share one line, side by side, with a thin bar between.
3. Call buttons: single SIM 66 dp; two SIMs 56 / 68 / 56 dp with even, generous gaps. On every button the handset (taken from the app
   icon) is in the exact centre at the same size; the SIM number is a small white badge on the upper-right of the circle. The right
   "exact call" button is quiet (grey disc, grey handset, no badge).
4. Back hides the dial pad KEYS but keeps the typed number AND the suggestion list on screen (over any tab). A second Back hides the
   list. The keypad button brings the pad back with the number intact. Switching tabs never clears them.
5. Scrolling the suggestions up hides the keys. A tap on a suggestion puts its number in the box and brings the keys back.
6. Suggestions search saved contacts AND numbers that are only in the call history (unknown callers). The list is refreshed
   after every call end (1.5 s and 5 s later) and whenever the pad opens. Saved contacts come first; up to 10 unknown numbers are
   always kept in the result.

**Lists**
7b. The bottom tab row is tall (12 dp above and 14 dp below the icon).
7. Long-press on the round picture OR the right fifth of a row selects (contacts and Recent). Long-press on the name copies the
   name, on the number copies the number. Thumbnails are 54 dp.
8. The letter bar follows the single rule in section 5 (bottom-anchored, up to one third of the screen height).
9. A contact with no name is listed with its number as the name (on screen only).

**Icons**
10. The phone icon everywhere is the handset of the app icon. Call-type icons are arrows only: dialed up-right, received down-left,
    missed = arrow in down-left, 90-degree bend, arrow head on the second (upward) arm only, in red.

**Call screen**
10b. While the phone is LOCKED, Answer and Decline must be dragged up at least 110 dp (a touch does nothing). Unlocked: a tap works.
11. The "Call ended" plate closes by itself 2 seconds after the call ends, answered or not.

**Contacts and sources**
12. The app's own editor is used (never the phone's). A NEW contact has a "Save to" choice; an existing contact is copied or moved
    from the list (select several) or its info page.
13. Source lists show account names only (no "Gmail (...)"), with counts, and list WhatsApp Business separately.
14. SIM contacts always show as SIM 1 or SIM 2. The call history backup stores no names.
15. Info page order: photo, name, "category - number", source, notes.

**Project**
16. The project is 100% Kotlin: no shell scripts or other language files (the owner asked for this). Version numbers are never changed unless the owner says so. The README stays inside the zip. Every file explains WHAT, WHY, HOW in
    comments. The GitHub workflow uses current, non-deprecated action versions only.

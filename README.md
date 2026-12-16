# AnyPhone

A simple Android phone app: a dial pad, call history (Recent), contacts, a call screen, dual-SIM calling, call blocking,
incoming-call vibration patterns, and an optional automatic call recording switch. It is built to be the default phone app.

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

**Upload and build**
1. Unzip `any_phone.zip` into `~/any_phone` (files at the top level, no extra folder).
2. Push to GitHub `main`.
3. Open **Actions → Build APK → Run workflow**, download the artifact, install it.

The workflow does not install the Android SDK itself. The GitHub Ubuntu runner already has it.

---

## 2. Setup and restricted settings

On Android 13 and newer, an app installed from a file is blocked from sensitive permissions (default phone app,
display over other apps) until the user unlocks them once:

1. Settings → Apps → AnyPhone
2. ⋮ menu (top right) → **Allow restricted settings**, then confirm.
3. Back in AnyPhone's Setup screen, tap **Turn on** again.

The Setup screen shows this instruction at the top, and both steps point to it.

---

## 3. Dial pad

**Number box:** a real text field. Tap to move the cursor, long-press to select, and copy, cut and paste work from the
system menu. The on-screen keys are the only keyboard, so the phone's own keyboard never opens.
- A key inserts at the cursor, or replaces the selection.
- Backspace deletes the selection, or the character before the cursor. **Hold** it to clear everything.
- There is no character limit, so backspace never stops working.
- `digits` always holds the raw keys (digits, `+`, `*`, `#`); the box shows them formatted, and the code maps the
  cursor between the two so editing in the middle of a formatted number lands in the right place.

**Call row (two SIMs inserted):** three round buttons with a wide gap.

| Position | Size | Calls |
|---|---|---|
| Left | a bit smaller | the top match (or what is typed) through the **non-default** SIM |
| Middle | the biggest | the top match (or what is typed) through the **default** SIM |
| Right | same as left, its own colour | **exactly** what is typed, through the default SIM. Hold it for the other SIM |

With one SIM only a single call button is shown. The two SIM buttons show the app icon with the slot number (1 or 2) above it.
An empty box: tapping a call button fills in the most recent number from the call log so it can be edited first.

**Bangla letters on the keys** follow a traditional feature-phone Bangla keypad (read from the owner's photo):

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

**Search:** digits match numbers and names, English and Bangla: typing the keys of a name's letters finds it (vowel signs
and the hasanta are skipped). `*` and `#` count as search characters. Typed letters (English or Bangla) match the start of
a name or of any word in it.

**Layout:** while the dial pad is open, the bottom tab bar and the header search icon are hidden.

---

## 4. Recent

- **Day heading** when the date changes (Today, Yesterday, or the date).
- **Lot:** consecutive calls form one row only when the SIM, the direction, the other number and the day all match.
  A call through a different SIM never joins a lot, even right after. A private number never forms a lot.
- The list shows only the most recent time on the right. Tapping a row opens the **call detail screen** with every call
  in that lot, newest first, with its time, duration and type, plus Call and Block / Unblock.
- **Blocked** calls (section 7) show a red "Blocked" mark next to the SIM.
- The scroll slider is wider on Android 10+ and draggable. Contacts has no scroll bar.

---

## 5. Contacts

- **Letter bar:** shows only letters that have contacts, English first and Bangla after. It is compact, starts a quarter
  of the way down the screen, and uses the full height when the window is small (split screen). Touch or drag to jump;
  the picked letter lands near the middle of the screen.
- **No scroll bar** on Contacts, because the letter bar does that job.
- **Unnamed contacts** are not shown.
- **Detail screen:** tap a contact. It shows the first-name initial, the source ("Saved in: …"), and each number (tap to
  call). The ⋮ menu offers Edit, Share and Add or Remove favourite.
- **Avatar:** first-name initial only. **Rows** show the short source name (WhatsApp, IMO, Viber, Telegram, Google).
- **Sources list** (Settings → Contact sources): every source the phone knows, even with no contacts yet (shown as 0),
  so a source can be switched on or off before its first contact arrives. It combines sources with contacts, accounts
  registered for contact sync, and well-known apps (Phone, Google, WhatsApp, Telegram, IMO, Viber).

---

## 6. SIM labels and colours

- While a SIM is inserted its calls show **SIM 1** or **SIM 2**; when it is not inserted, they show the SIM's own number
  (saved when it was last seen, or typed in Settings → SIM numbers); otherwise "Removed SIM".
- **Colour:** each SIM uses the colour the phone itself gives it (Android Settings → SIM). Settings → **SIM cards** lets you
  override either SIM from a menu: Phone's colour, Green, Blue, Amber, Red, Purple, Teal. The page does not jump when you choose.

---

## 7. Incoming-call vibration and blocking

**Vibration** (Settings → Incoming call vibration): pick a pattern from a menu; each vibrates a preview when picked.
Patterns: Phone's own vibration (the app adds none, so nothing vibrates twice), Heartbeat, Double tap, Sequential repeats
(rising), Continuous, Long pulses, SOS. The pattern repeats while the phone rings and stops when the call is answered, declined or missed.

**Blocking** (Settings → Blocked numbers), each rule has its own switch:
- *Block listed numbers* (on by default), *Block private numbers*, *Block numbers not in my contacts*, *Show blocked calls in Recent* (on by default).
- A blocked call is **rejected at once**: no ring, no call screen, no notification. It appears in Recent with a red **Blocked** mark.
- `01XXXXXXXXX`, `8801XXXXXXXXX`, `+8801XXXXXXXXX` and `008801XXXXXXXXX` are the same number.
- Add and remove numbers in **Manage blocked numbers**, or block / unblock from a call's detail screen.

---

## 8. Call recording

**Switch:** Settings → *Record calls automatically*. **Off by default.** It records every call when the call becomes active.

**Audio source, in order:** `VOICE_CALL` (both voices; Android allows it only to system apps, so most phones refuse it),
then `MIC` (your voice, and the other person only when speaker is on). The app never switches speaker by itself.

**Files:** `AnyApps/AnyPhone/Calls/` (or the app's own folder without "All files access"), named
`yyyymmddhhmmss_caller_receiver.m4a` (AAC, 44.1 kHz, mono). Empty recordings are deleted. A red **● REC** marker and a
notification show while recording; it runs in a foreground service.

Recording calls may need the other person's consent in your country. You are responsible for using it lawfully.

---

## 9. Backup and restore

Settings → **Backup and restore**. Basic fields only.
- **Back up:** writes `contacts.vcf` (name, numbers with their type, and the source) for **every** contact source, including
  ones hidden from the list, and `calls.json` (number, type, time, duration, name). Both go straight into `AnyApps/AnyPhone/`,
  not inside another backup folder. Without "All files access" they go to the app's own folder, and the message says where.
- **Restore (merge):** only adds what is missing; nothing on the phone is removed or overwritten. A contact is skipped when
  any of its numbers is already on the phone (`01XXXXXXXXX` and `+8801XXXXXXXXX` are the same number). A call is skipped when
  the same number, time and type is already in the call log. New contacts are saved on the phone itself.

---

## 10. Permissions and why

| Permission | Used for |
|---|---|
| CALL_PHONE | Placing calls |
| READ_CALL_LOG / WRITE_CALL_LOG | Recent list, the most recent number, deleting history |
| READ_CONTACTS / WRITE_CONTACTS | Contacts, detail screen, editing |
| READ_PHONE_STATE, READ_PHONE_NUMBERS (Android 13+) | Finding SIMs and their numbers |
| RECORD_AUDIO | Call recording (microphone source) |
| FOREGROUND_SERVICE, FOREGROUND_SERVICE_MICROPHONE | Recording in the background |
| POST_NOTIFICATIONS (Android 13+) | Call and recording notifications |
| USE_FULL_SCREEN_INTENT, SYSTEM_ALERT_WINDOW | Call alert on the lock screen and over other apps |
| MANAGE_EXTERNAL_STORAGE (Android 11+) | Writing to `AnyApps/AnyPhone` |
| WAKE_LOCK, VIBRATE | Screen during calls, vibration patterns |

Nothing is uploaded.

---

## 11. Compatibility (Android 6 and newer)

Each version-specific call sits behind a `Build.VERSION.SDK_INT` check: the default-app request (`RoleManager` on
Android 10+, `ACTION_CHANGE_DEFAULT_DIALER` before), notification channels (Android 8+), lock-screen flags, the
foreground-service start, and the permissions requested. Adaptive icons need Android 8, so Android 6–7 may show a default icon.
The wider scroll slider needs Android 10. The code was checked by reading and by the GitHub build (compile only); it has not
been run on a phone.

---

## 12. Code map

| File | Purpose |
|---|---|
| `App.kt` | App start-up and shared app instance |
| `MainActivity.kt` | Main screen: tabs, lists, letter bar wiring, scroll bars, default-app prompt |
| `KeypadPanel.kt` | Dial pad: number box, matches, the three-button call row |
| `SettingsActivity.kt` | Settings: keypad, sources, SIM cards, recording, vibration, blocking |
| `SetupActivity.kt` | Setup checklist with the restricted-settings instruction |
| `InCallActivity.kt` | Call screen and post-call screen |
| `CallService.kt` | In-call service: blocks calls, starts vibration and recording |
| `CallStore.kt` | Shared call state |
| `CallRecorder.kt` | Recording decisions, file names, `RecordService` |
| `CallNotifier.kt` | Call notifications and `CallActionReceiver` |
| `CallPlacer.kt` | Placing calls |
| `CallLogRepo.kt` | Reads call history, builds lots, day headings and blocked marks |
| `ContactsRepo.kt` | Contacts, sources (including empty ones), search cache |
| `ContactDetail.kt` | Contact detail screen |
| `RecentDetail.kt` | Call detail screen (history of a lot, block / unblock) |
| `Blocklist.kt` / `BlockedActivity.kt` | Block rules, number matching, and the list screen |
| `Backup.kt` | Backup and merge-restore of contacts (.vcf) and call history (.json) |
| `Vibes.kt` | Vibration patterns, preview and stop |
| `CallNotes.kt` | Notes after a call |
| `Sims.kt` | SIM detection, labels, number memory, the phone's SIM colour |
| `Storage.kt` | Recording and app folders |
| `Prefs.kt` | All saved settings and the SIM colour palette |
| `Models.kt` | Data shapes: phone number, contact, call lot, call leg, day heading |
| `Theme.kt`, `Icons.kt`, `Widgets.kt`, `Dialogs.kt`, `Util.kt` | Colours, icons, shared views, dialogs, formatting and search |

Every Kotlin file starts with a header (WHAT, WHY, TAGS) and a `USES` line. Choices made in the code are marked `DECISION:`
with the reason.

---

## 13. Comment tags

| Tag | Meaning |
|---|---|
| `[OWNER]` | A decision made by the owner |
| `[COMMON]` | Normal phone-app behaviour |
| `[PROPOSED]` | Recommended but not yet confirmed by the owner |
| `[ANDROID-LIMIT]` | An Android rule the app cannot change |
| `DECISION:` | A choice made in the code, with the reason |

To list every line with a tag: `sh tools/list-tags.sh owner`

---

## 14. Decided, not built yet

- **Groups:** kept only inside AnyPhone, not in Android's contact groups.
- **Contact editor:** AnyPhone's own editor showing all fields (first and last name, several numbers with types, email,
  address, job title, birthday, notes, photo). Saving offers a menu of every possible location (Phone, SIM, Google, ...).

## 15. Open

- Connected and missed icons in the Recent subtab bar.
- SIM badges on contacts.
- After-call screen: the manifest setting that could remove it was changed; it needs a real-phone test.
- Not tested on a phone: expect small runtime issues on first use.

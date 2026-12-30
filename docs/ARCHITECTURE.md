# Architecture

How the app's code is organised, and the rules every change follows.

## Layers

```
ui (Compose screens + view models)
   │  reads state, sends actions
   ▼
data/repository  ──►  domain (plain Kotlin business rules)
   │
   ▼
data/local (Room entities and DAOs)  ◄──  data/backup (backup file, restore, Drive)
```

- **Screens** show state and pass taps to their view model. They hold no business rules.
- **View models** combine repository flows into one UI state and launch repository calls.
- **Repositories** own every write. Each change is one database transaction and writes an audit
  log row. They call the domain rules to check input before saving.
- **Domain** code is plain Kotlin with no Android dependencies, so all business rules (wages,
  balances, clearing, search, backup checks) are unit tested directly.

## Packages

Everything lives under `app/src/main/java/com/akshat/staffregister/`.

The app is shown as *Munim G*, but its identifiers keep the original name *Staff Register*:
the application id `com.akshat.staffregister`, the database file `staff_register.db`, the
backup's `"app": "staff-register"` field and the `staff-register-backup-*.json` file names.
Changing any of them would make an update install as a different app, or make existing
backups (local and on Drive) unrecognised, so they stay as they are.

| Package | Contents |
|---|---|
| `core` | Dates (`YYYY-MM-DD` strings), money (paise formatting and parsing), and `TodayClock`, the app-wide "today" that moves on at midnight and whenever the app comes back to the screen. |
| `domain` | Business rules: wage calculation, attendance cycles, balances, oldest-first clearing, register rules, catalogue search, bill maths and layout, the receipt printer's ESC/POS commands, PIN and reminder logic, Drive retention. |
| `domain/model` | Enums and small types shared by the rules (attendance status, ledger and register entry types, pricing units, payment modes). |
| `data/local` | Room database, entities and DAOs. |
| `data/repository` | Repositories for employees, attendance, the staff ledger, the register, the item catalogue and bills. |
| `data/billing` | The unfinished cart, kept in app preferences so it survives the app being closed; shop details, printer and bill-image settings. |
| `print` | Drawing a bill as a picture, saving it in the gallery, and sending it to a Bluetooth receipt printer. |
| `data/backup` | Backup snapshot, JSON codec, validator, restore, and the Drive backup manager. |
| `sync` | Google sign-in, Drive REST calls and the background backup worker. |
| `security` | The optional app lock: one PIN for the whole app, kept as a salted hash; pauses that grow after 5 wrong tries (30 s, 1 min, 5 min, then 15 min) and are saved so a restart does not reset them; locking again after the owner's chosen time away (immediately by default, or 1, 5 or 15 minutes), but not when the app itself opened the share sheet, the file picker or Google sign-in; and optional fingerprint or face unlock (`ui/security/Biometrics.kt`, `BIOMETRIC_WEAK`). The lock screen (`AppLock`) is a full-screen window over everything, so the app underneath keeps any half-typed form. |
| `notifications` | Attendance reminders (times set by the owner), the weekly backup reminder (fixed at 8:30 PM, only when there has been no backup for 7 days), the carry-over reminder (at the owner's time, only when entries are waiting), and rescheduling them after a reboot. |
| `ui/...` | One package per area: `attendance`, `ledger`, `register`, `billing`, `settings`, `security`, `splash`; plus `common` (shared components), `navigation` and `theme`. |

The app is wired by hand in `AppContainer` (no dependency injection framework), created once in
`StaffApp`.

## Look and motion

- **Theme** (`ui/theme/StaffTheme.kt`): one red, cream and gold palette for light and dark, read
  by screens through `MaterialTheme` and `LocalLedgerColors`. Titles and money use the bundled
  Fraunces font (`MoneyStyle`, with equal-width figures); everything else uses the bundled Inter.
- **Shared pieces** (`ui/common`): screens use the wrappers in `Controls.kt` instead of Material's
  buttons, chips and top bars, so every label stays on one line and every button reacts to a press.
  `Ledger.kt` holds the section heading, the ruled line between rows and the glow on a new row.
- **Fitting any phone** (`Fit.kt`). Words and amounts that might not fit use `FitText` and
  `MoneyText`, which shrink to the room they have instead of being cut off (the smallest size is
  set as drawn, because Android 14+ scales small sp sizes up more under a large font setting).
  `maxWidthFraction` keeps an amount from crowding out the name beside it. Pop-up buttons go in
  `DialogButtons`, which stacks them at full width, the main one on top, when one row is too
  narrow. Cards with two totals stack them when side by side would make them too small
  (`amountsFit`). Every alert uses `LedgerAlertDialog`, the app's own card, instead of Material's.
- **Slides for places, page turns for dates** (`Motion.kt`). Moving to another lateral or tab
  slides; moving to another day or month turns the page.
  - Laterals: the navigation host only holds the old screen in place (`HoldPage`). Each lateral's
    `lateralBody()` slides itself in or out, and its header and bottom bar cross-fade
    (`lateralChrome()`).
  - Tabs are `HorizontalPager`s that keep every page built. The gold underline in `LateralTopBar`
    follows the pager's position. Attendance's two tabs live in one screen, `AttendanceLateral`.
  - Days and months: `AnimatedContent` with `turnDays` / `turnPages`, while the new page draws the
    turn with `turningPage`.
- **Pop-ups** (`GrowInDialog`) grow from the button that opened them, with the system's own dialog
  animation turned off. Fields that open the keyboard first wait for `awaitDialogsOpen()`, so the
  keyboard never moves a pop-up mid-growth.
- **Smoothness:** movements wait out the slow first frame of a new page, and animation values are
  read while drawing (in `graphicsLayer` or `drawWithContent`), not while composing, so a running
  animation does not rebuild the screen. The `preview` build type (release settings, debug
  signing) shows the real speed on a device: `./gradlew :app:installPreview`.
- **Remove animations:** Compose animations follow the phone's setting on their own; timed
  sequences (the startup and the bill roll-out) check `rememberAnimationsOn()` and jump to their
  last frame when animations are off.

## Data rules

- **Money** is stored as whole paise in `Long` fields. Signed amounts carry their direction (for
  example, money owed is positive and payments are negative), so a balance is a plain sum.
- **Dates** are local `YYYY-MM-DD` strings; timestamps are separate `Long` millisecond fields.
- **Derived, not stored:** balances, totals, clearing marks and overdue flags are calculated from
  entries every time.
- **Waiting, settled or in the register:** a new entry waits on the Daily Panna. The owner settles
  it (struck out, never in the register) or carries it over, after a fingerprint, face or screen
  lock check (`rememberOwnerCheck`). Balances, history and overdue marks count carried-over entries
  only. Only a credit sale, or a credit or part paid bill as a whole, can be settled after it is
  written; a payment goes with the sale it was for, up to its amount (`CarryOverRules`), so no
  money disappears from an account.
- **Copies on documents:** anything that a later record must not change (for example an item's
  name and price on a bill) is copied into that record.
- **Exact quantities:** bill quantities are whole thousandths (grams, millilitres, or 1/1000 of a
  piece), and every rounding is half-up in whole paise.
- **Linked records move together:** a credit bill and the register entries it makes are written
  in one transaction, changed together when the bill is edited, and removed together when the
  bill is cancelled. Entries made by another
  record (wage credits from attendance, register entries from bills) are read-only where they
  are shown and change only through the record that made them.

### Part-paid bills
A ₹450 bill paid ₹200 at checkout keeps the ₹200 and its payment method on the bill.
One ₹250 credit sale waits on the Daily Panna. Only carry-over posts it to Main or Local.
The checkout payment counts once in Money In, without clearing an older debt. Settling the
remaining ₹250 the same day brings Money In to ₹450. Editing updates the same sale and
preserves its carry-over state. Cancellation removes the sale and excludes the checkout payment.

### Settlement time in Bills
The daily list and search use the same Room query in `Daos.kt`. An active bill shows
**Settled** only while its linked credit sale has `settledToday` set. The latest
`SETTLED` audit event for that entry supplies the local date and time. If the event is missing,
show just the label. The bill date and last edit time do not establish when it was settled.

Undo hides the line and keeps the audit history. Settling again uses the newest event.
An item edit preserves the timestamp. Cancellation removes the linked sale. Carry-over alone
does not indicate payment. The original payment label, saved image and reprint stay as issued.

## Database versions

Schemas are exported to `app/schemas/`. Each upgrade runs as a
Room automatic migration. Each one is tested by building a real database of the older version
from its exported schema, filling it with records, and opening it with the current app.

| Version | Adds |
|---|---|
| 1 | Employees, wage rates, attendance, staff ledger, audit log |
| 2 | Parties (customers and suppliers) and register entries |
| 3 | Links between a customer and a supplier who are the same person; paired entries |
| 4 | Item categories and items (the price list) |
| 5 | Bills and bill lines |
| 6 | The bill a register entry came from (credit and part-paid bills) |
| 7 | The time a bill was last edited |
| 8 | Whether a register entry has been carried over from the Daily Panna |
| 9 | Consolidates a part-paid bill’s sale and checkout payment into one sale for the outstanding amount |

## Backup format

A backup is one JSON file with a format version and record counts for every table.

| Format | Holds |
|---|---|
| 1 | Attendance and the staff ledger |
| 2 | Adds the register |
| 3 | Adds the item catalogue |
| 4 | Adds bills |
| 5 | Register entries carry the bill they came from |
| 6 | Bills carry the time they were last edited |
| 7 | Register entries say whether they have been carried over |
| 8 | One linked sale for the unpaid amount. Formats 5–7 validate the original pair before conversion. |

Older formats always restore. A file only replaces the parts it holds: restoring an older file
leaves the newer parts on the phone (and their audit rows) as they are. Every file is validated
before anything is changed, and a safety copy of the current data is saved first; if it cannot
be saved, the restore stops before anything changes (`SafetyCopyException`).

- **Restores run outside the screen.** `RestoreRunner` runs a restore in the app's own coroutine
  scope (`AppContainer.appScope`), so leaving Settings never cancels one, and keeps the result until
  Settings shows it. Only one restore runs at a time.
- **"Back up now" counts only when the file goes somewhere.** The share sheet is opened with a
  callback (`BackupSharedReceiver`); the backup time is recorded only when an app is picked, so
  backing out leaves the weekly reminder as it was.
- **Drive runs never overlap.** `DriveBackupManager` runs one backup at a time, and once an upload
  has started it finishes, even if a newer change replaces the waiting job.
- **Android's own backup.** Android Auto Backup is on, but leaves out the PIN (`security.xml`),
  the Drive state, the safety copies, the debug printer's output and WorkManager's database
  (`res/xml/data_extraction_rules.xml` for Android 12+, `backup_rules.xml` for older versions).

## Testing

- **Unit tests** (`app/src/test`) cover the domain rules, the backup codec and validator, and the
  wording shown before and after a restore.
- **Device tests** (`app/src/androidTest`) run repositories, migrations and backup/restore against
  a real Room database on an emulator or phone.
- New screens are also checked by hand on an emulator before a phase is finished.

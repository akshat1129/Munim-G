# Munim G

An offline-first Android app that helps a small shop replace its paper books.
It is built around how the shop already works on paper, so nothing has to be relearned,
and it adds only what the shop actually needs.

The name comes from the *munim*, the accountant of a traditional trading house, who kept the
books, paid the staff and wrote the bills. The app was first called *Staff Register*, when it
only did attendance. Its package name, database file and backup file names keep that old name,
so existing installs and backups carry over unchanged.

## The idea

A small shop usually keeps several paper records side by side: who came to work and what they
are owed, which customers and suppliers owe money or are owed money, the day's larger
transactions, and a price list in someone's head. This app brings those records into one place on
one phone, keeps every number worked out from the underlying entries, and keeps the data safe
with backups.

The app has three parts, called *laterals*, each a tab in the bottom bar:

| Lateral | What it does |
|---|---|
| **Attendance** | Daily attendance for staff in two halves of the day, daily wage rates that can change over time, and a running wage ledger per person (wages earned, payments and advances). |
| **Register** | The day's page of larger transactions (the Daily Panna), and two account books of customers and suppliers. Sales settled the same day are struck out on the page; the owner carries the rest over to the books at the end of the day, with a fingerprint. Balances are always derived from entries; bulk payments clear the oldest bills first, with the same marks the paper register uses. The books' totals can be masked with one tap while customers are at the counter. One screen lists every customer and supplier of both books, archived ones included, to edit or archive. |
| **Billing** | A price list of items (loose items by weight or volume, packed items by count), with categories and search; a quick cart that takes a weight or a rupee amount, discounts and round-off; numbered bills paid by cash or UPI, or given fully or partly on credit to a saved customer (only the unpaid amount goes on the Daily Panna as one sale and enters the customer's account after carry-over); a bill from the last 7 days can be edited in place, keeping its number and marked as edited, with its register entries following; for a cash bill, the cash handed over can be typed in to see the change to return; a searchable bill history showing the original payment method and the date and time of settlement on the Daily Panna; each bill printed on a Bluetooth receipt printer, saved as a picture in the phone's gallery, and shareable. |

## Screenshots

The look is modelled on a traditional red cloth-bound account book (*bahi khata*): ledger red,
cream paper and gold rules. The names and amounts below are made-up test data.

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/startup.png" width="200" alt="Startup: a red ledger tied with a thread"><br><sub>Startup</sub></td>
    <td align="center"><img src="docs/screenshots/attendance.png" width="200" alt="Attendance: today's two halves for each employee"><br><sub>Attendance</sub></td>
    <td align="center"><img src="docs/screenshots/staff-ledger.png" width="200" alt="Staff ledger: what each employee is owed"><br><sub>Staff ledger</sub></td>
    <td align="center"><img src="docs/screenshots/daily-panna.png" width="200" alt="Daily Panna: the day's entries with money in and out"><br><sub>Daily Panna (the day's page)</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/register.png" width="200" alt="Register: customers and suppliers with their balances"><br><sub>Register</sub></td>
    <td align="center"><img src="docs/screenshots/new-bill.png" width="200" alt="Billing: a cart with two items"><br><sub>New bill</sub></td>
    <td align="center"><img src="docs/screenshots/dark-daily-panna.png" width="200" alt="Daily Panna in the dark theme"><br><sub>Dark theme: Daily Panna</sub></td>
    <td align="center"><img src="docs/screenshots/dark-new-bill.png" width="200" alt="New bill in the dark theme"><br><sub>Dark theme: New bill</sub></td>
  </tr>
</table>

## Principles

- **Offline first.** Everything works without internet. The only thing that goes online is an
  optional backup to the owner's own Google Drive, in an area only this app can see.
- **Paper habits first.** Screens follow the shop's existing routine. Features the shop does not
  already use on paper are left out unless asked for.
- **Money is exact.** Amounts are whole paise (`Long`); there is no floating-point money anywhere.
- **Nothing is stored twice.** Balances, totals and clearing marks are calculated from entries,
  never kept as the only copy.
- **Data survives updates.** Every database change is an additive Room migration, tested against a
  real older database. There is no destructive fallback.
- **Every change is recorded.** Adds, edits, deletes and archives are written to an audit log.
- **Backups are checked.** Backup files are validated before anything is restored, older backup
  formats still restore, and a safety copy is taken before a restore. If the safety copy cannot be
  saved, nothing is restored.

## Tech stack

- Kotlin, Jetpack Compose (Material 3), Navigation Compose
- Room (SQLite) with exported schemas and automatic migrations
- MVVM: view models over plain-Kotlin domain rules and repositories
- WorkManager for background backup; optional Google Drive (`drive.appdata`) backup
- JUnit unit tests and instrumented (device) tests
- Android 8.0 (API 26) and newer

## Repository layout

```
.
├── app/
│   ├── schemas/          Room database schemas, one JSON file per version (used by migration tests)
│   └── src/
│       ├── main/         App source (see docs/ARCHITECTURE.md for the package layout)
│       ├── test/         Unit tests: business rules, backup format and validation
│       └── androidTest/  Device tests: repositories, migrations, backup and restore on a real database
├── docs/
│   ├── ARCHITECTURE.md   How the code is organised and the rules it follows
│   ├── licenses/         Licences of the bundled fonts (SIL Open Font License)
│   └── screenshots/      The pictures shown above
├── gradle/               Version catalogue and Gradle wrapper
└── build.gradle.kts, settings.gradle.kts
```

## Building and testing

Open the project in Android Studio, or use the Gradle wrapper:

```bash
./gradlew :app:assembleDebug              # build a debug APK
./gradlew :app:testDebugUnitTest          # unit tests
```

Device tests use **Munim G Tests** (the `phoneQa` build), with separate app storage. On Windows,
connect the authorised RMX1833 by USB, unlock it, and use the serial from `adb devices -l`.
Replace `PHONE_SERIAL` below with that serial. Set `JAVA_HOME` to Android Studio's JBR and `ANDROID_HOME` to the local Android SDK.

```powershell
.\tools\phone-tests.ps1 -Serial PHONE_SERIAL                   # unit tests + full phone suite
.\tools\phone-tests.ps1 -Serial PHONE_SERIAL -CartOnly         # build and check the cart
.\tools\phone-tests.ps1 -Serial PHONE_SERIAL -CartOnly -Rerun  # same installed QA build, no rebuild
```

The runner targets only the named phone, verifies both APK identifiers and the instrumentation
target, and preserves the regular debug installation. Keep sample data in the test app.
For the next UI flow, follow `CartDeleteTest`: open the screen directly with known test data,
find controls by name, perform gestures relative to the row, and assert visible and saved state.
Use screenshots for visual review or unexpected failures. On Android 8–9 the receipt tests use
the test app’s own Pictures directory. Shared gallery permission still needs a separate manual check.

Google Drive backup needs a Google Cloud OAuth client for the app's package name and signing key
before sign-in works; everything else runs without it.

## Status

The app is built in small phases, each with its own tests:

- **Done:** Attendance and staff wage ledger; Register (the Daily Panna, account books, settlements);
  optional app lock (PIN) and Drive backup; the Billing price list; bills paid by cash, UPI or on
  credit, with credit bills linked to the Register; receipt printing and bill images; editing a
  recent bill; masking the register totals; a visual refresh of the whole app in the style of a
  traditional red cloth-bound account book (*bahi khata*), with a new startup animation; a
  hardening pass: PIN pauses that grow with each wrong try and survive a restart, fingerprint or
  face unlock, a backup
  counted only once it is actually saved or sent, restores that finish even if the owner leaves
  Settings, and screens that move on to the new day at midnight; the PIN turned into a lock for
  the whole app, locking again immediately or after 1, 5 or 15 minutes away; a list of all
  customers and suppliers; the change to return on cash bills; the weekly backup reminder fixed
  at 8:30 PM; settling entries on the Daily Panna and carrying the rest over to the register with
  a fingerprint, with a reminder at a time the owner chooses.

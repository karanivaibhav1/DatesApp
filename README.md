# DatesApp

A small personal Android app for remembering birthdays, anniversaries and remembrance days. It works offline and keeps its data on the phone.

## Features

- Daily notification at a configurable time (default **00:10**), only on days that have an entry
- Feb 29 entries notify on Feb 28 in non-leap years with an advance-reminder note
- Death anniversaries listed separately as remembrances
- Add, edit, delete and search entries, with upcoming dates first
- "Needs review" flag for entries you are unsure about
- Import from an `.ics` calendar file
- Back up to and restore from a `.json` file (for example, on Google Drive)
- Choose a distinct notification sound

## Requirements

- Android 13 (API 33) or later
- IntelliJ IDEA with the Android plugin, or Android Studio
- Android SDK 36
- JDK 17 or 21 as the Gradle JDK (Gradle 8.13 cannot run on JDK 26)

## Build and install

1. Clone the repository:
   ```
   git clone https://github.com/karanivaibhav1/DatesApp.git
   ```
2. Open the folder that contains `settings.gradle.kts` in your IDE and let Gradle sync.
3. On the phone, enable **Developer options**, then **USB debugging**.
4. Connect the phone by USB, select it in the IDE and press **Run**.
5. Allow notifications when the app asks.

## Using the app

| Button            | What it does                                                         |
|-------------------|----------------------------------------------------------------------|
| Add               | Creates a new entry                                                  |
| Import            | Adds entries from an `.ics` file made for this app                   |
| Back up           | Saves all entries to a `.json` file                                  |
| Restore           | Replaces all entries with those in a backup                          |
| Test notification | Shows today's notification now (or a message if there are no dates) |
| Time              | Sets the daily notification time                                     |
| Sound             | Opens the notification settings                                      |

Tap an entry to edit or delete it.

**Moving to a new phone:** back up on the old phone, install the app on the new one, then tap **Restore**.

## Notification time

Tap **Time** to choose when the daily notification fires (default **00:10**). Changing the time saves it on the device and reschedules the alarm immediately. If the phone uses Bedtime or Do Not Disturb mode at night, the notification may arrive silently.

## Importing from `.ics`

Each event in the `.ics` file should be a `VEVENT` block with:

- `DTSTART;VALUE=DATE:YYYYMMDD` — date of the event (only month and day are used for recurring reminders)
- `SUMMARY:<Type>: <Name>` — where `<Type>` is one of `Birthday`, `Anniversary`, `Remembrance`, or `Occasion` (defaults to `Occasion` if unrecognized)
- `DESCRIPTION:<text ending with 4-digit year>` *(optional)* — original year, if known

Example:

```ics
BEGIN:VEVENT
DTSTART;VALUE=DATE:20260514
SUMMARY:Birthday: Jane Doe
DESCRIPTION:Born 1990
END:VEVENT
```

## Running unit tests

The Gradle wrapper (`gradlew` / `gradlew.bat`) is included at the repository root. Make sure `JAVA_HOME` points to JDK 17–23 (Gradle 8.13 cannot run on JDK 26).

Run all unit tests (debug and release variants):

- macOS / Linux / Git Bash:
  ```bash
  ./gradlew clean test
  ```
- Windows PowerShell / CMD:
  ```powershell
  .\gradlew.bat clean test
  ```

Generate the JaCoCo coverage report (XML and HTML under `app/build/reports/jacoco/jacocoTestReport/`):

```bash
./gradlew :app:jacocoTestReport
```

## Privacy

Do not commit imported calendar files or backups. They contain other people's names and dates.
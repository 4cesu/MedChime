# MedChime: plan

The single source of truth for this app. If code and this file disagree, this file wins.
To change a decision, edit this file first, then the code.

Status: **version 1.0.0 built and released.** Checked on emulators only, so the real-phone test in Phase 7 is still open. Written 2026-12-24.

## 1. What it is

An Android app that reminds people to take their medicine on time and shows what was taken or missed.

**Main loop:** alarm rings → see the pill photo and dose → tap **Taken** → alarm stops, history and stock update.

**Promise:** unlimited medicines, no ads, no account, and an alarm that does not give up after one beep.

## 2. Decisions

"Chosen" = the user picked it. "Proposed" = a default the user can still change.

| Topic | Decision | State |
|---|---|---|
| Name | MedChime | Chosen |
| Icon | Heart made of two capsules, white on red (`design/icon.svg`) | Chosen |
| Audience | Anyone with daily medicines | Chosen |
| Look | Style B, "Now line" (`design/mockups/styles.html`) | Chosen |
| Separate from HydroPal | Yes, its own app | Chosen |
| Extras | Double-dose guard, pill photo on alarm, doctor report PDF, family profiles | Chosen |
| Repo | Public, `4cesu/MedChime` | Chosen |
| Always free | Unlimited medicines, no ads, no account | Proposed |
| Data | On the device only | Proposed |
| Release | APK on GitHub Releases, updates inside the app | Proposed |
| App ID | `com.medchime.app`. Cannot change after the first release | Proposed |
| Android version | 8.0 (API 26) and up, phones and tablets | Proposed |
| Language | English | Proposed |

## 3. Why it is better than Medisafe

| Reported problem | MedChime |
|---|---|
| Free version removed outside the US, 2-medicine limit reported | Unlimited medicines, free |
| Ads disclosed on its Play listing | No ads |
| A reviewer missed medicine because alarms were silent | Alarm channel, repeats until answered, and a built-in alarm check |
| Complaints of nagging after a dose was logged | Answering anywhere stops every reminder for that dose |

These are individual reviews and reports, not proof of how common each problem is.

## 4. Features in version 1

### 4.1 Medicines
- Name, strength, form, amount per dose, optional photo, note ("with food") and colour.
- Schedules: times each day, chosen weekdays, every X days, or **only when needed**.
- Start date and optional end date. Pause and resume. Archive keeps the history.
- Editing a schedule changes future doses only, never past records.

### 4.2 Alarms
1. Rings at the exact time, also when the phone is idle, using the alarm volume.
2. Shows profile, medicine, amount and photo, with **Taken**, **Snooze** and **Skip**.
3. Locked phone: full screen. Phone in use: a banner that stays.
4. Not answered: rings for 1 minute, then again every 5 minutes, up to 6 times. After that, a silent
   "missed" notice stays. Both numbers can be changed.
5. Medicines due at the same time for one person share one alarm, with **Take all** or one by one.
6. Set again after a restart, app update, clock change or time zone change. After a restart, before the first
   unlock, the medicines are still encrypted. MedChime then rings without names: "Medicine may be due".
7. Doses missed while the phone was off are shown when it starts. They are never marked as taken.
- **Alarm check** screen: tests notifications, full-screen access, volume and battery limits, explains
  each fix, and can ring a test alarm.
- Setting to hide medicine names on the lock screen.
- Time zones: doses follow local clock time. The app says so when the zone changes.

### 4.3 Double-dose guard
- A dose that is already answered cannot be marked taken again by accident.
- The user can enter a minimum gap and a daily maximum from the label or doctor.
- Logging too soon or over that maximum shows when the last dose was taken and asks again.
- It warns and never blocks, because the user may be correcting a record.
- The app never invents a gap or maximum. If none was entered, it says so.

### 4.4 Today
- Doses in time order: due, taken, missed, skipped. The next dose stands out.
- Every action has **Undo**. The time taken can be corrected.

### 4.5 Family profiles
- Name and colour per person. One phone rings for everyone, and the alarm always shows whose dose it is.
- Today shows everyone or one person. Medicines, history and reports never mix.
- Deleting a profile asks first and lists what will be lost.

### 4.6 History and doctor report
- Calendar and list per person. Missed days are shown plainly, without blame.
- PDF: medicine list, date range, taken, missed and skipped counts, and notes. Made on the device and
  shared only when the user chooses.

### 4.7 Refills
- Optional stock count. **Taken** lowers it, **Undo** restores it.
- Warns when a chosen number of days is left. As-needed medicines warn by count.

### 4.8 Backup, settings, updates
- One backup file with all data and photos. Restore checks everything first and is all or nothing.
  The file is not encrypted, and the app says so.
- Theme, alarm sound, repeat rules, lock screen privacy, delete all data.
- In-app updates from GitHub, reusing HydroPal's checked update code.

## 5. Safety rules

- The app reminds. It does not diagnose, suggest doses or check drug interactions.
- For a missed dose it says: "Check the leaflet or ask your doctor or pharmacist." It never says to take
  extra or double up.
- Unclear state is shown as "not confirmed", never as "taken".
- Shown during setup: do not rely on this app alone for medicine where one missed dose is dangerous.

## 6. Not in version 1

HydroPal link, accounts, cloud sync, remote caregiver alerts, drug database, interaction checks, barcode
scanning, smartwatch, home screen widget, iOS, Play Store release.

**First idea after version 1:** tapping **Taken** can offer to log a glass of water in HydroPal.

## 7. How it is built

Same tools as HydroPal, already on this PC. Its backup, update and chart code can be adapted.

| Part | Choice |
|---|---|
| Language and screens | Kotlin, Jetpack Compose, Material 3 |
| Storage | Room for records, DataStore for settings, photos in private app storage |
| Alarms | `AlarmManager.setAlarmClock`, which Android does not delay |
| PDF | Android's built-in `PdfDocument` |
| Photos | System photo picker and camera app, so no gallery permission |
| Tests | JUnit, Robolectric, Compose UI tests |

**Data**

| Table | Holds |
|---|---|
| `profile` | name, colour |
| `medicine` | profile, name, strength, form, photo, note, stock, minimum gap, daily maximum, times, day pattern, amount, start, end |
| `dose` | medicine, planned time, status, time answered, and a copy of name and amount |

- `dose` copies the name and amount, so later edits do not rewrite history.
- The app and the alarm save through the same function, so a dose cannot be counted twice.
- Database upgrades use tested migrations. Never wipe data on update.

**Permissions:** notifications, exact alarms, full-screen alarm, vibrate, stay awake while ringing, run after
restart, foreground service, battery exemption (asked in the alarm check), internet and install updates (both
only for updates).
- **The sound comes from a foreground service (`RingService`), never from the notification.** Android cuts a
  notification's sound when a full-screen alarm opens over the lock screen. This was seen in testing: the alarm
  looked right and was silent.
- `schedule` became part of `medicine`: one medicine has one schedule.
- Exact alarms: `USE_EXACT_ALARM` on Android 13 and up, `SCHEDULE_EXACT_ALARM` on Android 12.
- Google Play limits exact-alarm and full-screen permissions to certain app types. Check the policy
  before any Play release.
- Full-screen access can be switched off by the user. The alarm must still work as a banner.

## 8. Phases

Work in order. A phase is finished only when its "Done when" is true.

- [x] **Phase 0: Plan and repo.** *Done when:* the user approves this plan and the icon.
- [x] **Phase 1: Look.** Phone-sized mock-ups of Today, Alarm, Add medicine, History and Profiles.
      *Done when:* the user approves, and colours, fonts and spacing are in `design/DESIGN.md`.
- [x] **Phase 2: Rules and data.** Schedules, dose status, double-dose guard, stock, profiles. Tests first.
      *Done when:* tests pass, including midnight, clock changes, time zones and edited schedules.
- [x] **Phase 3: Alarms.** Built early because it is the riskiest part.
      *Done when:* alarms ring on time with the app closed, phone idle, locked and after a restart, and
      repeat until answered.
- [x] **Phase 4: Main screens.** Setup, Today, medicines, photos, profiles, alarm check.
      *Done when:* a new user can add a medicine and answer its alarm without help.
- [x] **Phase 5: History, refills, PDF.** *Done when:* the PDF matches the records exactly.
- [x] **Phase 6: Backup, settings, updates.** *Done when:* a backup restores exactly after a reinstall, and
      an update keeps all data and alarms.
- [ ] **Phase 7: Polish and release.** Accessibility, dark mode, code and security review, a new signing key
      with backups, and several days of use on a real phone.
      Open: several days on a real phone, and a second copy of the signing key.
      *Done when:* no alarm was lost in the real-phone test, and the user approves `v1.0.0`.

## 9. Quality bar

- Tests before the rules they check. At least 80% coverage on rules, data and alarms.
- Checked on the oldest and newest supported Android, on phone and tablet. *Version 1.0.0 was run only on Android 17,
  at phone and tablet sizes. Android 8 to 16 is still open.*
- Tap targets at least 48 dp, readable contrast, works at 200% text size. Status never by colour alone.
- Medicine names never appear in logs. Real medicine data never goes in this public repo.

## 10. Sources

- [Choosing Therapy: medication apps](https://www.choosingtherapy.com/apps-for-medication-management/)
- [Medisafe reviews on Trustpilot](https://uk.trustpilot.com/review/medisafe.com)
- [Medisafe on Google Play](https://play.google.com/store/apps/details?id=com.medisafe.android.client)
- [Android: alarms](https://developer.android.com/develop/background-work/services/alarms)
- [Android: full-screen notification limits](https://source.android.com/docs/core/permissions/fsi-limits)

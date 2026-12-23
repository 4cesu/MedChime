<img src="design/icon.svg" width="112" alt="MedChime icon: a heart made of two capsules">

# MedChime

An Android medicine reminder that keeps ringing until you answer. Unlimited medicines, no ads, no account.
Made for phones and tablets.

**Status:** version 1.0.0 is out. [Download it here](https://github.com/4cesu/MedChime/releases/latest).
It is new and was tested on emulators, so keep your old reminder running next to it for the first days.

## What it does

- On-time alarms with Taken, Snooze and Skip, repeated until you answer
- Your own photo of the pill on the alarm
- A warning before you log a dose too soon or too often, using the limits you enter
- Profiles for family members
- History calendar, refill reminders and a PDF report for your doctor
- An alarm check that finds phone settings which could silence an alarm
- Backup file you can save and restore
- Updates inside the app

Full details: [plan.md](plan.md)

## Important

MedChime is a reminder tool. It does not give medical advice, suggest doses or check drug interactions.
Do not rely on it alone if missing one dose would be dangerous.

## Privacy

No account, no ads, no tracking. Your medicines stay on your device unless you share a report or save a backup
yourself. Backup files are not encrypted. The app only goes online to check GitHub for updates and download them.

## Install

Download the APK from [Releases](https://github.com/4cesu/MedChime/releases) and open it on your device.
Needs Android 8.0 or newer. Then open **Settings, Alarm check** and ring a test alarm.

Google Play Protect may warn that it has not seen this app before, because it does not come from the Play Store.
Later updates install from inside the app, in **Settings, Check for updates**.

## Build it yourself

Needs JDK 24 and the Android SDK (API 36). Set `ANDROID_HOME` to your SDK folder, then run:

```
./gradlew testDebugUnitTest assembleDebug
```

On Windows PowerShell, use `.\gradlew.bat` instead of `./gradlew`.

The Figtree font is used under the [SIL Open Font License](design/Figtree-OFL.txt).

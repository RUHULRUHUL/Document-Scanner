# Phase 1: Foundation and design system (25 Dec 2026)

Branch `feature/phase1-foundation`. Not committed. Waiting for approval before Phase 2.

## Done
- OCR source recovered. Bangla uses the ML Kit Devanagari model.
- Documents are kept in private app storage; old cache-based entries are moved on first start.
- Database upgrades no longer erase data; schema exported to `app/schemas/`.
- Delete asks first and removes the file. Rename works for private and Downloads files.
- No permission prompts at startup. CAMERA removed (Google's scanners do not need it). Notifications are asked once, after the first saved scan.
- Document names, paths and QR contents are no longer logged.
- Crashlytics library added. Notification channel fixed.
- Theme (system/light/dark), accent colors, wallpaper colors on Android 12+.
- English, Bangla, Arabic (right-to-left) with an in-app language picker.
- Design tokens for spacing, text, cards, buttons and dialogs.

## Tested on Infinix X6885 (Android 16)
- 7 OCR/unit tests plus 1 example test on the PC; OCR end-to-end (13) and storage (5) tests on the phone.
- Bangla sample accuracy: 97%.
- Upgrade over the installed 1.1.6 debug build: all 3 documents kept.
- Screens checked: home, settings, OCR language screen; Bangla, Arabic, dark mode.
- Release build compiles with R8 (not installed or run).

## Not yet checked by hand
- Saving a new camera scan, and the notification question that follows.
- Delete, rename and Clear Data through the screens.
- First-run onboarding, scan history screen, text result screen.
- Android 7 to 11 devices.
- Upgrade from the Play Store signed 1.1.6.

## Unfinished
- New design tokens are not yet applied to every older layout.
- Bangla and Arabic wording needs a native reader's review.
- Saved history descriptions stay in the language used when saved; QR history labels stay English.

## Before release
- Raise versionCode (still 6).
- Update the Play data safety form for Crashlytics.
- Documents are excluded from cloud backup (device-to-device transfer keeps them).

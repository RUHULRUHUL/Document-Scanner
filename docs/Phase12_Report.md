# Phase 12: User settings (26 Dec 2026)

Branch `feature/phase1-foundation`.

The Privacy group of the plan (app lock, hiding the app preview, ad consent, analytics switch) was skipped
on request. The privacy policy link that Settings already had is kept.

## Built
- Appearance: text size in four steps, on top of the phone's own size.
- Scanner: what the Scan button opens, look of new pages, saved image quality, name of new scans, automatic
  capture, automatic crop (app camera).
- Text and PDF: default reading languages, download and removal of translation languages, page size for PDF
  from pictures, compression level.
- Notifications: News and updates, and the phone permission. Both open Android's own screens, so the switch
  also works while the app is closed.
- Storage: space used, clear temporary files, how long the Trash keeps documents, backup and restore.
- New scans are now named "Scan 2026-12-26 14.30.pdf" instead of "PDF_" and a long number.

## Backup
- One zip file with documents, folders, tags, favourites, locks, Trash and editable pages.
- Not password protected. The screen lock is asked first when something is locked.
- Settings, signatures and scan history are not included.
- Restore only adds. A document with the same name, time and size is skipped.

## Tested
- PC: unit tests pass, lint has 0 errors, the release build compiles (not run).
- Infinix X6885: all 70 phone tests passed. After that run only text alignment in the settings rows and a lint
  annotation changed.
- Emulator (Android, Pixel 6): settings, backup and restore tests pass; one back swipe test failed there and
  passed on the Infinix. Backup and restore also tapped through by hand with an empty library.
- Screens looked at: English (phone), Bangla and Arabic at the largest text size (emulator).

## Not checked
- A backup of a real library through the screen, and restoring it on a second phone.
- Downloading and removing a translation language from Settings.
- A push message with "News and updates" switched off.
- Android 7 and 8, and a tablet.

## Limits
- Default look and automatic crop do not change what the Google document scanner itself does while scanning.
- Reading-language models belong to Google Play services and cannot be removed from the app.

## Still open from the plan
- Ad consent: Google requires a consent message before showing ads to people in the EEA, the UK and
  Switzerland. It should be settled before the release in Phase 14.

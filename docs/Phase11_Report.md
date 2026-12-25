# Phase 11: Sharing, printing and QR tools (26 Dec 2026)

Branch `feature/phase1-foundation`.

## Built
- One Share sheet for one or many documents: original file, PDF, pictures, text only, or a PDF with a password.
  Only the shared copy gets the password.
- Save a copy to Downloads or a chosen folder, for one or many documents.
- Rename several documents at once, numbered in the order shown, with a preview of the names.
- Print PDFs, pictures, text and Office files, with 1, 2, 4, 6 or 9 pages on each sheet.
- Create QR codes (link, text, Wi-Fi, contact, email, phone) and barcodes (Code 128, EAN-13, EAN-8, UPC-A,
  Code 39, ITF). The code is drawn while typing; the last digit of shop barcodes is added.
- Scanning reads barcodes as well as QR codes, and shows one main action: open link, copy Wi-Fi password, call,
  and so on.
- Scan history with filters and removal of single entries.
- Documents selection bar: Share, Save, Move, Delete, More.
- New library: ZXing core 3.5.3, used only to draw codes.

## Fixed
- After renaming several documents, one could be listed as "can no longer be opened". An older check of the
  files could finish last and replace the newer one. Any quick series of changes could have caused it.
- Crash found by the user after the phase was first reported: starting a back swipe, letting go and tapping a tab
  closed the app (a fault in Fragment 1.8.2, present before this phase). Fragment is now 1.8.9 and the animated
  back preview is off, because a second, rarer crash remained with the new version alone. Swiping back still works.
- Tapping Tools while the scan history is open goes back to Tools; the right tab stays highlighted.
- Password boxes no longer show their labels in typewriter letters.

## Tested
- PC: 62 unit tests and lint pass (0 lint errors). The release build compiles (not run).
- Infinix X6885 (Android 16): all 62 phone tests pass, 10 of them new. Six suites (16 tests, not the sharing
  ones) ran just before the last change, which only moved button icons.
- Each way of sharing hands over the right files. The password PDF rejects a wrong password.
- Copies arrive in Downloads and in a folder made with Android's own folder screen.
- Several pages per sheet: right order and place, also for turned pages.
- Created codes read back exactly, including Bangla and Arabic text.
- Screens looked at: English (dark), Bangla (light, create screen), Arabic (dark, history).

## Not checked
- A paper printer. The print screen opened with "Save as PDF" and showed the right preview at 4 pages per sheet;
  the print itself was not finished.
- Sending through real apps such as WhatsApp or Gmail. The tests check what is handed over, not the other app.
- Scanning a code with the camera, and reading the created codes with another phone. Created codes were read
  back by ZXing, the library that also draws them.
- Sharing and printing Office files on the phone; phones older than Android 10; a tablet.

## Limits
- With several pages per sheet, pages print as pictures (about 300 dpi). One page per sheet prints the PDF itself.
- Office files made into PDF keep their text and tables, not their full design.
- Sharing as pictures or text is limited to 100 pages.
- A Wi-Fi password from a scanned code is kept in the scan history on the phone until removed. The list hides it;
  opening the entry shows it.

# Phase 2: Home dashboard and navigation (25 Dec 2026)

Branch `feature/phase1-foundation`. Not committed. Waiting for approval before Phase 3.

## Done
- Bottom navigation: Home, Documents, Tools, Settings, with a central Scan button.
- Home: quick scan, import, OCR, QR, categories, storage used, latest 5 documents.
- Documents: all documents with PDF / Images / Text filters.
- Tools: Scan, Convert and Organize groups with search. Scan history moved here.
- Import of PDF, JPG and PNG through the system file picker.
- New three-page onboarding. The unfinished "smart card scanner" page is gone.
- Empty, loading and "cannot open" states. Press animation on tool cards.
- Banner moved to the top, away from the Scan button and tabs, with its space reserved.
- Options menus no longer crash the app when Android rebuilds them (for example on rotation).
- A QR scan now shows its result, from any screen.

## Not included
- No "Edit" group in Tools: there is no editing tool of our own yet (Phases 3, 8 and 10).

## Tested on Infinix X6885 (Android 16)
- All 19 device tests and 9 PC unit tests pass. Lint shows no errors. The release build compiles (not run).
- Home, Documents, Tools, Settings, scan history, onboarding.
- Bangla, and Arabic in dark mode. Tool search.
- Import, rename and delete of a test PDF.
- Scan button opens the scanner in one tap (no page was scanned).

## Not yet checked
- Saving a camera scan or captured image, and scanning a QR code.
- Screen rotation, reduced-motion setting, tablets, Android 7 to 11.

## Notes
- One entry for the test file (`zz_import_test.pdf`) remains in scan history on the test phone.
- Bangla and Arabic wording needs a native reader's review.

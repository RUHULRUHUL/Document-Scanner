# Phase 3: Scanner and page editor (25 Dec 2026)

Branch `feature/phase1-foundation`. Waiting for approval before Phase 4.

## Done
- The Scan button still uses the Google ML Kit scanner (up to 50 pages), then opens the app's own editor.
- Page grid: hold and drag to reorder, add pages, select several or all to rotate, filter, crop or delete.
- Single page: drag the four corners to crop, rotate, retake, replace from gallery, delete, previous and next.
- Filters with strength and live preview: Original, Auto, Magic Color, B&W, Grayscale, Lighten, Darken,
  High Contrast, Clarity.
- Brightness, contrast, sharpness and noise reduction. "Apply to all" copies the look to every page.
- The original page images are never changed. Each edit is stored at once, and a scan that was not saved
  is offered again the next time the app opens.
- Saving builds the PDF in the app. A saved scan can be reopened with "Edit" and saved again.
- English, Bangla and Arabic text. No ads on the editor screens. No new libraries.

## Tested on Infinix X6885 (Android 16)
- All 21 device tests pass (13 OCR, 5 storage, 2 editor, 1 basic) and 16 PC unit tests pass.
  Lint shows no errors. The release build compiles (not run).
- 50 pages in an automated test: edited, rotated, reordered, saved; the PDF has 50 pages in the new order.
- 50 pages on screen: opened, scrolled and saved (about 10 seconds with test images); the PDF has 50 pages.
- On screen with 3 pages: reorder by dragging, Magic Color, corner crop, bulk rotate, save, reopen,
  edit and save again (same document, no duplicate), delete (pages removed too).
- The Scan button opens the scanner.

## Not yet checked
- A real camera scan going into the editor, including Add pages and Retake. Test pages were placed
  on the phone directly; no page was photographed.
- Replace from gallery, deleting pages in the editor, bulk filter and bulk crop. Of the save questions, only Discard was tried.
- Dragging a page past the edge of the screen, screen rotation, tablets, Android 7 to 11.
- The editor in Arabic.

## Premium UI pass (whole app)
- Calmer colours for light and dark, white cards, larger text and touch areas.
- Home has one clear "Scan a document" card. Settings are grouped under Appearance, About and Your data.
- Editor toolbars show an icon with each label; unavailable actions look disabled.
- Scan history shows a document icon for documents, not a QR code, and tapping one opens the document.
  A deleted or renamed document shows a message instead.
- Dialog buttons were forced black and are now readable in dark mode.
- Checked on the phone in Bangla: Home, Documents, Tools, Settings, OCR, history (light); editor and main
  tabs (light and dark). Unit tests and the release build pass. The device tests were not rerun after this
  pass. Onboarding, text view, QR results, option sheets and Arabic were not looked at again.

## Things to know
- "Capture image" works as before and does not open the editor.
- Only scans saved from now on can be edited this way. Older and imported files behave as before.
- The copy in Downloads is made on the first save only. Later edits change the document inside the app.
- Page images are kept so that editing stays possible, which uses extra storage. They are removed with the
  document and are not included in cloud backup.
- Pages removed from a scan are erased for good when you save.

## Left on the test phone
- One test document, `PDF_1798182727845.pdf` (50 pages). It is safe to delete in the app.
- Test entries in scan history.

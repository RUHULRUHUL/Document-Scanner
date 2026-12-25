# Phase 4: Smart scan modes and cleanup (25 Dec 2026)

Branch `feature/phase1-foundation`. Phase 4 is **not finished**: see "Not done".

## Done
- Tools has a "Smart scan" group: Camera, ID card, Book, Test paper, Whiteboard, Slide or screen, Receipt,
  Business card, Old photo and Collage. Each one ends in the Phase 3 page editor.
- Own camera (CameraX) with automatic or manual capture and an outline around the page it finds. The camera
  permission is asked only here, with the reason. The Scan button falls back to it if the Google scanner
  cannot start.
- ID card: bank/national ID and driving licence (front and back) or passport, at real size on one A4 page.
- Book: one photo of an open book becomes a left and a right page.
- Collage: up to 9 gallery pictures on one A4 page.
- Cleanup filters: Clean paper (shadows and bleed-through), Remove colour pen, Whiteboard, Screen photo,
  Restore photo. An Erase brush for marks, with undo.

## Not done
- Flattening curved book pages.
- Removing handwriting written in black or pencil. Only coloured pen is removed.
- The plan's finishing test: "each mode passes a test set of real documents". Modes were tested on drawn
  pictures only. Please treat the cleanup filters as unproven until tried on real papers.

## Tested on Infinix X6885 (Android 16)
- 11 device tests pass (home screen, smart modes, 50-page editor, storage) and 23 PC unit tests pass.
  The OCR device tests were not rerun. The release build compiles (not run). Lint shows no errors.
- All native libraries, including CameraX, meet the 16 KB page rule.
- On screen: Tools, card chooser, permission message, camera, taking pictures, editor, Erase on a turned page.

## Found and fixed while testing
- The app crashed on opening (a setting was read too early). A test now opens the home screen.
- Automatic capture photographed one card several times. It now takes one picture per page, shows
  "Page captured" with a small preview and a sound, and waits until "Continue" is tapped. The button
  becomes active after two seconds. Not yet retried with a real card.
- Automatic capture took pictures of a bare desk. Detection now needs a clearly lighter page and a longer
  steady moment. This was not retried in front of the camera.

## Things to know
- Page finding works for light paper on a darker surface. Otherwise the whole picture is kept and the corners
  can be set by hand.
- "Remove colour pen" also removes coloured print, stamps and logos. The original stays; choose another filter.
- An erased patch can show faintly on shaded paper.
- Colour-pen and erase results should be checked before sharing important documents.

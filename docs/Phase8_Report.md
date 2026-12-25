# Phase 8: PDF toolkit (25 Dec 2026)

Branch `feature/phase1-foundation`.

## Done
- PDFs now open in a built-in viewer: swipe, pinch to zoom, page thumbnails, search with highlights,
  share, and "Open in another app".
- Tools tab, "PDF tools" (also in the viewer): merge, edit pages, compress, add or remove password,
  watermark, page numbers, file details, images to PDF.
- Edit pages: reorder, rotate, crop, duplicate, delete, extract, insert a PDF or picture, split.
- Images to PDF: page size, orientation and margins.
- Compress shows the size before and after, and saves only if you say so.
- Every tool saves a new copy; originals are not changed.
- Password-protected PDFs can now be imported; the password is asked when opening.
- Added the PdfBox-Android library (Apache 2.0, no native code, so no 16 KB page issue). Its files add
  up to about 9 MB before compression.

## Tested on Infinix X6885 (Android 16)
- Engine tests, results read back with Android's own PDF reader: join, turn, crop, repeat pages; search;
  add and remove a password; images to PDF; compress; watermark, numbers and details.
- Import and library tests, PC tests and lint pass. The release build compiles (not run).
- On screen with a temporary file: viewer, search highlight, page editor with a turned page, Tools cards.

## Not checked
- Opening the results in other PDF apps (the plan's "done when"): please try a few.
- The tool pop-ups, dragging pages, splitting, merging and inserting by hand.
- The password tools in the release build, where code is shrunk.
- Large PDFs, Bangla and Arabic wording, dark mode.

## Limits
- Search finds only real text. A scanned PDF without a text layer finds nothing.
- Documents that are locked or in Trash are not offered to the tools; open a locked one first and use
  the viewer's tools.
- Compress shrinks pictures inside the PDF; a text-only PDF will not get smaller.
- PDFs that forbid changes are not unlocked without their password.
- Merge and tools pick from your Documents. Import a phone file first.

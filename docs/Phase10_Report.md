# Phase 10: PDF editor, signature and redaction (25 Dec 2026)

Branch `feature/phase1-foundation`.

## Built
- One editor screen, opened from Tools ("Edit and sign"), the viewer's pencil, or Edit in a document's menu.
- Text, highlight, underline, strike out, pen, rectangle, oval, line, arrow. Highlights follow the words;
  on a scan they mark the dragged box.
- Signatures: draw one or take it from a photo, keep it, place it, repeat it on several pages at once.
  Stamps: six ready ones, or your own with an optional date.
- Redaction. "Find phone numbers and emails" suggests what to cover, on scans too (on-phone OCR).
- Forms: text boxes, tick boxes, round buttons and lists.
- Move, resize, colour, size, duplicate, delete, undo, redo, pinch to zoom.
- Always saves a new copy (`-edited` or `-redacted`).
- Signatures are left out of cloud backup.
- Edit no longer looks for another PDF editor app.
- Search in the viewer uses the new position code, tested on turned and cropped pages.

## How redaction works
A page with a black box is replaced by a picture of itself with the box painted in. Bookmarks, attachments,
file details, live form boxes and unused shared pictures are removed too. A popup says this before saving.

## Tested
- PC: unit tests (7 new) and lint pass. The release build compiles (not run).
- Infinix X6885 (Android 16): 7 engine tests and 7 screen tests worked by touch, in English, Bangla and
  Arabic, light and dark.
- A secret put in page text, a form, a bookmark, the title and an attachment was found nowhere in the
  redacted file.
- Saved files drawn by MuPDF on the PC: marks in the right place at all four page rotations.

## Not checked
- Adobe Acrobat and other phone PDF apps; real-world forms; a real photo of a signature.
- Making your own stamp, pinch zoom, and shapes other than the rectangle, by hand or by test.
- Large PDFs, and a tablet.

## Limits
- Added text is stored as a picture, so it cannot be searched or selected.
- Text on a redacted page cannot be selected any more.
- Finding private details covers phone numbers of 9 to 15 digits and emails only. Always check the pages.
- Bangla or Arabic typed into a form box is drawn on the page, and that box is no longer fillable.
- Editing a digitally signed PDF makes its digital signature invalid in the copy.
- Unsaved edits survive turning the phone, but not Android closing the app in the background.

## Note on the 50-page editor test
It failed again with "Unreadable page", as in Phase 9. The log shows its draft folder was deleted during the
test, while the "unsaved scan" popup was on screen. Discard on that popup is the only code that does this,
so a tap there is the likely cause; it was not proven.
Left alone, the test then passed (it takes about 2 minutes).

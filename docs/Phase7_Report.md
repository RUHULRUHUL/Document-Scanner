# Phase 7: Phone import and file browser (25 Dec 2026)

Branch `feature/phase1-foundation`. Not committed.

## Done
- Import files offers **Choose files** (Android's picker) or **Browse a folder**.
- PDF, JPG, PNG and WEBP. The type is read from the file's content, not its name.
- A review screen before anything is added: thumbnail, size, page count, tap the thumbnail to preview,
  progress and cancel.
- Duplicates are left unticked. Damaged, password-protected, unsupported, unreadable and over-200 MB
  files are shown with the reason.
- Browse folders you allow: subfolders, path at the top, search and sort in the current folder,
  select up to 100 files. Hold a folder to remove it.
- PDFs and pictures can be opened in or shared to this app from other apps.
- No storage permission and no all-files access.

## Tested on Infinix X6885 (Android 16)
- Phone tests: file checks (real type, damaged, empty, duplicate), refusal of the app's own storage and
  plain paths, folder ordering, home screen, library. PC tests and lint pass; release build compiles (not run).
- On screen with temporary files: WEBP and PDF imported, broken PDF refused. Temporary files removed.
- Android lists the app for Open and Share of PDFs and pictures.

## Not checked
- Browsing inside a real folder (it needs you to pick one).
- Sending a file from another app by hand, a password-protected PDF, very large files, many files at once.
- Bangla and Arabic wording (needs a native reader), dark mode.

## Limits
- Android does not allow adding the whole Download folder or a whole memory card. Use Choose files for
  those, or add a folder inside them.
- Search and sort cover the folder that is open, not the folders inside it.
- Imported files go to the top of Documents, not into the folder you were looking at.
- The app also appears when you share its own documents; choosing it there only says there is nothing to import.

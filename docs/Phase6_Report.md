# Phase 6: Document library (25 Dec 2026)

Branch `feature/phase1-foundation`.

## Done
- Folders and subfolders, tags, favorites, sort (newest, oldest, name, size, recently opened), list and grid.
- Search by name, tag and the words inside documents. Words are read on the phone when Documents is opened.
- Long press to select; move, copy, favorite, tag, lock, share and delete work on one file or many.
  Rename and duplicate work on one file, from its menu. Folders can be renamed, moved, locked and deleted.
- Trash with restore, delete forever and empty. Items are removed for good after 30 days.
- Lock a document or folder with the phone's fingerprint, face, PIN or pattern.
- The database is upgraded in place (version 1 to 2).

## Tested on Infinix X6885 (Android 16)
- Upgrade: the phone's 19 documents are all still listed afterwards. A test also upgrades a 1.1.6-style database.
- Library tests (file, copy, lock, trash, restore, 30-day cleanup), home screen, storage, smart scan and
  editor tests pass. PC unit tests and lint pass; the release build compiles (not run).
- On screen with temporary files: folder, list, grid, selection, search by a word inside a file, Trash.

## Not checked
- The lock prompt itself, and using a locked document or folder by hand.
- The dialogs (sort, move, tags, new folder), sharing several files, and dark mode, Bangla and Arabic.
- Search inside scanned pictures and PDFs, and how long reading a large library takes.

## Things to know
- The lock hides documents inside this app. It does not encrypt files, and copies saved to Downloads are not
  covered. A locked folder stays open until you leave it with the back arrow or the app closes.
- Search reads the first 20 pages of a document. Text in Chinese, Japanese or Korean is read only if that
  language has been used for OCR.
- Deleting forever also removes the file the entry points to, including an export in Downloads.
- A copy of the phone's database from before the upgrade is in
  `D:\ruhul_playstore\playstoreProject\Document-Scanner-ocr-recovery\phone-db-before-phase6.tar`.
  It lists your documents; delete it once you are happy.

# Phase 5: OCR and translation (25 Dec 2026)

Branch `feature/phase1-foundation`. Phase 5 is **not finished**: the pass test on real documents is open.

## Done
- OCR languages stay on ML Kit: English, Hindi, Japanese, Chinese, Korean, Marathi, Nepali, and Bangla through
  the Devanagari model (as decided, instead of Tesseract in the plan).
- "Read text (OCR)" on any saved document or picture, without picking the file again. The chosen languages are
  remembered.
- Text screen: find, share, translate and receipt details, next to the existing edit, copy and TXT/PDF export.
- A Save button opens a new "Save as" sheet (searchable PDF, text PDF, TXT). Copy is in the bottom bar.
- Redesigned: the OCR screen (1. language, 2. Camera, Image or PDF file), the text screen (title, word count,
  text card, tool bar) and translation (both languages in one popup, with swap and progress).
- Offline translation between English, Bangla, Arabic, Hindi, Urdu, Chinese, Japanese, Korean, Marathi,
  Spanish, French and German. Each language is downloaded once (about 30 MB).
- Receipt: shop, date and total, including Bangla digits.

## Tesseract or ML Kit for Bangla
- Size: the Bangla data is 0.9 MB (fast) or 11 MB (best); the Android library is a 12.8 MB download for all
  processor types together. The Devanagari model is downloaded by Google Play services, outside our app.
- Accuracy of the current model on drawn pages: 96-99%, also when faint, shadowed, tilted or noisy.
  Image cleanup added at most 2 points, so none was added.
- Tesseract was not measured here. Camera photos and handwriting were not measured with either engine.
- Google does not officially list Bengali for this model, so it could change without notice.

## App size
Translation adds a native library: about 16 MB installed and 7 MB of download on a 64-bit phone. The unsigned
APK with all four processor types grew from 6.4 MB to 69 MB. Publish as an app bundle (.aab), so each phone
gets only its own.

## Tested on Infinix X6885 (Android 16)
- 13 OCR tests, 2 translation tests (English to Bangla and Arabic) and 11 other device tests pass.
- PC unit tests and lint pass; the release build compiles (not run). All native libraries meet the 16 KB rule.
- On screen in Bangla: find, receipt, language choice, "Read this document".

## Not done or not checked
- Real documents in airplane mode, per language (the plan's finishing test).
- Translation quality was not reviewed by a reader of Bangla or Arabic.
- Opening "Read text" from the document menu was not tapped through by hand.
- Turning the phone during a translation cancels it.

# Phase 9: File conversion (25 Dec 2026)

Branch `feature/phase1-foundation`.

## Built
- Tools tab, "Convert" (PDF ones also in the viewer): PDF to Word, Excel, PowerPoint, JPG, PNG, text and
  one long image; pictures to Word or Excel; Word, Excel and PowerPoint to PDF.
- Word and Excel use the PDF's own text where it has some, otherwise on-phone OCR.
- Office files show in Documents (new "Office" filter), can be searched, and have "Convert to PDF".
- Before every conversion a popup lists its limits, with Continue or Cancel.

## Tested
- PC: build, unit tests and lint pass; sample Word, Excel and PowerPoint files open in python-docx,
  openpyxl and python-pptx.
- Infinix X6885 (Android 16), 13 phone tests: Word, Excel and PowerPoint to PDF; PDF to Word, slides,
  JPG and long image; OCR of a pictured table into Excel columns; PDF tools, import, library, home.
- The tests found that Word page breaks were ignored in Office to PDF. Fixed and retested.

- Later run: limit popups seen in Bangla (text, PNG, Word), and those three exports saved their files.
  A pictured Bangla and English line converted to Word with the text exactly right.
- Full phone suite: 39 tests, 38 passed. The 50-page editor test failed once ("Unreadable page"), then
  passed three times on its own. Cause not found.

## Not checked
- The Office filter and Convert cards on screen; Arabic OCR conversion.
- Opening in Microsoft Office and Google Docs (the plan's "done when"). No Office on this PC.
- Release build.

## Limits
- Word: paragraphs only; no fonts, pictures or columns. Excel: simple printed tables.
- PowerPoint: each slide is a picture of the page.
- Office to PDF: text and tables only; no pictures, colours, charts or exact layout. .docx, .xlsx and
  .pptx only, not the old .doc, .xls or .ppt.
- At most 100 pages per conversion.

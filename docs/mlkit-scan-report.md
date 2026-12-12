# Scan recognition: improving ML Kit instead of adding Mirage

As of 12 December 2026

## Result

The experiment with the Mirage OCR model was stopped because ML Kit read the same files
considerably better. Instead, the existing ML Kit recognition was improved in three places:
the code search, the preparation of the text lines and the interpretation of the fields.

Measured on the test set (84 synthetic files that were not looked at during development):

| Metric | before | after |
|---|---|---|
| Codes found and read correctly | 90 of 103 | 97 of 103 |
| Title, owner and number correct | 203 of 252 | 215 of 252 |
| Other fields correct | 254 of 352 | 255 of 352 |
| Additional wrong fields reported | 6 | 7 |
| Codes read wrongly | 1 | 1 |
| Character errors in the text | 6.5 % | 6.3 % |
| Time per file in the emulator | 0.66 s | 0.66 s |

The longest single scan went from 2.4 s to 2.6 s.

## By source (test set, 28 files each)

| Source | Codes before | Codes after | Core fields before | Core fields after |
|---|---|---|---|---|
| PDF | 33 of 34 | 33 of 34 | 72 of 84 | 77 of 84 |
| Image | 31 of 34 | 34 of 34 | 79 of 84 | 82 of 84 |
| Camera photo (simulated) | 26 of 35 | 30 of 35 | 52 of 84 | 56 of 84 |

Core fields are title, owner and number. No source got worse.

Camera photos remain the weak spot: with blur and glare, ML Kit misreads the text itself
(17 % character errors), and that can only be repaired to a limited extent afterwards.

## Real scans

In addition, eight real originals from a private backup were run through the scanner (loyalty
cards, tickets, a parcel label; their contents are deliberately not part of this report).

- Codes: all eight found, before and after.
- Number: correct for three of eight before, for six after. One original has no readable
  number. Still open is a parcel label with two codes, where the number of the wrong code is
  suggested.
- Table ticket (PDF with the label on the left and the value on the right): seven fields
  instead of five, street and city are new. The number is now the content of the code instead
  of a label.
- Title: still often unusable (two of eight correct). Real cards mostly show the issuer's name
  as a logo, which text recognition does not read. At least labels such as "Kartennummer:" are
  no longer suggested as the title.
- One owner is still suggested wrongly (a two-word heading).

## What was changed

**Code search (`PassScanner`)**
- ML Kit now also reports codes that it located but could not read. These spots are cut out
  and read on their own. This finds small second codes next to a large one.
- If a spot stays unreadable or nothing was found at all, the page is rendered once more at a
  higher resolution (4096 instead of 2048 pixels) and checked again. This mostly helps camera
  photos.
- ZXing no longer contributes EAN-8 and UPC-E results. It had invented such a number from a
  blurred 2D code.

**Text lines (`ScanLineBuilder`, `ScanTextCleaner`)**
- Lines are rotated into their reading direction. Font size and order are therefore correct
  for tilted and sideways photos too.
- Numbers that ML Kit splits without a real gap ("2038-458 -93128") are joined. Genuine gaps
  in card numbers are kept.
- Lines that fall apart into two pieces on angled photos are put back together.
- Typical misreadings are corrected: "B" instead of "ß", spaces inside dates and times,
  letters inside long numbers, "0" instead of "O" at the start of a word.

**Interpretation (`ScanTextInterpreter`)**
- Label and value are paired by their position (same row to the right, otherwise below)
  instead of by the order of the lines.
- The number comes from a labelled field first, then from a purely numeric code, then from
  the longest sequence of digits. Dates, times, phone numbers and postal codes do not count.
- Labels, their values and plain numbers are no longer suggested as the title.

## What was tried and dropped

- **Joining split words** ("Österbe rg"): on real scans, genuine spaces between words are
  sometimes just as narrow, so joining did more harm than good.
- **Reading text at a higher resolution or with boosted contrast:** no gain, or clearly worse
  (20 % character errors on camera photos instead of 11 %).
- **Enlarging small images before reading:** worse.
- **Always searching the page for codes in tiles:** found no more than the targeted second
  look, but cost about 0.4 s per page.

## Mirage

Mirage (Cactus Compute, 51 million parameters, 22 MB) was integrated through JNI on a
separate branch and ran in the emulator. Interim result on the same files: 23 % character
errors compared with 4 % for ML Kit, and umlauts and "ß" were frequently lost. Mirage's code
regions yielded only two additional codes (70 instead of 68 of 76). On top of that, the
engine got stuck in an endless loop on one file and produced invalid JSON. The integration
was removed completely.

## Limits of the measurement

- Everything was measured in the x86_64 emulator only. Speed and memory use on real phones
  were not measured. The sharper second pass briefly needs about 50 MB more for a 12 megapixel
  photo; if memory runs out, the scan continues without it.
- The camera photos in the test set are simulated (perspective, shadows, glare, blur).
- Tuning was done on 42 separate files and the eight real originals. The thresholds for gaps
  in numbers come from this data and may be off for other fonts.
- The scan paths in the app itself (camera, import, "find code in image") were not played
  through by hand. What was checked: unit tests, lint, debug and release build, and the
  comparison run through the real `PassScanner`.

## Measuring again

`ScanBenchmark` (under `app/src/androidTest`) sends a folder of files through the scanner and
writes the results as JSON lines into the app's storage:

```
adb shell am instrument -w \
  -e class org.shadowgrove.passporta.data.scanner.ScanBenchmark \
  -e corpus /data/local/tmp/<folder> \
  org.shadowgrove.passporta.test/androidx.test.runner.AndroidJUnitRunner
```

Without `-e corpus` the test is skipped.

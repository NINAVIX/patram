# Patram

**A lightweight Android toolkit for reading, organizing, and editing PDFs.**

Patram combines a continuous PDF reader with practical document utilities in a Material 3 interface. Files are selected through Android's system picker, processed on the device, and exported as separate copies. All tools are available without an account or subscription.

| Platform | Minimum Android | Application ID | License |
| --- | --- | --- | --- |
| Android | 8.0 (API 26) | `com.patram.pdf` | Apache 2.0 |

## Features

### PDF reader

- Open PDFs from Patram or Android's **Open with** menu.
- Read with continuous vertical scrolling, pinch zoom, and full-screen controls.
- Jump between pages and search selectable text. Use the arrows to cycle through matching pages, tap the result count to see the list, or close the search to cancel it. Search runs separately from page rendering.
- Pinch or double-tap to zoom around the touched point. Choose **Fit width** to reset zoom.
- Use **Bookmark this page** and **Session bookmarks** to revisit pages in the current reading session. These markers resume with the saved session and are cleared when you close the reader or switch documents. They do not edit the PDF.
- **Invert page colors** changes only the reader display, including images. Saved, shared and printed copies retain their original colors.
- Resume the active document and reading position after backgrounding.
- Share, save a copy, or print from the reader.
- Switch between light and AMOLED dark themes.

### Document tools

| Category | Capabilities |
| --- | --- |
| Organize | Merge, split, extract, remove, reorder, and rotate pages |
| Crop | Preview pages and drag, resize, or reset the crop selection |
| Annotate | Add text, drawn signatures, watermarks, and page numbers |
| Adjust placement | Reposition text and watermarks on the preview, change text size, and adjust watermark opacity |
| Convert | Images to PDF; PDF exports to JPG, text, DOCX, and XLSX |
| Maintain | Compress, repair, edit metadata, and manage bookmarks |
| Protect and fill | Password protection, unlocking, and supported form-field editing |
| Batch | Compress, number, or watermark multiple documents |
| Additional utilities | Grayscale conversion, image extraction, ZIP export, comparison, and printing |

## Getting started

1. Select **Choose PDF files** on the home screen.
2. Choose a tool. Tools become available according to the number of selected files.
3. Configure the operation and review its preview where available.
4. Export and choose a destination with Android's file picker. You can edit the suggested filename there.
5. After Patram verifies the saved file, choose **Open**, **Share** or **Done**.

Patram reads the saved copy back and compares its size and SHA-256 digest with the prepared export. This extra read may take longer with cloud storage. If saving is canceled, verification fails, or a provider blocks reading, the recovery copy stays in **Unsaved exports**. You can save it elsewhere or discard it after checking the destination.

Use **Images to PDF** for image input. **Quick tools** provides additional utilities, including tools that use their own file selection.

### Visual editing

**Page selection** accepts individual pages and ranges such as `1,3-5`. Choose All, Odd or Even from the selection options. Organize and Extract also support Reverse. Page numbers start at 1. Remove pages lists the pages to discard and shows how many will remain.

**Split PDF** can produce separate files in a ZIP. Choose **Split at regular intervals** and enter the number of pages per file. For example, splitting seven pages into groups of three produces pages 1–3, 4–6 and 7.

**Rotate PDF** previews the selected angle on the pages you chose. Browse to an unselected page to check that it stays unchanged.

**Crop PDF** shows the selected page with a crop boundary. Drag a corner to resize it or drag inside the selection to move it. Browse pages, reset the selection, and specify the page range before exporting. The same relative selection is applied to the chosen pages.

**Add text** and **Watermark PDF** provide an adjustable preview. Drag on the page to reposition the mark and adjust size or watermark opacity live. Undo and redo retain up to 50 changes while the editor is open. Browse selected pages to check placement. The standard PDF font is approximated in the live overlay. For text outside that font, preview and export share Android’s text layout. Choose **Review PDF** to inspect the rendered output on the current page, then save, keep for later or edit again.

## Document quality and storage

- The editor keeps private copies of selected files, their order, the output filename, unsaved exports and successful results from the last batch across restarts. Use **Unsaved exports** to save or discard an individual result. **Clear workspace** removes these editor copies after confirmation. It leaves original files, saved copies and the separate reader session intact.
- **Continue editing** restores supported drafts for crop, split, rotation, page organization, removal and extraction, text, watermark, page numbering, PDF to JPG, image layout and signature placement. This includes unfinished signature strokes and typed marks. Active drafts are checkpointed about every two seconds and when leaving the app. Cancel the edit to remove its draft. Passwords are excluded.
- If Android stops processing during an export, start that operation again from the recovered document or draft. Only completed exports are available for saving.
- Reader **Save a copy** and **Share** preserve the source PDF bytes.
- Cropping changes page boundaries without rasterizing page content.
- **Grayscale PDF** offers **Keep detail** for supported PDFs. It changes paint colors and converts supported RGB images at their original resolution, preserving text and vector paths. Review the first-page comparison and file sizes before saving. Complex color spaces, shadings, patterns, inline images and signed documents may require **Flatten**. This separate 300 DPI image export loses searchable text, interactive elements and digital signatures. The original file is unchanged.
- Text and watermark operations append PDF content without rasterizing the original pages.
- Compression and format conversions may change image quality or document representation.
- The reader remembers the last active session by default. In **About → Storage & privacy**, clear the saved position or turn off **Remember reading position**. This setting leaves editor drafts and private working copies intact.
- **Clear temporary files** shows how much space can be reclaimed from earlier sessions. Active documents, drafts, pending exports and files created by the current app process are protected. Automatic cleanup targets abandoned working files after 24 hours and inactive reader copies after 48 hours when the editor starts or a document is opened.

Read the [privacy notice](app/src/main/assets/privacy.txt) or open **About → Storage & privacy → Privacy notice**. The [architecture guide](ARCHITECTURE.md) describes file handling and recovery.

Core PDF operations run on the device. Loading a webpage for PDF conversion requires a network connection. External links open through the relevant installed application.

## Requirements and limits

| Operation | Limit |
| --- | --- |
| PDF tool selection | Up to 20 files, 50 MB total |
| Image selection | Up to 10 files, 25 MB total |
| PDF reader input | Up to 100 MB |
| Reader rendering | Up to 4 million pixels per page; 32 MB image cache |
| Text search | Up to 200 matching pages |

Large or complex documents may take longer to process. Password-protected documents must be unlocked before opening in the reader.

## Build from source

### Prerequisites

- JDK 17 or 21
- Android SDK Platform 36
- Android SDK Build Tools 35.0.0

Open the project in Android Studio or use the included Gradle wrapper. Configure the Android SDK through Android Studio, a local `local.properties` file, or the `ANDROID_HOME` environment variable.

### Windows

Run from the project root in PowerShell:

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:lintRelease
```

### Linux and macOS

```sh
bash ./gradlew :app:assembleDebug
bash ./gradlew :app:lintRelease
```

The debug APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

The included GitHub Actions workflow builds a debug APK and runs release-critical lint. Its artifact is named `Patram-debug`.

### Signed release builds

Configure all four environment variables before running the release task:

| Variable | Value |
| --- | --- |
| `PATRAM_UPLOAD_KEYSTORE` | Absolute path to the release keystore |
| `PATRAM_UPLOAD_STORE_PASSWORD` | Keystore password |
| `PATRAM_UPLOAD_KEY_ALIAS` | Signing-key alias |
| `PATRAM_UPLOAD_KEY_PASSWORD` | Signing-key password |

```powershell
.\gradlew.bat :app:assembleRelease
```

Keep signing keys and credentials outside the repository. Future compatible APK updates require the same signing key and an increased version code. A release-signed APK cannot update a debug-signed installation with a different certificate.

## Known limitations

- Crop hides content outside the page boundary; it does **not** securely remove that content. Use a dedicated redaction workflow for sensitive information.
- Drawn signatures are visual marks, not certificate-based digital signatures. Editing tools may reject digitally signed documents.
- DOCX and XLSX exports reconstruct selectable text and basic layout; complex document formatting may not be retained.
- Scanned pages need a text layer for text search and text-based exports.
- Form editing supports compatible text fields and checkboxes; unsupported forms may not be editable.
- Repair cannot recover every damaged document.
- Add text, watermarks and batch watermarks accept a single line of up to 120 Unicode code points. Hindi, Marathi and other scripts use fonts available on the device. Joining signs and vowel marks count toward the limit. Check the lettering before saving. Search and copy accuracy for shaped text depends on the generated font mapping and the PDF reader. This does not add OCR or translate the interface.

## Reporting issues

When reporting a problem, include:

- App version and Android version. Include your device model only if useful.
- The tool used and steps needed to reproduce the issue.
- Expected behavior and actual behavior.
- A screenshot or a small, non-sensitive sample document when helpful.

Remove confidential information from documents, screenshots, and logs before sharing them.

## Validation

Run `:app:testDebugUnitTest` with the Gradle wrapper for the local regression suite. Tests create synthetic fixtures in temporary directories. They cover file import limits, cancellation, recovery metadata, page operations, password handling, compression safeguards and native grayscale conversion. The test-only Android logging shim lets PDFBox log on the JVM without simulating graphics or storage APIs.

The Android build workflow runs the JVM suite and compiles the instrumentation tests on pushes and pull requests. To execute the instrumentation suite before releasing, use an Android emulator or a dedicated test device and run `:app:connectedDebugAndroidTest` with the Gradle wrapper. It checks restored reader state, watermark location and compressed image quality using Android rendering. Use a clean emulator if a release-signed copy of Patram is installed on your phone.

Windows example: `.\gradlew.bat :app:testDebugUnitTest`. On Linux or macOS use `bash ./gradlew :app:testDebugUnitTest`.

For changes to PDF operations, check page count and order, inspect the output in another viewer, and confirm that original files remain intact. For visual edits, verify placement on rotated pages and existing crop boundaries. Reader changes should be checked for scrolling, zoom, full-screen behavior, session restoration, sharing, and printing.

## Development

Patram was vibe coded using AI-assisted development. Changes are reviewed and validated through builds, static checks, and focused testing. See the validation guidance below when contributing.

## Donations

Patram is free to use. Optional donations help support continued development.

**UPI ID:** `ninavi@upi`

Copy the ID into your UPI app or scan the QR code below. Verify the recipient in your payment app before confirming a transfer.

<p align="center">
  <img src="app/src/main/res/drawable-nodpi/donation_qr.jpg" alt="UPI donation QR code for Patram" width="280" />
</p>

## F-Droid preparation

Upstream listing files are available in [`fastlane/metadata/android/en-US/`](fastlane/metadata/android/en-US/). A candidate build recipe, signing considerations, and outstanding submission checks are documented in [`fdroid/README.md`](fdroid/README.md). Asset provenance is recorded in [`ASSETS.md`](ASSETS.md).

The included F-Droid build recipe is a candidate for review. The metadata workflow checks the listing and recipe; it does not certify inclusion or APK reproducibility.

## License

Patram is distributed under the [Apache License 2.0](LICENSE).

Third-party license texts and attribution are included in [`app/src/main/assets/notices/`](app/src/main/assets/notices/). Principal dependencies include Material Components for Android and PDFBox Android.



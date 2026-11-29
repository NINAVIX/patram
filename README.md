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
- Jump between pages and search selectable text.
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
4. Export and choose a destination with Android's file picker.

Use **Images to PDF** for image input. **Quick tools** provides additional utilities, including tools that use their own file selection.

### Visual editing

**Crop PDF** shows the selected page with a crop boundary. Drag a corner to resize it or drag inside the selection to move it. Browse pages, reset the selection, and specify the page range before exporting. The same relative selection is applied to the chosen pages.

**Add text** and **Watermark PDF** provide an adjustable preview. Touch or drag on the page to reposition the mark, change its size, and adjust watermark opacity. Browse selected pages to review the shared placement before saving.

## Document quality and storage

- Input documents are retained; operations export separate files.
- Reader **Save a copy** and **Share** preserve the source PDF bytes.
- Cropping changes page boundaries without rasterizing page content.
- Text and watermark operations append PDF content without rasterizing the original pages.
- Compression and format conversions may change image quality or document representation.
- The reader stores a private document copy and session state to support resuming. Inactive reader copies older than two days are cleaned when another document is opened.

Core PDF operations run on the device. Loading a webpage for PDF conversion requires a network connection. External links open through the relevant installed application.

## Requirements and limits

| Operation | Limit |
| --- | --- |
| PDF tool selection | Up to 20 files, 50 MB total |
| Image selection | Up to 10 files, 25 MB total |
| PDF reader input | Up to 100 MB |
| Reader rendering | Up to 4 million pixels per page; 32 MB image cache |
| Text search | Up to 200 matching results |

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
- Text placement uses a standard PDF font; some characters are unsupported.

## Reporting issues

When reporting a problem, include:

- App version, Android version, and device model.
- The tool used and steps needed to reproduce the issue.
- Expected behavior and actual behavior.
- A screenshot or a small, non-sensitive sample document when helpful.

Remove confidential information from documents, screenshots, and logs before sharing them.

## Validation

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

Patram is not yet listed in the official F-Droid repository. The metadata workflow checks the listing and recipe; it does not certify inclusion or APK reproducibility.

## License

Patram is distributed under the [Apache License 2.0](LICENSE).

Third-party license texts and attribution are included in [`app/src/main/assets/notices/`](app/src/main/assets/notices/). Principal dependencies include Material Components for Android and PDFBox Android.




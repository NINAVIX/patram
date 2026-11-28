# Patram

An Android PDF toolkit with Material 3 styling, rounded controls and an AMOLED dark theme. Documents are selected through Android's file picker, processed on the device, and exported as new files.

## Features

- Merge, split, organize, rotate and crop PDFs
- Compression, signing, text, watermarks and page numbers
- Standalone PDF reader with full-screen mode, pinch zoom, page navigation and text search
- Image, text, DOCX and XLSX exports
- Password protection, repair, metadata and bookmarks
- Batch compression, numbering and watermarks
- About page with developer details and offline license information

All tools are available without a subscription or account. PDF selections allow up to 20 files and 50 MB total. Image selections allow up to 10 files and 25 MB total.

## PDF reader

Choose Patram from Android's Open with menu when opening a PDF in a file manager or another app. Inside Patram, select a PDF and tap Open PDF viewer to use the same reader.

The reader scrolls continuously through pages vertically using Android's built-in PDF renderer. Swipe up or down, or use the bottom arrows and page slider to navigate. Tap the page counter to jump. Pinch to zoom and pan, or double tap to zoom in and return to fit. A single tap toggles the controls and full-screen reading.

The overflow menu offers Open PDF, Find text, Go to page, Fit page, Full screen, theme switching, Share PDF, Save a copy, Print and Document info. Search lists matching pages in selectable text, with a maximum of 200 results. Image-only scans need a text layer.

The reader accepts PDFs up to 100 MB and limits each rendered page to four million pixels with a 32 MB image cache. It keeps a private document copy and checkpoints the active page, scroll offset, zoom, theme and full-screen state when backgrounded. Returning through the launcher resumes that document, including after Android reclaims the background process. Back closes the reading session and returns to the tools. Save a copy and Share preserve the original PDF bytes. Password-protected PDFs must be unlocked before opening. Inactive reader copies older than two days are cleaned when another PDF is opened.

## Build

Use JDK 17 or 21 and Android SDK 36. Android 8.0 or newer is supported.

```sh
./gradlew :app:assembleDebug
./gradlew :app:lintVitalRelease
```

On Windows, run `gradlew.bat`. The debug APK is generated in `app/build/outputs/apk/debug/`.

The application ID is `com.patram.pdf`. This is a new installation identity compared with older development builds.

## About page

Tap the information button beside the theme switcher. Set the developer name, biography, repository, website and community URLs in `app/src/main/res/values/about.xml`. Empty URLs hide their actions. The developer name is NINAVI. Donation details come from `support_upi_id` and `support_payee_name`. The app builds the UPI link with a literal @ in the payee address for compatibility with BHIM. The configured recipient is Mohit Mahendra Ghogare at ninavi@upi. The supporter enters the amount in their payment app. The GitHub action appears after a repository URL is configured.

## Publishing

Create a public GitHub repository and push the contents of this directory. Build output, local SDK paths, credentials and signing keys are excluded by `.gitignore`.

For signed APKs, use Android Studio's Generate Signed Bundle / APK action or supply all four build environment variables below and run `./gradlew :app:assembleRelease`.

- `PATRAM_UPLOAD_KEYSTORE` with the absolute keystore path
- `PATRAM_UPLOAD_STORE_PASSWORD`
- `PATRAM_UPLOAD_KEY_ALIAS`
- `PATRAM_UPLOAD_KEY_PASSWORD`

Keep the same release signing key for future direct APK updates. Review dependencies, assets and distribution metadata before submitting to F-Droid.

## Verification

Use distinct PDFs to check page order after merging and splitting. Verify signatures and cropped pages in another viewer. Run batch operations in airplane mode and check individual saves, ZIP export, cancellation and retry. Confirm that input files stay intact.

For the reader, verify Android Open with from a document provider, page boundaries, pinch and pan, full-screen exit, rotation, text search, share access and print page ranges. Compare the SHA-256 of Save a copy with its source. Verify cancellation and helpful errors for unavailable, malformed and password-protected files.

Compression intentionally trades image quality for size. Office exports reconstruct text and basic layout. Scans need a text layer for text and Office export. Review outputs before relying on them.

## License and credits

Patram is licensed under Apache License 2.0. Dependency license texts and attribution are in `app/src/main/assets/notices/`.

PaperKnife+ informed the PDF toolkit concept. EchoMusic informed the About page's grouped layout. Patram uses its own implementation and branding.

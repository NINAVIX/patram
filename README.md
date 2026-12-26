# Patram – Free open-source PDF reader and editor for Android

Patram includes 31 PDF tools for Android 8.0 and later. No account, ads or subscription.

[Website](https://ninavix.github.io/patram/) · [Download the latest APK](https://github.com/NINAVIX/patram/releases/latest) · [Report an issue](https://github.com/NINAVIX/patram/issues/new/choose)

- Read, search, save bookmarks across sessions and copy text from PDFs. Long-press a page or choose **Copy text** in the reader menu. Scans need an existing text layer.
- Navigate by thumbnail, swipe horizontally or scroll vertically. Zoom into a two-page spread, switch to warm paper or hide controls for fullscreen reading.
- Compress toward a target size or adjust JPEG quality and compare the result before saving.
- Compare PDFs side by side, organize pages and follow embedded outlines.
- Edit in full screen with alignment guides, numeric positioning, undo and redo.
- Convert to JPG, Word or Excel. Rotate or grayscale multiple PDFs and export a named ZIP.
- Documents are processed locally. Web page conversion and manual GitHub update checks use the internet. See [Privacy](app/src/main/assets/privacy.txt).

[What changed in 1.9.0](RELEASE-NOTES.txt) · [Tool coverage and testing](TESTING.md)

**Illustrated previews · Patram 1.5.2**

<img src="docs/view0.svg" width="170" alt="Home preview" /> <img src="docs/view1.svg" width="170" alt="Reader preview" />

## Build

Use JDK 17 or 21, Android SDK 36 and Build Tools 35.0.0. Run `./gradlew :app:testDebugUnitTest :app:assembleDebug` (Windows uses `gradlew.bat`).

## Donations

[Buy Me a Coffee](https://buymeacoffee.com/ninavi) · Optional UPI donations · `ninavi@upi`

<img src="docs/donate.jpg" alt="UPI donation QR code" width="200" />

Patram was vibe coded with AI assistance. [Apache 2.0](LICENSE) · [Third-party notices](app/src/main/assets/notices/)

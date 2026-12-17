# Testing Patram

Run the local checks from the repository root with JDK 17 or 21 and Android SDK 36.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:verifyReleaseDependencyPolicy :app:compileDebugAndroidTestJavaWithJavac
python scripts/check-privacy.py
python scripts/check-fdroid-listing.py
```

On Windows use gradlew.bat. Unit test results appear in app/build/reports/tests/testDebugUnitTest/.

## Local coverage

- ToolMatrixTest checks search aliases, displayed labels, minimum PDF counts, pinning and frequent tools. Adding a HomeTool without a case fails the suite.
- DocumentTest, PrintSubsetTest and the page tests check output geometry, order, print subsets, cancellation and protection.
- ConversionToolsTest and DocumentToolsTest cover export settings, Office layout, CMYK samples, archives, bookmarks and web margin units.
- EditorStressTest generates 3,000 lightweight pages and simulates a 100,000-page layout. Heap samples describe the test JVM. They do not measure peak Android bitmap memory.

## Android checks

Use a test device or emulator and run `./gradlew :app:connectedDebugAndroidTest` to exercise Android rendering, text selection and Office conversion. Loading the device tests requires Android platform tools.

Before publishing, check the following manually with non-sensitive files.

1. Open an image-heavy PDF. Scroll, zoom, bookmark, close and reopen. Check the outline and saved page.
2. Use large system text and TalkBack. Check numeric placement, full-screen return, rotation, crop and undo. Reopen the saved copy.
3. Test the system print preview, file picker, cancellation and sharing. Confirm that exported copies leave the original intact.
4. Install the signed APK over the previous signed version on a test device and verify retained settings.

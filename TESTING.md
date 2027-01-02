# Testing Patram

Run the local checks from the repository root with JDK 17 or 21 and Android SDK 36.

```sh
./gradlew :app:testDebugUnitTest :app:lintDebug :app:verifyReleaseDependencyPolicy :app:compileDebugAndroidTestJavaWithJavac
python scripts/check-privacy.py
python scripts/check-fdroid-listing.py
```

On Windows use gradlew.bat. Unit test results appear in app/build/reports/tests/testDebugUnitTest/.

## Local coverage

- EditorControllerTest checks all 19 legacy editor states, compression settings, unsupported versions, failed writes and canceled sharing copies. RestartTest exercises the form and metadata controllers on Android.

- PhotoEstimateTest checks navigation, per-page invalidation, layout changes, cancellation and failed measurements. CompressionSafetyTest compares decoded text commands before and after every compression preset and verifies that recompressing the optimized file is skipped.

- SignatureLibraryTest covers interrupted migration, readback mismatches, invalid entries, file deletion and the ten-signature limit.

- ReaderNavigationTest and ReaderLayoutTest cover zoomed jumps, mixed page heights, resizing, the visible-page memory budget, odd and even spread boundaries, normalized pan offsets and partial-page progress.
- CompressionSafetyTest checks cancellation during output, shared batch levels, draft recovery, tagged images and memory limits.

- ToolMatrixTest checks search aliases, displayed labels, minimum PDF counts, pinning and frequent tools. Adding a HomeTool without a case fails the suite.
- DocumentTest, PrintSubsetTest and the page tests check output geometry, order, print subsets, cancellation and protection.
- ConversionToolsTest and DocumentToolsTest cover export settings, Office layout, CMYK samples, archives, bookmarks and web margin units.
- EditorStressTest generates 3,000 lightweight pages and simulates a 100,000-page layout. Heap samples describe the test JVM. They do not measure peak Android bitmap memory.

## Android checks

RenderTest compares single-page image previews pixel by pixel against pages rendered from the exported PDF. It covers cropped PNGs, rotated JPEGs, custom paper, margins and all three fit modes. The size tolerance of 2% applies to these fixtures only. A separate compression test checks scanned and mixed pages for contrast, text extraction, page order and preservation of the original.

RenderTest checks a batch preview session across repeated page changes and an invalid page request. On an isolated installation, save a signature on the previous build, update in place, open the picker and place it twice. Delete the library entry, reopen the picker and verify that the entry stays deleted and the signed PDF remains unchanged.

RestartTest uses the isolated QA package and the two phases in scripts/device-qa.sh.
It cancels an AcroForm export and forces a metadata write failure, then checks the
reopened editors after a force-stop. It also checkpoints while form loading is
paused and checks that password values never enter the saved draft.

Use a test device or emulator and run `./gradlew :app:connectedDebugAndroidTest` to exercise Android rendering, text selection and Office conversion. Loading the device tests requires Android platform tools.

PreviewInteractionTest opens a generated mixed-size PDF and checks accessible page navigation and preview button handling. It dispatches touch events for spread swipes, double-tap zoom, panning, continuous scrolling and word selection. ReaderSessionTest checks saved reading mode, zoom and both pan axes. Run device tests on a disposable emulator or a test installation with no personal files.

Before publishing, check the following manually with non-sensitive files.

1. Open an image-heavy PDF. Scroll, zoom, bookmark, close and reopen. Check the outline and saved page.
2. Use large system text and TalkBack. Check numeric placement, full-screen return, rotation, crop and undo. Reopen the saved copy.
3. Test the system print preview, file picker, cancellation and sharing. Confirm that exported copies leave the original intact.
4. Install the signed APK over the previous signed version on a test device and verify retained settings.
5. Compare multiple pages in Compress and Grayscale. Switch between original and result, navigate rapidly, then close while a page is loading. Check that no stale page appears.
6. Check batch Basic, Recommended and Extreme against the corresponding single-file levels. Cancel during a large image export and confirm the original remains intact.
7. Zoom in, move to another page using the slider, rotate the device and check that the same page stays visible. Check Fit width and search separately.

## Release checks

Run `python scripts/check-release.py` from the project root to compare Gradle, release notes, changelog, F-Droid metadata and website download links.

For a signed build, run `python scripts/check-release.py --tag v2.0.1 --assets ../` with the actual tag and directory containing the release APK and SHA256 text file. Set ANDROID_HOME or pass --build-tools with the SDK build-tools directory. This also checks the APK package, version, checksum and signing certificate. No signing secrets are needed.

Run `./gradlew :app:connectedDebugAndroidTest` on a test device or emulator to exercise the image-heavy PDF fixture at all three compression levels. Building the test APK alone does not execute this check.

## Reader, compression and maintenance checks

- On Android 10 or newer, PreviewInteractionTest opens the thumbnail drawer and two-page view, waits for rendered images and selects a page. Check narrow phones and tablets with mixed orientations, large text and TalkBack separately.
- RenderTest exercises all presets, custom JPEG quality and decimal 100 KB, 200 KB and 1 MB targets on a generated photograph. A one-byte target exercises the fallback. An unreachable target must never be presented as reached.
- In a compression preview, enable Side by side, move between pages and switch back to single-page comparison. Check that the left image stays original and the right image stays processed.
- Edit two metadata fields. Undo across the field boundary, redo, then type a new value. Redo should be disabled. Repeat with a form, bookmark and ZIP name. Password fields must not enter this history.
- Under About, change automatic cleanup, restart the process and check that the preference persists. Use only disposable stale files. Verify the active reader and unsaved exports remain intact.
- The release check runs only on request. Test offline and online, and confirm that opening a release requires a second tap. ReleaseCheckTest covers numeric version ordering and malformed tags without using the network.

## Extended device checks

Use a disposable emulator. The tests in app/src/deviceQa open external pickers and replace the QA workspace. The isolated build uses com.patram.pdf.qa24 and separate build outputs. Never use a personal document for these checks.

1. Run `bash gradlew -I scripts/qa.gradle :app:assembleDebug :app:assembleDebugAndroidTest`.
2. Install both APKs from app/build/qa24/outputs/apk with adb. Use a fresh emulator and leave it unlocked.
3. Run `bash scripts/device-qa.sh`. The script checks three private workspace checkpoints across separate instrumentation processes, runs the extended suite, and repeats reader navigation and visibility tests at 150% and 200% font scale. It restores the original font setting on exit.
4. To repeat in GitHub Actions, use **Android compatibility** and select **Run workflow**. Each API from 26 through 29 uses a disposable emulator. The checks require Android SDK access and hardware virtualization.

Use TalkBack to check both thumbnail views and confirm that the next and previous actions move a full spread. Check large-font layouts for text clipping in portrait and landscape. The automated assertions check bounds and navigation, not spoken feedback or visual appearance.

For release builds, run `python3 scripts/check-recovery.py` after the standard debug unit tests. The checker requires passing cleanup and compression recovery tests.

Keep the raw instrumentation log from `adb shell am instrument -w -r`. Run `python3 scripts/check-tool-results.py qa-reports/suite.txt` to verify coverage for all 31 tools. The print and web checks stop at the Android print preview. They never submit a print job.

The reproducibility workflow builds two fresh source trees with the same JDK, locale and timestamp and compares the unsigned APKs byte for byte. Matching local builds do not establish that a published APK matches the source. The separate release verification checks the published signature and APK.

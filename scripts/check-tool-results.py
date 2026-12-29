"""Require successful output/behavior assertions for every home tool in a raw instrumentation report."""
from pathlib import Path
import re
import sys

required = {
    "VIEWER": "longPressSelectsOnlyTouchedWord",
    "MERGE": "mergeKeepsPageOrder",
    "SPLIT": "splitZipContainsReadableParts",
    "COMPRESS": "scannedAndMixedPagesKeepContrastTextAndPageOrder",
    "CROP": "cropMatchesVisibleTopLeftQuarterForAllRotations",
    "SIGN": "tiledImageAndTwoSignaturesRenderAtTheirOwnCenters",
    "TEXT": "devanagariMarkRendersOnRotatedPageAndSurvivesReopening",
    "IMAGES": "editedPhotoPreviewsMatchExportAndEstimate",
    "ROTATE": "rotateAfterReorderingUsesOriginalIndices",
    "ORGANIZE": "removalAndReversePreserveOriginalPageGeometry",
    "EXTRACT": "photoExtractCompareMetadataTextPages",
    "REMOVE": "removalAndReversePreserveOriginalPageGeometry",
    "WATERMARK": "watermarkAppearsAtRequestedPositionOnRotatedPage",
    "NUMBERS": "formatAndMarginOnRotatedSubset",
    "FORM": "editTwoFieldsInOneCopy",
    "BOOKMARKS": "renameMoveDeleteAndKeepChildren",
    "METADATA": "photoExtractCompareMetadataTextPages",
    "REPAIR": "rebuildReopensAndChecksContent",
    "UNLOCK": "protectRejectsWrongPasswordThenUnlocks",
    "PROTECT": "protectRejectsWrongPasswordThenUnlocks",
    "JPG": "rotatedCropJpgScaleAndWordPicture",
    "WORD": "realPdfProducesEditableWordTableAndExcelColumns",
    "EXCEL": "realPdfProducesEditableWordTableAndExcelColumns",
    "WEB": "offlineWebPageReachesSystemPdfPreview",
    "GRAYSCALE": "preservesTextGeometryLinksAndSharedImages",
    "EXTRACTIMAGES": "photoExtractCompareMetadataTextPages",
    "EXPORTTEXT": "photoExtractCompareMetadataTextPages",
    "ZIP": "namedZipHandlesDuplicateNamesAndInvalidInput",
    "PRINT": "nonConsecutivePrintPreservesSizesRotationAndSource",
    "COMPARE": "photoExtractCompareMetadataTextPages",
    "BATCH": "batchKeepsPageRotationsAndOriginals",
}

catalog = Path("app/src/main/java/com/patram/pdf/HomeTool.java").read_text(encoding="utf-8")
tools = set(re.findall(r'^\s*([A-Z]+)\("', catalog, re.M))
if tools != set(required):
    sys.exit(f"Missing or obsolete tool checks: {tools ^ set(required)}")

report = Path(sys.argv[1]).read_text(encoding="utf-8-sig")
passed = set()
test = None
for line in report.splitlines():
    if line.startswith("INSTRUMENTATION_STATUS: test="):
        test = line.partition("=")[2]
    if line.startswith("INSTRUMENTATION_STATUS_CODE:"):
        if test and line.endswith(": 0"):
            passed.add(test)
        test = None
missing = {tool: name for tool, name in required.items() if name not in passed}
if missing:
    sys.exit(f"Missing successful checks: {missing}")
for name in ("launchAll", "readerExposesLabeledNavigationAndAccessiblePageActions",
             "changingProgressKeepsSliderAndViewportStable", "readerControlsFitAtConfiguredScale"):
    if name not in passed:
        sys.exit(f"Missing successful check: {name}")
if not re.search(r"^OK \([1-9]\d* tests?\)", report, re.M) or "INSTRUMENTATION_CODE: -1" not in report:
    sys.exit("Incomplete or failed suite")
print(f"Verified output or behavior checks for {len(tools)} tools")

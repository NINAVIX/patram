"""Fail closed when mandatory release tests are absent, skipped or failing."""
from pathlib import Path
from xml.etree import ElementTree as ET

required = {
    "RecoveryTest": {"watermarkSurvivesRestartButDiscardDeletesOnlyTheStagedCopy",
                     "invalidWatermarkCannotClaimSelectedDocumentsOrOtherFiles"},
    "TemporaryFilesTest": {"generatedFilesMatchCleanupRules", "countsThenClearsOnlyAbandonedWork"},
    "CompressionSafetyTest": {"restoreCompressionThroughRealDraftFilter", "legacyCompressionModesAndInvalidValues"},
    "ToolReviewTest": {"restoreCustomSizes"},
}
for suite, names in required.items():
    root = ET.parse(Path("app/build/test-results/testDebugUnitTest") / f"TEST-com.patram.pdf.{suite}.xml")
    passed = {case.attrib["name"] for case in root.iter("testcase")
              if not any(child.tag in {"skipped", "failure", "error"} for child in case)}
    if names - passed:
        raise SystemExit(f"{suite} missing successful results for {sorted(names - passed)}")
print("Cleanup and compression recovery checks passed")

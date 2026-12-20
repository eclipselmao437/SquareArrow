# SquareArrow Bug Log

Format per entry: **Symptom** | **Root Cause** | **Fix** | **Regression Test**

- **M0-1:** **Symptom:** G1 :app:detekt failed with 3 issues (ComplexCondition in ChessArrowModel, ReturnCount in PillHandleView and OverlayService). | **Root Cause:** 4-clause boolean check and 6 return statements exceeded Detekt defaults. | **Fix:** Split bounds check and extracted handleHoldTouch / handleControlAction helpers. | **Regression Test:** G1 :app:detekt with maxIssues: 0.
- **M0-2:** **Symptom:** G8 Verify APK signature SHA-256 step exited with code 1 and no error output. | **Root Cause:** Pipeline under set -euo pipefail (find/sort/tail SIGPIPE or grep mismatch) aborted before error printing. | **Fix:** Replaced pipeline with bash glob for apksigner and explicit awk SHA-256 extraction with diagnostic logging. | **Regression Test:** G8 apksigner SHA-256 check on signed release APK.

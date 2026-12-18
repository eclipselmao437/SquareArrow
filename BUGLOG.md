# SquareArrow Bug Log

Format per entry: **Symptom** | **Root Cause** | **Fix** | **Regression Test**

- **M0-1:** **Symptom:** G1 :app:detekt failed with 3 issues (ComplexCondition in ChessArrowModel, ReturnCount in PillHandleView and OverlayService). | **Root Cause:** 4-clause boolean check and 6 return statements exceeded Detekt defaults. | **Fix:** Split bounds check and extracted handleHoldTouch / handleControlAction helpers. | **Regression Test:** G1 :app:detekt with maxIssues: 0.

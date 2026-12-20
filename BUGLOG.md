# SquareArrow Bug Log

Format per entry: **Symptom** | **Root Cause** | **Fix** | **Regression Test**

- **M0-1:** **Symptom:** G1 `:app:detekt` failed with 3 issues (ComplexCondition in ChessArrowModel, ReturnCount in PillHandleView and OverlayService). | **Root Cause:** 4-clause boolean check and 6 return statements exceeded Detekt defaults. | **Fix:** Split bounds check and extracted `handleHoldTouch` / `handleControlAction` helpers. | **Regression Test:** G1 `:app:detekt` with `maxIssues: 0`.

## M0-3 — Galaxy A21s Overlay Leak Fix, 4-Corner Calibration, Adaptive Logo, 3-Method Controls & Built-In Chess Engine
- **Symptom:** On Samsung Galaxy A21s, holding the pill and dragging with a second finger resulted in `0/5` arrows and `18` leaked touches (selecting pieces underneath on Chess.com). Manual calibration opened over SquareArrow instead of Chess.com and had only 1 corner handle. App lacked a custom launcher icon and needed modern UI, multi-select arrow techniques, and a commercial-safe playable chess engine.
- **Root Cause:** `OverlayService.PILL_FLAGS` and `ACTIVE_CANVAS_FLAGS` omitted `WindowManager.LayoutParams.FLAG_SPLIT_TOUCH`, preventing Android's InputDispatcher from splitting the second finger to `ArrowCanvasView` while finger 1 held `PillHandleView`. `CalibrationActivity` was an Activity instead of an overlay window. `AndroidManifest.xml` had no `android:icon`.
- **Fix:**
  1. Added `FLAG_SPLIT_TOUCH` to `PILL_FLAGS` and `ACTIVE_CANVAS_FLAGS`, plus quick-tap **Draw Lock** mode on `PillHandleView` / `GestureStateMachine`.
  2. Added `FloatingCalibrationController` (full-screen overlay with 4-corner `CalibrationGridView`) launched from notification or the app (auto-minimizing SquareArrow to calibrate directly over Chess.com/Lichess/YouTube).
  3. Added custom adaptive vector launcher icon (`ic_launcher`, `ic_launcher_round`, `ic_notif_arrow`) and modern 3-tab dark obsidian/emerald Chess Studio UI (`Play`, `Overlay`, `Controls`).
  4. Added 3 multi-selectable arrow drawing techniques (Pill, Double-Tap & Drag, Tap & Hold with 50ms–5000ms slider) and 4 arrow color presets.
  5. Added a 100% pure-Kotlin commercial-safe chess engine (`ChessBoard`, `ChessEngine`, `MoveExplainer`, `PlayableChessBoardView`, `ChessEngineTest`) with Takeback, Best Move arrow, evaluation badge, and plain-English move explanations — zero GPLv3 restrictions.

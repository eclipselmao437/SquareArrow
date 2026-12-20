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

## M0-4 — Two-Stage Non-Blocking Calibration, Double-Tap Pill Calibration, Flagship Logo, 4 Textured Themes & Animations
- **Symptom:** Tapping "Calibrate over Chess app" dropped the user onto One UI Home Screen and immediately locked the screen with the full-screen calibration grid over the wallpaper, preventing opening Chess.com to see the board. User also requested richer board textures, animations, multiple app/board themes, and a flagship launcher logo.
- **Root Cause:** `MainActivity` called `moveTaskToBack(true)` while `FloatingCalibrationController.show()` immediately attached a full-screen touch-blocking overlay window.
- **Fix:**
  1. Upgraded `FloatingCalibrationController` to a two-stage flow: Stage 1 is a compact non-blocking top banner ("Open Chess.com / Lichess -> tap Align Grid Now") so the user can freely navigate to a live board; Stage 2 shows the 4-corner grid with a one-tap **Snap Full Width** button and **Switch App** toggle.
  2. Added **Double-Tap Pill** shortcut (`PillHandleView.onPillDoubleTap`) to launch calibration directly over Chess.com without leaving the game, and made `MainActivity.launchCalibrationFlow()` launch Chess.com/Lichess directly if installed.
  3. Upgraded adaptive launcher logo (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`) with radial obsidian-emerald chess tile mosaic, glass sheen, and metallic gold L-shaped knight arrow.
  4. Added 4 textured `BoardThemePreset` themes (`Emerald`, `Walnut`, `Cyber`, `Obsidian`) with procedural textures, smooth 170ms piece-glide animation, glowing hold-to-draw progress ring, pill press-scale animation, and tab cross-fade transitions.
  5. **Regression Test:** Added `RealBoardSimulationTest` simulating Galaxy A21s (`720x1600`) Chess.com portrait board coordinates, Draw Lock, knight arrow geometry, and theme presets; verified with G1 + G2 + G8 CI gates.

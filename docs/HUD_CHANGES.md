# Dynamic HUD changes

## Layout no longer flips to Codec during gameplay
- New `HudEstado.java` filters the raw `estadoJogo()` reading for both dynamic HUDs.
- Gameplay -> Codec/Menu now needs a steady reading for 1.2 s (was 0.36 s). Back to gameplay stays quick (0.24 s).
- While a finger is on the stick, camera, or a gameplay button, a Codec reading is ignored (up to 6 s).
- Pressing the on-screen Codec button skips the delay (0.24 s) for 2.5 s, so real codec calls still open fast.
- Tunables are the constants at the top of `HudEstado.java`.
- Debugging: `estadoJogo:` lines in the game log show which memory flag changes (cut / gp / sv / co / cod2).

## Style 2 (DynamicHudView2) layout
- Phone-shooter thumb arc: the big button sits at bottom-right (THUMB_X/THUMB_Y); the rest fan out on an arc around it.
- Same anchor in every layout (Free, First person, Codec, Cutscene).
- Fire and CQC no longer overlap. Quick slots in the top corners, Codec/Survival small at top-centre.
- Centre-right is left empty for camera swipes. Idle buttons are 50-85% opaque, 100% while pressed.
- Round buttons are hit-tested as circles (no stolen corners between neighbours).
- `LAYOUT_VERSION` 4 -> 5: saved style 2 layouts reset once so the new defaults show up.

## Optimization (both dynamic HUDs)
- No per-frame/per-touch allocations (reused button list and RectF).
- Camera-swipe MOVE events no longer redraw the HUD (only stick/D-pad movement does).
- Button images are decoded once on a background thread at start (no hitch on the first layout switch).
- Polling and camera ticks stop while the app is in the background.

## Faster, more direct camera swipe (both dynamic HUDs)
- Camera sensitivity range is now 0.5x - 20x (was 10x), default 14x. Existing installs get a one-time bump to 14x. Aiming sensitivity keeps its value but also has the 20x range.
- Slow drags used to be dropped below ~19 dp/s; they now always move the camera.
- The camera is paid out in full each frame (was 60%), so there is no trailing lag.
- Stored finger travel is capped to a few frames (was 120 dp): the camera stops right after you lift your finger.
- Small swipes get a slight boost (response curve 0.8), so it feels direct rather than like a stick.
- Camera steps are synced to the display refresh (Choreographer) instead of a fixed 16 ms timer, so 90/120 Hz screens are smoother.
- Tunables: CAM_FULL, CAM_CURVE, CAM_CARRY, CAM_DEAD in the HUD view classes.
- Limit: full tilt is still the game's own maximum turn speed; sensitivity only changes how fast the swipe reaches it.

## Menu / settings animations (ArranqueTelaCheiaMGS3HD)
- Pages (Settings, Mods & Localization, Save Files, Gallery) fade in; their title, rows and sections then rise in one after another (`telaAnim`, `cascata`).
- The main menu items slide in from the right when you come back to it (the first-launch title intro is unchanged).
- Buttons press in slightly and spring back (`botaoItem`).
- Section and drop-down expand/collapse use one smoother transition (`animaLayout`), and the +/- sign pops.
- All of it respects Android's "remove animations" / animator-scale setting.

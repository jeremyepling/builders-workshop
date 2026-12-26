# Verifying Block & Brush

Run `./scripts/new_field_day_world.ps1 -Target 26.3 -Loader fabric -Destination <new-folder-in-client-saves>` to prepare a fresh manual playtest save. Add `-AllFirstParty` for a client with all four first-party mods. `-SourceArchive` selects a specific matching baseline. Open the new save and use the Block & Brush practice station for the Mallet and Paintbrush. The existing Brush Studio scripts still create their own controlled fixtures. [Build missing Field Day baselines with the workspace recipe.](https://github.com/jeremyepling/minecraft-workspace/blob/main/workspace/docs/test-worlds.md)

Use JDK 25 and the local wrapper. Default to `./gradlew :26.3-fabric:test :26.3-fabric:assemble -PskipPlaytestSync` with focused test filters. Other versions and loaders are opt-in locally. Use Invoke-MinecraftCheck with Build for Gradle checks, Headless for server tests and ScriptedClient for the in-game fixtures. Use a private game directory and check the input guard.

### Automated checks without launching the game

Run `./Invoke-MinecraftParity.ps1 -Checkout <workshop-checkout>` from the Minecraft workspace. It runs `:test`, `:assemble` and `:compilePlaytestJava` on every version and loader without modifying installed profiles. CI discovers the same targets and runs the Chisel and material freedom scenarios on all of them. Modern NeoForge also runs the broader edit and history suite. For pushes explicitly requesting no game launches, include `[unit-only]` in the commit message. This skips only the push workflow’s GameTest server step. Pull requests and manual runs retain it.

MoveBoxTest covers signed offsets, air, overlap, displaced blocks and refunds, layers, saved roofs and inverse plans. MalletControlsTest checks player-relative horizontal signs, world-up vertical movement, axis switching, fractional inputs and retry ordering. EngineTest checks stale sources, inventory neutrality, metadata, reload and undo at the maximum transaction size. BrushSelectionTest checks that a wall’s layers stay in the same surface.

Run `:26.3-fabric:test --tests '*BrushSequenceTest' -PskipPlaytestSync` to replay the Paintbrush request regression. `USE,ACCEPT,ESCAPE,USE` must pass with the Escape reply still in flight. The late-reply control then delivers that empty reply and accepts the new selection. The fixture uses the real request tracker with one held stack and models inputs and replies. The Brush Studio case below exercises the in-game controls and preview.

ExtrusionTest checks that oversized hovers reject only known members for fewer than ten ticks and that the optimized Extrude plan preserves costs, refunds and exact block states. With the Paintbrush or Mallet, move across a connected face to check that its outline stays steady. The server reuses the ordered positions for hover. Change a neighboring block before selecting and verify that the click scans the live surface. A stale Mallet candidate must be rejected. The Paintbrush builds its stroke from the new surface.

### Palette Builder walls

Use the guarded command below with `-PaletteOnly` in place of `-BoxOnly`. Check one working palette, all eight pattern icons, direct swatch replacement and pinning, the automatic row and the full color browser. Click the working strip for the editor and a swatch to target it. Click the selected swatch again to toggle its pin without changing the wall. Use the pencil on a different saved row to open a copy. Check that the Palette heading is plain text. Check both Edit block states. The upper row opens the A controls, and the lower row opens the swatches. Each view outlines the target. Verify the first sampled block is pinned. Clear the pin and reopen J to check it stays automatic. Choose a middle block and check both sides regenerate. Close and reopen J before editing again and verify the same pin and preview. Set Calcite and Tuff at opposite ends of a fresh five-block Blend. Check the three intermediate shades form a gradient and Undo restores both the swatches and pin mask. Verify that the checkerboard toggles transparent matches and that the two icons shuffle materials and noise independently. Target an individual swatch in the inline color browser, replace it twice, then go back and click an A in the upper row. Verify the other slots and layout seed are intact. Compare the preview against the applied 31 × 17 wall. Verify that palette shuffle preserves the placement seed and noise shuffle preserves the swatches. Save two looks with identical blocks and different noise and a third with different materials. Compare each full preview and reopen J during comparison, then return to the separate draft. Confirm a new selection samples the new wall while the four most recent saves and All saved remain available. Right-click an A and an empty slot to check removal and addition. Test both Undo buttons independently after Load and Reset. Reshuffle smooth Patches and confirm the colors and pins stay put. Check saved palettes, support for falling blocks, Transparent blocks off and on, distinct oriented faces, one continuous grid per hue with one primary match per face and no accent-only entries, Ground on floating walls and variable Runoff below framed openings. Require `Palette Builder complete`, the mouse guard, screenshots and the Brush Studio pass marker.

### Survival Box and camera scenarios

The full Brush Studio client exercises Box and the Architect’s Camera after the editor, reach, and dimension checks. For a focused rerun, start in the installed workspace with JDK 25 and point the guard at the checkout being tested.

```powershell
./Invoke-MinecraftCheck.ps1 -Kind ScriptedClient -Checkout ../builders-workshop/main -Run {
    ./scripts/test_brush.ps1 -Target 26.3 -Loader Fabric -BoxOnly
}
```

Substitute `-CameraOnly` for the camera case or omit the switch for the full suite. Choose the same target and loader as the failure. Each invocation makes a disposable save. Require the hidden-window guard, the expected completion markers and a passing exit status.

- Box uses the wheel command handler to set the tool mode, then dispatches the bound middle-click, Attack and Use actions in the client. The test checks the server ray at both corners and the client preview before spending any stock. It checks a twenty-block open frame, a nine-column stepped extrusion, all 27 cells of a solid cube for Paint and Texture, with all four edits using the same supply of materials. Each Undo must restore the fixture and stock before the next edit. Saved palettes make the results reproducible.
- After Escape on a locked Paintbrush selection, a single immediate Use has to start a new preview before the cancellation reply arrives. The old reply must leave the new preview and its palette intact. The test drives Minecraft’s Use handler during the same callback as Escape to force the ordering.
- A same-slot brush replacement must discard the pending corner before further input. The headless `survival_material_freedom` case separately exercises stale server tickets.
- Camera saves two different views through flight controls. With a Mallet equipped, three cycle presses must visit the two views and return to the player without moving them or mining the glass target.
- The stale Move case deliberately invokes the client Use handler immediately after the integrated server places an obstruction. This keeps a periodic refresh from replacing the offer being tested. Other ordinary placement checks dispatch the bound Use action.

### Architect’s Camera

Run `:26.3-fabric:test --tests '*Camera*Test' --tests '*FlightTest' -PskipPlaytestSync`. CameraBookTest checks save, reopen, cycling, scope isolation and failed writes. CameraWorldTest covers world identity and multiplayer opt-in. CameraResourcesTest checks recipes, artwork and control hints. FlightTest checks movement, thin walls and loaded chunk boundaries.

In Survival, hold the camera and left-click a nearby block. Confirm flight starts at eye level with the same facing and the block intact. Fly with the movement keys, jump and sneak. Scroll with and without Ctrl and check that speed changes while field of view stays fixed. Right-click and hold to save one view and return to the player without using an item. Repeat looking into open air and save a second view higher up. Check the player stayed behind and both tripod and balloon markers appear while holding the camera.

Put the camera in the main inventory outside the hotbar, then the offhand. In both cases, hold a Mallet and press ] four times. Expect the first view, the second view, control of your character, then the first view again. Check C shows camera actions and the camera icon. Verify U and Ctrl+Z leave the build untouched. Left-click to edit, fly, cancel with Esc and reopen the original pose. Retry and save, then check the same slot changed and no slot was added. Exit and confirm the Mallet wheel works again. Rebind Cycle Cameras and repeat. Remove the camera and confirm the key does nothing.

With the camera in hand, repeat the four steps with separate taps of C. Double-tap C from the last view to open the first view directly. Hold C and release on a view. Check that a center release cancels. Switch to Grayscale with a lens in inventory, hide the HUD with F1 and take an F2 screenshot. Reopen after reconnect and check framing, lens and inventory. Delete just that view. Verify that cycling now alternates between the remaining view and your character. Confirm damage or loss of the camera returns control and another dimension starts with its own views.

### Sculptor’s Chisel

Run `:26.3-fabric:test --tests '*Chisel*' --tests '*EngineTest' --tests '*BrushPacketsTest' --tests '*ToolModelTest' --tests '*WheelActionTest'` for geometry, mode controls, costs, replay, sprites and the packet codec. The focused server case is `:26.3-fabric:runGameTestServer -PgameTestFilter=block_and_brush:survival_chisel`. The same case runs on all eight Fabric and NeoForge targets. Check the named case in `versions/<target>/run/gameTestServer/gametest.xml`. For 1.21.1 NeoForge, use `run/gameTestServer/logs/latest.log` in that target and verify the `block_and_brush:survival_chisel` batch and `All 1 required tests passed`. It sends requests to the server handlers with a Survival player, checks a stale middle block without re-aiming, replays the rejected revision, retries with fresh stock and tests all four modes. The leaf undo happens after the distance from the nearby log updates.

For a client check, start Branch on a solid block, pin a second point in the sky and aim at an endpoint. Cycle settings with Pick Block and adjust the highlighted value. Check that the list stays in cycle order and the gold highlight spans the active row. Before pinning, check that Branch offers a start point with no settings. In Trail, look into open sky and verify that the ground warning stays visible while Add point and Build disappear. Confirm that changing the offhand or pressing Escape clears the pins. Pin a Form, look away and verify that the volume stays centered. For Trail, use width 5 and different Center, Inner and Edge materials across a slope. Compare the preview to the committed strip and use Undo. Check all three Chisel tiers in the hotbar and both hands.

### Directional Extrude and Roof on 26.3 Fabric

Face south, select a north face, scroll down once, then add a second group by its top face. Both groups must preview one layer north and retain the first arrow. Confirm stock, apply, undo, then start a new selection on top and check upward extrusion. ExtrusionTest covers all six normals and inward carving.

In Roof, set two opposite wall-top corners and confirm the wheel changes style only after locking. Check all five silhouettes. Check that **Style Flat** is a single setting, then switch to **Rise**. Verify that the gold highlight moves from Style to Rise. Each row should show the name at left and its value at right. The scroll hint should stay in the controls without repeating a value. Check that only Gable and Shed offer Rotation and that its value changes by 90° per step. On a rectangle, Cone must reach the midpoint of each side with the same bounds as Gable. Repeat with a square and verify a centered circle. Adjust rise and overhang, confirm the footprint and costs, apply, then stay in Roof and left-click the saved piece. Adjust, apply and undo. Check that ordinary supports start a fresh roof and that a saved roof can serve as the second corner. The Mallet wheel should offer Outline, Circle, Extrude, Roof, Break and Move, with separate Undo and Redo buttons on the left. RoofTest covers geometry and EngineTest covers painted roof edits, reload and replay. The legacy gable fixture remains for old worlds.

### Two-corner selection across targets

Run `scripts/test_brush.ps1 -ControlsOnly -Target 26.3 -Loader Fabric` through the protected scripted client. The same fixture runs on the other version and loader pairs. Check both window and mouse confirmation messages for SDL clients. The fixture switches to Box, verifies the first corner survives Pick Block, selects two cells, cancels and uses Backtick to return to Surface. With the Paintbrush sidebar open, walk, jump, sneak and strafe using a rebound key. Check that the 20 preview cells stay visible and the server sees movement without any change to the wall or inventory. Close the sidebar mid-strafe and check that movement stops before releasing the key or restoring the binding.

Run SelectionBoxTest, SelectionChoiceTest, BrushSelectionTest, BrushPacketsTest and the survival_material_freedom GameTest. The scenario checks a hollow frame, a two-layer wall, a sky commit after Extrude, hidden paint targets, stale corner tickets and paid Undo.

Check middle-click and Backtick while aiming at a block and into the sky. Switch Path or Surface to Box, pick the first corner and verify neither shortcut can discard it. Lock the second corner and cycle the available settings. Break and Move should never advertise Surface. In Paintbrush add a second box, cancel its first corner with Escape, then change treatment and confirm the existing selection still uses Box.

### Outline, Circle and Extrude on 26.3 Fabric

Run MalletMeasureTest and MalletRulerTest. Aim at a corner of an 11×6 wool wall along X. Check **X 11 odd** and **Y 6 even** in Measuring, with gray axis labels and near-white values. The translucent vertical guide should span all six blocks in column six. The horizontal guide should span all eleven blocks along the seam between rows three and four. Aim near the opposite corner and check that both guides stay centered. Repeat on a wall along Z and a flat floor. On a single row, the center mark should span just one block face. Switch between Break and Outline with an empty offhand. The same measurements should appear in both. Start an Outline and verify Segment stays separate. Look into the sky to clear the guides and both counts, even if the ghost remains.

Check a sunlit white concrete wall for dark teal guides and a black concrete wall for pale mint guides. Try oxidized copper as well. With the crosshair stationary, replace the white wall with a matching black one, then restore the white wall and change noon to midnight without nearby light sources. Confirm the guides respond to material and light changes while keeping their width and span. Repeat with an Iris shader pack. Check that Mallet and Paintbrush outlines keep their usual colors.

Switch to Move before selecting a corner. Check that **Move** and **Aiming** share one header and the only action is Pick start. Pick two corners and verify that the header shows the movement axis and Esc hint. Check that Confirm move appears only after a valid nonzero offset. Aim into the sky and verify that Change end disappears while scrolling and confirming remain available. Check the selected count, dimensions and offset after scrolling. In Survival, preview a build with too few materials and check the shortage in red. Check that a long warning wraps above the next panel.

In Extrude, select the top of a three-block-high wall and scroll to +2. Check Distance +2 and Total height 5 odd. Scroll to −1 and check Total height 2 even. Switch back to Break and check that Total height disappears.

Run LineDraftTest, PathPlannerTest, CirclePlannerTest, ExtrusionTest, MalletControlsTest and EngineTest. Draw a flat line and check that scroll does not change height. Place a circle at radius three, verifying the empty center and 16 blocks. Aim at a saved line in Outline mode and verify only the target preview appears. Left-click a start and right-click a new endpoint. Check the last segment, its cost and one-step undo. In Break, compare right-clicking the live end with locking it first. Both cuts must refund and undo the same box. Before each undo, aim at another supported block without changing tools or modes. Verify a rendered 1-by-1-by-1 offer with no corners, errors or stale box dimensions in the HUD, then check again after the periodic refresh. Choose Extrude to see the connected boundary. Check for red X marks on each exposed face when carving.

In Break, left-click two opposite corners at different depths. Verify the preview includes the hidden layer, skips air, and shows dimensions and refund counts under the controls. Left-click again to move the opposite corner and lock it again. Verify Escape cancels before and after pinning. Right-click to remove the entire box and undo once. Check that an unsupported cell prevents the whole cut.

Select Extrude explicitly on a top face. Preview height +40 with the Basic Mallet. Aim above the horizon, scroll back to +1 and right-click while still looking at the sky. Verify one new layer and undo.

Stage two horizontally diagonal red blocks with a third red block underneath one, two separate white blocks and a disconnected red control. Start with 8 red and 11 white wool in Survival. Select red, scroll to +1 and add white. Verify both groups preview at +1, then apply. Expect 6 red and 9 white in inventory. Undo once. Reselect both groups and scroll to −1. Only the four selected top blocks should show red X marks. Apply, verify 10 red and 13 white, then undo and verify the original stacks and world. Check for zero drops and an unchanged control throughout.

### Adjusting a pinned preview in open air on 26.3 Fabric

Start each case in Creative. Left-click a real face and let the selection appear. Turn toward clear sky before scrolling. Keep the crosshair off blocks through the right-click unless the case calls for a new target. Check that scrolling leaves the hotbar slot unchanged.

- **Extrude**. Select the top of a hollow 6×6 stone perimeter three blocks high. Scroll up ten steps. Expect 20 selected, Distance +10, Total height 13 odd and 200 placements. The live ruler and hover candidate should disappear. Right-click and check all four walls, the empty interior and the untouched exterior.
- **Extrude stops**. Set a blue concrete block two spaces above a floor and leave three spaces to a stop above it. Select the top, tap Backtick to reach Stop and scroll up once for Obstacle. Verify Distance disappears. Tap Backtick for Direction and scroll up once for Down. Apply and verify only the two lower spaces fill with blue concrete. Both stops stay intact.
- **Player**. Select a west wall facing east. On Stop choose Player and walk east while looking into the sky. Confirm that the last preview column ends just west of your bounding box even when you stand off to one side. Put a nearer solid block in one row and verify that row stops earlier. Cross a block boundary, wait for the new preview and apply. Check Total height and Undo.
- **Rows**. Put a ceiling two air blocks above a 4×3 pad. Click the top of its northwest block near the north edge. Set Stop to Obstacle. Cycle through Direction to Rows, aim into the sky and scroll up once. Only the four northern columns should preview eight blocks. Scroll up again for sixteen blocks and down twice to restore all twenty-four. Return to one row and apply. Check that only those eight spaces changed and Undo restores them. Select again near the west edge. Confirm Distance 0, All, Manual and Up. Scroll to +2, cycle once to Rows and scroll up once to preview the three western columns. Press Escape, select a single block and verify that Rows is absent and Distance is zero.
- **Circle, Form and Paint**. Scroll a pinned Circle from radius two to three, a pinned sphere from diameter four to five and a locked white Paint stroke from 100% to 90% and back. Confirm each edit at its original location.
- **Trail**. Pin one start on flat stone. Aim seven blocks east until the route appears. Look into the sky, widen the route from three to five and try both clicks. The route should still be visible with one pin and a prompt to aim at the ground. Verify unchanged stone before turning back. Aim seven blocks west of the start and right-click. Only the west route should be built at width five.
- **Branch**. Pin the start on the ground. Aim into open air and then raise the crosshair. Check the endpoint follows the new aim eight blocks from the eyes. Right-click and verify the branch reaches that second air point.

### Wider compatibility checks

Use `./scripts/test_brush.ps1 -Loader NeoForge -Ecosystem` and repeat with Fabric. Supply -ModsDir or -ModJars for isolated builds. Confirm all five loaded IDs, the held tool’s response to C and J, preview rejection after an external edit and material counts around apply and undo. Run the standalone brush case without -Ecosystem. Filter the NeoForge server tests with `-PgameTestFilter=block_and_brush:survival_*`.

Run `./scripts/test_brush.ps1 -Loader NeoForge -ControlsOnly` and repeat with Fabric through the protected scripted launcher. Inspect the `controls-*` captures for smooth sector edges and a whole wall with no block cursor. The case checks adjacent columns on the next tick, cancels a center release, replaces an identical stack before release, then verifies four Survival edits and the exact refunds from wheel, U, Ctrl+Z and click. Left-click a second surface, verify that same-tick Use cannot confirm the earlier preview, remove the surface, and choose Sample on the wheel. A two-block test closes a blue preview with Escape, verifies the unchanged wall and inventory for four server ticks, turns away, then holds Use. Only the original pair may change, and one undo must restore the entire ledger. The replacement is simulated on the client to isolate the release handler. The travel case covers server-side replacement.

Inspect the Mallet and Paintbrush captures from the ecosystem run. Check that the held tool sits in the center and each icon and label fits inside its wedge. The brush wheel has Paint, Texture and Sample. Paint and Texture open the same eight-pattern sidebar. On each editing tool, check Tab focus on Undo and Redo to the left. In the Mallet fling captures check the highlighted action beyond each button. The ledger must change exactly once per gesture, including a click followed by release over the opposite action. `ToolModelTest` checks that each distinct action has a unique transparent 16×16 sprite drawn from the six Block & Brush item textures.

The standalone case checks the fresh Blend mix before choosing Solid. Frames 03-blue and 03-red check that replacing a swatch updates the preview before Apply. The test applies red, then verifies that Undo returns the red wool and leaves the blue wool untouched. Frame 16 checks the suggested block face against its texture.

The standalone case uses real Attack, Use and Pick bindings. It checks a Survival face at exactly 30 blocks, a miss at 30.5, a Creative Mallet anchor at 29.5, a three-color sample with a contrasting offhand, and a material in the inline color map. It also builds and undoes a roof from 30 blocks away. Inspect frames 13–16 for the purple surface boundary, single-block outline and unobstructed swatch faces. `PigmentsTest` checks every Creative anchor at the 64/65 and 143/144 transitions. `OutlineEdgesTest` checks seams and openings.

Inspect Mallet frames 14a and 14b for 80% opaque wool inside a thin white boundary and an obstructed cell with a red outline. The scroll check drives Minecraft’s mouse handler on the same wall before anchoring, while anchored and after releasing the anchor. It verifies the selected slot on the client and server. At 1280×720, expect 2–3 white pixels across a single edge with no black rim on either side. Check both sides of the outline and allow for overlapping front and rear edges on distant Mallet previews. Frames 16b and 16c show resizing and moving a remembered wall. Test the axis binding with a tap followed by ordinary wheel input. Check that changing height in Creative flight preserves altitude and that releasing the anchor restores the starting axis. The client applies and undoes both, then checks the full roof at maximum reach. The Survival server case `survival_mallet_edit` refuses a five-block refund with only three spaces, preserves a named stack and retries after making room. The survival_mallet_move case obstructs a shifted wall before placement, checks that the refusal spends no wool, then verifies the retry and undo on both planes. Run all fifteen registered 26.x NeoForge cases with the wildcard above.

- `survival_barrel_viewers` opens the same barrel for a Creative editor and a Survival guest. A journal save fails after Undo removes the barrel and spills both named stacks. Both original menus must stay connected to the restored barrel. The guest picks up and returns a stack before and after the editor closes. Reopening both menus and retrying Undo must spill exactly one copy of each stack and leave both inventories empty.
- `survival_mallet_neighbors` checks reversible placement in cave air near glass and sand, and refuses to drop a supported falling block.
- `survival_mallet_multiplayer` uses two connected Survival players and reopens the journal while the server is live. Alice cuts one cell from a wall and Bob moves it. Alice's refused undo must leave her stock, the 19 moved cells and both histories intact. After Bob undoes the move, Alice can restore the original 20-cell structure once.
- `survival_mallet_distance` grows a reachable four-row floor by a distant row and replays it in both directions.
- `survival_mallet_confirm` exercises one-shot confirmation and stale plans. The standalone client also exercises an early held click during rapid scrolling, Pick Block while editing and a rejected anchored Move. Check that the next hover drops the offset before changing the slot, mode or aim.
- `survival_brush_refund` fills the inventory, stages a refund, retries with space and checks both ordinary and named stacks.
- `survival_brush_upgrades` posts the two dimension-change events, checks expiry of the old plan and crafts both upgrades through the recipe manager. It also checks that another dimension’s Apply and Cancel cannot consume a live selection. The event check does not simulate portal travel.

Use `./scripts/test_brush.ps1 -Loader NeoForge -TravelOnly` or `-Loader Fabric -TravelOnly` with the protected scripted launcher for a focused check. It includes a selected surface interrupted by travel before Apply, a same-tier brush replacement, a real save and rejoin, stale replies and cancellation, and switching stacks while the wheel is open. The normal standalone run includes these checks.

The standalone `DimensionPlaytest` uses real server teleports at matching coordinates between the Overworld and Nether. It crosses with pending and acknowledged edits, including a round trip with no intervening selection. The server probe tries stale confirmations before a new hover can mask a leak. Normal Use places a 5×4 wall and a 3×4 wall. The fixture exercises the wheel’s history dispatch directly, verifies both dimensions after undo and redo, and requires all 64 wool back at the end. Other steps exercise typed commands and wheel controls separately.

`EngineTest` uses separate player IDs and a reloaded journal to reproduce a cut followed by another player’s move. It asserts that the rejected undo leaves inventory, geometry and history intact, then retries after reverting the move. To compare lookup cost, run `./gradlew :26.1.2-neoforge:test --tests '*PieceLookupBenchmarkTest' --rerun-tasks -PskipPlaytestSync`. Read the JUnit XML output for the median of 31 measurements after warmup. The test compares identical walls and stale cells with 0, 100 and 5,000 unrelated walls. Candidate counts and result equivalence are assertions. Timings vary with machine load.

The standalone case includes a first-person comparison at 1280×720. Compare the head and handle at the screen edges, grip angle and visible faces with the vanilla tools.

| Frames | Comparison |
| --- | --- |
| 17–24 | Main hand, empty offhand. Paintbrush and Mallet at base, reinforced and masterwork tiers, then vanilla iron pickaxe and iron axe. Every opaque pixel of each Block & Brush hotbar icon must match its source RGB color. |
| 25–28 | The same camera after pressing F to move the base Paintbrush, Mallet, iron pickaxe and iron axe into the offhand in turn. The main hand must be empty. Both hand checks wait for the swap to settle and look for wood on the held side and pale bristles on each brush. |
| 29–32 | The four tools from the offhand comparison, left to right in the same order. Inspect the silhouette, scale, bob and rotation across all four frames. |

For the ground view the player drops each tool with Q onto white concrete. The server checks that one intact stack landed and none stayed in inventory. It lines up those same entities 0.8 blocks apart, two blocks ahead. The camera looks down 33° at 44° FOV with the HUD hidden. Minecraft chooses each starting angle independently. Frames about 16 ticks apart sample roughly 45° of rotation per step. The case checks for a visible silhouette in each quarter of the frame and verifies that the same four entities remain.

The NeoForge brush GameTest also round-trips building materials and rotated pillars. Survival and Creative share edit eligibility.

[Integration contracts](../INTEGRATIONS.md) · [Workspace verification](https://github.com/jeremyepling/minecraft-workspace/blob/main/workspace/docs/testing.md)

## Main builds

The [shared patch action](https://github.com/jeremyepling/minecraft-workspace/blob/main/workspace/docs/release-management.md) advances `mod_version` once per push that changes packaged content. Use the workspace playtest build to advance the patch locally and verify the installed jar. Keep CI in the background. An explicit version increase in the same push takes precedence.

### Extrude burst and Creative HUD

On a fresh multi-row selection, check the list and cycle in order from Distance to Rows to Stop to Direction and back to Distance. In Obstacle or Player, verify that the list starts with Rows and Stop remains highlighted. A single row should skip Rows. If a server response hides the active setting, the highlight should land on Stop and the next tap should select Direction. After both Apply and Escape, start a new selection on a different face. Verify that it uses that face, highlights Distance at zero and restores Manual and All.

Scroll a selected surface rapidly through +1, 0 and −1. Apply, No changes and Carve should occupy the same row, with no mouse icon at zero. Check that the setting highlight and left-click hint stay in place while waiting for replies. Click before the updated outline appears and verify that no edit occurs. Release and click again once the new preview appears. Repeat with a pinned Chisel shape and a selected Paintbrush surface. Check that comparing the original hides Apply and that shortages still show a single warning.

Select two different materials, leaving one outward destination occupied. Send 96 upward wheel steps and 95 downward steps in a single client tick. Check that Use stays unavailable while pending, the rendered distance settles at +1, and Resources reports one placement and one skipped block. Turn the camera, then scroll down two steps and verify two removals. Creative hides material counts, stock and refunds. In Survival, check costs against the world and inventory after apply and undo. Repeat with a changed hover group before another selection to verify the server rescans on click.

## Preview performance

Run PreviewReuseTest and ExtrusionTest on Fabric 26.3. To repeat the synthetic connected-face benchmark, set WORKSHOP_BENCHMARK=1 in the environment and run the Gradle task `:26.3-fabric:test --tests '*SurfaceBenchmark' --rerun-tasks` through the workspace build wrapper. Read SurfaceBenchmark's XML standard output. Each size has 15 warmups and 31 timed full searches over an in-memory wool plane, then 100,000 membership checks. These measurements exclude Minecraft world access, serialization, network latency, rendering and server click validation. Compare like-sized fixtures and avoid timing gates in CI.

Run `StrokePalettesTest` for live sampling, ordering and per-mode drafts and `BrushUpgradeTest` for legacy data and saved palettes. The headless `block_and_brush:survival_material_freedom` case exercises a mixed wall, a stale preview, exact slab replacement, a 3×3 cut through a painted log, a failed Undo with a named reserve, a funded retry, Move and Extrude. It checks that operator blocks stay out of the editor and that the picker includes trapdoors and excludes carpets.

On a single wall, open a fresh Texture palette. Click a swatch, go back, then click an A in the upper row. Confirm that the target is highlighted without changing the preview. In both views, choose another face within the same color group. Check that the highlight follows the click, the preview updates and every grid position stays fixed. Check that the blue and gray groups have lighter rows at the top. Scroll down the neutral column from white through gray to black, checking that the preview is unchanged. Choose a block in a different cluster and verify the outline moves without a scroll jump. Type a block name in both editor modes and verify movement keys only enter text. Choosing a result clears the search and selects that block in its group. With a plain wall selected, check that birch log shows a full tile of end grain, birch wood shows bark and each has the correct hover name. Check that new logs point out of the surface and that changing log species preserves a sideways axis. Select each of the south, east, top and bottom faces of a block, look away, then reopen the editor. Verify the smithing table swatch shows the front, side, top and bottom respectively. Check that the wall offers separate side and end textures for a quartz pillar. Choose the end, confirm the preview and applied pillars face the surface, then undo and verify the original wall. Choose a hue and confirm the selected swatch remains outlined. Verify Nether Quartz Ore and Red Nether Bricks share red, Sculk sits with black, light pinks and amethyst join purple, and diamond, light blue and blue ice share a column. Check oak planks, oak log, oak wood and both stripped oak faces in both brown and yellow. A grid click on a shared face must preserve the visible layout and scroll. Scroll across a shade boundary and click a block. The block stays in place and the selected shade updates. Choose Patches, change the second swatch and save the palette. Switch patterns, change the colors, then load the saved row. Verify that the saved colors, pattern, noise and pins all return. Save three rows with identical swatches, two differing only in noise and two differing only in pins. Clear the selection, then check each row from a different draft. Check Undo and the next palette shuffle against the originals. Check that the actual blocks stay unchanged before confirmation.

Run `PreviewServiceTest` for the shared quote, all blocked cells, connection changes, remote replay and tier limits. `SettingsPolicyTest` and the controls tests cover which selections depend on the offhand, stop choices and numeric bounds. `PreviewOfferTest` and `PreviewRequestsTest` cover rejection, acknowledgment, withdrawal, late replies and duplicate use. `EngineTest` exercises stale roof tags across reload, a missing member at replay and treatment retention across multiple players’ histories.

PreviewBindingTest changes one part of a quote at a time, including replacement with an equal but distinct stack. StrokePalettesTest checks automatic sampling and per-mode drafts. JournalAccessTest verifies corrupt history preservation, backoff and recovery. EngineTest covers a skylight, a missing chunk and replay. See [persistence benchmarks](persistence-performance.md) for the opt-in timing run.

FillTest covers all six directions, multiple runs, open columns and adjacent stops. The survival_mallet_fill server case removes a stop after preview and verifies refusal before a paid retry, undo and redo. The scripted brush check verifies that V leaves the preview visible in the sidebar and in the world. Check that Reset and Apply share the bottom row at normal and narrow widths.

## Development

Read [the edit engine design](../ARCHITECTURE.md) for the storage contract and failure boundaries. Run the Gradle wrapper with JDK 25 and a Java 21 toolchain for 1.21.1.

```powershell
./gradlew.bat test assemble -PskipPlaytestSync
./gradlew.bat :26.1.2-neoforge:runGameTestServer "-PgameTestFilter=block_and_brush:survival_*"
```

The JUnit suite runs without a game window. The 26.x NeoForge server tests exercise the edit service and brush request handler with a Survival player. Run the server cases with `-PgameTestFilter=block_and_brush:survival_*`. For any supported client, use the Minecraft workspace launcher with `-Kind ScriptedClient` and `-Run { ./scripts/test_brush.ps1 -Target 26.3 -Loader Fabric }`. Change the target and loader to match the client. Add `-TravelOnly` to isolate travel and reconnect checks. The standalone run transfers a Survival player between the Overworld and Nether at identical coordinates, checks that selections expire, then builds and undoes a different wall in each dimension. It creates a disposable world and saves framebuffer captures under `.tmp/brush-studio`. Pass `-SodiumJar <path>` to the same script to test a 26.1.2 NeoForge Sodium jar. The script copies it into the disposable instance and checks the loaded version.

Use `-MaterialPreviewOnly -MaterialPreview4K` for a fixed-camera comparison of an empty hand and a Mallet preview against white wool. Repeat with `-Shaders` to copy Iris, Sodium and Complementary Reimagined from the matching profile into the disposable instance. The test checks the active shader pipeline and checks for red wool color and texture inside the outline. At 3840 by 2160 it also checks that the edge is within one pixel of the five-pixel vanilla stroke. Omit `-MaterialPreview4K` for 1280 by 720. The previous `-WashOnly` and `-Wash4K` names remain aliases.

## Sketchbook and Move controls

Run `./scripts/test_brush.ps1 -Target 26.3 -Loader Fabric -SketchbookOnly` under the workspace ScriptedClient guard. The disposable Survival fixture uses an asymmetric three-color sample and a separate Cut source. Check the original, destination and inventory after each edit and undo. Read the server ray checks before diagnosing a missing anchor. The fixture opens the library from the wheel, sets the name in the edit box and clicks Save and the saved plan row. The Y flip case checks that a bottom slab becomes a top slab, then checks the Undo refund. A fresh Sketchbook must load and paste the saved plan in a second world in the same game directory. BlueprintLibraryTest checks that players and instances have separate libraries and that a partial roof loses its controls.

## Optional storage

Run `block_and_brush:survival_material_freedom` on the normal headless server without providers. Check the named case for a shulker swap after preview, retry, mixed-slot priorities, named reserves, loose Undo refunds, Creative, full-inventory refusal and retry on payment and Undo. Check that interrupted backpack batches restore only the completed withdrawals, oversized recovery pays in installments and missing mod items retain their credit. The same case protects hanging spore blossoms during ceiling removal and two-cell painting, and exercises a ladder backing swap and Undo.

Use `python -B scripts/provider_matrix.py plan` to list the supported GameTest targets. [The storage matrix](../gradle/providers.json) supplies the same optional dependencies to Gradle and the Workbench runner. Standalone builds keep the adapters compile-only. These scenarios construct isolated networks and inventories in the GameTest world.

Run the following from the checkout in this workspace. Use a new evidence directory for each target and attempt. Add `--offline` once the pinned dependencies are cached.

```powershell
../../../workspace/Invoke-MinecraftCheck.ps1 -Kind Headless -Checkout . -Run {
    python -B scripts/provider_matrix.py run 26.1.2-fabric --evidence .tmp/storage-26.1.2-fabric
}
```

With `--evidence`, the runner first verifies `survival_material_freedom` without any storage providers. It then runs the pinned set and checks each loaded mod ID, including GuideME and Sophisticated Core where required. Inspect `result.json` for the loaded versions and passing cases. The runner saves fresh server logs and XML reports for both runs. On 1.21.1 NeoForge it checks the named batches and required pass count in the log because this loader omits XML. Without `--evidence` it only runs the provider cases.

| Case | Setup and required outcome |
| --- | --- |
| `survival_storage_refined` | On 1.21.1 and 26.1.2, both loaders, pair a Mallet with Refined Storage and switch to the Chisel. Leaving wireless range invalidates the previous quote. A local payment succeeds, then returning spends three wireless bricks. |
| `survival_storage_providers` | On each NeoForge target, link AE2 and switch tools. A second player cannot reuse the link. Paint three blocks using one ME brick and two carried backpack bricks, leaving named stock, shulker and loose stock untouched. On 26.4.1 all three come from AE2. Undo restores stone and refunds loose bricks. |
| `survival_storage_curios` | On 1.21.1, 26.1.2 and 26.3 NeoForge remove an equipped Sophisticated Backpack after preview. The stale exchange must change neither inventory nor world. Re-equip and retry to spend two plain bricks, preserving one plain brick and a named reserve. |

On 1.21.1 NeoForge run the guarded headless task `:1.21.1-neoforge:runGameTestServer -PworkshopStorageTests=true -PgameTestFilter=block_and_brush:survival_storage_* -PskipPlaytestSync`. Confirm the log lists AE2, GuideME, Refined Storage, Sophisticated Backpacks, Core and Curios and that both `survival_storage_providers` and `survival_storage_refined` run. Require two passing cases. A zero exit status can also occur on mod loading failure. Keep the option off for standalone and package builds.

### Storage lifecycle regression

Run from the checkout under the headless workspace guard with JDK 25. The runner needs an existing accepted server EULA. Pass `--eula <path>` if the local Field Day copy is unavailable.

```powershell
& ../../../workspace/Invoke-MinecraftCheck.ps1 -Kind Headless -Checkout . -Run {
    python -B scripts/storage_lifecycle.py 26.3-fabric 1.21.1-fabric 1.21.1-neoforge 26.1.2-fabric 26.1.2-neoforge 26.3-neoforge 26.4.1-fabric 26.4.1-neoforge --providers
    if ($LASTEXITCODE) { throw "Block & Brush lifecycle regression failed" }
}
```

Omit `--providers` for standalone runs or list one target for iteration. The provider run uses the official dependencies from Gradle on compatible targets. It checks the mod IDs in each server log and prints their loaded versions. Fabric 26.3 and 26.4.1 run standalone.

Each target creates a private flat world under `.tmp/lifecycle/<run>/<target>`. The peer is embedded. Minecraft runs as three separate dedicated server processes with real player saves. Verify all three PASS lines per target and keep the matching phase logs.

1. **Seed** pays from a named shulker, leaves a second paint pending and exercises disconnect, rejoin, dimension travel and respawn with inventory kept. Linked providers must be inaccessible after the storage chunk unloads. Even a retained payment handle must refuse the edit.
2. **Reopen** checks a clean restart, unloaded Undo, load and retry, duplicate Undo and Redo, shared links, guest isolation and provider balances. After a full save, the test deliberately halts only its disposable server JVM between a mixed payment and the world change. The payment uses two of four recovered diamond blocks and one loose brick.
3. **Verify** requires the original world, history, four loose bricks and four unclaimed diamond blocks. Collection must succeed once. Rejoining must preserve the receipt. Losing the mod attachment must block a second claim. With normal drops enabled, death must leave exactly four recovered diamond blocks on the ground.

The interrupted payment uses credit from an injected failed withdrawal. Live provider payments complete before the checkpoint. This test does not establish atomic saves across Minecraft, Block & Brush history and independent mod storage.

## Survival target inventory

CI and Workbench read [the standalone case inventory](../gradle/survival.json). Update it alongside registration. Preview a target with `python -B scripts/survival.py 26.3-fabric --plan`. Add `--case block_and_brush:survival_chisel` for one exact case. Run the same command without `--plan` inside the workspace headless launcher to require a fresh, complete report. Fabric and 1.21.1 NeoForge cover barrel viewers, chisel and material freedom. The modern NeoForge targets also cover Mallet and Brush history. Optional storage cases use their own provider matrix.

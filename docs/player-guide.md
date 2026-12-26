# Block & Brush player guide

## Try a wall and roof

1. Hold a **Mallet** in your main hand and 55 white wool in your offhand. Face the direction you want the roof to run.
2. In **Outline**, left-click the ground at the start of a five-block row and right-click its end. Choose **Extrude**, left-click the top face of the row, scroll to +3 and right-click to make a four-block-high wall.
3. Face along the planned ridge. Select **Roof** and left-click each end of the top row. The default gable extends one block beyond the wall on each side. Right-click to build.
4. With a Paintbrush and 20 red wool in your offhand, choose **Paint**. Aim at the broad face of the wall and press **J**. Check that all 20 blocks preview red, then click **Apply** to receive 20 white wool back.
5. Press **U** to turn the entire wall white again. **Redo** repeats the same edit.

Aim to preview a Mallet edit, then right-click once to build. You can use the Paintbrush entirely in the world or open the sidebar with **J**.

The inventory and hotbar use 16×16 icons for each Mallet, Paintbrush and Chisel tier. Held tools, dropped items and item frames use that same artwork on a thin model with flat faces, like a vanilla pickaxe.

## Build your first hut

Take a basic Mallet and two stacks of wool to a flat area. Keep wool in your offhand while placing blocks. Use **C** to choose each mode, then right-click once the preview looks right.

1. In **Outline**, left-click the four corners of a 5×5 square on the ground. Right-click the first point to close and build the perimeter.
2. Choose **Extrude**. Left-click a top face on the perimeter, scroll to **+3** and right-click to build all four walls together.
3. Face the front wall. Choose **Break**. Left-click the bottom center block, then the block directly above it. Check the two red X marks and right-click to cut the doorway.
4. From above the front wall, face toward the back. Choose **Roof** and left-click opposite top corners of the hut. Check the 7×7 gable, including its one-block overhang, then right-click.
5. Double-tap **C** for **Outline**. Fill the triangular gaps under each end of the roof one row at a time. Use **U** to undo a misplaced piece.

## Controls

Aim at a block up to **30 blocks** from your eyes in Survival or Creative. The Mallet marks the anchor immediately, then draws the whole shape. Once you pin a Circle, select faces in Extrude, or lock a Roof or Move preview, you can look into open sky, scroll to adjust and right-click to apply. Aim at a block to add a face or change a corner. An unfinished Outline still needs an endpoint. With a Paintbrush, aim at a connected face to see its outer edges. Moving across the same surface keeps the outline steady. A locked preview keeps the whole selection outlined, including unchanged blocks.

Hold **C**, point at a wedge and release **C** to choose it. Release over the center to cancel. A click chooses immediately and disables selection on release for that opening. Tap **C** to cycle modes. Double-tap for Mallet **Outline**, Paintbrush **Paint** or Chisel **Branch**. You can rebind the wheel in Controls. Mode choices last for the player session.

The title and highlighted wedge border match the held tool’s bands. Base tools use copper, reinforced tools use iron and masterwork tools use diamond. The highlighted label matches the honey color on the Paintbrush tip.

Press **U** or **Ctrl+Z** with a Mallet, Paintbrush, Chisel or Sketchbook in your main hand to undo one complete edit. You can rebind **U** in Controls. Hold **C** with any of these tools to see **Undo** and **Redo** to the left of the wheel. Click a button or flick past the rim toward the upper left for Undo or lower left for Redo, then release **C**. You can overshoot the button all the way to the screen edge. Check the highlight before releasing. The gap between the buttons and the rest of the space outside the wheel cancel the gesture.

Removing a storage block spills its contents on the ground, including when you use **Undo** or **Redo**. Collect the drops before leaving. Restoring the block gives you an empty container. Turning a filled bookshelf in place keeps its books. Unopened loot containers, occupied hives and protected world blocks cannot be replaced.

Tool confirmations, selection hints and warnings appear briefly above the hotbar and stay out of chat history.

Use `/mallet mode <name>`, `/mallet mode next`, `/mallet undo` or `/mallet redo` with a Mallet, Paintbrush, Chisel or Sketchbook in your main hand. Both `/mallet mode outline` and the older `/mallet mode line` select Outline.

| Tool | Modes |
| --- | --- |
| Mallet | **Outline** draws connected segments. **Circle** builds hollow rings. **Extrude** extends or carves connected faces by a distance, or builds up to an obstacle or your position. **Roof** builds and adjusts roofs. **Break** removes one block or a box between two corners. **Move** relocates the blocks in a box. |
| Architect's Sketchbook | **Copy** captures a design. **Cut** prepares a move. **Paste** places it. **Library** saves and loads blueprints. |
| Paintbrush | **Paint** for Solid, **Texture** for patterns including gradients and weathering and **Sample** to pick a treatment once. |
| Sculptor’s Chisel | **Branch** draws a tapered limb, **Form** shapes a volume, **Cluster** grows tufts of leaves or solid blocks and **Trail** follows the ground. |

### Choosing a selection

Before the first click, **middle-click** or tap **Backtick** to switch selection methods. The HUD shows the current method. **Outline** starts on Path. **Extrude**, **Paint** and **Texture** start on Surface. **Break**, **Move**, **Copy** and **Cut** always use Box for two-corner selections.

With **Box**, left-click two opposite corners. Both endpoints count. A one-block-thick box works on a wall, floor or ceiling. On the Mallet, middle-click and Backtick cycle the available settings after selection. Right-click to apply the preview.

* **Outline** draws the twelve edges of a hollow frame. Flat corners draw a perimeter. Left-click again to change the second corner.
* **Extrude** takes the outermost occupied block in each column facing the direction of your first click. A stepped wall keeps its different depths. Scroll to adjust the extrusion as usual.
* **Paintbrush** includes eligible blocks throughout the box, even behind other blocks. The first face sets the orientation. Start another box outside the selection to add it, or left-click a selected block to remove its group. Escape while picking the second corner cancels just that box.

## Mallet

In any Mallet mode, aim at a straight row of exposed blocks. **Measuring** shows its length and whether it’s odd or even. Guides cross at the center of a wall or floor. They switch between dark teal on bright surfaces and pale mint on dark surfaces based on the block you aim at and the light on its face. They span the full width and height measured through your target. For odd counts the guide passes through the middle block, and for even counts it follows the seam between the middle blocks. Aim at a corner to see both runs, including the shared corner in each count. X runs east–west, Y runs vertically and Z runs north–south.

Each axis counts exposed blocks of any material touching face to face in a straight line through your target. Side connections leave the count and center unchanged, so a pillar under a beam won’t split the beam’s measurement. The Mallet shows runs of 2 to 256 blocks when both ends are loaded. Look into the sky to clear the markers.

**Outline** is the default. Hold building blocks in your offhand. In **Path**, left-click the start and right-click the end to build the entire preview in one row. Scroll still cycles your hotbar.

* The HUD updates the **Segment** count as you aim. It counts both the last corner and the block under the cursor.
* Left-click additional corners before finishing. Right-click any new endpoint for an open path, or an earlier point to form a hollow loop. Right-click the last point to finish without extending. For one block, left-click and right-click the same spot.
* Press Escape to discard an unfinished outline. Switching tools or dimensions also clears it.
In **Circle**, left-click the center of a horizontal ring. The honey square marks the center and stays empty. Scroll to adjust radius. Left-click a different spot to move the center without losing the radius. Right-click to place a one-block-high ring.

Choose **Extrude** from the Mallet wheel to work on an existing build. It never activates automatically.

After you select a surface, **Total height** shows the projected vertical size, including existing blocks. For example, raising a three-block wall by **Distance +2** gives **5 odd**. Carving one layer off the original wall gives **2 even**. If the columns differ, the HUD shows the shortest and tallest results. The center guides keep following the blocks under your crosshair.

1. Left-click the face pointing in the direction you want to extend. The arrow shows the direction. Click the top to build up, the underside to build down, or a side to extend horizontally. Each click selects connected exposed faces on that plane across all materials. Faces can touch along an edge or diagonally at a corner. Selection stops at covered faces and never wraps around a corner or climbs a step.
2. Left-click more groups to add them. Each group uses the block type you clicked. Purple shows the selection and honey shows what the next click would add.
3. Start on **Distance** with **Stop** set to **Manual**. On Y, scroll up to raise and down to lower. On X or Z, scroll down to pull toward your side of the selection and up to push away. For example, scroll down to extend a wall toward you or extend a ceiling downward. The arrow indicates positive extrusion distance. At **+1**, each exposed end gains a copy of its block if the destination is free. **0** makes no change. At **−1**, a red X marks the outermost selected layer for removal. Carving stops at gaps and never removes unselected blocks. At deeper settings, a purple wireframe shows empty space on the final layer. Only red Xs mark removals.
4. Right-click to apply everything in one undo step, or press Escape to cancel. Survival uses matching inventory materials and refunds carved blocks. A single layer can be carved away entirely.

### Extrude settings

Middle-click or tap Backtick to cycle through **Distance**, **Rows**, **Stop** and **Direction**. Scroll to change the highlighted setting. The cycle skips hidden settings. Every new Extrude selection starts on **Distance 0**, with **All** rows, **Manual** stop and the direction of the first face you clicked.

- **Rows** starts on **All** and appears when you can narrow the selection. Aim near an edge of the first block’s face when selecting it. Scroll up once on Rows for a strip through that block parallel to the edge. Scroll up again to widen the strip away from the edge. Scroll down to narrow it, then down from **1** to restore **All**. Adding another surface keeps the original row and width.
- **Stop** starts on **Manual**. Scroll up once for **Obstacle** or twice for **Player**. Both build without carving. They hide Distance until you switch back to Manual, which restores your signed distance for the current selection.
- **Obstacle** fills each column up to the first occupied block, leaving that block intact. Amber marks columns that reach the edge of loaded terrain or the world without a stop. Those columns cost nothing and stay empty.
- **Player** stops just before the nearest side of your character along the extrusion axis. You can stand off to one side. For example, when building east, walk east to extend the preview or west to shorten it. Earlier obstacles still stop their own columns. Wait for the updated preview before applying.
- **Direction** starts on the face you clicked. Scroll through Up, Down, East, West, South and North. The arrow shows the direction you chose.

### Move

1. Left-click the first corner, then the opposite corner, just as in Break. The purple outline marks the original selection and stays in place as you move the preview. The box includes hidden blocks. Air stays empty and the first face sets the initial axis.
2. On Y, scroll up to raise and down to lower. On X or Z, scroll down to pull toward you and up to push away. Move and Extrude use your position relative to the original selection center. At an exact tie, scroll up goes east (+X) or south (+Z). Middle-click or tap Backtick to cycle through the three axes, then **Rotation** and **Flip**. Each axis keeps its offset, so you can slide a wall and then raise it before committing.
   Scroll on **Rotation** for 90° turns around the vertical axis. Scroll on **Flip** to choose None, X (east–west), Z (north–south) or Y (upside down). The mirror follows rotation. The lowest X, Y and Z corner stays fixed before offsets, even when width and depth swap.
3. Left-click again to change the end and reset the offsets, or press Escape to cancel. Right-click to move the entire selection. Red X marks show which existing blocks will be replaced. The HUD counts them. Overlapping the starting box does not create extra refunds.
4. Survival returns the displaced materials immediately. One undo restores both areas and requires those materials back. Protected or unsupported blocks, unloaded destinations and insufficient refund space still stop the move. A complete roof keeps its controls through horizontal turns and flips. Fragments and upside-down roofs become ordinary blocks. Undo restores the original controls.

### Roof

1. Hold a building block in your offhand. Left-click the first wall-top corner, then the diagonally opposite corner. The first click sets the base height. The eaves start one block above it. The second click locks the footprint.
2. Scroll through **Gable** (two slopes), **Hip** (four slopes meeting at a ridge or point), **Cone** (round tower), **Shed** (one slope) and **Flat**. Cone fits the same opposite corners and overhang as the other styles. It’s round on a square and oval on a rectangle. Left-click again to change the end point.
3. Middle-click or tap Backtick to cycle **Style → Rise → Overhang → Rotation → Elevation**. The highlighted row shows what scrolling will change. For example, when it shows **Style Flat**, scroll to choose another roof style. Switch to **Rise** to adjust the rim of a flat roof. Only Gable and Shed offer rotation. Elevation moves the entire roof vertically. Scroll up to raise it and down to lower it.
4. Right-click to build or press Escape to cancel. In **Roof**, hover over a saved roof before picking a start. The purple outline shows the blocks that still belong to it. Left-click to adjust the roof. Scroll to adjust, then right-click to apply. If you already picked a start, the next click always sets the opposite corner. Older roofs without saved settings cannot be reopened.

### Other Mallet controls

Aim at a surface with your building material in the offhand. The Mallet previews blocks at 80% opacity inside a thin, 50% opaque white outline. New builds skip occupied spaces and show the count in the HUD. You pay only for new blocks. Undo leaves existing blocks in place. Edit previews use the materials and orientations of the moved blocks. Red shading and an X on each exposed face mark removals. A plain red outline marks obstructions. The honey arrow shows the facing direction. Check the dimensions and Survival material counts in the upper left. A blocked edit cannot partially apply. Wait for the outline after scrolling. If you click before the updated shape appears, release and click again.

**To build a floor**, use Outline to draw one straight row along an edge. In Extrude, left-click the side facing into the room, scroll to extend the row across the room and right-click. For a 5×5 floor, draw five blocks and extend by four. Matching blocks touching the row can join the selection, so check the preview. Extruding a closed outline upward makes walls and leaves the center open.

Scroll normally to switch hotbar slots. Only an anchored, resizable preview uses the wheel. Changing tools, opening a menu or changing dimensions ends the anchor.

In **Break**, right-click a block to remove just that block. For a larger cut, left-click the start, aim at the end and right-click to break the previewed box. To inspect it first, left-click the end to lock it. Both corners count. The preview includes the full box, even blocks behind the face. Check the dimensions and count below the controls. From a locked preview, left-click again to change the end, right-click to remove the marked blocks together, or press Escape to cancel. After a cut, the box and its counts clear and the next target is a single block. Air is skipped. Unsupported or protected blocks stop the whole cut. Survival refunds the materials immediately and one undo takes them back.

The HUD shows the active mode and status above the controls. While you scroll, the controls describe the preview still on screen. Wait for the updated shape before clicking to apply it. At zero distance, **No changes** takes the place of Apply or Carve. Each available setting occupies one row, with its name on the left and value on the right. The gold highlight moves down the list as you cycle. Scroll to adjust the highlighted setting. Resources lists changes and skipped blocks. Survival adds material costs, stock and refunds. Red text flags warnings and shortages. Undo reverses an entire roof adjustment in one step.

## Architect's Sketchbook

Craft a book, a feather and a copper ingot together in any arrangement. Hold **C** for **Copy**, **Cut**, **Paste** and **Library**. The two buttons on the left use the same Undo and Redo as your other editing tools.

1. Pick **Copy**, then left-click two opposite corners of the build. Check the outline and right-click to capture. The Sketchbook switches to **Paste**.
2. Aim at a supporting face. The block next to that face marks the lowest X, Y and Z corner of the pasted box. Air in the design leaves existing blocks alone. Red crosses show blocks that will be replaced.
3. Left-click to pin the preview. Cycle with middle-click or Backtick and scroll for offsets, rotation or flipping, just like [Move](#move). Right-click once to place it. A copy stays on your clipboard for another placement. In Survival you supply matching items and receive displaced materials back.
4. Choose **Library**, enter a name and press **Save**. Click a saved row to load it for pasting. Keep up to 48 plans per player, with names up to 24 characters. In singleplayer your library follows you across worlds in the same Minecraft instance. On a dedicated server your library stays with that server. Choose a new name to save another version.

**Cut** leaves the original standing until you confirm Paste. That one edit moves the original, and Undo puts both areas back. A changed source can block the move. Switching away from the Sketchbook or selecting Copy or Cut again cancels the pending cut. Saving it as a blueprint makes a reusable copy, so loading a saved plan can never remove the original.

The current clipboard clears on travel between dimensions or leaving the world. Saved blueprints survive both. Back up `config/block_and_brush/blueprints` with your profile. Include the whole roof and keep it upright to retain its controls. Partial and upside-down roofs paste as ordinary blocks. If a decoration cannot be turned upside down, choose a different flip or leave it out of the selection. The usual Block & Brush restrictions on protected, unloaded and unsupported blocks apply.

## Paintbrush

A fresh Paintbrush starts in **Texture** with **Blend**. Solid, Patches, Random, Blend and gradients cover every targeted block. Ground, Shadow and Runoff affect just the parts of the surface exposed to each effect. Choose **Paint** for a solid fill.

In **Surface**, **left-click** to preview a surface immediately. Purple marks the selection, honey shows what you can add and red marks blocked cells. **Right-click** to apply one complete preview. With nothing selected, right-click starts a preview. **Esc** in the world cancels.

The HUD shows your controls, treatment, selected and affected blocks, plus costs and refunds in Survival. Press **J** to open the optional sidebar for the selection or, in Surface, the face under your cursor.

The brush selects connected surfaces automatically. Exposed faces may touch at edges or corners on the clicked plane, even across materials or a roof boundary. Click another face to add its connected blocks without changing your palette. Click any purple block to remove the group that first added it.

The first left-click samples the current build. **Paint** starts with the clicked material. On a mixed surface, **Texture** uses the five most common materials or fewer, with the clicked material winning ties. On a uniform surface it suggests related swatches when available. The sampled block starts pinned in the first square. On a mixed wall this is the most common block. If you change blocks by hand, the next selection reads the new materials.

Switching modes with the wheel keeps a separate draft for each mode during your stroke. Changing the pattern in the sidebar keeps the current colors. Cancelling discards the current selection. Click the padlock to keep the current palette, pattern, noise and pins together for this selection. Locks survive closing and reopening **J**. Applying or cancelling the selection clears them. Use **Saved palettes** to keep colors for another build.

Choose **Sample** on the wheel to pick a block. Automatic palettes start at five steps for any wall size. Use the lower swatch row to change the palette size. Adding or removing surfaces keeps the palette. Choose **Texture** to preview a palette right away. **Paint** starts with a solid color and uses only the first swatch until you choose a different pattern.

The brush uses the exact block you choose. Painting stairs with stone replaces them with full blocks. Repainting two blocks of the same shape keeps their orientation. Select the limbs and canopy of a custom tree separately if you want to paint each with different materials.

### Try a palette on the wall

Press **J** and hover over the eight **Pattern** icons for their names. Choose Blend, Patches, Gradient, Shadow, Ground, Runoff, Solid or Random. Under **Palette**, the upper row shows how the brush picks blocks. **A** means automatic. Click an **A** and pick a block to generate related shades on both sides. Pick a second block in the upper row to create a gradient between them. Try calcite in the first square and tuff in the fifth. The three middle squares stay automatic. Right-click a chosen block in this row to return it to automatic.

The lower row shows the blocks that go on the wall. Click one to change just that swatch and pin it. Click any empty square in this row to add a pinned block at the end, up to nine blocks. Right-click a swatch to remove it. Later swatches and pins shift left. You always keep at least one block.

Use the crossed arrows (**Shuffle palette**) to change the automatic blocks while keeping your pins and placement seed. The checkerboard controls transparent blocks. A limited inventory or several pinned swatches can reduce the choices. All patterns use the same palette. For a pale stain under a window, try a darker first block and a lighter last block with Runoff.

Under **Pattern**, click the dotted icon to turn Noise off. Patches becomes a few rounded shapes with continuous color bands. Click the shuffle arrows beside **Pattern** to change their number and position. The same arrows beside **Palette** change the unpinned blocks. Smooth Blend spreads the colors outward from one spot. Smooth Gradient and weather effects follow distance without speckles. Random always scatters the blocks and Solid always uses the first one. Hover over any icon for its name.

In **Edit block**, the mint outline shows which slot you’re editing. Click another slot to switch. When editing a single swatch, click the selected swatch again to toggle its pin.

Click the padlock next to **Locked** to keep the whole look for comparison. Keep shuffling the working palette. Click a locked row to see that exact look again, then click it again or use the back arrow beside the padlock to return to your draft. Changing a recalled look creates a working copy. Hover over a locked row to reveal the star, pencil and **×**. Click the star to save that exact palette, pattern, noise and pins on this brush. A gold star means it’s already saved. The pencil edits a working copy. **×** removes the comparison and leaves any saved copy intact. Scroll the list to see additional locks.

Click the checkerboard beside **Palette** to turn on **Transparent blocks**. This includes glass, leaves and other see-through textures in matches. It starts off and remembers your choice across restarts. Changing it refreshes an unlocked preview. Survival suggestions also exclude Creative-only items such as reinforced deepslate.

The Color Atlas shows only columns with matching blocks. When neutral shades are available they appear on the left, from white to black. The other columns group similar hues, with lighter shades at the top. Each column shows up to five shade shortcuts.

Click a shade to jump to that part of the column. All its blocks share one grid that starts just below the shade tiles and scrolls from light to dark. Light pinks share a column with purples, blues with teals and browns with oranges. Scrolling leaves the wall preview alone. Each row keeps similar tints together. Gray rows run from cool to warm. The rows have no internal gaps. A face close to a color boundary can also appear in a neighboring column, like Oak Planks in both brown and yellow. Clicking a block moves the outline and updates the wall preview immediately, keeping your scroll position. The blocks stay in place, even when you switch colors and come back. The arrow at the top of the browser returns to the working palette and keeps your last choice.

Use **Search blocks** below the palette to find an eligible block by name or ID across all colors. Scroll through longer results. Click a result to make your choice and see its color group. Press Escape or click × to clear the search. Movement keys type into the field while it has focus.

For a stone wall, choose calcite and tuff in the upper row. Choose **Gradient** to lay the colors down the wall or **Blend** to scatter the same colors across it.

The editor compares the visible faces of all supported blocks of the starting shape. Stripped logs, wood, leaves, ores, glass, lights, workstations and glazed terracotta can all appear when their colors fit. Shuffle can switch between blocks with the same color. Gravel, sand, red sand and concrete powder need support underneath. Automatic suggestions skip them if any selected cell lacks support. You can still place them manually where the final arrangement supports them. Saved palettes keep the chosen blocks.

Each header has its own **Undo**. Pattern restores the previous pattern, Noise setting and layout. Palette restores the previous blocks and pins. **Reset** beside **Apply** restores the look you opened the editor with. After Reset or Load, use either Undo to bring back just that part of your work. **Apply** commits the preview.

The browser compares visible textures in your current resource pack before world lighting. Leaf and shape colors are estimates. Click a block to see it on the wall. Only **Apply** changes the world.

See [palette exclusions](palette-exclusions.md) for blocks the picker omits and which ones you can use from your offhand.

- For each full block, the picker shows each distinct texture that can face the first selected surface matching your target. For example, choosing the end of a quartz pillar on a wall turns it toward the wall face. A fixed block only offers the face visible there. Looking away keeps the selection. New logs and stems point their cut ends out of each surface. Repainting an existing log or stem keeps its axis. Wood shows bark. Hover for the exact item name. Smithing tables show their underside on ceilings and are available for manual painting. In Survival the browser uses available inventory.
- Solid uses the first swatch. Random scatters colors block by block. Patches gives the first swatch the most space. Gradient follows the order of the palette from top to bottom.
- Ground starts at the lowest selected block in each wall column, even on floating walls. On roofs it starts at the eaves. Shadow extends down from overhangs. Runoff draws streaks below ledges and across the entire sill of a framed opening. Empty windows, glass, panes and scaffolding stay intact. Streaks vary in length.
- Open **Saved palettes** at the top of the sidebar. Each brush holds up to 12 palettes shared across modes. Scroll through five rows at a time, newest first. **Save palette** keeps the same details as a lock, including the pattern, noise, base color, pins and shuffle settings. The same blocks can have several saved looks. Each row shows the saved pins and pattern. Hover over the pattern to check the noise seed.
- Click a row to select it. **Load palette** restores the whole look on the current selection. Use the two Undo buttons independently to restore the previous pattern or palette. Older saves use the settings they recorded and start without pins.
- **Delete palette** asks for confirmation and leaves the preview and locks alone. A question mark marks an unavailable block.
- **Sample** on the wheel recalls a roof’s last treatment or suggests a mix from the targeted block.

Use your normal movement keys to walk, sprint, jump, sneak or fly while the sidebar is open. Drag outside the sidebar to look around. The preview stays on your selection. In Survival, open **Materials** to check costs and refunds. The **Apply** button shows how many blocks will change. **Esc** leaves the preview locked. Press **J** to reopen it, right-click to apply a finished preview, or press **Esc** in the world to discard it. A changed selection or a trip through a portal requires a fresh preview. If your inventory cannot hold the refunds, make room and reopen the preview with **J**.

## Sculptor’s Chisel

**Try a tree.** Start in Creative with a Chisel and an empty offhand. Choose **Branch** with **C**. Left-click the top of the ground, set **Profile** to Solid, look up into clear air, left-click to bend the trunk, then aim a little higher and right-click. Start a branch on the side of a log and choose **Tapered**. Clear your offhand before adding oak leaves. Switch to **Cluster**, left-click two branch tips, adjust Density and right-click to place both clusters together. **U** removes the leaves in one step and leaves the trunk in place.

Left-click to pin a point. After pinning, middle-click or tap **Backtick** to cycle the highlighted setting and scroll to change it, even while looking at the sky. A new Seed changes the variation. Right-click applies the preview, **Esc** cancels. Changing tools, offhand material, modes or dimensions clears the selection. Use up to 32 points. A missed ray gives you an air point eight blocks from your eyes except in Trail, which needs a surface.

You can right-click anywhere to apply a pinned **Form** or **Cluster**. **Branch** keeps following your aim through the air. In **Trail**, looking into the sky keeps the last ground route visible while you adjust it. Aim at the ground again to add a point or finish.

- **Branch** follows your pinned points through the current aim. Both ends start one block wide. The default **Wall** profile uses mud brick walls or the wall in your offhand. Switch to **Fence** for oak fences or hold a fence to choose its material. Choose **Solid** for oak logs or the supported block in your offhand. Tapered starts with a log, narrows to mud brick wall and finishes in fence. Hold a log to match the fence species, or hold a wall or fence to change that section. A short wood joint connects horizontal wall and fence sections. The preview includes changes to nearby fence and wall connections. Adjust the starting and tip widths, taper, curve and variation. Logs follow the local direction of the branch. Existing blocks stay in place.
- **Form** centers a shape beside the face you hit, or in the air. Left-click again to move the center. Choose Sphere, Ellipsoid, Cylinder, Cone or Irregular. For a boulder, use Irregular and change the seed to vary the angle of the cut faces. Adjust the diameter for a sphere or set each dimension and rotate the other shapes. Choose Hollow for a shell or Subtract to cut into supported blocks. The default material is stone. Mixed materials adds patches of a nearby shade. The server uses measured colors or a block's map color when it has no texture measurement.
- **Cluster** centers a cluster on each pinned block. Density starts at 55%. Each cluster grows in uneven tufts with gaps through the middle. Adjust width, height, depth, density, droop and variation. Leave your offhand empty for oak leaves, or hold a supported block to use that material, including fences, walls, stairs and slabs. Try white wool for clouds. Mixed materials chooses a nearby shade with the same shape as your starting block. Subtract removes only dry persistent leaves. Logs and naturally decaying leaves stay in place.
- **Trail** draws a route through the pinned points to your current aim. Width, curve and variation shape the strip. It follows exposed dirt, grass blocks, moss and supported stone within five blocks vertically, skipping unsuitable columns. Replace changes the surface, Above adds a layer and Carve removes one layer. Footpath mixes dirt paths, dirt and coarse dirt. Stone mixes stone, andesite and cobblestone. Wear favors the center of the path. Custom uses your offhand material. Inner and Edge match the center by default. Set them independently to another mix, moss or Keep to leave gaps. Try width 5 with a stone center, footpath inside and moss edges. Clear plants from the route first.

An empty offhand selects the default material. In Survival you still need the listed supplies. Paths use and refund dirt. A change to a support or the proposed edit requires a new preview. As with other Block & Brush edits, natural changes to the recorded blocks can block undo.

## Architect’s Camera

Frame a build from the same spot as it changes. In Survival or Creative, hold the camera in your main hand to make a new view.

1. **Left-click** to start flying the camera from eye level. You can be looking at a block or into open air.
2. Look around and fly with your movement keys. Jump to rise, sneak to descend and scroll to change speed. Hold **C** to switch lenses.
3. **Right-click** to save the position, direction and lens and return to your player. **Esc** returns without saving.

Press **]** to cycle through saved views in slot order with a camera anywhere in your inventory, including your offhand. After the last view, press **]** to return to your character and press it again to open the first view. Rebind **Cycle Cameras** in Controls. While viewing, press **F1** to hide the HUD and **F2** to take a screenshot. **Left-click** to fly from that view, then **right-click** to update the same slot or press **Esc** to keep the original. **Esc** also exits a saved view.

While holding the camera or looking through a saved view, hold **C** to choose a numbered view or switch between Clear and Grayscale. Tap **C** to follow the same cycle as **]** or double-tap to open the first view. A lens change from a saved view takes effect immediately and stays with that view. **Delete** removes the selected view, even if a block now obstructs it.

Save up to **six views per dimension**. While you hold the camera, a tripod marks a point within 2.4 blocks of support below, and a balloon marks a floating camera. Only you see the markers. The camera uses chunks loaded around your character and stops at solid surfaces. Your character stays behind, subject to gravity and mobs. Taking damage ends the view.

The camera has a built-in Clear Lens. Carry a Grayscale Lens in Survival to use it repeatedly. Creative players can use both lenses with the camera alone. Active Iris shader packs use Clear.

**Multiplayer** requires the server owner to set `allow_architects_camera_multiplayer=true` in `<world>/serverconfig/block-and-brush.properties`. The first remote join creates the file with the setting off. Rejoin after changing it. This applies to LAN guests too. The singleplayer owner always has access. Saved views live on your client under `config/block_and_brush/cameras`, grouped by world, player and dimension.

## Crafting and progression

For a **Mallet**, place three planks across the top, a plank on either side of an iron ingot in the middle, and a stick in the bottom center. For a **Paintbrush**, stack wool, a copper ingot and a stick vertically. For a **Sculptor’s Chisel**, stack an iron ingot, a copper ingot and a stick vertically.

For a **Clear Lens**, put a glass pane between copper ingots. To craft the **Architect’s Camera**, put a Clear Lens between copper ingots in the top row, leather between any two planks in the middle and sticks in the bottom corners. Combine another Clear Lens with gray dye and an amethyst shard in any arrangement for a **Grayscale Lens**.

Upgrade the Mallet, Paintbrush or Chisel at a crafting table. Put it in the center with four gold ingots around it in a cross. Repeat with four diamonds to reach Masterwork. Both brush upgrades keep your saved palettes. Older palette locks appear as saved choices when space allows. Older brushes retain their presets. A separately saved strip appears in Saved palettes if its colors are unique.

Roof dimensions come from your two corners and overhang on every tier. The world height, loaded chunks and block protections still apply. A single preview and undo entry can currently hold up to 32,768 cells.

| Tier | Survival Paintbrush and Chisel change limit |
| --- | --- |
| Basic | 64 |
| Reinforced | 512 |
| Masterwork | 4,096 |

Creative Paintbrush and Chisel edits can use any tier up to the shared limit of 32,768 changed blocks per operation.

## Material sources

In Survival, the Mallet, Paintbrush and Sculptor’s Chisel spend matching blocks in this order, including when you undo or redo an edit.

1. Refined Storage, then Applied Energistics 2, when linked and in wireless range.
2. Sophisticated Backpacks you carry or wear, including active Curios slots.
3. Shulker boxes in your inventory, hotbar or offhand. Leave the boxes packed.
4. Loose blocks in the main inventory, then the hotbar, then the offhand.

One edit can draw from several places. If the network goes offline, the tools can still spend the blocks you carry. The offhand still picks your building material even when every block comes from storage. Keep an eye on the stock and refund counts in the preview.

**Pair once for all your tools.** Hold any Block & Brush building tool, crouch and right-click a powered ME Wireless Access Point or a Refined Storage network device such as the Controller. For Refined Storage, stay in range of a powered Wireless Transmitter. Each player can link one network of each kind per world. Pair again to replace that link. Use `/mallet unlink` to clear both. This command appears only when a supported storage network mod is loaded.

Your links survive switching tools, upgrading and rejoining. Handing someone your Mallet leaves your links with you. The network checks your access when you spend blocks.

No Block & Brush upgrade is required. A regular Sophisticated Backpack works without a special upgrade. Output filters still apply. Only the top-level contents of the backpack are eligible. Renamed building blocks remain untouched even inside a container.

Broken blocks, replacements and Undo refunds go to your loose inventory. Make room there before you confirm. If an external withdrawal is interrupted after items have already left storage, Block & Brush keeps those items for you in this world. You can spend them automatically after backpacks or run `/mallet recover` to collect as much as fits. The rest stays saved for your next collection or build. If a mod is missing, you can still collect the other blocks. Its materials stay saved until you reinstall it.

[Supported storage mods by version and loader](../INTEGRATIONS.md#material-sources)

## Survival and history

The offhand selects the Mallet material and can supply the starting Paintbrush color. The tools use the [material order below](#material-sources). They leave renamed and other customized stacks alone. The Mallet, Paintbrush, Chisel and Sketchbook use the same blocks in both game modes. Survival trades one plain item per block, so breaking ore returns the ore block intact. Dirt paths exchange dirt. The picker focuses on building blocks and shapes. You can also use an eligible decoration directly from your offhand. Operator blocks, blocks with stored data, waterlogged states and multi-item cells such as double slabs are excluded. Keep gravity blocks and attachments supported.

Broken and replaced blocks return immediately. **Undo requires the matching blocks back.** If you spent them, replenish your stock and retry. Lack of refund space, a conflicting block or a failed permission check can also prevent the entire operation. If another player moved or reshaped your piece, have them undo that change first. A failed undo stays available. Starting a new successful edit clears redo.

After death, changing dimensions or leaving the server, select the area again before applying an edit. Paired storage and unclaimed materials stay with your player in this world. If Block & Brush reports a missing recovery receipt, restore the matching player data and world backup together. Restoring only one can make earlier claims inconsistent.

History is shared across your tools within each dimension. You can undo and redo from any distance while the affected chunks are loaded. A failed attempt keeps your current preview. It keeps up to 100 operations and 32,768 changed cells, evicting whole edits. Structural records survive history eviction. Back up the world, player data and Block & Brush journal together. The journal cannot guarantee recovery across a server crash between independent Minecraft saves. Verify protection behavior before using this early build on a shared server.

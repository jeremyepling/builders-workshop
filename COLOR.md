# Paintbrush color and palette architecture

[Mod architecture](ARCHITECTURE.md#brush-previews-and-saved-treatments) · [Testing](docs/testing.md)

A **face** is a block choice with an orientation. A **hue column** helps the player find a face. A **palette** is the ordered list of faces a pattern can place. Moving a swatch in the browser changes neither its color nor its chance of appearing in an automatic palette.

| Question | Code to start with |
| --- | --- |
| Can this face appear here? | [Pigments](src/main/java/net/j40climb/mallet/brush/Pigments.java) and [SwatchFace](src/main/java/net/j40climb/mallet/client/SwatchFace.java) |
| Which pixels determine its color? | [SwatchSample](src/main/java/net/j40climb/mallet/client/SwatchSample.java) |
| Which hue and shade does it belong to? | [BrushColors](src/main/java/net/j40climb/mallet/client/BrushColors.java) and [BrushAtlas](src/main/java/net/j40climb/mallet/client/BrushAtlas.java) |
| Where is it drawn? | [BrushGrid](src/main/java/net/j40climb/mallet/client/BrushGrid.java) and [BrushColumn](src/main/java/net/j40climb/mallet/client/BrushColumn.java) |
| Which colors go together? | [BrushColor](src/main/java/net/j40climb/mallet/brush/BrushColor.java), [ColorMatch](src/main/java/net/j40climb/mallet/brush/ColorMatch.java) and [PaletteBuilder](src/main/java/net/j40climb/mallet/brush/PaletteBuilder.java) |

## Eligible faces

`WorkshopStates.materials()` supplies the eligible items. The shared candidate pass in `Pigments` removes Creative-only items in Survival and command-only petrified oak slabs in both modes. A newly sampled restricted block uses its ordinary counterpart. Explicit saved rows, world edits and item payment stay independent. The picker expands them into the distinct visible faces for the selected orientation. Stairs, slabs and walls keep their parent mappings. `Pigments.colorSource` checks explicit family mappings first and resolves newer families against registered parents in the same namespace. Mapped shapes inherit the parent's complete measured profile while placement, stock and payment use the actual chosen item. Leaves use the side sprite with Minecraft's inventory tint.

`BrushPreferences` stores the local Transparent blocks toggle in the instance config, off by default. The same pixel pass records whether a face has any non-opaque pixels. `SwatchFace` applies the preference to the automatic companion search and the color browser. Changing the preference invalidates cached choices and rebuilds the unlocked current palette. Saved palettes keep their original faces. An excluded anchor for a new suggestion is replaced with the closest eligible color.

## From textures to OKLab

On initial load and resource reload, `SpriteLoaderMixin` measures every block sprite before mip generation. Each `SpriteContents` owns its raw `SwatchSample`. A single alpha-weighted histogram supplies the linear RGB average, OKLab lightness and chromatic variances, contrast and two-color analysis. Every original pixel participates, including every animation frame with equal weight regardless of playback duration. Fully transparent pixels have zero weight. Contrast uses the standard deviation of OKLab lightness scaled by eight and capped at one.

`SwatchSample.edgeContrast` measures local changes that a histogram misses. It is the root mean square of the OKLab distances between side-by-side and vertically adjacent pixels. Each pair counts once within its animation frame, weighted by the lower alpha. Transparent gaps contribute no edges. Variants are normalized by their possible pair count before applying model probability. The same pass handles the original sprites and tinted faces, retaining one row of neighbors and reusing each distinct color conversion. A face with no visible pairs scores zero. This measurement is metadata only. It does not rank faces or change saved palettes.

`SwatchFace` reuses the raw profile for a single untinted face. For tint or weighted model alternatives it combines source pixels after tinting, normalizing each sprite by area and applying model probabilities. A higher resolution cannot give one variant extra votes. The most frequent sprite represents the face in the strip. The resolver takes the first matching culled quad, then an exposed quad, then the particle sprite. It does not composite multilayer models. Replacing the model set invalidates the editor's derived profiles and suggestions.

OKLab describes perceptual lightness `L` and two color axes `a` and `b`. Chroma `hypot(a, b)` measures how vivid a color is. Hue comes from the angle `atan2(b, a)`. Color comparisons use Euclidean distance in OKLab. Squared distance preserves the same ranking.

### Multicolor faces

`SwatchSample` uses deterministic weighted two-means clustering for up to 50 iterations. It accepts a split only when each component has at least 2% of visible weight, the distance in the a/b plane reaches 0.035, and total distance reaches 0.07 after scaling lightness differences by 0.15. This prevents shading alone from creating an accent.

A component with chromatic deviation above 0.055 uses its most frequent pixel. When the larger component weighs less than 1.25 times the smaller, a coherent component can take precedence over a diffuse one. A share of at least 60% determines dominance. A blended average counts as visible when at least 12% of the weight is within 0.035 of that average, with lightness differences scaled by 0.45.

The browser assigns one primary color to each face. It uses the main component when dominant or when the average is absent from the actual texture. Otherwise it uses the average. Accent matches remain metadata. Bright flecks alone cannot put an ore into an extra column.

## Hue and shade navigation

1. Assign neutral faces when chroma is below `max(0.027, 0.02 + 0.02 × L)`. Use the six hue families below for all other faces. A primary assignment is independent of the other eligible faces.
2. Split each column at lightness values 0.825, 0.68, 0.51 and 0.34. Each shade tile shows the real face nearest the mean of its distinct sampled colors. Repeated colors have one vote.
3. Compact empty shade rows independently. Divide the available width evenly among populated columns. A shade tile reveals a location in the continuous column. It never partitions the block grid.

[BrushHues](src/main/java/net/j40climb/mallet/client/BrushHues.java) measures the angle in the OKLab a/b plane. Intervals include the lower endpoint and exclude the upper.

| Family | Hue |
| --- | --- |
| Red | 348° through zero to 33°, except the light pinks below |
| Orange and brown | 33° to 78° |
| Yellow | 78° to 123° |
| Green | 123° to 168° |
| Blue and teal | 168° to 295° |
| Pink and purple | 295° to 348°, plus 348° through zero to 12° when L ≥ 0.65 |

### Limited overlap

A face may appear in one adjacent chromatic column using its primary color. The browser counts distinct eligible non-neutral RGB colors once, irrespective of the number of blocks sharing a texture. It ignores the face's own color.

1. Among the five nearest colors, require two from the same adjacent column within 0.025 OKLab distance. If both columns qualify, choose the one with the closest match. RGB breaks distance ties.
2. Otherwise, within 3° of a boundary, require two distinct colors across that boundary within 0.015 in the a/b plane. This lets lighter and darker shades meet even when their lightness differs substantially.

The second appearance is for browsing only. It cannot create a shade tile, vote for a representative, repeat in search, or increase the chance of automatic selection. A grid click stays in that column and highlights the closest existing shade. Explicit jumps and search results reveal the primary column. Filtering can remove the support for an extra appearance without changing a face's primary color.

### One compact grid per hue

`BrushGrid.arrange` starts with lightest first. For N faces, the width limit is `min(9, ceil(sqrt(N)))` and the row count is `ceil(N / width)`. Divide N by the row count and distribute the remainder one face at a time, starting at the top. Each row is centered and contiguous, including across large color changes. For example, 18 magenta faces occupy rows of 5, 5, 4 and 4. Empty slots only pad the outside of a row in the nine-slot backing array.

Within a row, muted colors start on the left and vivid colors on the right. Neutral rows use the cool-to-warm b axis because their chroma is small. Face ID breaks ties. The selected block and the input order do not drive the sort.

For chromatic columns, the full column's chroma range sets a single horizontal scale. Up to four passes consider swaps within the same row or across adjacent rows. A swap must improve the combined score for the two axis targets and mean squared OKLab distances to occupied left, right, upper and lower neighbors. The score uses the centers of the drawn tiles. When two rows differ in width, each of the two overlapping neighbors contributes half its usual weight. Each face must stay within 0.035 lightness of its slot's **original** occupant, so successive passes cannot drift. The algorithm stops early when a pass makes no changes.

In the brown column, vivid oranges tend toward the right and muted woods toward the left. A pumpkin can move one row to sit near other oranges. The layout uses the same scoring for every chromatic column.

### Editor behavior

`BrushLayout.Square` supplies the same 18×18 drawing and click bounds for patterns, swatches and square buttons. A 16×16 sprite leaves one pixel on every side for an outline. Visible sprites start at the text edge. The outline extends one pixel into the margin. Hue clusters stay centered. In the sidebar, each Saved row is one target with swatches on the left and the pattern under the star on the right. Nine-swatch rows close the gaps between sprites to fit the pattern. Hovering reveals Edit and Remove over the right end without shifting the swatches. All saved keeps the pattern next to its swatches when it fits.

The upper row shows `BrushPalette.locked` in the same nine positions as the swatches below. Each active, unpinned slot shows **A**. Unused positions are blank. Both rows share the pin mask in snapshots and saved presets. Choosing an upper slot regenerates the automatic positions. Right-clicking a stop removes its pin and regenerates from the remaining stops. Removing the last pin retains the displayed swatches. Right-clicking an A removes that slot and compacts both rows. Right-clicking a blank appends one automatic companion. Left-clicking a blank opens the picker before appending.

`PaletteBuilder.anchored` fills each gap between stops with the existing OKLab gradient, independent of the placement pattern. Outer slots draw from the nearest stop’s Blend pool. A single stop shares one pool between the two sides, alternating outward. If eligible colors run out, the nearest stop repeats so no pin slides or disappears. Shuffling rerolls those choices using the palette seed.

The working strip and single-swatch editor share nine fixed slots. A filled swatch opens the inline browser at that slot. Any empty slot targets the end of the list. Choosing a color appends and pins it, while backing out leaves the draft unchanged. Right-clicking a filled swatch removes it and shifts subsequent blocks and pins left by one position. A palette retains at least one block. These edits preserve the pattern and noise. Clicking the selected swatch again toggles a local pin without requesting a new world plan.

`BrushColumn` keeps the arrangement fixed while the player browses the same hue. The first row sits just below the shade tiles. Scrolling only changes the viewport. Clicking a face keeps the offset and moves the highlight. The row that opened the editor determines whether a pick regenerates automatic slots or replaces a single swatch.

The Edit block search indexes the same eligible faces as the browser using localized names and IDs. It is scoped to the open editor. Selecting a result clears the query and uses the usual stop or single-swatch action, then reveals the face in its primary group. A focused field consumes movement keys. Search text and scroll position are client UI state and never travel with a palette.

`BrushLayout.GridScroll` gives search and hue browsing separate offsets. Drawing and hit testing stop at the divider above Reset and Apply. Header status updates leave the viewport size unchanged. `SwatchFace.drawStrip` shares tile rendering across the HUD, working palette, comparisons, editor, saved palettes and Materials.

## Automatic generation and placement

Within a stroke, the current mode draft takes priority. Fresh J, click and Box selections all use the same live sample. Previous settings supply only pattern controls. Texture ranks up to five actual materials by frequency across the live selection, breaking ties by the clicked item, catalog distance and RGB. Uniform walls use automatic suggestions. Fresh samples initialize a single pin at the first displayed material via `BrushPreset.sampled`. A texture proposal preserves that pin. Reopening J reuses the matching draft, including explicit unpins. Additional faces keep the active draft. Paint samples a single block. The brush carries saved presets, and roofs keep their treatments. Earlier per-mode locks appear as explicit saved choices when there is space. Earlier per-face sample files are left untouched and are no longer read or written.

New automatic palettes request five steps regardless of selection size. Blend may return fewer colors when the eligible range is narrow. `BrushColor.Pick` carries the anchor's color role independently of its grid position. Saved accent choices keep that role even when the reopened browser highlights the primary group. Other candidates use their main component when available, falling back to their average.

`ColorMatch` supplies OKLab distance and seeded tie handling. Browse groups organize the grid only. The generator searches all eligible faces across group boundaries and checks support and optional inventory limits. Blend applies its hue, chroma and lightness limits before sizing the pool. For an anchor with chroma below 0.025, candidates must be within 0.15 lightness and 0.045 tint distance with chroma at most 0.048. Other anchors allow up to 0.20 lightness difference, 42 degrees of hue and 0.095 chroma difference. Candidate chroma must fall between 35% and 250% of the anchor, with a floor of 0.025. The opening suggestion prefers the closest colors. Tonal matching sizes its shuffle pool from the twentieth distinct companion color. A one-swatch shuffle uses six. The radius extends to 1.5 times that distance with a floor of 0.04. All ties remain available. If stock runs out earlier the entire eligible set remains available. The picker, Shuffle and transparency filter never consult the placement pattern. Even Ground and Runoff accept a light last stop.

Tonal Blend groups candidates by RGB before shuffling. It picks a color and then rolls a face within that color, so repeated sprites cannot crowd other colors out of the pool. Gradient fills the spaces between anchors by interpolating in OKLab. The palette seed changes materials. The noise seed changes their placement. Noisy Patches sample world coordinates. Smooth Patches pick up to four spaced centers on the selection using the layout seed and its area. A change to the selection can move those centers. Smooth Blend uses one center. Both keep their contours when the palette changes. Ground uses the lowest selected cell per horizontal coordinate and the eaves of roofs.

For an automatic draft the server sends a provisional catalog result with a request for live colors. The client computes the opening strip using the same measured faces and generator as the sidebar. When colors differ it waits for a validated replacement before displaying terrain, opening J or acknowledging the revision. Each new automatic draft requests live colors once. Only the matching revision with the original anchor and unchanged controls accepts a proposal. A late reply returns the existing snapshot and leaves its confirmation intact. The server still computes the plan and checks materials, permissions and world state. Mixed samples, explicit choices and stored palettes bypass automatic replacement. The reference catalog remains available to server-only operations and construction tools.

## Regression checks

- `SwatchSampleTest` covers the measured colors and component rules. `PaletteBuilderTest` and `StrokePalettesTest` cover generation and sampling.
- `BrushColorsTest` exercises hue boundaries, deterministic order, balanced rows without holes, cross-row color grouping and scroll stability. `BrushLayoutTest` checks centering and geometry.
- Run [Brush Studio](docs/testing.md) with `-PaletteOnly` to verify actual resource textures, eligible faces, selection, clicks, margins, scrolling, preview and placement. Compare captures using the same anchor, scroll offset, resource pack and game version.

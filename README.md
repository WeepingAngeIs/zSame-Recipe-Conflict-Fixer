# Same Recipe Conflict Fixer

A standalone Minecraft **1.21.1 / NeoForge 21.1.249** recipe chooser for Anya's
Cobblemon Unyielding pack. This repository contains a test build on
`codex/menu-scoped-chooser`; nothing is installed into a player instance.

## Using the chooser

Open the normal crafting table or survival inventory and place ingredients.
When two or more accessible recipes match, a small branching button appears
beside the normal result. The row beneath it shows alternative output icons,
counts, and the current choice. Click a choice, wait for its server-confirmed
selection, then take or shift-click the normal result as usual.

Hover a choice for its item name, recipe ID, count, and normal item tooltip.
Use the small previous/next buttons or mouse wheel for additional choices.
Tab focuses the picker; arrows, Home/End, and Page Up/Page Down navigate;
Enter or Space selects; Escape collapses the row. Single recipes keep the normal
result and show no chooser. A very narrow recipe-book overlay hides the picker
until the crafting grid is visible again.

The compact row stays inside the unused strip of the vanilla container. It
repositions at different GUI scales/window sizes and does not occupy EMI's
usual side panels. At most 256 matching alternatives are sent; the tooltip
states explicitly if this safety cap truncates an exceptional recipe set.

## Selection and crafting safety

- Both client and server use the mod. The server enumerates the currently
  loaded recipes and validates menu ID, session ID, revision, ingredient
  counts/components, recipe eligibility, and native menu state before crafting.
- Choice is ordinary, transient **open-menu state**. No item components,
  persistent player data, or saved player attachments store a choice.
- Ingredient changes, recipe reload, closing the screen, and reconnecting
  invalidate stale state. A native shift-click batch retains its chosen recipe
  while it remains valid. Its output and recipe-specific remainders stay paired.
- Native menu transfer/consumption code handles crafting, full inventories,
  cursor stacks, and remainder placement. Repeated or stale requests cannot
  create a second consumption/output path.
- A small request cap limits rapid repeated selection messages. The client
  waits for acknowledgement and blocks result clicks while a choice is pending.

## Compatibility boundaries

| Surface | Scope |
| --- | --- |
| Vanilla crafting table | Supported, exact vanilla menu/screen |
| Survival inventory 2x2 crafting | Supported, exact vanilla menu/screen |
| FastBench 9.1.3 | Explicit optional bridge for the version in the supplied pack |
| Other FastBench versions | Chooser remains inactive until a bridge is verified |
| EMI 1.1.24 | Hosted visual/input checks use the pack's exact NeoForge version |
| Polymorph present | All chooser mixins and the picker stand down; Polymorph retains control |
| Tom's Storage, custom benches, modded machines | No chooser adapter in this first build; their native behavior remains in control |
| Crafting recipes from other mods | Eligible when they use the supported crafting menus and the active crafting RecipeManager |
| Datapacks and reloads | Uses only active loaded recipes and honors load conditions and limited-crafting rules |

The inspected Loot and Recipe Manager source removes disabled recipe IDs during
resource loading and reloads the active RecipeManager. This chooser follows
those active manager removals. This is a source compatibility finding; a released
combined-mod artifact has not been certified. Mods implementing additional
per-player gates can cancel `RecipeEligibilityEvent` on the server. Opaque
workstation-specific restrictions require a dedicated adapter.

**Polymorph removal is not certified.** The supplied pack includes integrations
and additional workstations. The metadata/source audit and exact fixture
boundaries are in [docs/VERIFICATION.md](docs/VERIFICATION.md). No installed mod,
Jail safeguard, Storage Plus safeguard, or pack rule is edited by this project.

## Build and verification

Java 21, Gradle 9.2.1, ModDevGradle 2.0.149, and NeoForge 21.1.249 are pinned.
All builds and executable tests for this work run on the repository's free,
standard GitHub-hosted `ubuntu-24.04` runner.

The workflow runs layout tests, actual server menu/GameTests, and a rendered
client connected to a separate disposable dedicated server. It then repeats
the server/client interaction paths with FastBench 9.1.3, Placebo 9.9.2, and
EMI 1.1.24, and checks coexistence with genuine Polymorph 1.1.0. Test recipes,
test-only commands, client drivers, worlds, and third-party dependency JARs are
excluded from the distributable mod.

A successful run publishes only a **test artifact** containing the JAR,
raw SHA-256, byte size, source commit, run URL, and archive audit. Read the run's
actual conclusion and evidence before treating any verification as passed.
The workflow does not install, merge, create a release, or publish to a mod site.

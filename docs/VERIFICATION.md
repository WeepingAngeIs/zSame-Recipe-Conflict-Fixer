# Verification and compatibility evidence

## Reading the results

The test classes and fixtures describe checks the hosted workflow must execute. Their presence is not a passing result. Use the workflow run and its test reports for the outcome of a particular commit. No build or game test is run on the author's local workspace.

The production JAR excludes both `src/gametest` and `src/clienttest`. The intentionally conflicting recipes, test player helpers, test networking and custom remainder recipe exist only in the disposable hosted runtime.

## Server verification

`RecipeChoiceGameTests` uses a real survival `ServerPlayer`, the actual vanilla `CraftingMenu` and `InventoryMenu`, the installed mixins, native result-slot `PICKUP` and `QUICK_MOVE`, and the production selection handler. Its memory connection accepts the server's outgoing packets. This verifies server/menu interaction but does not render a client. The separately launched client harness covers that distinction.

| Check | Fixture and assertion |
| --- | --- |
| Conflicting table recipes | One echo shard offers diamond x2 and emerald x3; select emerald, take once, click again, verify one input consumed and exactly three emeralds received. |
| Inventory crafting and single recipe | Repeat selection in the real 2x2 inventory grid; then a single heart-of-the-sea recipe remains gold nugget x4. |
| No persistent selection | Before/after opening and selecting alternatives, compare live attachment presence, serialized player attachments, persistent data, inventory NBT, and ingredient item/component/count copies. Assert this mod registers no attachment or item-component type. Close releases the menu session. |
| Stale and forged selections | Change ingredient count; reject old revision, wrong container ID, wrong session ID, and nonexistent recipe ID without item changes. |
| Stale native result click | Mutate an ingredient without notifying the menu, then take the still-displayed result; the server must refresh it and award nothing. |
| Rapid clicks and shift craft | Replay a selection and shift-craft 32 inputs; obtain exactly 96 emeralds, no diamonds, and no remaining input. |
| Identical outputs, different remainders | Select two recipes with identical visible obsidian output but bucket versus glass-bottle remainders; an old native result-click packet must still be rejected. |
| Rule change during a shift batch | A server eligibility listener denies the selected recipe after its first crafting event; later iterations must stop without consuming remaining inputs or switching to another recipe. |
| Recipe-specific remainder | Select a test-only custom recipe which returns a glass bottle from a milk bucket; ensure vanilla's other matching bucket remainder is not used. Verify ordinary bucket remainder through quick move too. |
| Full inventory | A blocked shift craft leaves the ingredient and awards nothing; after freeing a slot, exactly one batch succeeds. |
| Screen lifecycle | Closing/reopening even the reused inventory-menu object gives a new session and rejects an old screen's request. |
| Disabled and inaccessible recipes | A `neoforge:false` condition excludes an echo-shard recipe; limited crafting hides unlearned recipes and offers only the recipe awarded to that player. |
| Overflow and tags | Enumerate all 18 nautilus-shell alternatives, choose the last, and exercise overlap between a tag ingredient and an exact item ingredient. |
| Resource reload | Perform `MinecraftServer.reloadResources`, reject the old choice revision/session, then craft from refreshed candidates. |

With the genuine Polymorph test dependency loaded, registration selects `PolymorphCoexistenceGameTests` instead. It verifies that opening or sending our choice request creates no chooser session, changes no result and changes no saved Polymorph attachment in either vanilla menu. It does not certify removal of Polymorph from the full pack.

### Fixture catalogue

| IDs | Input | Outputs |
| --- | --- | --- |
| `samerecipe_test:conflict_a`, `conflict_b` | One echo shard | Diamond x2; emerald x3 |
| `samerecipe_test:single` | One heart of the sea | Gold nugget x4 |
| `samerecipe_test:remainder_a`, `remainder_b` | One milk bucket | Redstone x2 with bucket; glowstone dust x3 with glass bottle |
| `samerecipe_test:identical_a`, `identical_b` | One lava bucket | Identical obsidian x1, with bucket versus glass-bottle remainders |
| `samerecipe_test:many_00` … `many_17` | One nautilus shell | 18 distinct one-item outputs, ending with prismarine crystals |
| `samerecipe_test:tag_a`, `tag_b` | Lapis lazuli | Blue wool x2 through a tag; blue concrete x2 through an exact item |
| `samerecipe_test:disabled_echo` | One echo shard | Diamond block; excluded by a false load condition |

These are synthetic compatibility fixtures. A custom serializer and overlapping ingredient tag exercise extension points; they are not a claim that every installed mod's crafting recipe has been tested.

## Actual Unyielding evidence

Read-only inspection of the supplied `Cobblemon Unyielding-1.0.15` export and the later `latest(4).log` identifies the following versions. The build target is the observed NeoForge version, rather than a newer MDK default.

| Component | Observed version |
| --- | --- |
| Minecraft | 1.21.1 |
| NeoForge | 21.1.249 |
| Polymorph | 1.1.0+1.21.1 |
| FastWorkbench / `fastbench` | 9.1.3 |
| Placebo | 9.9.2 |
| EMI | 1.1.24+1.21.1+neoforge |
| JEI | 19.56.0-441 |
| Tom's Simple Storage | 2.4.2 |
| Minecraft Jail | 1.3.0-beta.4-test.1 |
| Anya Storage Plus in the later log | 0.3.0-beta.9-camera |

The export also enables recipe caching and recipe-book sorting in `recipeessentials.json`. These settings are recorded, not changed. The export contains a CurseForge manifest rather than the installed mod binaries, so it does not provide a complete hard/optional dependency audit of every installed JAR.

Source fingerprints:

| Supplied evidence | SHA-256 |
| --- | --- |
| `Cobblemon Unyielding-1.0.15.zip` | `a8675046c89baef05428269218160e121f1452e7bf6c7ce07f1cb1b171dcc27e` |
| Export `manifest.json` | `86df698dfa4367147b4149df00c97c3e892495209bee967023863b14a1341271` |
| `latest(4).log` | `c2dc32dcb549c868de5bab01eb3a93ad5ba535c5cce733964b3e9db1e68e3816` |

Logs and account/device identifiers are not copied into this repository.

## FastWorkbench and recipe viewers

FastWorkbench 9.1.3 replaces both vanilla menus' `slotsChanged` methods, replaces their result slots, batches refreshes, and intercepts shift craft. Its result slot uses `ResultContainer.getRecipeUsed()` for the remainder. Compatibility therefore needs the real FastWorkbench path, not merely a test of an unmodified vanilla menu.

Its result slot also ignores ordinary `Slot.set` calls. The client bridge applies an accepted server chooser snapshot directly to FastWorkbench's result container, including the selected recipe and its assembled output. Selection clicks never predict that result locally. Delayed FastWorkbench updates for a previously closed grid are suppressed while another supported chooser menu is active, because FastWorkbench's native recipe payload does not identify its menu.

Primary source: [FastWorkbench 1.21 source](https://github.com/Shadows-of-Fire/FastWorkbench/tree/1.21/src/main/java/dev/shadowsoffire/fastbench), especially `MixinCraftingMenu`, `MixinInventoryMenu`, `CraftResultSlotExt` and `FastBenchUtil`. The branch's generated metadata identifies version 9.1.3 and requires Placebo 9.9.0 or later.

Pinned optional hosted fixtures are available from their publishers' version pages:

| Component | Test coordinate | Publisher source |
| --- | --- | --- |
| FastWorkbench 9.1.3 | `maven.modrinth:5NYPwQRn:IwciHwPN` | [Version](https://modrinth.com/mod/fastworkbench/version/IwciHwPN) |
| Placebo 9.9.2 | `maven.modrinth:tCkE8p2N:1Ypo4tf4` | [Version](https://modrinth.com/mod/placebo/version/1Ypo4tf4) |
| EMI 1.1.24 NeoForge | `maven.modrinth:fRiHVvU7:5sIPA1To` | [Version](https://modrinth.com/mod/emi/version/5sIPA1To) |
| Polymorph 1.1.0 NeoForge | `maven.modrinth:tagwiZkJ:VEburL70` | [Version](https://modrinth.com/mod/polymorph/version/VEburL70) |

The production mod does not bundle these dependencies. Test reports must say which optional fixtures were actually loaded. A GUI kept within the crafting screen's bounds reduces typical EMI sidebar overlap; arbitrary custom overlay positions still need observation in that configuration.

## Jail and Storage Plus: bounded check

Exact older custody fixtures were accessible for read-only inspection:

| Fixture | SHA-256 | Bytes |
| --- | --- | --- |
| License-corrected `Minecraft-Jail-1.3.0-beta.4-test.1.jar` | `0539265ab0bf769e24639e1cef5b515995469e40320e972244f91cf7122c6914` | 502079 |
| `anya-storage-plus-0.3.0-beta.7-roommedia.1.jar` | `afd62612c2f09c6bf156831b0e798da58ef0fd1632297dc936ea69e11b66e91e` | 11342202 |

The Storage fixture is older than `0.3.0-beta.9-camera` in the supplied later log. Both fixture metadata files lack a required Polymorph dependency. Jail's current inspected source checks `polymorph:recipe_data` only when the serialized attachment is present, and then verifies that the pinned live Polymorph provider is neutral. It also rejects unknown unreviewed attachments and requires a separately certified runtime fingerprint.

Source fingerprints: `JailPackState.java` SHA-256 `a9aecdf724f27d227a690f0470e6d606a8219714ddb9b068216ae42fa7f6c5b6`; `JailPolymorph.java` SHA-256 `d5b7b04035e8bda04c6b2ad865ad0fca31fc130a04805b4f91ceefaf61d17da2`.

The selection-only persistence test checks the relevant new risk directly: this chooser must add no player attachment, persistent key or item component. That observation is distinct from a complete Jail admission replay in the fingerprinted full pack. Removing Polymorph or adding this mod changes that runtime, so this build does not certify full admission compatibility or authorize a fingerprint change. The older Polymorph observations are historical context, not evidence against this new mod. Jail and Storage code, configurations and safeguards are untouched.

## Coverage boundaries

### Loot and Recipe Manager

The separate project's source at commit `14860acc5e00ddc0274e48274b424f346f436e78` was inspected read-only. Its [resource-scan mixin](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/blob/14860acc5e00ddc0274e48274b424f346f436e78/src/main/java/dev/anya/lootrecipe/mixin/ResourceScanMixin.java) calls [RuntimeHooks](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/blob/14860acc5e00ddc0274e48274b424f346f436e78/src/main/java/dev/anya/lootrecipe/RuntimeHooks.java), which filters recipe JSON through [RuleEngine](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/blob/14860acc5e00ddc0274e48274b424f346f436e78/src/main/java/dev/anya/lootrecipe/core/RuleEngine.java) before the active recipe manager loads it. Disabled recipe IDs are removed. Its [ManagerService](https://github.com/WeepingAngeIs/zLoot-and-Recipe-Manager/blob/14860acc5e00ddc0274e48274b424f346f436e78/src/main/java/dev/anya/lootrecipe/ManagerService.java) reloads resources and verifies that disabled IDs are absent from the active recipe manager.

This chooser reads that same active recipe manager and invalidates its menu state on datapack sync. Therefore, the inspected implementation's removals do not need a separate runtime bridge. This is a source compatibility finding, not an executed combined-mod test or a claim about a later shipped LRM artifact.

### Other menus and restrictions

Vanilla table and inventory grids are the target. Tom's Storage terminals, modded backpacks, machines, custom grids and other workstation menus are not implicitly supported by matching a recipe type. Recipe-viewer transfer behavior and custom unlock/permission systems need their own compatible adapter and test. Removed recipes and standard NeoForge conditions are respected through the server's loaded recipe manager; arbitrary scripted access gates cannot be inferred from an item tooltip.

The evidence is insufficient to say Polymorph is removable from the entire pack. Its integration roles, the current complete dependency graph and Jail's runtime certificate must be reviewed as a separate rollout decision. This project neither removes an installed mod nor modifies a live/TEST world.

## Framework references

- [NeoForge 1.21.1 GameTest documentation](https://docs.neoforged.net/docs/1.21.1/misc/gametest/)
- [NeoForge test helper source](https://github.com/neoforged/NeoForge/blob/1.21.1/testframework/src/main/java/net/neoforged/testframework/gametest/ExtendedGameTestHelper.java) documents the memory-connection setup used by the platform's own tests.
- [Ephemeral JUnit server documentation in source](https://github.com/neoforged/NeoForge/blob/1.21.1/testframework/src/main/java/net/neoforged/testframework/junit/EphemeralTestServerProvider.java) explicitly discourages world interaction, which is why these checks use GameTestServer.

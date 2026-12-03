package dev.anya.samerecipe.probe;

import com.google.gson.GsonBuilder;
import dev.anya.samerecipe.server.CraftingAccess;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Disposable orchestration only. Registers no items, recipes, or saved attachments. */
@Mod(ProbeMod.ID)
public final class ProbeMod {
    public static final String ID = "samerecipe_probe";
    public static final ResourceLocation ANOTHER = ResourceLocation.parse("another_furniture:white_curtain");
    public static final ResourceLocation LETS_DO = ResourceLocation.parse("furniture:curtain_white");
    public static final String JAR_SHA = "29bcc203730a4a818f56726ff917f1eb137384a7355bbcf5967644749f251246";
    public static Consumer<Reply> replies = ignored -> {};
    private static final List<String> CHECKS = new ArrayList<>();
    private static final Map<String, Object> OBSERVATIONS = new LinkedHashMap<>();

    public ProbeMod(IEventBus bus) {
        bus.addListener(ProbeMod::register);
        NeoForge.EVENT_BUS.addListener(RestartProbe::tick);
        NeoForge.EVENT_BUS.addListener(CompactProbe::tick);
        NeoForge.EVENT_BUS.addListener(InputReplacementProbe::tick);
        NeoForge.EVENT_BUS.addListener(ShiftCraftProbe::tick);
        NeoForge.EVENT_BUS.addListener(CapacityShiftProbe::tick);
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        var r = event.registrar("1");
        r.playToServer(Command.TYPE, Command.CODEC, (p, c) ->
                c.enqueueWork(() -> execute((ServerPlayer) c.player(), p.action())));
        r.playToClient(Reply.TYPE, Reply.CODEC, (p, c) -> c.enqueueWork(() -> replies.accept(p)));
    }

    public static Map<String, Object> provenance() {
        try {
            var path = ModList.get().getModFileById("samerecipe").getFile().getFilePath();
            require(Files.isRegularFile(path), "Candidate loaded from source/classes, not packaged JAR: " + path);
            String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
            require(JAR_SHA.equals(actual), "Wrong candidate JAR " + actual);
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("candidateCommit", "a6253107c507151b25e42be0626caee0692a0695");
            p.put("candidateJarSha256", actual);
            p.put("candidateFile", path.getFileName().toString());
            p.put("java", System.getProperty("java.version"));
            p.put("mods", ModList.get().getMods().stream().collect(Collectors.toMap(
                    m -> m.getModId(), m -> m.getVersion().toString(), (a, b) -> a, LinkedHashMap::new)));
            return p;
        } catch (Exception e) { throw new IllegalStateException("Cannot verify runtime candidate", e); }
    }

    private static void execute(ServerPlayer p, int action) {
        try {
            switch (action) {
                case 1, 4 -> prepare(p);
                case 2 -> {
                    checkGrid(p, 1);
                    require(total(p, Items.STICK) == 8 && total(p, Items.WHITE_WOOL) == 16,
                            "Viewer fill changed ingredient totals");
                    CHECKS.add("EMI native + filled the real curtain recipe without consuming ingredients");
                }
                case 3, 9 -> {
                    require(p.containerMenu.getCarried().is(item(LETS_DO))
                            && p.containerMenu.getCarried().getCount() == 4, "Selected four-curtain pickup mismatch");
                    require(gridCount(p) == 0, "One-recipe pickup left unexpected ingredients");
                    require(total(p, Items.STICK) == 6 && total(p, Items.WHITE_WOOL) == 12,
                            "Pickup did not consume exactly two sticks/four wool");
                    require(count(p, item(ANOTHER)) == 0, "Wrong mod's curtain was crafted");
                    CHECKS.add(action == 9 ? "After reconnect: selected real four-curtain recipe crafted correctly"
                            : "Real four-curtain recipe: exact output and ingredient conservation");
                }
                case 5 -> {
                    checkGrid(p, 4);
                    require(total(p, Items.STICK) == 8 && total(p, Items.WHITE_WOOL) == 16,
                            "EMI Shift+fill changed ingredient totals");
                    CHECKS.add("EMI native Shift+ filled four batches of an actual overlapping recipe");
                }
                case 6 -> {
                    require(count(p, item(ANOTHER)) == 12 && count(p, item(LETS_DO)) == 0,
                            "Shift craft changed recipe or output count");
                    require(gridCount(p) == 0 && total(p, Items.STICK) == 0 && total(p, Items.WHITE_WOOL) == 0,
                            "Shift craft consumption mismatch");
                    require(p.containerMenu.getCarried().isEmpty(), "Shift craft left cursor output");
                    CHECKS.add("Native shift craft: four batches yielded exactly 12 Another Furniture curtains");
                }
                case 7 -> prepare(p);
                case 8 -> {
                    // This is the same synthetic player reconnecting to the same dedicated server.
                    // Inspect existing items before the next preparation; no player-save files are exported.
                    for (ItemStack s : p.getInventory().items) {
                        require(s.getComponentsPatch().toString().indexOf("samerecipe") < 0,
                                "Chooser component persisted on a reconnecting player's item");
                    }
                    var after = accounting(p);
                    OBSERVATIONS.put("afterReconnect", after);
                    require(after.get("gridSticks") == 0 && after.get("gridWool") == 0,
                            "Disconnected crafting grid survived in inventory menu: " + after);
                    require(after.get("inventorySticks") + after.get("groundSticks") == 8
                                    && after.get("inventoryWool") + after.get("groundWool") == 16,
                            "Disconnect/reconnect conservation failure: " + after);
                    for (var entity : inputDrops(p)) {
                        require(entity.getItem().getComponentsPatch().toString().indexOf("samerecipe") < 0,
                                "Chooser component persisted on a dropped ingredient");
                    }
                    CHECKS.add("Dedicated reconnect: existing inventory items contain no chooser component");
                    CHECKS.add("Dedicated reconnect: inventory plus dropped inputs conserve exactly eight sticks and sixteen wool");
                    // The conservation assertion is complete. Reset only this disposable fixture
                    // before giving fresh ingredients for the post-reconnect craft phase.
                    for (var entity : inputDrops(p)) entity.discard();
                    prepare(p);
                }
                case 10 -> {
                    Map<String, Object> report = new LinkedHashMap<>(provenance());
                    report.put("passed", true);
                    report.put("checks", List.copyOf(CHECKS));
                    report.put("observations", Map.copyOf(OBSERVATIONS));
                    report.put("menuClass", p.containerMenu.getClass().getName());
                    report.put("scope", "Public Unyielding 1.0.14 dependency subset; no synthetic recipe registrations");
                    Files.writeString(Path.of("server-results.json"), new GsonBuilder().setPrettyPrinting().create().toJson(report));
                }
                case 11 -> {
                    checkGrid(p, 1);
                    var before = accounting(p);
                    require(before.get("inventorySticks") + before.get("gridSticks") == 8
                                    && before.get("inventoryWool") + before.get("gridWool") == 16
                                    && before.get("groundSticks") == 0 && before.get("groundWool") == 0,
                            "Unexpected pre-disconnect accounting: " + before);
                    OBSERVATIONS.put("beforeDisconnect", before);
                }
                default -> {
                    if (CapacityShiftProbe.enabled()) CapacityShiftProbe.execute(p, action);
                    else if (ShiftCraftProbe.enabled()) ShiftCraftProbe.execute(p, action);
                    else if (InputReplacementProbe.enabled()) InputReplacementProbe.execute(p, action);
                    else if (CompactProbe.enabled()) CompactProbe.execute(p, action);
                    else RestartProbe.execute(p, action);
                }
            }
            PacketDistributor.sendToPlayer(p, new Reply(action, true, "ok"));
        } catch (Throwable t) {
            t.printStackTrace();
            PacketDistributor.sendToPlayer(p, new Reply(action, false, t.toString()));
        }
    }

    static void prepare(ServerPlayer p) {
        provenance();
        p.closeContainer();
        p.getInventory().clearContent();
        p.inventoryMenu.setCarried(ItemStack.EMPTY);
        ((CraftingAccess) p.inventoryMenu).samerecipe$grid().clearContent();
        p.setGameMode(GameType.SURVIVAL);
        p.setInvulnerable(true);
        p.getFoodData().setFoodLevel(20);
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++)
            p.serverLevel().setBlockAndUpdate(new BlockPos(x, 63, z), Blocks.STONE.defaultBlockState());
        p.connection.teleport(0.5, 64, 2.5, 180, 0);
        p.getInventory().setItem(9, new ItemStack(Items.STICK, 8));
        p.getInventory().setItem(10, new ItemStack(Items.WHITE_WOOL, 16));
        BlockPos table = new BlockPos(0, 64, 0);
        p.serverLevel().setBlockAndUpdate(table, Blocks.CRAFTING_TABLE.defaultBlockState());
        // Use the real placed block's menu provider, not a constructed substitute menu.
        p.openMenu(p.serverLevel().getBlockState(table).getMenuProvider(p.serverLevel(), table));
        require(p.containerMenu.getClass() == CraftingMenu.class, "Unexpected physical workbench menu " + p.containerMenu.getClass());
        for (ResourceLocation id : List.of(ANOTHER, LETS_DO)) {
            var recipe = p.server.getRecipeManager().byKey(id).orElseThrow();
            p.awardRecipes(List.of(recipe));
        }
        p.containerMenu.broadcastChanges();
    }

    static void checkGrid(ServerPlayer p, int batches) {
        var grid = ((CraftingAccess) p.containerMenu).samerecipe$grid();
        require(gridCount(p) == 6 * batches, "Viewer fill grid count: " + gridCount(p) + ", expected " + (6 * batches));
        int sticks = 0, wool = 0;
        for (int i = 0; i < grid.getContainerSize(); i++) {
            var s = grid.getItem(i);
            if (!s.isEmpty()) {
                require(s.getCount() == batches, "Uneven viewer fill stack " + s);
                if (s.is(Items.STICK)) sticks++; else if (s.is(Items.WHITE_WOOL)) wool++;
                else throw new IllegalStateException("Unexpected ingredient " + s);
            }
        }
        require(sticks == 2 && wool == 4, "Wrong real recipe ingredients");
        var matches = p.server.getRecipeManager().getRecipesFor(RecipeType.CRAFTING, grid.asCraftInput(), p.serverLevel());
        require(matches.stream().map(r -> r.id()).collect(Collectors.toSet()).equals(Set.of(ANOTHER, LETS_DO)),
                "Expected the two original recipes, got " + matches);
        for (var r : matches) {
            ItemStack out = r.value().assemble(grid.asCraftInput(), p.registryAccess());
            require(out.is(item(r.id())) && out.getCount() == (r.id().equals(ANOTHER) ? 3 : 4),
                    "Original recipe result changed: " + r.id() + " " + out);
        }
    }

    public static Item item(ResourceLocation id) { return BuiltInRegistries.ITEM.get(id); }
    static int count(ServerPlayer p, Item item) {
        int n = 0;
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            var s = p.getInventory().getItem(i); if (s.is(item)) n += s.getCount();
        }
        return n;
    }
    static int total(ServerPlayer p, Item item) {
        int n = count(p, item);
        var g = ((CraftingAccess) p.containerMenu).samerecipe$grid();
        for (int i = 0; i < g.getContainerSize(); i++) if (g.getItem(i).is(item)) n += g.getItem(i).getCount();
        return n;
    }
    static int gridCount(ServerPlayer p) {
        var g = ((CraftingAccess) p.containerMenu).samerecipe$grid(); int n = 0;
        for (int i = 0; i < g.getContainerSize(); i++) n += g.getItem(i).getCount(); return n;
    }
    static List<ItemEntity> inputDrops(ServerPlayer p) {
        return p.serverLevel().getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(16), e ->
                e.isAlive() && (e.getItem().is(Items.STICK) || e.getItem().is(Items.WHITE_WOOL)));
    }
    static Map<String, Integer> accounting(ServerPlayer p) {
        int sticks = 0, wool = 0;
        for (var e : inputDrops(p)) {
            if (e.getItem().is(Items.STICK)) sticks += e.getItem().getCount();
            else wool += e.getItem().getCount();
        }
        return Map.of("inventorySticks", count(p, Items.STICK), "inventoryWool", count(p, Items.WHITE_WOOL),
                "gridSticks", total(p, Items.STICK) - count(p, Items.STICK),
                "gridWool", total(p, Items.WHITE_WOOL) - count(p, Items.WHITE_WOOL),
                "groundSticks", sticks, "groundWool", wool);
    }
    public static void require(boolean ok, String message) { if (!ok) throw new IllegalStateException(message); }

    public record Command(int action) implements CustomPacketPayload {
        public static final Type<Command> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "command"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Command> CODEC = new StreamCodec<>() {
            public Command decode(RegistryFriendlyByteBuf b) { return new Command(b.readVarInt()); }
            public void encode(RegistryFriendlyByteBuf b, Command p) { b.writeVarInt(p.action()); }
        };
        public Type<Command> type() { return TYPE; }
    }
    public record Reply(int action, boolean success, String detail) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = new StreamCodec<>() {
            public Reply decode(RegistryFriendlyByteBuf b) { return new Reply(b.readVarInt(), b.readBoolean(), b.readUtf(4096)); }
            public void encode(RegistryFriendlyByteBuf b, Reply p) { b.writeVarInt(p.action()); b.writeBoolean(p.success()); b.writeUtf(p.detail(), 4096); }
        };
        public Type<Reply> type() { return TYPE; }
    }
}

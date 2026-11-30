package dev.anya.samerecipe.clienttest;

import com.google.gson.GsonBuilder;
import dev.anya.samerecipe.server.CraftingAccess;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** Test-only orchestration; this source set never enters the delivered JAR. */
@Mod(InteractionTestMod.ID)
public final class InteractionTestMod {
    public static final String ID = "samerecipe_clienttest";
    public static Consumer<Reply> replies = ignored -> {};
    private static final List<String> CHECKS = new ArrayList<>();

    public InteractionTestMod(IEventBus bus) {
        bus.addListener(InteractionTestMod::register);
    }

    private static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToServer(Command.TYPE, Command.CODEC, (packet, context) ->
                context.enqueueWork(() -> execute((ServerPlayer) context.player(), packet.action())));
        registrar.playToClient(Reply.TYPE, Reply.CODEC, (packet, context) ->
                context.enqueueWork(() -> replies.accept(packet)));
    }

    private static void execute(ServerPlayer player, int action) {
        try {
            switch (action) {
                case 1, 10 -> table(player, Items.ECHO_SHARD, 8);
                case 2 -> {
                    require(count(player, Items.EMERALD) == 24, "Shift-click did not yield exactly 24 emeralds");
                    require(count(player, Items.DIAMOND) == 0, "Shift-click switched recipes");
                    require(gridCount(player) == 0, "Shift-click did not consume exactly 8 echo shards");
                    CHECKS.add("real network shift-click: 8 inputs -> 24 selected outputs");
                }
                case 3 -> table(player, Items.MILK_BUCKET, 1);
                case 4 -> {
                    require(player.containerMenu.getCarried().is(Items.GLOWSTONE_DUST)
                            && player.containerMenu.getCarried().getCount() == 3, "Wrong selected remainder recipe output");
                    require(((CraftingAccess) player.containerMenu).samerecipe$grid().getItem(0).is(Items.GLASS_BOTTLE),
                            "Selected recipe's glass bottle remainder was replaced by vanilla bucket");
                    require(count(player, Items.BUCKET) == 0, "Unexpected bucket remainder");
                    CHECKS.add("real network pickup: selected recipe-specific remainder");
                }
                case 5 -> {
                    reset(player);
                    setInput(player, Items.ECHO_SHARD, 3);
                }
                case 6 -> {
                    require(player.containerMenu == player.inventoryMenu, "Expected inventory menu");
                    require(player.containerMenu.getCarried().is(Items.EMERALD)
                            && player.containerMenu.getCarried().getCount() == 3, "Inventory choice output mismatch");
                    require(gridCount(player) == 2, "Inventory pickup consumed wrong ingredient count");
                    CHECKS.add("real inventory crafting selection and pickup");
                }
                case 7 -> table(player, Items.HEART_OF_THE_SEA, 1);
                case 8 -> {
                    require(player.containerMenu.getCarried().is(Items.GOLD_NUGGET)
                            && player.containerMenu.getCarried().getCount() == 4, "Single recipe output changed");
                    require(gridCount(player) == 0, "Single recipe consumption mismatch");
                    CHECKS.add("single recipe preserves normal output and consumption");
                }
                case 9 -> table(player, Items.NAUTILUS_SHELL, 1);
                case 11 -> {
                    setInput(player, Items.HEART_OF_THE_SEA, 1);
                    CHECKS.add("same-menu input change sent before stale selection packet");
                }
                case 12 -> {
                    player.server.reloadResources(player.server.getPackRepository().getSelectedIds())
                            .whenComplete((ignored, failure) -> player.server.execute(() -> {
                                if (failure != null) reply(player, action, false, failure.toString());
                                else {
                                    CHECKS.add("actual datapack reload with a connected client");
                                    reply(player, action, true, "reloaded");
                                }
                            }));
                    return;
                }
                case 14 -> {
                    Map<String, Object> report = new LinkedHashMap<>();
                    report.put("passed", true);
                    report.put("checks", List.copyOf(CHECKS));
                    report.put("player", player.getGameProfile().getName());
                    Files.writeString(Path.of("samerecipe-serverchecks.json"),
                            new GsonBuilder().setPrettyPrinting().create().toJson(report));
                }
                default -> throw new IllegalArgumentException("Unknown test command " + action);
            }
            reply(player, action, true, "ok");
        } catch (Throwable failure) {
            failure.printStackTrace();
            reply(player, action, false, failure.toString());
        }
    }

    private static void reset(ServerPlayer player) {
        player.closeContainer();
        player.getInventory().clearContent();
        player.inventoryMenu.setCarried(ItemStack.EMPTY);
        var grid = ((CraftingAccess) player.inventoryMenu).samerecipe$grid();
        grid.clearContent();
        player.setGameMode(GameType.SURVIVAL);
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) {
            player.serverLevel().setBlockAndUpdate(new BlockPos(x, 63, z), Blocks.STONE.defaultBlockState());
        }
        player.connection.teleport(0.5, 64, 1.5, 0, 0);
        player.setInvulnerable(true);
        player.getFoodData().setFoodLevel(20);
    }

    private static void table(ServerPlayer player, Item input, int count) {
        reset(player);
        BlockPos position = new BlockPos(0, 64, 0);
        player.serverLevel().setBlockAndUpdate(position.below(), Blocks.STONE.defaultBlockState());
        player.serverLevel().setBlockAndUpdate(position, Blocks.CRAFTING_TABLE.defaultBlockState());
        player.openMenu(new SimpleMenuProvider((id, inventory, ignored) -> new CraftingMenu(id, inventory,
                ContainerLevelAccess.create(player.serverLevel(), position)), Component.literal("Recipe verification")));
        setInput(player, input, count);
    }

    private static void setInput(ServerPlayer player, Item input, int count) {
        var grid = ((CraftingAccess) player.containerMenu).samerecipe$grid();
        grid.clearContent();
        grid.setItem(0, new ItemStack(input, count));
        player.containerMenu.slotsChanged(grid);
        player.containerMenu.broadcastChanges();
    }

    private static int gridCount(ServerPlayer player) {
        var grid = ((CraftingAccess) player.containerMenu).samerecipe$grid();
        int count = 0;
        for (int i = 0; i < grid.getContainerSize(); i++) count += grid.getItem(i).getCount();
        return count;
    }

    private static int count(ServerPlayer player, Item item) {
        int count = 0;
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private static void reply(ServerPlayer player, int action, boolean success, String message) {
        PacketDistributor.sendToPlayer(player, new Reply(action, success, message));
    }

    public record Command(int action) implements CustomPacketPayload {
        public static final Type<Command> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "command"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Command> CODEC = new StreamCodec<>() {
            @Override public Command decode(RegistryFriendlyByteBuf buf) { return new Command(buf.readVarInt()); }
            @Override public void encode(RegistryFriendlyByteBuf buf, Command value) { buf.writeVarInt(value.action()); }
        };
        @Override public Type<Command> type() { return TYPE; }
    }

    public record Reply(int action, boolean success, String detail) implements CustomPacketPayload {
        public static final Type<Reply> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(ID, "reply"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Reply> CODEC = new StreamCodec<>() {
            @Override public Reply decode(RegistryFriendlyByteBuf buf) {
                return new Reply(buf.readVarInt(), buf.readBoolean(), buf.readUtf(4096));
            }
            @Override public void encode(RegistryFriendlyByteBuf buf, Reply value) {
                buf.writeVarInt(value.action()); buf.writeBoolean(value.success()); buf.writeUtf(value.detail(), 4096);
            }
        };
        @Override public Type<Reply> type() { return TYPE; }
    }
}

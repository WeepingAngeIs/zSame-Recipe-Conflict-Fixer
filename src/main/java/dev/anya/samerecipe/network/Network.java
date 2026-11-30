package dev.anya.samerecipe.network;

import dev.anya.samerecipe.server.RecipeChoices;
import java.util.Objects;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

/** The common code holds no references to client-only Minecraft classes. */
public final class Network {
    private static volatile Consumer<ChoicesPayload> clientHandler = payload -> {};
    private Network() {}
    public static void setClientHandler(Consumer<ChoicesPayload> handler) { clientHandler = Objects.requireNonNull(handler); }
    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("1");
        registrar.playToClient(ChoicesPayload.TYPE, ChoicesPayload.STREAM_CODEC, (payload, context) -> clientHandler.accept(payload));
        registrar.playToServer(RequestPayload.TYPE, RequestPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) RecipeChoices.open(player, payload.menuId());
        });
        registrar.playToServer(SelectPayload.TYPE, SelectPayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) RecipeChoices.select(player, payload);
        });
        registrar.playToServer(ClosePayload.TYPE, ClosePayload.STREAM_CODEC, (payload, context) -> {
            if (context.player() instanceof ServerPlayer player) RecipeChoices.close(player, payload.menuId(), payload.sessionId());
        });
    }
}

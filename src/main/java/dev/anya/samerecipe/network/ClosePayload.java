package dev.anya.samerecipe.network;

import dev.anya.samerecipe.SameRecipe;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record ClosePayload(int menuId, long sessionId) implements CustomPacketPayload {
    public static final Type<ClosePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SameRecipe.MOD_ID, "close"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ClosePayload> STREAM_CODEC = new StreamCodec<>() {
        public ClosePayload decode(RegistryFriendlyByteBuf buf) { return new ClosePayload(buf.readVarInt(), buf.readVarLong()); }
        public void encode(RegistryFriendlyByteBuf buf, ClosePayload value) { buf.writeVarInt(value.menuId()); buf.writeVarLong(value.sessionId()); }
    };
    @Override public Type<ClosePayload> type() { return TYPE; }
}

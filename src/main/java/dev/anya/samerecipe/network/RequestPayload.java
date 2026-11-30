package dev.anya.samerecipe.network;

import dev.anya.samerecipe.SameRecipe;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record RequestPayload(int menuId) implements CustomPacketPayload {
    public static final Type<RequestPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SameRecipe.MOD_ID, "request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, RequestPayload> STREAM_CODEC = new StreamCodec<>() {
        public RequestPayload decode(RegistryFriendlyByteBuf buf) { return new RequestPayload(buf.readVarInt()); }
        public void encode(RegistryFriendlyByteBuf buf, RequestPayload value) { buf.writeVarInt(value.menuId()); }
    };
    @Override public Type<RequestPayload> type() { return TYPE; }
}

package dev.anya.samerecipe.network;

import dev.anya.samerecipe.SameRecipe;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

public record SelectPayload(int menuId, long sessionId, long revision, ResourceLocation recipeId) implements CustomPacketPayload {
    public static final Type<SelectPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SameRecipe.MOD_ID, "select"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SelectPayload> STREAM_CODEC = new StreamCodec<>() {
        public SelectPayload decode(RegistryFriendlyByteBuf buf) {
            return new SelectPayload(buf.readVarInt(), buf.readVarLong(), buf.readVarLong(), buf.readResourceLocation());
        }
        public void encode(RegistryFriendlyByteBuf buf, SelectPayload value) {
            buf.writeVarInt(value.menuId()); buf.writeVarLong(value.sessionId()); buf.writeVarLong(value.revision());
            buf.writeResourceLocation(value.recipeId());
        }
    };
    @Override public Type<SelectPayload> type() { return TYPE; }
}

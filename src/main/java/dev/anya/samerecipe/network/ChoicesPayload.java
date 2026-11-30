package dev.anya.samerecipe.network;

import dev.anya.samerecipe.SameRecipe;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** Server-authored, ephemeral view. The client never sends output stacks back. */
public record ChoicesPayload(int menuId, long sessionId, long revision, @Nullable ResourceLocation selectedId,
                             List<Choice> choices, String notice) implements CustomPacketPayload {
    public static final int MAX_CHOICES = 256;
    public static final Type<ChoicesPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(SameRecipe.MOD_ID, "choices"));
    public ChoicesPayload { choices = List.copyOf(choices); }
    public record Choice(ResourceLocation recipeId, ItemStack output) {}
    public static final StreamCodec<RegistryFriendlyByteBuf, ChoicesPayload> STREAM_CODEC = new StreamCodec<>() {
        public ChoicesPayload decode(RegistryFriendlyByteBuf buf) {
            int menu = buf.readVarInt(); long session = buf.readVarLong(); long revision = buf.readVarLong();
            ResourceLocation selected = buf.readBoolean() ? buf.readResourceLocation() : null;
            int size = buf.readVarInt();
            if (size < 0 || size > MAX_CHOICES) throw new IllegalArgumentException("Invalid recipe choice count");
            List<Choice> choices = new ArrayList<>(size);
            for (int i = 0; i < size; i++) choices.add(new Choice(buf.readResourceLocation(), ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)));
            return new ChoicesPayload(menu, session, revision, selected, choices, buf.readUtf(512));
        }
        public void encode(RegistryFriendlyByteBuf buf, ChoicesPayload value) {
            if (value.choices().size() > MAX_CHOICES) throw new IllegalArgumentException("Too many recipe choices");
            buf.writeVarInt(value.menuId()); buf.writeVarLong(value.sessionId()); buf.writeVarLong(value.revision());
            buf.writeBoolean(value.selectedId() != null);
            if (value.selectedId() != null) buf.writeResourceLocation(value.selectedId());
            buf.writeVarInt(value.choices().size());
            for (Choice choice : value.choices()) {
                buf.writeResourceLocation(choice.recipeId()); ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, choice.output());
            }
            buf.writeUtf(value.notice(), 512);
        }
    };
    @Override public Type<ChoicesPayload> type() { return TYPE; }
}

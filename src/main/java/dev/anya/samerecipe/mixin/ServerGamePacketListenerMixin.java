package dev.anya.samerecipe.mixin;

import dev.anya.samerecipe.server.RecipeChoices;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class ServerGamePacketListenerMixin {
    @Shadow public ServerPlayer player;

    @Inject(method = "handleContainerClick", at = @At("HEAD"), cancellable = true)
    private void samerecipe$validateResultPacket(ServerboundContainerClickPacket packet, CallbackInfo callback) {
        // The network-thread entry must reach vanilla's scheduling guard; only the scheduled entry mutates state.
        if (player.getServer() != null && player.getServer().isSameThread()
                && RecipeChoices.rejectStaleResultPacket(player, packet.getContainerId(), packet.getSlotNum(), packet.getStateId())) {
            callback.cancel();
        }
    }

    @Inject(method = "handleContainerClose", at = @At("HEAD"))
    private void samerecipe$closeInventorySession(ServerboundContainerClosePacket packet, CallbackInfo callback) {
        if (player.getServer() != null && player.getServer().isSameThread() && packet.getContainerId() == player.containerMenu.containerId) {
            RecipeChoices.clear(player.containerMenu);
        }
    }
}

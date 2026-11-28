package dev.curatorium.claims.mixin;

import dev.curatorium.claims.ClaimManager;
import dev.simulated_team.simulated.network.packets.AssemblePacket;
import foundry.veil.api.network.handler.ServerPacketContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Simulated's Physics Assembler: a player pulling the lever sends this packet, and the ship is
 * assembled while it's handled. Remember who it was for the duration, so the ship is theirs.
 */
@Mixin(value = AssemblePacket.class, remap = false)
public abstract class AssemblePacketMixin {
    @Inject(method = "handle", at = @At("HEAD"))
    private void curatorium$begin(ServerPacketContext ctx, CallbackInfo ci) {
        ClaimManager.beginAssembly(ctx.player());
    }

    @Inject(method = "handle", at = @At("RETURN"))
    private void curatorium$end(ServerPacketContext ctx, CallbackInfo ci) {
        ClaimManager.endAssembly();
    }
}

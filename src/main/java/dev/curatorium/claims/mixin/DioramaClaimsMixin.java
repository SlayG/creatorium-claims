package dev.curatorium.claims.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Diorama only builds its claim layer (and shows its "Claims" setting) when it detects FTB
 * Chunks, Open Parties and Claims or MineColonies. Creatorium Claims feeds that layer too, so
 * tell Diorama claims are supported. Client only; skipped when Diorama isn't installed, and
 * {@code require = 0} so a future Diorama change just disables this instead of crashing.
 */
@Pseudo
@Mixin(targets = "dev.diorama.Claims", remap = false)
public abstract class DioramaClaimsMixin {
    @Inject(method = "supported", at = @At("HEAD"), cancellable = true, require = 0)
    private static void curatorium$supported(CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(true);
    }
}

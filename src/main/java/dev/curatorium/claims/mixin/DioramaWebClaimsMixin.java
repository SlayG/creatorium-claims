package dev.curatorium.claims.mixin;

import dev.curatorium.claims.compat.DioramaWebMap;
import java.util.List;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Puts Curatorium claims on Diorama's web map (server side). Diorama builds its claims layer only
 * when FTB Chunks or Open Parties and Claims is installed, and answers the page's claims.json from
 * the snapshots those sources read. This keeps the layer on and adds our snapshot to each answer
 * (see {@link DioramaWebMap}). Skipped when Diorama isn't installed, and {@code require = 0} so a
 * future Diorama change just disables this instead of crashing.
 */
@Pseudo
@Mixin(targets = "dev.diorama.web.WebClaims", remap = false)
public abstract class DioramaWebClaimsMixin {
    /** {@code of()} gives up (no claims layer) when it found no claim mod: we're one. */
    @Redirect(method = "of", at = @At(value = "INVOKE", target = "Ljava/util/List;isEmpty()Z"), require = 0)
    private static boolean curatorium$keepLayer(List<?> sources) {
        return sources.isEmpty() && !DioramaWebMap.active();
    }

    /**
     * {@code answer()} gathers the fresh snapshots, then compares them with the last answer's
     * (by count, then identity) before writing new JSON. Add ours just before that comparison: a
     * new snapshot object after each change means a new answer, the same one means the cached one.
     */
    @SuppressWarnings("unchecked")
    @Redirect(method = "answer", at = @At(value = "INVOKE", target = "Ljava/util/List;size()I", ordinal = 0), require = 0)
    private int curatorium$addClaims(List<?> snapshots) {
        DioramaWebMap.addTo((List<Object>) snapshots);
        return snapshots.size();
    }
}

package dev.curatorium.claims.compat;

import com.simibubi.create.content.contraptions.behaviour.MovementContext;
import net.minecraft.world.phys.Vec3;

/** Helpers for judging Create machinery against claims. */
public final class CreateCompat {
    /**
     * Where a contraption's actor (drill, saw, roller...) "comes from": the spot the contraption was
     * assembled at, not where it has moved to. A drill train assembled outside a claim and driven
     * into it is still an outsider's machine; one built inside the claim keeps working there.
     */
    public static Vec3 actorSource(MovementContext context) {
        if (context.contraption != null && context.contraption.anchor != null) return Vec3.atCenterOf(context.contraption.anchor);
        return context.position;
    }

    private CreateCompat() {}
}

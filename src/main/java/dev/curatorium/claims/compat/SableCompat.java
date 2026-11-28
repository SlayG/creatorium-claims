package dev.curatorium.claims.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/**
 * Distances that stay correct when one side is on a Sable sub-level (an Aeronautics ship).
 * Blocks on a ship live at "plot" coordinates far from where the ship actually is, so a
 * plain distance check would always fail. Sable's companion API projects them back.
 */
public final class SableCompat {
    private static Boolean loaded;

    public static boolean isLoaded() {
        if (loaded == null) loaded = ModList.get().isLoaded("sable");
        return loaded;
    }

    public static double distanceSq(Level level, Vec3 a, Vec3 b) {
        if (isLoaded()) return Inner.distanceSq(level, a, b);
        return a.distanceToSqr(b);
    }

    public static Vec3 toWorld(Level level, Vec3 pos) {
        if (isLoaded()) return Inner.project(level, pos);
        return pos;
    }

    public static boolean isOnSubLevel(Level level, BlockPos pos) {
        return isLoaded() && Inner.onSubLevel(level, pos);
    }

    /**
     * Client only: {@code world} (a world-space point) in the local block space of the ship that
     * {@code be} is on, as it's drawn this frame - or {@code world} unchanged if it isn't on one.
     */
    public static Vec3 worldToShipLocal(net.minecraft.world.level.block.entity.BlockEntity be, Vec3 world, float partialTick) {
        return isLoaded() ? Inner.toLocal(be, world, partialTick) : world;
    }

    /** Ids of every ship whose bounds overlap a world-space point (empty without Sable). */
    public static java.util.List<java.util.UUID> shipsAt(Level level, Vec3 point) {
        return isLoaded() ? Inner.shipsAt(level, point) : java.util.List.of();
    }

    /** The ship whose block space contains this point (an explosion on a ship, say), or null. */
    public static @javax.annotation.Nullable java.util.UUID shipContaining(Level level, Vec3 point) {
        return isLoaded() ? Inner.shipContaining(level, point) : null;
    }

    /** Only touched when Sable is present, so its classes are never loaded otherwise. */
    private static final class Inner {
        static double distanceSq(Level level, Vec3 a, Vec3 b) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.distanceSquaredWithSubLevels(level, a, b);
        }
        static Vec3 project(Level level, Vec3 pos) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.projectOutOfSubLevel(level, (net.minecraft.core.Position) pos);
        }
        static Vec3 toLocal(net.minecraft.world.level.block.entity.BlockEntity be, Vec3 world, float pt) {
            var sub = dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContainingClient(be);
            return sub == null ? world : sub.renderPose(pt).transformPositionInverse(world);
        }
        static java.util.List<java.util.UUID> shipsAt(Level level, Vec3 p) {
            var box = new dev.ryanhcode.sable.companion.math.BoundingBox3d(p.x - 1.5, p.y - 1.5, p.z - 1.5, p.x + 1.5, p.y + 1.5, p.z + 1.5);
            java.util.List<java.util.UUID> out = new java.util.ArrayList<>();
            for (var s : dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getAllIntersecting(level, box)) out.add(s.getUniqueId());
            return out;
        }
        static java.util.UUID shipContaining(Level level, Vec3 p) {
            var sub = dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(level, (net.minecraft.core.Position) p);
            return sub == null ? null : sub.getUniqueId();
        }
        static boolean onSubLevel(Level level, BlockPos pos) {
            return dev.ryanhcode.sable.companion.SableCompanion.INSTANCE.getContaining(level, pos) != null;
        }
    }

    private SableCompat() {}
}

package dev.curatorium.claims.client;

import dev.curatorium.claims.CuratoriumClaims;
import dev.curatorium.claims.compat.DioramaWebMap;
import dev.curatorium.claims.net.ClaimsSync;
import dev.diorama.Claims;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;

/**
 * Puts Curatorium claims on Diorama's map and minimap. Only loaded when Diorama is installed.
 *
 * <p>Diorama has no public API; this uses its built-in claims layer ({@code dev.diorama.Claims}),
 * the same one its FTB Chunks / Open Parties and Claims / MineColonies support feeds. That layer
 * paints whole chunks, so each round claim is shown as every chunk it reaches into. That way
 * every expansion that crosses into new chunks shows up on the map straight away.
 * If a Diorama update changes these internals, the integration switches itself off instead of
 * crashing.
 */
final class DioramaClaims {
    private static boolean broken;
    /** One painted chunk per dimension, used to notice when Diorama has wiped the layer. */
    private static final Map<ResourceKey<Level>, long[]> samples = new HashMap<>();
    private static final Set<ResourceKey<Level>> pushedDimensions = new HashSet<>();

    /** Diorama asks the owner for its colour and name; this looks it up in the latest sync. */
    record Owner(UUID claimId) implements Claims.Owner {
        @Override
        public Optional<Claims.Claim> look() {
            for (ClaimsSync.Entry e : ClientClaims.all()) {
                if (e.id().equals(claimId)) return Optional.of(new Claims.Claim(this, e.color() >= 0 ? e.color() : colourFor(e.owner()), e.ownerName() + "'s claim", false, true));
            }
            return Optional.empty();
        }
    }

    /** A stable, readable colour per owner (same player = same colour on every claim). */
    static int colourFor(UUID owner) {
        return DioramaWebMap.colourFor(owner);
    }

    static void push(List<ClaimsSync.Entry> claims) {
        if (broken) return;
        try {
            for (ResourceKey<Level> dim : pushedDimensions) Claims.forget(dim, Owner.class);
            pushedDimensions.clear();
            samples.clear();
            for (ClaimsSync.Entry e : claims) {
                ResourceLocation id = ResourceLocation.tryParse(e.dimension());
                if (id == null) continue;
                ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, id);
                Owner owner = new Owner(e.id());
                for (long chunk : DioramaWebMap.chunksOf(e)) {
                    int cx = (int) (chunk >> 32), cz = (int) chunk;
                    Claims.updated(dim, cx, cz, Owner.class, owner, false);
                    samples.putIfAbsent(dim, new long[]{cx, cz});
                }
                pushedDimensions.add(dim);
            }
        } catch (Throwable t) {
            fail(t);
        }
    }

    static void repairIfWiped(List<ClaimsSync.Entry> claims, ResourceKey<Level> dimension) {
        if (broken) return;
        try {
            long[] sample = samples.get(dimension);
            if (sample == null) return;
            if (!(Claims.owner(dimension, (int) sample[0], (int) sample[1]) instanceof Owner)) push(claims);
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** A temporary Diorama waypoint (cleared when reached) at a place a mail message is about. */
    static boolean addTemporary(String name, net.minecraft.core.BlockPos pos, String dimension) {
        if (broken) return false;
        try {
            dev.diorama.waypoint.WaypointStore store = dev.diorama.waypoint.WaypointStore.get();
            if (store == null) return false;
            dev.diorama.waypoint.Waypoint w = new dev.diorama.waypoint.Waypoint(name, pos.getX(), pos.getY() + 1, pos.getZ(), dimension, 0xFF5555);
            w.kind = dev.diorama.waypoint.Waypoint.Kind.TEMPORARY;
            store.add(w);
            return true;
        } catch (Throwable e) {
            fail(e);
            return false;
        }
    }

    private static void fail(Throwable t) {
        broken = true;
        org.slf4j.LoggerFactory.getLogger(CuratoriumClaims.MOD_ID)
                .warn("Diorama map integration disabled - this Diorama version isn't compatible", t);
    }

    private DioramaClaims() {}
}

package dev.curatorium.claims.compat;

import dev.curatorium.claims.CuratoriumClaims;
import dev.curatorium.claims.net.ClaimsSync;
import java.lang.reflect.Constructor;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.util.Mth;
import net.neoforged.fml.ModList;

/**
 * Puts Curatorium claims on Diorama's web map (the browser map its server serves).
 *
 * <p>Diorama has no API for this. Its web map reads claims from built-in sources (FTB Chunks, Open
 * Parties and Claims) into "snapshots" of owned chunks, and {@code DioramaWebClaimsMixin} slips one
 * more snapshot in: ours, built here on the server thread whenever claims change. Like the in-game
 * map, a claim shows as every chunk its circles reach into, and disabled stones are left out.
 * If a Diorama update changes these internals, this switches itself off instead of crashing.
 */
public final class DioramaWebMap {
    private static Boolean loaded;
    private static volatile boolean broken;
    /** The latest {@code WebClaims$Snapshot}, or null before the first build. */
    private static volatile Object snapshot;
    private static Constructor<?> ownerCtor, snapshotCtor;

    public static boolean isLoaded() {
        if (loaded == null) loaded = ModList.get().isLoaded("diorama");
        return loaded;
    }

    /** Whether to keep Diorama's web claims layer on even with no claim mod of its own installed. */
    public static boolean active() {
        return !broken && isLoaded();
    }

    /** Server thread: rebuild the web map's view of every claim. */
    public static void update(List<ClaimsSync.Entry> claims) {
        if (!active()) return;
        try {
            if (ownerCtor == null) lookUp();
            Map<String, Map<Long, Object>> dimensions = new HashMap<>();
            for (ClaimsSync.Entry e : claims) {
                if (e.stones().isEmpty()) continue;
                int rgb = e.color() >= 0 ? e.color() : colourFor(e.owner());
                // (id, name, rgb, forced, titled) - "forced" is FTB's force-loaded chunks; never ours.
                Object owner = ownerCtor.newInstance(e.id().toString(), e.ownerName() + "'s claim", rgb, false, true);
                Map<Long, Object> chunks = dimensions.computeIfAbsent(e.dimension(), k -> new HashMap<>());
                for (long chunk : chunksOf(e)) chunks.putIfAbsent(chunk, owner);
            }
            // (dimensions, read at, stale after): ours is read straight from memory, so it never goes stale.
            snapshot = snapshotCtor.newInstance(dimensions, System.nanoTime(), Long.MAX_VALUE);
        } catch (Throwable t) {
            fail(t);
        }
    }

    /** Diorama's web server thread: add our snapshot to the ones it is about to answer with. */
    public static void addTo(List<Object> snapshots) {
        Object s = snapshot;
        if (s != null && !broken) snapshots.add(s);
    }

    private static void lookUp() throws ReflectiveOperationException {
        Class<?> owner = Class.forName("dev.diorama.web.WebClaims$Owner");
        Class<?> snap = Class.forName("dev.diorama.web.WebClaims$Snapshot");
        Constructor<?> o = owner.getDeclaredConstructor(String.class, String.class, int.class, boolean.class, boolean.class);
        Constructor<?> s = snap.getDeclaredConstructor(Map.class, long.class, long.class);
        o.setAccessible(true);
        s.setAccessible(true);
        ownerCtor = o;
        snapshotCtor = s;
    }

    /** A stable, readable colour per owner (same player = same colour on every claim and map). */
    public static int colourFor(UUID owner) {
        float hue = (owner.hashCode() & 0xFFFF) / 65535F;
        return Mth.hsvToRgb(hue, 0.65F, 0.95F) & 0xFFFFFF;
    }

    /**
     * The chunks a claim covers, packed as (chunkX << 32 | chunkZ): each stone's own chunk, plus
     * every chunk its circle reaches into at all.
     */
    public static Set<Long> chunksOf(ClaimsSync.Entry e) {
        Set<Long> out = new HashSet<>();
        for (ClaimsSync.Stone s : e.stones()) {
            int r = s.radius();
            int x = s.pos().getX(), z = s.pos().getZ();
            out.add(pack(x >> 4, z >> 4));
            for (int cx = (x - r) >> 4; cx <= (x + r) >> 4; cx++) {
                for (int cz = (z - r) >> 4; cz <= (z + r) >> 4; cz++) {
                    // Distance from the stone to the nearest block of the chunk is within the radius.
                    int nx = Mth.clamp(x, cx << 4, (cx << 4) + 15), nz = Mth.clamp(z, cz << 4, (cz << 4) + 15);
                    long dx = nx - x, dz = nz - z;
                    if (dx * dx + dz * dz <= (long) r * r) out.add(pack(cx, cz));
                }
            }
        }
        return out;
    }

    private static long pack(int cx, int cz) {
        return ((long) cx << 32) | (cz & 0xFFFFFFFFL);
    }

    private static void fail(Throwable t) {
        broken = true;
        snapshot = null;
        org.slf4j.LoggerFactory.getLogger(CuratoriumClaims.MOD_ID)
                .warn("Diorama web map claims disabled - this Diorama version isn't compatible", t);
    }

    private DioramaWebMap() {}
}

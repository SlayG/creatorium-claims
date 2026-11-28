package dev.curatorium.claims.compat;

import dev.curatorium.claims.ClaimManager;
import dev.curatorium.claims.data.Claim;
import dev.curatorium.claims.compat.SableCompat;
import java.util.HashSet;
import javax.annotation.Nullable;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import rbasamoyai.createbigcannons.events.ProjectileDamageEvent;
import rbasamoyai.createbigcannons.remix.CustomExplosion;

/**
 * Create Big Cannons support (only registered when CBC is installed).
 * <ul>
 *   <li>Shells, autocannon rounds and shrapnel ask CBC's {@code ProjectileDamageEvent} before
 *       damaging a block; we cancel it for claimed blocks.</li>
 *   <li>CBC's own explosions don't fire the usual "detonate" event, only "start"; for those
 *       near a claim we keep the blast (entity damage, effects) but switch off terrain damage.</li>
 *   <li>Whoever fired (if CBC recorded it) and players near the impact get an action-bar note.</li>
 *   <li>A claim's own cannons are exempt in that claim: every CBC projectile remembers where it
 *       was launched (shrapnel and fragments inherit it from their shell). Shots launched inside
 *       a claim may hit that claim's blocks. Shots from a ship count as its owner's (whoever
 *       assembled it): a member's ship may hit the claim wherever it is; a stranger's, or one with
 *       no known owner, may not. Shots by a member (when CBC records a shooter) are allowed too.</li>
 * </ul>
 */
public final class CannonCompat {
    /** Players this close to a blocked impact are told about it (the gunner is usually nearby). */
    private static final double NOTICE_RADIUS = 48;

    /**
     * Where a CBC projectile came from. {@code ships}: the ships it was launched from (empty if
     * fired from the ground); {@code shipOwners}: their owners, or null if any ship's owner is unknown.
     */
    private record Origin(BlockPos pos, java.util.List<java.util.UUID> ships, @Nullable java.util.List<java.util.UUID> shipOwners) {
        boolean fromShip() {
            return !ships.isEmpty();
        }
    }

    private static Origin originAt(Entity ent, ClaimManager m) {
        java.util.List<java.util.UUID> ships = SableCompat.shipsAt(ent.level(), ent.position());
        java.util.List<java.util.UUID> owners = new java.util.ArrayList<>();
        for (java.util.UUID ship : ships) {
            var o = m.shipOwner(ship);
            if (o == null) { owners = null; break; }
            owners.add(o.player());
        }
        return new Origin(ent.blockPosition(), ships, owners);
    }

    private static final Map<Entity, Origin> ORIGINS = new WeakHashMap<>();

    /** A tracked projectile that just left the world (a shell bursting), kept briefly for its fragments. */
    private record Gone(net.minecraft.world.level.Level level, Vec3 at, Origin origin, long time) {}

    private static final java.util.List<Gone> RECENT = new java.util.ArrayList<>();

    private static boolean isCannonEntity(Entity e) {
        return e.getClass().getName().startsWith("rbasamoyai.");
    }

    /** Fired from inside {@code claim} (not from a ship), or by one of its members. */
    private static boolean friendly(Entity e, Claim claim, ClaimManager m) {
        if (e instanceof Projectile p && p.getOwner() instanceof Player pl && claim.isTrusted(pl.getUUID())) return true;
        Origin o = ORIGINS.get(e);
        if (o == null) return false;
        if (o.fromShip()) {
            // Every ship it could have come from must belong to someone in this claim.
            if (o.shipOwners() == null) return false;
            for (java.util.UUID owner : o.shipOwners()) if (!claim.isTrusted(owner)) return false;
            return true;
        }
        return m.claimAt(e.level().dimension(), o.pos().getX(), o.pos().getZ()) == claim;
    }

    private static boolean shipBelongsTo(java.util.UUID ship, Claim claim, ClaimManager m) {
        var o = m.shipOwner(ship);
        return o != null && claim.isTrusted(o.player());
    }

    private static boolean friendlyNear(ServerLevel level, Vec3 at, Claim claim, ClaimManager m) {
        boolean any = false;
        for (Entity e : level.getEntities((Entity) null, new AABB(BlockPos.containing(at)).inflate(3), CannonCompat::isCannonEntity)) {
            if (!friendly(e, claim, m)) return false; // any hostile shot in the mix keeps protection on
            any = true;
        }
        return any;
    }

    public static void register(IEventBus bus) {
        bus.addListener(EntityJoinLevelEvent.class, e -> {
            // Shells reloaded from disk mid-flight have no known launch point: they stay untrusted.
            if (e.getLevel().isClientSide || e.loadedFromDisk() || !isCannonEntity(e.getEntity()) || ORIGINS.containsKey(e.getEntity())) return;
            Entity ent = e.getEntity();
            long now = e.getLevel().getGameTime();
            RECENT.removeIf(r -> now - r.time() > 40);
            // Shrapnel / fragments: inherit from the shell they burst from (still flying, or just gone).
            Origin parent = null;
            double best = 16;
            for (Map.Entry<Entity, Origin> o : ORIGINS.entrySet()) {
                Entity other = o.getKey();
                if (other == ent || other.level() != ent.level()) continue;
                double d = other.distanceToSqr(ent);
                if (d < best) { best = d; parent = o.getValue(); }
            }
            for (Gone g : RECENT) {
                double d = g.at().distanceToSqr(ent.position());
                if (g.level() == ent.level() && d < best) { best = d; parent = g.origin(); }
            }
            ORIGINS.put(ent, parent != null ? parent : originAt(ent, ClaimManager.get(((ServerLevel) e.getLevel()).getServer())));
        });
        bus.addListener(EntityLeaveLevelEvent.class, e -> {
            Origin o = e.getLevel().isClientSide ? null : ORIGINS.remove(e.getEntity());
            if (o != null) RECENT.add(new Gone(e.getLevel(), e.getEntity().position(), o, e.getLevel().getGameTime()));
        });
        bus.addListener(EventPriority.HIGH, ProjectileDamageEvent.class, e -> {
            if (!(e.getLevel() instanceof ServerLevel level)) return;
            ClaimManager m = ClaimManager.get(level.getServer());
            if (dev.curatorium.claims.ClaimsRegistry.isClaimStone(level.getBlockState(e.getPos())) && m.claimWithStone(level, e.getPos()) != null) {
                e.setCanceled(true); // shells never break Claim Stones, disabled or not
                return;
            }
            Claim claim = m.claimAt(level, e.getPos());
            if (claim == null) return;
            if (friendlyNear(level, Vec3.atCenterOf(e.getPos()), claim, m)) return;
            e.setCanceled(true);
            notifyNearby(level, m, claim, Vec3.atCenterOf(e.getPos()));
        });
        bus.addListener(EventPriority.HIGH, ExplosionEvent.Start.class, e -> {
            if (!(e.getLevel() instanceof ServerLevel level) || !(e.getExplosion() instanceof CustomExplosion custom)) return;
            ClaimManager m = ClaimManager.get(level.getServer());
            Vec3 raw = e.getExplosion().center();
            // Shells sitting on a ship (a Simulated contraption) explode in the ship's own block
            // space; judge them by where the ship really is.
            java.util.UUID ship = SableCompat.shipContaining(level, raw);
            Vec3 center = SableCompat.toWorld(level, raw);
            if (!m.anyClaimNear(level, center, e.getExplosion().radius() + 2)) return;
            Claim claim = m.claimAt(level.dimension(), Mth.floor(center.x), Mth.floor(center.z));
            // The claim's own shell landing in its own claim (and no other claim in reach): let it dig.
            Entity src = e.getExplosion().getDirectSourceEntity();
            boolean own = claim != null && (src != null ? friendly(src, claim, m) : ship != null && shipBelongsTo(ship, claim, m));
            if (own && !m.otherClaimNear(level, center, e.getExplosion().radius() + 2, claim)) return;
            custom.setCanDamageTerrain(false);
            if (claim != null) notifyNearby(level, m, claim, center);
        });
    }

    private static void notifyNearby(ServerLevel level, ClaimManager m, Claim claim, Vec3 at) {
        Set<ServerPlayer> told = new HashSet<>();
        // The projectile that hit, if CBC recorded who fired it.
        for (Projectile p : level.getEntitiesOfClass(Projectile.class, new AABB(BlockPos.containing(at)).inflate(4))) {
            if (p.getOwner() instanceof ServerPlayer sp && told.add(sp)) m.noticeCannonBlocked(sp, claim);
        }
        for (ServerPlayer sp : level.players()) {
            if (sp.position().distanceToSqr(at) <= NOTICE_RADIUS * NOTICE_RADIUS && told.add(sp)) m.noticeCannonBlocked(sp, claim);
        }
    }

    private CannonCompat() {}
}

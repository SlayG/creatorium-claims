package dev.curatorium.claims.siege;

import dev.curatorium.claims.text.Msg;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import dev.curatorium.claims.ClaimManager;
import dev.curatorium.claims.ClaimsConfig;
import dev.curatorium.claims.compat.SableCompat;
import dev.curatorium.claims.data.Claim;
import dev.curatorium.claims.data.Coins;
import dev.curatorium.claims.data.Warrant;
import dev.curatorium.claims.net.SiegeSnapshot;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Runs one attack at a time against the nearest Claim Stone in range.
 * <ul>
 *   <li>Starting costs coins and needs a defender (owner or member) online. If nobody is,
 *       the attacker can place a warrant instead: the coins are held, and the attack starts
 *       (after a warning) once a defender is online - see {@link ClaimManager}.</li>
 *   <li>While running it draws stress and needs a minimum RPM; losing either, or the engine
 *       being broken, fails the attack and the coins are lost.</li>
 *   <li>If every defender logs off mid-attack, it pauses (keeping its progress) for up to
 *       {@code reconnectGraceSeconds} in total; after that it carries on without them.</li>
 *   <li>Cost, duration, RPM and stress scale with the target stone's expansions.</li>
 * </ul>
 * Attacks don't survive a server restart (the attack is simply gone).
 */
public class SiegeEngineBlockEntity extends KineticBlockEntity {
    /** Seconds of grace after starting for the kinetic network to settle before power is checked. */
    private static final int GRACE_TICKS = 60;

    private @Nullable UUID attacker;
    private String attackerName = "";
    private @Nullable UUID claimId;
    private @Nullable BlockPos target;
    private int progress, required, requiredRpm, grace;
    private float stressPerRpm;
    private long paid;
    /** Ticks of pause left for defenders to reconnect; once used up the attack no longer pauses. */
    private int pauseBudget;
    /** Server-side engines with an attack running, for {@code /claims}. */
    private static final java.util.Set<SiegeEngineBlockEntity> ACTIVE =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    private boolean paused;
    private @Nullable ServerBossEvent bar;
    /** Synced to clients for the stress tooltip/goggles. */
    private boolean running;
    /** Client copy of the stone being attacked, for the beam. */
    private @Nullable BlockPos clientTarget;

    public SiegeEngineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Client side: the stone this engine is attacking right now, or null. */
    public @Nullable BlockPos clientTarget() {
        return clientTarget;
    }

    public boolean isAttacking() {
        return attacker != null;
    }

    @Override
    public float calculateStressApplied() {
        float impact = running ? stressPerRpm : 0;
        lastStressApplied = impact;
        return impact;
    }

    private void refreshStress() {
        if (hasNetwork()) getOrCreateNetwork().updateStressFor(this, calculateStressApplied());
        sendData();
        setChanged();
    }

    // ------------------------------------------------------------------ queries

    private ClaimManager manager() {
        return ClaimManager.get(((ServerLevel) level).getServer());
    }

    /** Where the engine really is (projected out of a ship if it's on one). */
    private Vec3 worldPos() {
        return SableCompat.toWorld(level, Vec3.atCenterOf(worldPosition));
    }

    private boolean insideAClaim() {
        Vec3 w = worldPos();
        return manager().claimAt(level.dimension(), Mth.floor(w.x), Mth.floor(w.z)) != null;
    }

    private @Nullable Warrant warrant() {
        return manager().warrantAt(level.dimension(), worldPosition);
    }

    /** Why the player can't start an attack right now, or null if they can. */
    private @Nullable String problem(ServerPlayer player, @Nullable ClaimManager.SiegeTarget t) {
        if (isAttacking()) return Msg.get("siege.problem.running");
        if (warrant() != null) return Msg.get("siege.problem.warrant");
        if (insideAClaim()) return Msg.get("siege.problem.in_claim");
        if (t == null) return Msg.get("siege.problem.no_target", "blocks", ClaimsConfig.SIEGE_RANGE.get());
        if (manager().isTrusted(player, t.claim())) return Msg.get("siege.problem.own_claim");
        if (stoneUnderAttack(t.claim().id, t.stone().pos, this)) return Msg.get("siege.problem.already_sieged");
        if (hasActiveAttack(player.getUUID())) return Msg.get("siege.problem.one_at_a_time");
        if (!manager().anyTrustedOnline(t.claim())) return Msg.get("siege.problem.nobody_online", "owner", t.claim().ownerName);
        if (Math.abs(getSpeed()) < t.stone().attackRpm()) return Msg.get("siege.problem.rpm", "rpm", t.stone().attackRpm(), "speed", (int) Math.abs(getSpeed()));
        if (isOverStressed()) return Msg.get("siege.problem.overstressed");
        if (Coins.wallet(player) < t.stone().attackCost()) return Msg.get("coins.not_enough");
        return null;
    }

    public void openFor(ServerPlayer player, boolean open) {
        ClaimManager.SiegeTarget t = isAttacking() ? null : manager().findSiegeTarget(level, worldPos());
        Claim c = null;
        Claim.Stone s = null;
        if (isAttacking()) {
            c = manager().claim(claimId);
            s = c == null ? null : c.stoneAt(target);
        } else if (t != null) {
            c = t.claim();
            s = t.stone();
        }
        String problem = isAttacking() ? null : problem(player, t);
        Warrant w = warrant();
        int warrantState = w == null ? 0 : w.armed() ? 2 : 1;
        long now = System.currentTimeMillis();
        int warrantSeconds = w == null ? 0 : w.armed() ? (int) Math.max(0, (w.armedAt - now) / 1000)
                : (int) Math.max(0, (w.createdAt + ClaimsConfig.WARRANT_EXPIRY_HOURS.get() * 3_600_000L - now) / 1000);
        if (w != null) {
            // Show the warrant's target rather than whatever is nearest now.
            c = manager().claim(w.claimId);
            s = c == null ? null : c.stoneAt(w.stone);
        }
        boolean canWarrant = w == null && t != null && warrantProblem(player, t) == null;
        SiegeSnapshot snap = new SiegeSnapshot(open, worldPosition,
                s != null, c == null ? "" : c.ownerName, s == null ? BlockPos.ZERO : s.pos, s == null ? 0 : s.radius(),
                s == null ? 0 : s.hits, ClaimsConfig.HITS_TO_DISABLE.get(),
                s == null ? 0 : s.attackCost(), s == null ? 0 : s.attackTicks() / 20, s == null ? 0 : s.attackRpm(),
                s == null ? 0 : s.attackStressPerRpm() * s.attackRpm(), Math.abs(getSpeed()),
                isAttacking(), progress, required, attackerName, problem == null ? "" : problem,
                Coins.wallet(player), player.getUUID().equals(attacker),
                warrantState, warrantSeconds, w != null && w.attacker.equals(player.getUUID()), w == null ? "" : w.attackerName,
                canWarrant, paused, pauseBudget / 20);
        PacketDistributor.sendToPlayer(player, snap);
    }

    /** Like {@link #problem} but for a warrant: everything except "someone must be online" (and power, checked at start). */
    private @Nullable String warrantProblem(ServerPlayer player, ClaimManager.SiegeTarget t) {
        if (isAttacking() || warrant() != null || insideAClaim()) return Msg.get("siege.problem.unavailable");
        if (manager().isTrusted(player, t.claim())) return Msg.get("siege.problem.own_claim");
        if (manager().anyTrustedOnline(t.claim())) return Msg.get("siege.problem.defenders_online");
        if (manager().hasWarrant(player.getUUID(), t.claim().id)) return Msg.get("siege.problem.has_warrant", "owner", t.claim().ownerName);
        if (Coins.wallet(player) < t.stone().attackCost()) return Msg.get("coins.not_enough");
        return null;
    }

    // ------------------------------------------------------------------ attack lifecycle

    public void start(ServerPlayer player) {
        ClaimManager m = manager();
        ClaimManager.SiegeTarget t = m.findSiegeTarget(level, worldPos());
        String why = problem(player, t);
        if (why != null) { player.displayClientMessage(Msg.format(why), true); openFor(player, false); return; }
        Claim.Stone s = t.stone();
        if (!Coins.pay(player, s.attackCost())) { openFor(player, false); return; }
        begin(player.getUUID(), player.getGameProfile().getName(), t.claim(), s, s.attackCost());
        openFor(player, false);
    }

    private void begin(UUID who, String name, Claim c, Claim.Stone s, long cost) {
        attacker = who;
        attackerName = name;
        claimId = c.id;
        target = s.pos;
        progress = 0;
        required = s.attackTicks();
        requiredRpm = s.attackRpm();
        stressPerRpm = s.attackStressPerRpm();
        paid = cost;
        grace = GRACE_TICKS;
        pauseBudget = ClaimsConfig.RECONNECT_GRACE.get() * 20;
        paused = false;
        running = true;
        ACTIVE.add(this);
        bar = new ServerBossEvent(barTitle(c, s), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
        bar.setProgress(0);
        updateBarPlayers(c);
        refreshStress();
        manager().notifyTrusted(c, Msg.raw("siege.started_defenders", "attacker", attackerName, "x", s.pos.getX(), "z", s.pos.getZ(),
                "ex", worldPosition.getX(), "ey", worldPosition.getY(), "ez", worldPosition.getZ()), null);
    }

    /**
     * First tick after an attack was loaded from disk (server restart): bring back the boss bar
     * and give the machinery time to spin up again before power is checked.
     */
    private void resume(Claim c, Claim.Stone s) {
        grace = Math.max(grace, GRACE_TICKS * 3);
        ACTIVE.add(this);
        bar = new ServerBossEvent(barTitle(c, s), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
        bar.setProgress(Mth.clamp(progress / (float) Math.max(1, required), 0, 1));
        updateBarPlayers(c);
        refreshStress();
        tellAttacker(Msg.raw("siege.attacker.resumed", "owner", c.ownerName));
    }

    private Component barTitle(Claim c, Claim.Stone s) {
        String base = Msg.raw("siege.bar", "owner", c.ownerName, "x", s.pos.getX(), "z", s.pos.getZ());
        return Msg.format(paused ? Msg.raw("siege.bar_paused", "bar", base, "seconds", pauseBudget / 20) : base);
    }

    /** Queues an attack for when a defender is online. The coins are held until then. */
    public void placeWarrant(ServerPlayer player) {
        ClaimManager m = manager();
        ClaimManager.SiegeTarget t = m.findSiegeTarget(level, worldPos());
        String why = t == null ? Msg.get("siege.problem.no_target_short") : warrantProblem(player, t);
        if (why != null) { player.displayClientMessage(Msg.format(why), true); openFor(player, false); return; }
        Claim.Stone s = t.stone();
        if (!Coins.pay(player, s.attackCost())) { openFor(player, false); return; }
        m.addWarrant(new Warrant(UUID.randomUUID(), level.dimension(), worldPosition, player.getUUID(), player.getGameProfile().getName(),
                t.claim().id, s.pos, s.attackCost(), System.currentTimeMillis()));
        player.sendSystemMessage(Msg.chat("siege.warrant_placed", "owner", t.claim().ownerName, "x", s.pos.getX(), "z", s.pos.getZ(),
                "seconds", ClaimsConfig.WARRANT_WARNING.get(), "hours", ClaimsConfig.WARRANT_EXPIRY_HOURS.get()));
        openFor(player, false);
    }

    public void cancelWarrant(ServerPlayer player) {
        Warrant w = warrant();
        if (w != null && w.attacker.equals(player.getUUID())) manager().cancelWarrant(w, Msg.get("warrant.reason.called_off"));
        openFor(player, false);
    }

    /** Called by the claim manager when an armed warrant's countdown ends. */
    public void startFromWarrant(Warrant w) {
        ClaimManager m = manager();
        if (isAttacking()) return;
        Claim c = m.claim(w.claimId);
        Claim.Stone s = c == null ? null : c.stoneAt(w.stone);
        if (s == null || s.disabled) { m.cancelWarrant(w, Msg.get("warrant.reason.target_gone")); return; }
        if (insideAClaim()) { m.cancelWarrant(w, Msg.get("warrant.reason.engine_in_claim")); return; }
        // One attack per stone and per attacker: wait (still armed) until both are free.
        if (stoneUnderAttack(c.id, s.pos, this) || hasActiveAttack(w.attacker)) return;
        m.consumeWarrant(w);
        begin(w.attacker, w.attackerName, c, s, w.paid);
        m.notify(w.attacker, Msg.raw("siege.tell_attacker", "text", Msg.raw("siege.attacker.warrant_started", "owner", c.ownerName)));
    }

    /** Ends the current attack. {@code refund}: give the coins back to the attacker (on next login if offline). */
    private void end(String reason, boolean refund, boolean tellDefenders) {
        end(reason, refund, tellDefenders, false);
    }

    /**
     * {@code unloading}: the engine's chunk is being unloaded. Then nothing may touch the world or
     * the kinetic network - recalculating stress reads neighbouring blocks, which asks the server to
     * load the very chunk it is unloading and hangs it (seen with Simulated + C2ME). Create takes the
     * engine out of its network on unload anyway.
     */
    private void end(String reason, boolean refund, boolean tellDefenders, boolean unloading) {
        if (!isAttacking()) return;
        ClaimManager m = manager();
        ServerPlayer p = ((ServerLevel) level).getServer().getPlayerList().getPlayer(attacker);
        if (p != null) p.sendSystemMessage(Msg.chat("siege.end_attacker", "reason", reason));
        if (refund && paid > 0) m.refund(attacker, paid);
        Claim c = claimId == null ? null : m.claim(claimId);
        if (c != null && tellDefenders) m.notifyTrusted(c, Msg.raw("siege.end_defenders", "attacker", attackerName, "reason", reason), null);
        if (bar != null) bar.removeAllPlayers();
        bar = null;
        attacker = null;
        attackerName = "";
        claimId = null;
        target = null;
        progress = required = 0;
        paused = false;
        running = false;
        ACTIVE.remove(this);
        if (!unloading) refreshStress();
    }

    public void stop(ServerPlayer player) {
        if (player.getUUID().equals(attacker)) end(Msg.raw("siege.end.called_off"), false, true);
        openFor(player, false);
    }

    private void updateBarPlayers(Claim c) {
        if (bar == null) return;
        Set<ServerPlayer> want = new HashSet<>(manager().onlineTrusted(c));
        ServerPlayer p = ((ServerLevel) level).getServer().getPlayerList().getPlayer(attacker);
        if (p != null) want.add(p);
        for (ServerPlayer old : List.copyOf(bar.getPlayers())) if (!want.contains(old)) bar.removePlayer(old);
        for (ServerPlayer n : want) bar.addPlayer(n);
    }

    @Override
    public void tick() {
        super.tick();
        if (level == null || level.isClientSide || !isAttacking()) return;
        ClaimManager m = manager();
        Claim c = m.claim(claimId);
        Claim.Stone s = c == null ? null : c.stoneAt(target);
        if (s == null || s.disabled) { end(Msg.raw("siege.end.target_gone"), true, false); return; }
        if (bar == null) resume(c, s);

        boolean powered = Math.abs(getSpeed()) >= requiredRpm && !isOverStressed();
        if (grace > 0) grace--;
        if (!powered && grace == 0) {
            end(Msg.raw("siege.end.lost_power", "rpm", requiredRpm), false, true);
            return;
        }
        if (paused) {
            // Defenders get a limited (per-attack) window to reconnect; the engine must stay powered meanwhile.
            if (--pauseBudget <= 0) {
                pauseBudget = 0;
                paused = false;
                tellAttacker(Msg.raw("siege.attacker.no_return"));
            }
        } else if (powered) {
            progress++;
        }

        if (level.getGameTime() % 20 == 0) {
            boolean online = m.anyTrustedOnline(c);
            if (paused && online) {
                paused = false;
                tellAttacker(Msg.raw("siege.attacker.defender_back"));
            } else if (!paused && !online && pauseBudget > 0) {
                paused = true;
                tellAttacker(Msg.raw("siege.attacker.paused", "seconds", pauseBudget / 20));
            }
            if (insideAClaim()) { end(Msg.raw("siege.end.engine_in_claim"), false, true); return; }
            updateBarPlayers(c);
            if (bar != null) {
                bar.setProgress(Mth.clamp(progress / (float) required, 0, 1));
                bar.setName(barTitle(c, s));
                bar.setColor(paused ? BossEvent.BossBarColor.YELLOW : BossEvent.BossBarColor.RED);
            }
        }
        if (progress >= required) {
            String name = attackerName;
            m.recordSiegeHit(c, s, name);
            end(Msg.raw("siege.end.success", "hits", s.hits, "needed", ClaimsConfig.HITS_TO_DISABLE.get()), false, false);
        }
    }

    /** Whether another engine is already attacking this stone. */
    public static boolean stoneUnderAttack(UUID claimId, BlockPos stone, @Nullable SiegeEngineBlockEntity except) {
        for (SiegeEngineBlockEntity be : List.copyOf(ACTIVE)) {
            if (be != except && be.isAttacking() && claimId.equals(be.claimId) && stone.equals(be.target)) return true;
        }
        return false;
    }

    /** Whether this player is already running an attack somewhere. */
    public static boolean hasActiveAttack(UUID attacker) {
        for (SiegeEngineBlockEntity be : List.copyOf(ACTIVE)) if (be.isAttacking() && attacker.equals(be.attacker)) return true;
        return false;
    }

    /** Running attacks against a claim (server side). */
    public static List<SiegeEngineBlockEntity> attacksOn(UUID claimId) {
        List<SiegeEngineBlockEntity> out = new java.util.ArrayList<>();
        for (SiegeEngineBlockEntity be : List.copyOf(ACTIVE)) if (be.isAttacking() && claimId.equals(be.claimId)) out.add(be);
        return out;
    }

    /** {@code /claims siege stop}: call the attack off and refund it. */
    public void adminStop() {
        end(Msg.raw("siege.end.admin"), true, true);
    }

    private void tellAttacker(String text) {
        manager().notify(attacker, Msg.raw("siege.tell_attacker", "text", text));
    }

    @Override
    public void remove() {
        // Broken (or replaced) mid-attack: the attack fails.
        if (level != null && !level.isClientSide && isAttacking()) end(Msg.raw("siege.end.destroyed"), false, true);
        // Broken with a warrant waiting: it never started, so refund it.
        if (level != null && !level.isClientSide) {
            Warrant w = warrant();
            if (w != null) manager().cancelWarrant(w, Msg.get("warrant.reason.engine_removed"));
        }
        super.remove();
    }

    @Override
    public void onChunkUnloaded() {
        // A server shutdown keeps the attack (it was saved with the block and resumes on start-up);
        // the area unloading while the server runs - everyone walked away - fails it.
        if (level != null && !level.isClientSide && isAttacking()) {
            if (((ServerLevel) level).getServer().isRunning()) end(Msg.raw("siege.end.unloaded"), false, true, true);
            else {
                if (bar != null) bar.removeAllPlayers();
                bar = null;
                ACTIVE.remove(this);
            }
        }
        super.onChunkUnloaded();
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (clientPacket) {
            tag.putBoolean("Running", running);
            tag.putFloat("StressPerRpm", stressPerRpm);
            if (running && target != null) tag.putLong("Target", target.asLong());
        } else if (isAttacking() && claimId != null && target != null) {
            CompoundTag a = new CompoundTag();
            a.putUUID("Attacker", attacker);
            a.putString("AttackerName", attackerName);
            a.putUUID("Claim", claimId);
            a.putLong("Target", target.asLong());
            a.putInt("Progress", progress);
            a.putInt("Required", required);
            a.putInt("RequiredRpm", requiredRpm);
            a.putFloat("StressPerRpm", stressPerRpm);
            a.putLong("Paid", paid);
            a.putInt("PauseBudget", pauseBudget);
            a.putBoolean("Paused", paused);
            tag.put("Attack", a);
        }
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (clientPacket) {
            running = tag.getBoolean("Running");
            stressPerRpm = tag.getFloat("StressPerRpm");
            clientTarget = running && tag.contains("Target") ? BlockPos.of(tag.getLong("Target")) : null;
        } else if (tag.contains("Attack") && attacker == null) {
            CompoundTag a = tag.getCompound("Attack");
            attacker = a.getUUID("Attacker");
            attackerName = a.getString("AttackerName");
            claimId = a.getUUID("Claim");
            target = BlockPos.of(a.getLong("Target"));
            progress = a.getInt("Progress");
            required = a.getInt("Required");
            requiredRpm = a.getInt("RequiredRpm");
            stressPerRpm = a.getFloat("StressPerRpm");
            paid = a.getLong("Paid");
            pauseBudget = a.getInt("PauseBudget");
            paused = a.getBoolean("Paused");
            running = true;
            bar = null; // recreated on the first tick
        }
    }
}

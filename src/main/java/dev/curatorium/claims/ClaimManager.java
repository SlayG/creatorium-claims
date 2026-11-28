package dev.curatorium.claims;

import com.mojang.authlib.GameProfile;
import dev.curatorium.claims.compat.SableCompat;
import dev.curatorium.claims.data.Claim;
import dev.curatorium.claims.data.ClaimData;
import dev.curatorium.claims.data.Coins;
import dev.curatorium.claims.data.Warrant;
import dev.curatorium.claims.siege.SiegeEngineBlockEntity;
import dev.curatorium.claims.net.ClaimAction;
import dev.curatorium.claims.net.ClaimSnapshot;
import dev.curatorium.claims.net.ClaimsSync;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.joml.Vector3f;

/** Claim lookups, permission rules, and claim management. Server thread only. */
public final class ClaimManager {
    private static ClaimManager instance;
    private final MinecraftServer server;
    /** Players currently seeing a claim border -> (claim, ticks left). */
    private final Map<UUID, BorderDisplay> borders = new HashMap<>();

    private record BorderDisplay(UUID claimId, int untilTick) {}

    private final ClaimMail mail = new ClaimMail(this);

    private ClaimManager(MinecraftServer server) {
        this.server = server;
    }

    public ClaimMail mail() {
        return mail;
    }

    public static ClaimManager get(MinecraftServer server) {
        if (instance == null || instance.server != server) instance = new ClaimManager(server);
        return instance;
    }

    /** For mixins: the running server's manager, or null on a client-only context. */
    public static @Nullable ClaimManager current() {
        MinecraftServer s = ServerLifecycleHooks.getCurrentServer();
        return s == null ? null : get(s);
    }

    static void reset() {
        instance = null;
    }

    private ClaimData cached;

    ClaimData data() {
        // Looked up on every protection check (including fluid and fire ticks), so cache it.
        if (cached == null) cached = server.overworld().getDataStorage().computeIfAbsent(ClaimData.FACTORY, ClaimData.NAME);
        return cached;
    }

    // ------------------------------------------------------------------ lookups

    public @Nullable Claim claimAt(ResourceKey<Level> dim, int x, int z) {
        for (Claim c : data().claims.values()) {
            if (c.dimension.equals(dim) && c.contains(x, z)) return c;
        }
        return null;
    }

    /** The claim covering a block, or null. Blocks on ships (Sable sub-levels) are never claimed. */
    public @Nullable Claim claimAt(Level level, BlockPos pos) {
        if (level.isClientSide || SableCompat.isOnSubLevel(level, pos)) return null;
        return claimAt(level.dimension(), pos.getX(), pos.getZ());
    }

    /** Like {@link #anyClaimNear} but ignoring one claim. */
    public boolean otherClaimNear(Level level, Vec3 point, double margin, Claim except) {
        for (Claim c : data().claims.values()) {
            if (c == except || !c.dimension.equals(level.dimension())) continue;
            for (Claim.Stone s : c.stones) {
                if (s.disabled) continue;
                double dx = point.x - s.pos.getX() - 0.5, dz = point.z - s.pos.getZ() - 0.5;
                double reach = s.radius() + margin;
                if (dx * dx + dz * dz <= reach * reach) return true;
            }
        }
        return false;
    }

    /** Any claim whose area comes within {@code margin} blocks of the point (for explosions). */
    public boolean anyClaimNear(Level level, Vec3 point, double margin) {
        for (Claim c : data().claims.values()) {
            if (!c.dimension.equals(level.dimension())) continue;
            for (Claim.Stone s : c.stones) {
                if (s.disabled) continue;
                double dx = point.x - s.pos.getX() - 0.5, dz = point.z - s.pos.getZ() - 0.5;
                double reach = s.radius() + margin;
                if (dx * dx + dz * dz <= reach * reach) return true;
            }
        }
        return false;
    }

    public @Nullable Claim claimWithStone(Level level, BlockPos pos) {
        for (Claim c : data().claims.values()) {
            if (c.dimension.equals(level.dimension()) && c.hasStone(pos)) return c;
        }
        return null;
    }

    // ------------------------------------------------------------------ permissions

    /** Operators who have switched on {@code /claims bypass} (cleared when they log out). */
    private final Set<UUID> bypassing = new HashSet<>();

    /** An operator with bypass switched on: ignores claims. Otherwise operators are treated like anyone else. */
    public boolean isAdmin(Player player) {
        return ClaimsConfig.OPS_BYPASS.get() && player.hasPermissions(2) && bypassing.contains(player.getUUID());
    }

    /** Toggles bypass for an operator; returns the new state. */
    public boolean toggleBypass(ServerPlayer player) {
        if (!bypassing.remove(player.getUUID())) bypassing.add(player.getUUID());
        return bypassing.contains(player.getUUID());
    }

    private static final int MAIL_NOTICE_DELAY_TICKS = 30 * 20;
    /** Player -> server tick at which to show their unread-mail notice. */
    private final java.util.Map<UUID, Integer> pendingMailNotices = new java.util.HashMap<>();

    private void tickMailNotices() {
        if (pendingMailNotices.isEmpty()) return;
        int now = server.getTickCount();
        pendingMailNotices.entrySet().removeIf(e -> {
            if (now < e.getValue()) return false;
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p != null) mail.loginNotice(p);
            return true;
        });
    }

    void onLogout(ServerPlayer player) {
        pendingMailNotices.remove(player.getUUID());
        bypassing.remove(player.getUUID());
    }

    public boolean isTrusted(Player player, Claim claim) {
        return claim.isTrusted(player.getUUID()) || isAdmin(player);
    }

    public boolean canManage(Player player, Claim claim) {
        return claim.isManager(player.getUUID()) || isAdmin(player);
    }

    /**
     * Whether something may change the block at {@code target}.
     *
     * @param actor  a player, fake player (Create deployers etc.), mob, or null for machines
     * @param source where the change comes from (machine/contraption position); defaults to the actor's position
     */
    public boolean mayModify(Level level, BlockPos target, @Nullable Entity actor, @Nullable Vec3 source) {
        // Claim Stones themselves (disabled ones too, which protect nothing around them) can only be
        // removed by the claim's owner, by hand.
        if (level.isLoaded(target) && ClaimsRegistry.isClaimStone(level.getBlockState(target))) {
            Claim sc = claimWithStone(level, target);
            if (sc != null) return actor instanceof Player p && !(p instanceof FakePlayer) && (sc.owner.equals(p.getUUID()) || isAdmin(p));
        }
        Claim c = claimAt(level, target);
        if (c == null) return true;
        if (actor instanceof Player p && !(p instanceof FakePlayer)) return isTrusted(p, c);
        if (actor instanceof FakePlayer fp && c.isTrusted(fp.getUUID())) return true;
        Vec3 src = source != null ? source : actor != null ? actor.position() : null;
        if (src == null) return false;
        // A machine on a ship acts for the ship's owner, wherever the ship has flown: being over the
        // claim doesn't make it the claim's. Unowned ships are strangers.
        UUID ship = SableCompat.shipContaining(level, src);
        if (ship != null) {
            ClaimData.ShipOwner o = shipOwner(ship);
            return o != null && c.isTrusted(o.player());
        }
        // Machines inside the same claim may act on it; anything from outside may not.
        return claimAt(level.dimension(), Mth.floor(src.x), Mth.floor(src.z)) == c;
    }

    /** Fluids may flow from {@code from} into {@code to} unless that crosses into a claim. */
    public boolean fluidMayFlow(Level level, BlockPos from, BlockPos to) {
        Claim target = claimAt(level, to);
        return target == null || claimAt(level, from) == target;
    }

    /** True when fire must not spread to / burn the block at {@code pos}. */
    public boolean fireBlocked(Level level, BlockPos pos) {
        Claim c = claimAt(level, pos);
        return c != null && !c.fireSpread;
    }

    // ------------------------------------------------------------------ map sync

    private ClaimsSync syncPayload() {
        List<ClaimsSync.Entry> out = new ArrayList<>();
        for (Claim c : data().claims.values()) {
            List<ClaimsSync.Stone> stones = new ArrayList<>();
            for (Claim.Stone s : c.stones) if (!s.disabled) stones.add(new ClaimsSync.Stone(s.pos, s.radius()));
            out.add(new ClaimsSync.Entry(c.id, c.dimension.location().toString(), c.owner, c.ownerName, stones, c.color));
        }
        return new ClaimsSync(out);
    }

    /** Sends every claim's shape to one player (on login). */
    void syncTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, syncPayload());
    }

    /** Sends every claim's shape to everyone (after a claim changes shape). */
    private void syncAll() {
        PacketDistributor.sendToAllPlayers(syncPayload());
        webMapDirty = true;
    }

    /** Diorama's web map needs rebuilding (claims changed, or nothing sent to it yet). */
    private boolean webMapDirty = true;

    private void tickWebMap() {
        if (!webMapDirty || !dev.curatorium.claims.compat.DioramaWebMap.active()) return;
        webMapDirty = false;
        dev.curatorium.claims.compat.DioramaWebMap.update(syncPayload().claims());
    }

    // ------------------------------------------------------------------ stones

    /** Called when a player places a Claim Stone. Returns false to cancel the placement. */
    boolean onStonePlaced(ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (SableCompat.isOnSubLevel(level, pos)) {
            player.displayClientMessage(Component.translatable("message.creatorium_claims.on_ship"), true);
            return false;
        }
        ClaimData d = data();
        UUID me = player.getUUID();
        List<Claim> here = new ArrayList<>();
        for (Claim c : d.claims.values()) {
            if (!c.dimension.equals(level.dimension()) || !c.containsIncludingDisabled(pos.getX(), pos.getZ())) continue;
            if (!canManage(player, c)) {
                player.displayClientMessage(Component.translatable("message.creatorium_claims.inside_other"), true);
                return false;
            }
            here.add(c);
        }

        if (here.isEmpty()) {
            // One claim per player: new stones must go inside the claim you already have.
            if (d.claims.values().stream().anyMatch(c -> c.owner.equals(me))) {
                player.displayClientMessage(Component.translatable("message.creatorium_claims.one_claim"), true);
                return false;
            }
            Claim claim = new Claim(UUID.randomUUID(), me, player.getGameProfile().getName(), level.dimension());
            claim.protectPassives = ClaimsConfig.PROTECT_ANIMALS.get();
            Claim.Stone stone = new Claim.Stone(pos, 0);
            claim.stones.add(stone);
            Claim clash = overlapping(claim, stone, stone.radius());
            if (clash != null) {
                player.displayClientMessage(Component.translatable("message.creatorium_claims.overlap", clash.ownerName), true);
                return false;
            }
            d.claims.put(claim.id, claim);
            d.setDirty();
            player.displayClientMessage(Component.translatable("message.creatorium_claims.created", stone.radius()), false);
            showBorder(player, claim);
            syncAll();
            return true;
        }

        // Extend - and merge, if the stone bridges several claims with the same owner.
        Claim main = here.get(0);
        int total = 1;
        for (Claim c : here) {
            if (!c.owner.equals(main.owner)) {
                player.displayClientMessage(Component.literal("That spot touches claims with different owners."), true);
                return false;
            }
            total += c.stones.size();
        }
        if (total > ClaimsConfig.MAX_STONES_PER_CLAIM.get()) {
            player.displayClientMessage(Component.literal("That claim already has the maximum number of stones."), true);
            return false;
        }
        Claim.Stone stone = new Claim.Stone(pos, 0);
        Claim clash = overlapping(main, stone, stone.radius());
        if (clash != null) {
            player.displayClientMessage(Component.translatable("message.creatorium_claims.overlap", clash.ownerName), true);
            return false;
        }
        main.stones.add(stone);
        for (int i = 1; i < here.size(); i++) {
            Claim other = here.get(i);
            main.stones.addAll(other.stones);
            other.members.forEach(main.members::putIfAbsent);
            mail.onMerged(main, other);
            main.fireSpread &= other.fireSpread;
            main.endermanGriefing &= other.endermanGriefing;
            main.publicUse &= other.publicUse;
            d.claims.remove(other.id);
        }
        d.setDirty();
        player.displayClientMessage(Component.translatable("message.creatorium_claims.extended", main.stones.size()), false);
        showBorder(player, main);
        syncAll();
        return true;
    }

    void onStoneRemoved(ServerLevel level, BlockPos pos) {
        ClaimData d = data();
        Claim c = claimWithStone(level, pos);
        if (c == null) return;
        c.stones.removeIf(s -> s.pos.equals(pos));
        ServerPlayer owner = server.getPlayerList().getPlayer(c.owner);
        if (c.stones.isEmpty()) {
            d.claims.remove(c.id);
            mail.onClaimDeleted(c, level, pos);
            if (owner != null) owner.displayClientMessage(Component.translatable("message.creatorium_claims.deleted"), false);
        } else if (owner != null) {
            owner.displayClientMessage(Component.translatable("message.creatorium_claims.removed", c.stones.size()), false);
        }
        d.setDirty();
        syncAll();
    }

    /**
     * A claim with a different owner that {@code stone} at radius {@code r} would come within
     * {@code minGapBlocks} of (edge to edge), or null. Disabled stones still count, so sieging a
     * claim doesn't let a neighbour build into it.
     */
    private @Nullable Claim overlapping(Claim claim, Claim.Stone stone, int r) {
        for (Claim other : data().claims.values()) {
            if (other == claim || other.owner.equals(claim.owner) || !other.dimension.equals(claim.dimension)) continue;
            for (Claim.Stone b : other.stones) {
                long reach = (long) r + b.radius() + ClaimsConfig.MIN_GAP.get();
                long dx = stone.pos.getX() - b.pos.getX(), dz = stone.pos.getZ() - b.pos.getZ();
                if (dx * dx + dz * dz < reach * reach) return other;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ UI

    void openFor(ServerPlayer player, BlockPos stonePos) {
        Claim c = claimWithStone(player.level(), stonePos);
        if (c == null) return;
        showBorder(player, c);
        if (!canManage(player, c) && !c.isTrusted(player.getUUID())) {
            // Outsiders may only leave a message in the claim's mailbox.
            mail.open(player, c, stonePos);
            return;
        }
        // Regular members get a limited view: they can see the stones and repair disabled ones.
        PacketDistributor.sendToPlayer(player, snapshot(player, c, stonePos, true, ""));
    }

    private ClaimSnapshot snapshot(ServerPlayer player, Claim c, BlockPos focus, boolean open, String message) {
        List<ClaimSnapshot.Member> members = new ArrayList<>();
        c.members.forEach((id, m) -> members.add(new ClaimSnapshot.Member(id, m.name, m.role == Claim.Role.MANAGER)));
        List<ClaimSnapshot.Stone> stones = new ArrayList<>();
        for (Claim.Stone s : c.stones) {
            stones.add(new ClaimSnapshot.Stone(s.pos, s.radius(), s.radiusAfterExpansion(), s.canExpand(), s.nextExpansionCost(),
                    s.hits, s.disabled, s.repairCost()));
        }
        int viewer = c.owner.equals(player.getUUID()) ? ClaimSnapshot.OWNER
                : c.isManager(player.getUUID()) ? ClaimSnapshot.MANAGER
                : isAdmin(player) ? ClaimSnapshot.ADMIN : ClaimSnapshot.MEMBER;
        return new ClaimSnapshot(open, c.id, c.ownerName, viewer, members, stones, focus, c.fireSpread, c.endermanGriefing,
                c.protectPassives, borderSeconds(c), ClaimsConfig.BORDER_SECONDS.get(), Coins.wallet(player), ClaimsConfig.MAX_STONES_PER_CLAIM.get(), ClaimsConfig.HITS_TO_DISABLE.get(),
                mail.unreadFor(player.getUUID(), c), c.color, c.publicUse, message);
    }

    public void handle(ServerPlayer player, ClaimAction a) {
        Claim c = data().claims.get(a.claimId());
        if (c == null) return;
        boolean memberAction = a.kind() == ClaimAction.Kind.REPAIR_STONE || a.kind() == ClaimAction.Kind.SHOW_BORDER;
        if (!canManage(player, c) && !(memberAction && c.isTrusted(player.getUUID()))) return;
        boolean ownerLevel = c.owner.equals(player.getUUID()) || isAdmin(player);
        if (!nearClaim(player, c)) {
            player.displayClientMessage(Component.literal("Move closer to the claim to manage it."), true);
            return;
        }
        String msg = "";
        BlockPos focus = a.pos();
        switch (a.kind()) {
            case ADD_MEMBER -> {
                String name = a.name().trim();
                Optional<GameProfile> profile = server.getProfileCache() == null ? Optional.empty() : server.getProfileCache().get(name);
                if (profile.isEmpty()) msg = "No player called '" + name + "' has joined this server.";
                else if (profile.get().getId().equals(c.owner)) msg = "That's the owner.";
                else if (c.members.containsKey(profile.get().getId())) msg = profile.get().getName() + " is already a member.";
                else if (sharedClaim(c.owner, profile.get().getId(), c) != null) {
                    Claim shared = sharedClaim(c.owner, profile.get().getId(), c);
                    msg = "Can't add " + profile.get().getName() + ": " + c.ownerName + " is a member of " + shared.ownerName
                            + "'s claim, and so are they.";
                }
                else {
                    c.members.put(profile.get().getId(), new Claim.Member(profile.get().getName(), Claim.Role.MEMBER));
                    msg = "Added " + profile.get().getName() + ".";
                    notify(profile.get().getId(), "[Claims] You were added to " + c.ownerName + "'s claim.");
                }
            }
            case REMOVE_MEMBER -> {
                Claim.Member m = c.members.get(a.target());
                if (m == null) break;
                if (m.role == Claim.Role.MANAGER && !ownerLevel) msg = "Only the owner can remove a manager.";
                else {
                    c.members.remove(a.target());
                    mail.onMemberRemoved(c, a.target());
                    msg = "Removed " + m.name + ".";
                    notify(a.target(), "[Claims] You were removed from " + c.ownerName + "'s claim.");
                }
            }
            case PROMOTE, DEMOTE -> {
                Claim.Member m = c.members.get(a.target());
                if (m == null) break;
                if (!ownerLevel) { msg = "Only the owner can change roles."; break; }
                boolean promote = a.kind() == ClaimAction.Kind.PROMOTE;
                m.role = promote ? Claim.Role.MANAGER : Claim.Role.MEMBER;
                msg = m.name + (promote ? " is now a manager." : " is now a regular member.");
                notify(a.target(), "[Claims] " + c.ownerName + (promote ? " made you a manager of their claim." : " changed you to a regular member."));
            }
            case EXPAND_STONE -> {
                Claim.Stone s = c.stoneAt(a.pos());
                if (s == null) break;
                if (!s.canExpand()) msg = "That stone is already at the maximum radius.";
                else {
                    Claim clash = overlapping(c, s, s.radiusAfterExpansion());
                    if (clash != null) msg = "Can't expand: it would come within " + ClaimsConfig.MIN_GAP.get() / 16
                            + " chunks of " + clash.ownerName + "'s claim.";
                    else if (!Coins.pay(player, s.nextExpansionCost())) msg = "You don't have enough coins.";
                    else {
                        s.expansions++;
                        msg = "Stone expanded to radius " + s.radius() + ".";
                        showBorder(player, c);
                        syncAll();
                    }
                }
            }
            case TOGGLE_FIRE -> {
                c.fireSpread = !c.fireSpread;
                msg = c.fireSpread ? "Fire can now spread inside the claim." : "Fire spread is now blocked.";
            }
            case TOGGLE_USE -> {
                c.publicUse = !c.publicUse;
                msg = c.publicUse ? "Anyone can now use doors, buttons and levers in the claim." : "Doors, buttons and levers are now members-only.";
            }
            case TOGGLE_ENDERMAN -> {
                c.endermanGriefing = !c.endermanGriefing;
                msg = c.endermanGriefing ? "Endermen can now move blocks inside the claim." : "Endermen are now blocked.";
            }
            case TOGGLE_PASSIVES -> {
                c.protectPassives = !c.protectPassives;
                msg = c.protectPassives ? "Passive mobs are now protected from non-members." : "Passive mobs are no longer protected.";
            }
            case BORDER_LONGER, BORDER_SHORTER -> {
                int step = a.kind() == ClaimAction.Kind.BORDER_LONGER ? 1 : -1;
                c.borderSeconds = Math.max(1, Math.min(ClaimsConfig.BORDER_SECONDS.get(), borderSeconds(c) + step));
            }
            case REPAIR_STONE -> {
                Claim.Stone s = c.stoneAt(a.pos());
                if (s == null || !s.disabled) break;
                if (!Coins.pay(player, s.repairCost())) { msg = "You don't have enough coins to repair it."; break; }
                s.disabled = false;
                s.disabledAt = 0;
                s.hits = 0;
                s.lastHitAt = System.currentTimeMillis();
                updateStoneVisual(c, s);
                msg = "Stone repaired - it protects its area again.";
                notifyTrusted(c, "[Claims] " + player.getGameProfile().getName() + " repaired the Claim Stone at "
                        + s.pos.getX() + ", " + s.pos.getZ() + ".", player.getUUID());
                syncAll();
            }
            case SHOW_BORDER -> showBorder(player, c);
            case TRANSFER -> {
                if (!ownerLevel) { msg = "Only the owner can hand over the claim."; break; }
                Claim.Member m = c.members.get(a.target());
                if (m == null) break;
                String why = transfer(c, a.target(), m.name);
                msg = why != null ? why : m.name + " now owns this claim. You're a manager of it.";
            }
            case CYCLE_COLOR -> {
                int i = MAP_COLORS.length - 1;
                for (int k = 0; k < MAP_COLORS.length; k++) if (MAP_COLORS[k] == c.color) i = k;
                c.color = MAP_COLORS[(i + 1) % MAP_COLORS.length];
                syncAll();
            }
        }
        data().setDirty();
        PacketDistributor.sendToPlayer(player, snapshot(player, c, focus, false, msg));
    }

    /** Owner-selectable map colours; -1 is the automatic per-owner colour. */
    public static final int[] MAP_COLORS = {-1, 0xE05050, 0xE8873A, 0xE8C83A, 0x9BD04A, 0x3FB860, 0x3AC0B0, 0x4A9BE0,
            0x5A6AE0, 0x9A5AE0, 0xD060C0, 0xF0F0F0, 0x707070};

    /**
     * Makes {@code newOwner} the claim's owner; the old owner stays on as a manager. Returns why it
     * can't, or null on success. Used by the claim screen and {@code /claims transfer}.
     */
    public @Nullable String transfer(Claim c, UUID newOwner, String newOwnerName) {
        if (c.owner.equals(newOwner)) return newOwnerName + " already owns it.";
        for (Claim other : data().claims.values()) {
            if (other != c && other.owner.equals(newOwner)) return newOwnerName + " already owns a claim (one claim per player).";
        }
        UUID old = c.owner;
        String oldName = c.ownerName;
        c.members.remove(newOwner);
        c.owner = newOwner;
        c.ownerName = newOwnerName;
        c.members.put(old, new Claim.Member(oldName, Claim.Role.MANAGER));
        data().setDirty();
        syncAll();
        notify(newOwner, "[Claims] You are now the owner of " + oldName + "'s former claim.");
        notifyTrusted(c, "[Claims] " + newOwnerName + " now owns the claim (handed over by " + oldName + ").", newOwner);
        return null;
    }

    /**
     * Removes a claim entirely: its Claim Stone blocks are taken away (loaded ones only - unloaded
     * ones drop nothing and simply stop protecting), mail attachments drop at the first stone,
     * warrants are refunded. Used by {@code /claims delete}.
     */
    public void deleteClaim(Claim c) {
        ServerLevel level = server.getLevel(c.dimension);
        BlockPos first = c.stones.isEmpty() ? BlockPos.ZERO : c.stones.get(0).pos;
        data().claims.remove(c.id);
        if (level != null) {
            mail.onClaimDeleted(c, level, first);
            for (Claim.Stone s : c.stones) {
                if (level.isLoaded(s.pos) && ClaimsRegistry.isClaimStone(level.getBlockState(s.pos))) {
                    level.removeBlock(s.pos, false);
                }
            }
        }
        for (Warrant w : List.copyOf(data().warrants)) if (w.claimId.equals(c.id)) cancelWarrant(w, "the claim was removed by an admin. Coins refunded.");
        notifyTrusted(c, "[Claims] An admin removed " + c.ownerName + "'s claim.", null);
        data().setDirty();
        syncAll();
    }

    /** Marks claim data changed and resends shapes to every client. */
    public void changed() {
        data().setDirty();
        syncAll();
    }

    /** Clears every stone's siege hits and re-enables disabled ones. Returns how many stones changed. */
    public int repairAll(Claim c) {
        int n = 0;
        for (Claim.Stone s : c.stones) {
            if (s.hits == 0 && !s.disabled) continue;
            s.hits = 0;
            s.disabled = false;
            updateStoneVisual(c, s);
            n++;
        }
        changed();
        return n;
    }

    public long warrantsOn(UUID claimId) {
        return data().warrants.stream().filter(w -> w.claimId.equals(claimId)).count();
    }

    public int cancelWarrantsOn(UUID claimId, String reason) {
        int n = 0;
        for (Warrant w : List.copyOf(data().warrants)) {
            if (w.claimId.equals(claimId)) { cancelWarrant(w, reason); n++; }
        }
        return n;
    }

    // ------------------------------------------------------------------ ship owners

    /** Set while Simulated handles a player's "assemble" click, so the new ship can be credited to them. */
    private static @Nullable ServerPlayer assembling;

    public static void beginAssembly(@Nullable ServerPlayer player) {
        assembling = player;
    }

    public static void endAssembly() {
        assembling = null;
    }

    /**
     * A ship was just assembled at {@code anchor}. A ship made from another ship (split off or built
     * on board) inherits that ship's owner; otherwise it belongs to the player who pulled the
     * assembler lever, failing that (Swivel Bearings, commands) to the owner of the claim it was built in.
     * Ships with no owner are treated as strangers' ships.
     */
    public void recordShipAssembled(ServerLevel level, BlockPos anchor, UUID ship) {
        ClaimData.ShipOwner owner = null;
        // A ship made from another ship's blocks - a piece that broke off (Sable splits it) or a
        // sub-ship assembled on board - keeps the original ship's owner.
        UUID parent = SableCompat.shipContaining(level, Vec3.atCenterOf(anchor));
        if (parent != null && !parent.equals(ship)) owner = data().ships.get(parent);
        if (owner == null && assembling != null) owner = new ClaimData.ShipOwner(assembling.getUUID(), assembling.getGameProfile().getName());
        if (owner == null && parent == null) {
            Claim c = claimAt(level.dimension(), anchor.getX(), anchor.getZ());
            if (c != null) owner = new ClaimData.ShipOwner(c.owner, c.ownerName);
        }
        if (owner == null) return;
        data().ships.put(ship, owner);
        data().setDirty();
    }

    public @Nullable ClaimData.ShipOwner shipOwner(UUID ship) {
        return data().ships.get(ship);
    }

    public void setShipOwner(UUID ship, UUID player, String name) {
        data().ships.put(ship, new ClaimData.ShipOwner(player, name));
        data().setDirty();
    }

    public void forgetShip(UUID ship) {
        if (data().ships.remove(ship) != null) data().setDirty();
    }

    public java.util.Collection<Claim> allClaims() {
        return data().claims.values();
    }

    public @Nullable Claim claimOwnedBy(String name) {
        for (Claim c : data().claims.values()) if (c.ownerName.equalsIgnoreCase(name)) return c;
        return null;
    }

    /**
     * Another claim in which {@code claimOwner} is a member and {@code candidate} is the owner or a
     * member - i.e. adding the candidate would let one group stack into two claims. Null if none.
     */
    private @Nullable Claim sharedClaim(UUID claimOwner, UUID candidate, Claim except) {
        for (Claim other : data().claims.values()) {
            if (other == except || !other.members.containsKey(claimOwner)) continue;
            if (other.owner.equals(candidate) || other.members.containsKey(candidate)) return other;
        }
        return null;
    }

    /** Tells clients whether to draw this stone's crystal as working or disabled. */
    /** The block a stone should be: the normal one, or the item-less disabled one. */
    private static net.minecraft.world.level.block.Block stoneBlock(Claim.Stone s) {
        return s.disabled ? ClaimsRegistry.DISABLED_CLAIM_STONE.get() : ClaimsRegistry.CLAIM_STONE.get();
    }

    private void updateStoneVisual(Claim c, Claim.Stone s) {
        ServerLevel level = server.getLevel(c.dimension);
        if (level == null || !level.isLoaded(s.pos)) return;
        var current = level.getBlockState(s.pos);
        if (ClaimsRegistry.isClaimStone(current) && !current.is(stoneBlock(s))) {
            level.setBlock(s.pos, stoneBlock(s).defaultBlockState(), 3);
        }
        if (level.getBlockEntity(s.pos) instanceof ClaimStoneBlockEntity be) {
            be.setDisabled(s.disabled);
            var state = level.getBlockState(s.pos);
            level.sendBlockUpdated(s.pos, state, state, 3);
        }
    }

    /** Messages every online owner/member of the claim (except {@code skip}). */
    public void notifyTrusted(Claim c, String text, @Nullable UUID skip) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (c.isTrusted(p.getUUID()) && !p.getUUID().equals(skip)) p.sendSystemMessage(Component.literal(text));
        }
    }

    public boolean anyTrustedOnline(Claim c) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (c.isTrusted(p.getUUID())) return true;
        return false;
    }

    public List<ServerPlayer> onlineTrusted(Claim c) {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) if (c.isTrusted(p.getUUID())) out.add(p);
        return out;
    }

    public @Nullable Claim claim(UUID id) {
        return data().claims.get(id);
    }

    /** What a Siege Engine at {@code enginePos} would attack: the nearest stone whose edge is in range. */
    public record SiegeTarget(Claim claim, Claim.Stone stone, double edgeDistance) {}

    public @Nullable SiegeTarget findSiegeTarget(Level level, Vec3 enginePos) {
        double range = ClaimsConfig.SIEGE_RANGE.get();
        SiegeTarget best = null;
        for (Claim c : data().claims.values()) {
            if (!c.dimension.equals(level.dimension())) continue;
            for (Claim.Stone s : c.stones) {
                if (s.disabled) continue;
                double dx = enginePos.x - s.pos.getX() - 0.5, dz = enginePos.z - s.pos.getZ() - 0.5;
                double edge = Math.sqrt(dx * dx + dz * dz) - s.radius();
                if (edge <= range && (best == null || edge < best.edgeDistance())) best = new SiegeTarget(c, s, edge);
            }
        }
        return best;
    }

    /** A siege attack finished: count the hit, disable the stone at the threshold. */
    public void recordSiegeHit(Claim c, Claim.Stone s, String attacker) {
        s.hits++;
        s.lastHitAt = System.currentTimeMillis();
        ServerLevel level = server.getLevel(c.dimension);
        if (level != null) {
            // The stone loses a point of "health": a big (harmless) explosion effect on it.
            double x = s.pos.getX() + 0.5, y = s.pos.getY() + 1.0, z = s.pos.getZ() + 0.5;
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, x, y, z, 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y, z, 30, 0.6, 0.6, 0.6, 0.05);
            level.playSound(null, s.pos, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(),
                    net.minecraft.sounds.SoundSource.BLOCKS, 4.0F, 0.8F);
        }
        int need = ClaimsConfig.HITS_TO_DISABLE.get();
        if (s.hits >= need) {
            s.disabled = true;
            s.disabledAt = System.currentTimeMillis();
            updateStoneVisual(c, s);
            int hours = ClaimsConfig.DISABLED_BREAK_HOURS.get();
            notifyTrusted(c, "[Claims] " + attacker + " DISABLED your Claim Stone at " + s.pos.getX() + ", " + s.pos.getZ()
                    + ". Its area is unprotected until a member repairs it (right-click any stone). Unrepaired, it breaks in "
                    + hours + " hours.", null);
            mail.postSystemTo(c, c.owner, "Claim Stone disabled",
                    attacker + "'s siege disabled your Claim Stone at " + s.pos.getX() + ", " + s.pos.getY() + ", " + s.pos.getZ()
                            + ". Its area is unprotected. Any member can repair it from the Stones tab; if nobody does within "
                            + hours + " hours, the stone breaks for good.", s.pos);
            syncAll();
        } else {
            notifyTrusted(c, "[Claims] " + attacker + "'s siege on your Claim Stone at " + s.pos.getX() + ", " + s.pos.getZ()
                    + " succeeded (" + s.hits + "/" + need + " hits).", null);
        }
        if (!anyTrustedOnline(c)) {
            // Nobody saw it happen: leave a report in the mailbox.
            mail.postSystem(c, "Siege report", attacker + "'s siege on the Claim Stone at " + s.pos.getX() + ", " + s.pos.getZ()
                    + " succeeded while everyone was away. " + (s.disabled
                    ? "The stone is DISABLED and its area is unprotected until a member repairs it."
                    : "It has taken " + s.hits + " of " + need + " hits."));
        }
        data().setDirty();
    }

    /** One hit wears off per {@code hitDecayHours} on stones that aren't disabled. */
    /** Disabled stones nobody repaired in time break on their own (loading their chunk if needed). */
    private void breakNeglectedStones() {
        long limit = ClaimsConfig.DISABLED_BREAK_HOURS.get() * 3_600_000L;
        long now = System.currentTimeMillis();
        List<Object[]> due = new ArrayList<>();
        for (Claim c : data().claims.values()) {
            for (Claim.Stone s : c.stones) {
                if (!s.disabled) continue;
                if (s.disabledAt <= 0) { s.disabledAt = now; data().setDirty(); continue; } // disabled before this existed
                if (now - s.disabledAt >= limit) due.add(new Object[] {c, s});
            }
        }
        for (Object[] d : due) {
            Claim c = (Claim) d[0];
            Claim.Stone s = (Claim.Stone) d[1];
            ServerLevel level = server.getLevel(c.dimension);
            if (level == null) continue;
            level.getChunk(s.pos); // make sure it's loaded so the block goes too
            if (ClaimsRegistry.isClaimStone(level.getBlockState(s.pos))) level.removeBlock(s.pos, false); // -> onStoneRemoved
            if (c.hasStone(s.pos)) onStoneRemoved(level, s.pos);
            level.playSound(null, s.pos, net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.BLOCKS, 2.0F, 0.6F);
            String text = "Your disabled Claim Stone at " + s.pos.getX() + ", " + s.pos.getY() + ", " + s.pos.getZ()
                    + " wasn't repaired within " + ClaimsConfig.DISABLED_BREAK_HOURS.get() + " hours and has broken.";
            notifyTrusted(c, "[Claims] " + text, null);
            notify(c.owner, "[Claims] " + text);
            if (data().claims.containsKey(c.id)) mail.postSystemTo(c, c.owner, "Claim Stone broke", text, s.pos);
        }
    }

    private void decayHits() {
        breakNeglectedStones();
        long period = ClaimsConfig.HIT_DECAY_HOURS.get() * 3_600_000L;
        if (period <= 0) return;
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (Claim c : data().claims.values()) {
            for (Claim.Stone s : c.stones) {
                if (s.disabled || s.hits <= 0 || now - s.lastHitAt < period) continue;
                s.hits--;
                s.lastHitAt = now;
                changed = true;
            }
        }
        if (changed) data().setDirty();
    }

    public void notify(UUID player, String text) {
        ServerPlayer p = server.getPlayerList().getPlayer(player);
        if (p != null) p.sendSystemMessage(Component.literal(text));
    }

    static boolean nearClaim(ServerPlayer player, Claim c) {
        if (!player.level().dimension().equals(c.dimension)) return false;
        for (Claim.Stone s : c.stones) {
            int reach = s.radius() + 32;
            double dx = player.getX() - s.pos.getX(), dz = player.getZ() - s.pos.getZ();
            if (dx * dx + dz * dz <= (double) reach * reach) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ siege warrants & refunds

    /** Gives coins back now if the player is online, otherwise on their next login. */
    public void refund(UUID player, long spurs) {
        if (spurs <= 0) return;
        ServerPlayer p = server.getPlayerList().getPlayer(player);
        if (p != null) Coins.give(p, spurs);
        else {
            data().owed.merge(player, spurs, Long::sum);
            data().setDirty();
        }
    }

    public @Nullable Warrant warrantAt(ResourceKey<Level> dim, BlockPos engine) {
        for (Warrant w : data().warrants) if (w.dimension.equals(dim) && w.engine.equals(engine)) return w;
        return null;
    }

    public boolean hasWarrant(UUID attacker, UUID claimId) {
        for (Warrant w : data().warrants) if (w.attacker.equals(attacker) && w.claimId.equals(claimId)) return true;
        return false;
    }

    public void addWarrant(Warrant w) {
        data().warrants.add(w);
        data().setDirty();
    }

    /** Removes a warrant that never turned into an attack, refunding the attacker. */
    public void cancelWarrant(Warrant w, String reason) {
        if (!data().warrants.remove(w)) return;
        refund(w.attacker, w.paid);
        notify(w.attacker, "[Siege] Warrant on " + ownerNameOf(w.claimId) + "'s claim cancelled: " + reason);
        data().setDirty();
    }

    /** The warrant became an attack: forget it (the coins now belong to the attack). */
    public void consumeWarrant(Warrant w) {
        data().warrants.remove(w);
        data().setDirty();
    }

    private String ownerNameOf(UUID claimId) {
        Claim c = claim(claimId);
        return c == null ? "a removed" : c.ownerName;
    }

    /**
     * Once a second: lapse old warrants, arm waiting ones when a defender is online and the engine
     * is loaded, and start armed ones when their countdown ends. An armed warrant goes ahead even if
     * the defenders log off again - only an unloaded engine sends it back to waiting.
     */
    private void tickWarrants() {
        List<Warrant> ws = data().warrants;
        if (ws.isEmpty()) return;
        long now = System.currentTimeMillis();
        long expiry = ClaimsConfig.WARRANT_EXPIRY_HOURS.get() * 3_600_000L;
        int warning = ClaimsConfig.WARRANT_WARNING.get();
        for (Warrant w : List.copyOf(ws)) {
            Claim c = claim(w.claimId);
            Claim.Stone s = c == null ? null : c.stoneAt(w.stone);
            if (s == null || s.disabled) { cancelWarrant(w, "the target stone is gone or already disabled. Coins refunded."); continue; }
            ServerLevel level = server.getLevel(w.dimension);
            boolean loaded = level != null && level.isLoaded(w.engine);
            SiegeEngineBlockEntity engine = loaded && level.getBlockEntity(w.engine) instanceof SiegeEngineBlockEntity be ? be : null;
            if (loaded && engine == null) { cancelWarrant(w, "the Siege Engine is gone. Coins refunded."); continue; }
            if (!w.armed()) {
                if (now - w.createdAt > expiry) {
                    cancelWarrant(w, "nobody from the claim came online within " + ClaimsConfig.WARRANT_EXPIRY_HOURS.get() + " hours. Coins refunded.");
                    continue;
                }
                if (engine != null && anyTrustedOnline(c)) {
                    w.armedAt = now + warning * 1000L;
                    data().setDirty();
                    notifyTrusted(c, "[Claims] WARNING: " + w.attackerName + "'s Siege Engine at " + w.engine.getX() + ", " + w.engine.getY() + ", "
                            + w.engine.getZ() + " has a siege warrant on your Claim Stone at " + s.pos.getX() + ", " + s.pos.getZ()
                            + ". The attack starts in " + warning + " seconds, even if you log off. Break the engine or cut its power to stop it.", null);
                    notify(w.attacker, "[Siege] Someone from " + c.ownerName + "'s claim is online. Your warrant's attack starts in " + warning + " seconds.");
                }
            } else if (now >= w.armedAt) {
                if (engine == null) {
                    // Engine unloaded: don't let it start later at a time of the attacker's choosing.
                    if (now - w.armedAt > 30_000L) {
                        w.armedAt = 0;
                        data().setDirty();
                    }
                    continue;
                }
                engine.startFromWarrant(w);
            }
        }
    }

    /** Pays out owed refunds and reports mail and pending warrants. */
    void onLogin(ServerPlayer player) {
        Long owed = data().owed.remove(player.getUUID());
        if (owed != null && owed > 0) {
            Coins.give(player, owed);
            data().setDirty();
            player.sendSystemMessage(Component.literal("[Siege] You were refunded coins while you were away."));
        }
        // Unread-mail notice after 30 s, so it isn't lost in the burst of login chat.
        pendingMailNotices.put(player.getUUID(), server.getTickCount() + MAIL_NOTICE_DELAY_TICKS);
        for (Warrant w : data().warrants) {
            Claim c = claim(w.claimId);
            if (c != null && c.isTrusted(player.getUUID()) && !w.armed()) {
                player.sendSystemMessage(Component.literal("[Claims] " + w.attackerName + " has a siege warrant on your Claim Stone at "
                        + w.stone.getX() + ", " + w.stone.getZ() + ". If their Siege Engine is loaded, the attack is announced and starts shortly."));
            }
        }
    }

    // ------------------------------------------------------------------ border particles

    /** Starts (or restarts) showing this claim's border to the player for the configured time. */
    void showBorder(ServerPlayer player, Claim c) {
        borders.put(player.getUUID(), new BorderDisplay(c.id, server.getTickCount() + borderSeconds(c) * 20));
        drawBorder(player, c);
    }

    private static int borderSeconds(Claim c) {
        return Math.max(1, Math.min(ClaimsConfig.BORDER_SECONDS.get(), c.borderSeconds));
    }

    void tick() {
        if (server.getTickCount() % 100 == 0) ensureStoneBlockEntities();
        if (server.getTickCount() % 1200 == 0) decayHits();
        if (server.getTickCount() % 20 == 0) {
            tickWarrants();
            tickMailNotices();
            tickWebMap();
        }
        tickBorders();
    }

    /**
     * Stones placed before v0.3 have no block entity, so they wouldn't show the crystal.
     * Create it (and sync it to clients) for any loaded stone that's missing one.
     */
    private void ensureStoneBlockEntities() {
        for (Claim c : data().claims.values()) {
            ServerLevel level = server.getLevel(c.dimension);
            if (level == null) continue;
            for (Claim.Stone s : c.stones) {
                if (!level.isLoaded(s.pos)) continue;
                var state = level.getBlockState(s.pos);
                if (!ClaimsRegistry.isClaimStone(state)) continue;
                var existing = level.getChunkAt(s.pos).getBlockEntity(s.pos, net.minecraft.world.level.chunk.LevelChunk.EntityCreationType.CHECK);
                if (existing instanceof ClaimStoneBlockEntity be) {
                    if (be.isDisabled() != s.disabled || !state.is(stoneBlock(s))) updateStoneVisual(c, s);
                    continue;
                }
                level.getBlockEntity(s.pos); // IMMEDIATE: creates and registers it
                updateStoneVisual(c, s);
            }
        }
    }

    // ------------------------------------------------------------------ cannon feedback

    private final Map<UUID, Integer> lastCannonNotice = new HashMap<>();

    /** Tells a player (at most every 3 s) that cannon fire can't damage this claim. */
    public void noticeCannonBlocked(ServerPlayer player, Claim claim) {
        int now = server.getTickCount();
        Integer last = lastCannonNotice.get(player.getUUID());
        if (last != null && now - last < 60) return;
        lastCannonNotice.put(player.getUUID(), now);
        player.displayClientMessage(Component.translatable("message.creatorium_claims.cannon_blocked", claim.ownerName), true);
    }

    /** Redraws active borders twice a second (particles only live ~1 second). */
    private void tickBorders() {
        if (borders.isEmpty() || server.getTickCount() % 10 != 0) return;
        for (Iterator<Map.Entry<UUID, BorderDisplay>> it = borders.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, BorderDisplay> e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Claim c = data().claims.get(e.getValue().claimId());
            if (p == null || c == null || server.getTickCount() > e.getValue().untilTick()) { it.remove(); continue; }
            drawBorder(p, c);
        }
    }

    private static final DustParticleOptions BORDER_DUST = new DustParticleOptions(new Vector3f(1.0F, 0.85F, 0.25F), 2.5F);

    /** Draws the outer edge of the claim, visible only to this player, around their eye height. */
    private void drawBorder(ServerPlayer player, Claim c) {
        if (!(player.level() instanceof ServerLevel level) || !level.dimension().equals(c.dimension)) return;
        double baseY = player.getY();
        int points = 0;
        for (Claim.Stone s : c.stones) {
            if (s.disabled) continue;
            int r = s.radius();
            int steps = Math.max(24, (int) (2 * Math.PI * r * 1.5));
            for (int i = 0; i < steps && points < 4000; i++) {
                double ang = 2 * Math.PI * i / steps;
                double x = s.pos.getX() + 0.5 + Math.cos(ang) * r, z = s.pos.getZ() + 0.5 + Math.sin(ang) * r;
                if (insideOtherStone(c, s, x, z)) continue; // skip seams between stones
                // Only draw near the player so far-away edges don't eat the particle budget.
                double dx = x - player.getX(), dz = z - player.getZ();
                if (dx * dx + dz * dz > 96 * 96) continue;
                level.sendParticles(player, BORDER_DUST, true, x, baseY + 0.3, z, 1, 0, 0, 0, 0);
                level.sendParticles(player, BORDER_DUST, true, x, baseY + 1.6, z, 1, 0, 0, 0, 0);
                if (i % 3 == 0) level.sendParticles(player, ParticleTypes.END_ROD, true, x, baseY + 2.6, z, 1, 0, 0, 0, 0);
                points++;
            }
        }
    }

    private static boolean insideOtherStone(Claim c, Claim.Stone self, double x, double z) {
        for (Claim.Stone o : c.stones) {
            if (o == self || o.disabled) continue;
            double dx = x - o.pos.getX() - 0.5, dz = z - o.pos.getZ() - 0.5;
            if (dx * dx + dz * dz < (o.radius() - 0.5) * (o.radius() - 0.5)) return true;
        }
        return false;
    }
}

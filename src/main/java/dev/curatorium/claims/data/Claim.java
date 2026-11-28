package dev.curatorium.claims.data;

import dev.curatorium.claims.ClaimsConfig;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * One protected area: a network of Claim Stones sharing an owner, members and settings.
 * The area is the union of full-height circles, one per stone, each with its own radius.
 */
public final class Claim {
    public enum Role { MEMBER, MANAGER }

    public static final class Stone {
        public final BlockPos pos;
        /** Number of purchased radius expansions for this stone. */
        public int expansions;
        /** Successful siege attacks against this stone (decays over time unless disabled). */
        public int hits;
        /** Epoch millis of the last hit or last decay step. */
        public long lastHitAt;
        /** Disabled by sieging: protects nothing until repaired; only the owner can break it. */
        public boolean disabled;
        /** Epoch millis it was disabled (0 when not); unrepaired stones break after disabledBreakHours. */
        public long disabledAt;

        public Stone(BlockPos pos, int expansions) {
            this.pos = pos.immutable();
            this.expansions = expansions;
        }

        public int radius() {
            return Math.min(ClaimsConfig.MAX_RADIUS.get(), ClaimsConfig.BASE_RADIUS.get() + expansions * ClaimsConfig.RADIUS_STEP.get());
        }

        public int radiusAfterExpansion() {
            return Math.min(ClaimsConfig.MAX_RADIUS.get(), radius() + ClaimsConfig.RADIUS_STEP.get());
        }

        public boolean canExpand() {
            return !disabled && radius() < ClaimsConfig.MAX_RADIUS.get();
        }

        /** Radius actually protected right now (0 while disabled). */
        public int activeRadius() {
            return disabled ? 0 : radius();
        }

        /** Siege numbers scale with how far this stone has been expanded. */
        public long attackCost() {
            return (long) ClaimsConfig.SIEGE_BASE_COST.get() * (1 + expansions);
        }

        public int attackTicks() {
            return (int) Math.min(Integer.MAX_VALUE, ClaimsConfig.SIEGE_BASE_SECONDS.get() * 20L * (2 + expansions) / 2);
        }

        public int attackRpm() {
            return Math.min(256, ClaimsConfig.SIEGE_BASE_RPM.get() + expansions * ClaimsConfig.SIEGE_RPM_PER_EXPANSION.get());
        }

        public float attackStressPerRpm() {
            return ClaimsConfig.SIEGE_STRESS_PER_RPM.get() * (2 + expansions) / 2F;
        }

        public long repairCost() {
            return (long) ClaimsConfig.REPAIR_BASE_COST.get() * (1 + expansions);
        }

        /** Cost in spurs of this stone's next expansion: baseCost x (expansion number). */
        public long nextExpansionCost() {
            return (long) ClaimsConfig.UPGRADE_BASE_COST.get() * (expansions + 1);
        }

        public boolean covers(int x, int z, int radius) {
            long dx = x - pos.getX(), dz = z - pos.getZ();
            return dx * dx + dz * dz <= (long) radius * radius;
        }
    }

    public static final class Member {
        public String name;
        public Role role;

        public Member(String name, Role role) {
            this.name = name;
            this.role = role;
        }
    }

    public final UUID id;
    public UUID owner;
    public String ownerName;
    public final ResourceKey<Level> dimension;
    public final List<Stone> stones = new ArrayList<>();
    public final Map<UUID, Member> members = new LinkedHashMap<>();
    /** When false (default), fire can't spread or burn blocks inside the claim. */
    public boolean fireSpread;
    /** When false (default), endermen can't pick up or place blocks inside the claim. */
    public boolean endermanGriefing;
    /** Non-members may use the config's usableBlocks (doors, buttons, levers...). */
    public boolean publicUse = true;
    /** When true, non-members can't hurt passive mobs (animals, villagers, ...) inside the claim. */
    public boolean protectPassives = true;
    /** How long "Show border" particles stay up for this claim, in seconds. */
    public int borderSeconds = 5;
    /** Map colour (0xRRGGBB), or -1 for the automatic per-owner colour. */
    public int color = -1;

    public Claim(UUID id, UUID owner, String ownerName, ResourceKey<Level> dimension) {
        this.id = id;
        this.owner = owner;
        this.ownerName = ownerName;
        this.dimension = dimension;
    }

    /** Whether the column is protected: inside any stone that isn't disabled. */
    public boolean contains(int x, int z) {
        for (Stone s : stones) if (!s.disabled && s.covers(x, z, s.radius())) return true;
        return false;
    }

    /** Like {@link #contains} but counting disabled stones too (for extending your own claim). */
    public boolean containsIncludingDisabled(int x, int z) {
        for (Stone s : stones) if (s.covers(x, z, s.radius())) return true;
        return false;
    }

    public @Nullable Stone stoneAt(BlockPos pos) {
        for (Stone s : stones) if (s.pos.equals(pos)) return s;
        return null;
    }

    public boolean hasStone(BlockPos pos) {
        return stoneAt(pos) != null;
    }

    /** Owner or any member: may build and use things. */
    public boolean isTrusted(UUID player) {
        return owner.equals(player) || members.containsKey(player);
    }

    /** Owner or a manager: may manage members, stones and settings. */
    public boolean isManager(UUID player) {
        if (owner.equals(player)) return true;
        Member m = members.get(player);
        return m != null && m.role == Role.MANAGER;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putUUID("Id", id);
        t.putUUID("Owner", owner);
        t.putString("OwnerName", ownerName);
        t.putString("Dimension", dimension.location().toString());
        t.putBoolean("FireSpread", fireSpread);
        t.putBoolean("EndermanGriefing", endermanGriefing);
        t.putBoolean("PublicUse", publicUse);
        t.putInt("BorderSeconds", borderSeconds);
        t.putInt("Color", color);
        t.putBoolean("ProtectPassives", protectPassives);
        ListTag st = new ListTag();
        for (Stone s : stones) {
            CompoundTag stTag = new CompoundTag();
            stTag.put("Pos", NbtUtils.writeBlockPos(s.pos));
            stTag.putInt("Expansions", s.expansions);
            stTag.putInt("Hits", s.hits);
            stTag.putLong("LastHitAt", s.lastHitAt);
            stTag.putBoolean("Disabled", s.disabled);
            stTag.putLong("DisabledAt", s.disabledAt);
            st.add(stTag);
        }
        t.put("StoneList", st);
        ListTag ms = new ListTag();
        members.forEach((u, m) -> {
            CompoundTag mt = new CompoundTag();
            mt.putUUID("Id", u);
            mt.putString("Name", m.name);
            mt.putString("Role", m.role.name());
            ms.add(mt);
        });
        t.put("Members", ms);
        return t;
    }

    private static @Nullable BlockPos readPos(Tag tag) {
        if (tag instanceof IntArrayTag arr && arr.getAsIntArray().length == 3) {
            int[] a = arr.getAsIntArray();
            return new BlockPos(a[0], a[1], a[2]);
        }
        return null;
    }

    public static Claim load(CompoundTag t) {
        ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(t.getString("Dimension")));
        Claim c = new Claim(t.getUUID("Id"), t.getUUID("Owner"), t.getString("OwnerName"), dim);
        c.fireSpread = t.getBoolean("FireSpread");
        c.endermanGriefing = t.getBoolean("EndermanGriefing");
        c.publicUse = !t.contains("PublicUse") || t.getBoolean("PublicUse");
        c.protectPassives = !t.contains("ProtectPassives") || t.getBoolean("ProtectPassives");
        if (t.contains("BorderSeconds")) c.borderSeconds = Math.max(1, t.getInt("BorderSeconds"));
        if (t.contains("Color")) c.color = t.getInt("Color");
        if (t.contains("StoneList")) {
            for (Tag st : t.getList("StoneList", Tag.TAG_COMPOUND)) {
                CompoundTag stTag = (CompoundTag) st;
                BlockPos p = readPos(stTag.get("Pos"));
                if (p == null) continue;
                Stone stone = new Stone(p, stTag.getInt("Expansions"));
                stone.hits = stTag.getInt("Hits");
                stone.lastHitAt = stTag.getLong("LastHitAt");
                stone.disabled = stTag.getBoolean("Disabled");
                stone.disabledAt = stTag.getLong("DisabledAt");
                c.stones.add(stone);
            }
        } else {
            // v0.1 format: shared expansion count for the whole claim.
            int shared = t.getInt("Expansions");
            for (Tag st : t.getList("Stones", Tag.TAG_INT_ARRAY)) {
                BlockPos p = readPos(st);
                if (p != null) c.stones.add(new Stone(p, shared));
            }
        }
        for (Tag m : t.getList("Members", Tag.TAG_COMPOUND)) {
            CompoundTag mt = (CompoundTag) m;
            Role role = Role.MEMBER;
            try { if (mt.contains("Role")) role = Role.valueOf(mt.getString("Role")); } catch (IllegalArgumentException ignored) {}
            c.members.put(mt.getUUID("Id"), new Member(mt.getString("Name"), role));
        }
        return c;
    }
}

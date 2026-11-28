package dev.curatorium.claims.data;

import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * A siege queued while nobody from the target claim was online. The attacker's coins are held
 * until it starts (or refunded if it never does). Once a defender is online and the engine is
 * loaded, the warrant is "armed": a warning goes out and the attack starts when the countdown
 * ends, whether or not the defender stays online.
 */
public final class Warrant {
    public final UUID id;
    public final ResourceKey<Level> dimension;
    public final BlockPos engine;
    public final UUID attacker;
    public final String attackerName;
    public final UUID claimId;
    public final BlockPos stone;
    public final long paid;
    /** Epoch millis. */
    public final long createdAt;
    /** Epoch millis the attack starts at, or 0 while still waiting for a defender. */
    public long armedAt;

    public Warrant(UUID id, ResourceKey<Level> dimension, BlockPos engine, UUID attacker, String attackerName, UUID claimId, BlockPos stone,
                   long paid, long createdAt) {
        this.id = id;
        this.dimension = dimension;
        this.engine = engine.immutable();
        this.attacker = attacker;
        this.attackerName = attackerName;
        this.claimId = claimId;
        this.stone = stone.immutable();
        this.paid = paid;
        this.createdAt = createdAt;
    }

    public boolean armed() {
        return armedAt > 0;
    }

    public CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putUUID("Id", id);
        t.putString("Dimension", dimension.location().toString());
        t.putLong("Engine", engine.asLong());
        t.putUUID("Attacker", attacker);
        t.putString("AttackerName", attackerName);
        t.putUUID("Claim", claimId);
        t.putLong("Stone", stone.asLong());
        t.putLong("Paid", paid);
        t.putLong("CreatedAt", createdAt);
        t.putLong("ArmedAt", armedAt);
        return t;
    }

    public static Warrant load(CompoundTag t) {
        Warrant w = new Warrant(t.getUUID("Id"), ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(t.getString("Dimension"))),
                BlockPos.of(t.getLong("Engine")), t.getUUID("Attacker"), t.getString("AttackerName"), t.getUUID("Claim"),
                BlockPos.of(t.getLong("Stone")), t.getLong("Paid"), t.getLong("CreatedAt"));
        w.armedAt = t.getLong("ArmedAt");
        return w;
    }
}

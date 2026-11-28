package dev.curatorium.claims.data;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

/** One message in a claim's mailbox, with up to {@link #MAX_ITEMS} attached item stacks. */
public final class Mail {
    public static final int MAX_ITEMS = 3;
    /** Sender id used for messages the mod writes itself (siege reports). */
    public static final UUID SYSTEM = new UUID(0, 0);

    public final UUID id;
    public final UUID from;
    public final String fromName;
    /** Recipient, or null for everyone in the claim. */
    public @Nullable UUID to;
    public final String subject;
    public final String body;
    public final long sentAt;
    public final List<ItemStack> items = new ArrayList<>();
    /** Players who have opened it. */
    public final Set<UUID> readBy = new HashSet<>();
    /** Senders who removed it from their own view (the recipient still has it). */
    public final Set<UUID> hiddenBy = new HashSet<>();
    /** A place the message is about (shown with a waypoint button), or null. */
    public @Nullable BlockPos pos;
    public String posDimension = "";

    public Mail(UUID id, UUID from, String fromName, @Nullable UUID to, String subject, String body, long sentAt) {
        this.id = id;
        this.from = from;
        this.fromName = fromName;
        this.to = to;
        this.subject = subject;
        this.body = body;
        this.sentAt = sentAt;
    }

    public boolean hasItems() {
        for (ItemStack s : items) if (!s.isEmpty()) return true;
        return false;
    }

    public boolean isSystem() {
        return SYSTEM.equals(from);
    }

    public CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        t.putUUID("Id", id);
        t.putUUID("From", from);
        t.putString("FromName", fromName);
        if (to != null) t.putUUID("To", to);
        t.putString("Subject", subject);
        t.putString("Body", body);
        t.putLong("SentAt", sentAt);
        ListTag it = new ListTag();
        for (ItemStack s : items) if (!s.isEmpty()) it.add(s.save(registries));
        t.put("Items", it);
        ListTag rb = new ListTag();
        for (UUID u : readBy) rb.add(NbtUtils.createUUID(u));
        t.put("ReadBy", rb);
        ListTag hb = new ListTag();
        for (UUID u : hiddenBy) hb.add(NbtUtils.createUUID(u));
        t.put("HiddenBy", hb);
        if (pos != null) {
            t.putLong("Pos", pos.asLong());
            t.putString("PosDim", posDimension);
        }
        return t;
    }

    public static Mail load(CompoundTag t, HolderLookup.Provider registries) {
        Mail m = new Mail(t.getUUID("Id"), t.getUUID("From"), t.getString("FromName"), t.hasUUID("To") ? t.getUUID("To") : null,
                t.getString("Subject"), t.getString("Body"), t.getLong("SentAt"));
        for (Tag it : t.getList("Items", Tag.TAG_COMPOUND)) {
            ItemStack s = ItemStack.parseOptional(registries, (CompoundTag) it);
            if (!s.isEmpty() && m.items.size() < MAX_ITEMS) m.items.add(s);
        }
        for (Tag u : t.getList("ReadBy", Tag.TAG_INT_ARRAY)) m.readBy.add(NbtUtils.loadUUID(u));
        for (Tag u : t.getList("HiddenBy", Tag.TAG_INT_ARRAY)) m.hiddenBy.add(NbtUtils.loadUUID(u));
        if (t.contains("Pos")) {
            m.pos = BlockPos.of(t.getLong("Pos"));
            m.posDimension = t.getString("PosDim");
        }
        return m;
    }
}

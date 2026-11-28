package dev.curatorium.claims.data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.saveddata.SavedData;

/** All claims in every dimension, saved with the overworld in data/creatorium_claims.dat. */
public final class ClaimData extends SavedData {
    // Saved before the rename to creatorium_claims; kept so existing worlds load their claims.
    public static final String NAME = "curatorium_claims";
    public static final Factory<ClaimData> FACTORY = new Factory<>(ClaimData::new, ClaimData::load, null);

    public final Map<UUID, Claim> claims = new LinkedHashMap<>();
    /** Claim id -> its mailbox, oldest message first. */
    public final Map<UUID, List<Mail>> mail = new LinkedHashMap<>();
    /** Pending siege warrants. */
    public final List<Warrant> warrants = new ArrayList<>();
    /** Coins (spurs) owed to players who were offline when a refund was due; paid on login. */
    public final Map<UUID, Long> owed = new LinkedHashMap<>();
    /** Ship (Sable sub-level id) -> the player it belongs to: whoever assembled it. */
    public final Map<UUID, ShipOwner> ships = new LinkedHashMap<>();

    public record ShipOwner(UUID player, String name) {}

    public List<Mail> mailbox(UUID claimId) {
        return mail.computeIfAbsent(claimId, k -> new ArrayList<>());
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Claim c : claims.values()) list.add(c.save());
        tag.put("Claims", list);
        ListTag boxes = new ListTag();
        mail.forEach((claim, msgs) -> {
            if (msgs.isEmpty()) return;
            CompoundTag b = new CompoundTag();
            b.putUUID("Claim", claim);
            ListTag ml = new ListTag();
            for (Mail m : msgs) ml.add(m.save(registries));
            b.put("Messages", ml);
            boxes.add(b);
        });
        tag.put("Mailboxes", boxes);
        ListTag wl = new ListTag();
        for (Warrant w : warrants) wl.add(w.save());
        tag.put("Warrants", wl);
        ListTag ol = new ListTag();
        owed.forEach((u, amt) -> {
            CompoundTag o = new CompoundTag();
            o.putUUID("Player", u);
            o.putLong("Spurs", amt);
            ol.add(o);
        });
        tag.put("Owed", ol);
        ListTag sl = new ListTag();
        ships.forEach((ship, o) -> {
            CompoundTag t = new CompoundTag();
            t.putUUID("Ship", ship);
            t.putUUID("Player", o.player());
            t.putString("Name", o.name());
            sl.add(t);
        });
        tag.put("Ships", sl);
        return tag;
    }

    public static ClaimData load(CompoundTag tag, HolderLookup.Provider registries) {
        ClaimData d = new ClaimData();
        for (Tag t : tag.getList("Claims", Tag.TAG_COMPOUND)) {
            Claim c = Claim.load((CompoundTag) t);
            if (!c.stones.isEmpty()) d.claims.put(c.id, c);
        }
        for (Tag t : tag.getList("Mailboxes", Tag.TAG_COMPOUND)) {
            CompoundTag b = (CompoundTag) t;
            List<Mail> msgs = d.mailbox(b.getUUID("Claim"));
            for (Tag m : b.getList("Messages", Tag.TAG_COMPOUND)) msgs.add(Mail.load((CompoundTag) m, registries));
        }
        for (Tag t : tag.getList("Warrants", Tag.TAG_COMPOUND)) d.warrants.add(Warrant.load((CompoundTag) t));
        for (Tag t : tag.getList("Owed", Tag.TAG_COMPOUND)) {
            CompoundTag o = (CompoundTag) t;
            d.owed.put(o.getUUID("Player"), o.getLong("Spurs"));
        }
        for (Tag t : tag.getList("Ships", Tag.TAG_COMPOUND)) {
            CompoundTag o = (CompoundTag) t;
            d.ships.put(o.getUUID("Ship"), new ShipOwner(o.getUUID("Player"), o.getString("Name")));
        }
        return d;
    }
}

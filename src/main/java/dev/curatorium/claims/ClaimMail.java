package dev.curatorium.claims;

import dev.curatorium.claims.data.Claim;
import dev.curatorium.claims.data.ClaimData;
import dev.curatorium.claims.data.Coins;
import dev.curatorium.claims.data.Mail;
import dev.curatorium.claims.net.MailAction;
import dev.curatorium.claims.net.MailSnapshot;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Claim mailboxes. Every claim has one, reached by right-clicking any of its Claim Stones.
 * Owner and members read and write; anyone else may only leave a message. Messages go to one
 * member or to everyone in the claim, and can carry up to three item stacks.
 */
public final class ClaimMail {
    /** Non-members must stand this close to the stone they opened the mailbox at. */
    private static final double OUTSIDER_REACH = 8;

    private final ClaimManager claims;

    ClaimMail(ClaimManager claims) {
        this.claims = claims;
    }

    private ClaimData data() {
        return claims.data();
    }

    /** Whether the player belongs to the claim (admins don't get to read other people's mail). */
    private static boolean member(ServerPlayer p, Claim c) {
        return c.isTrusted(p.getUUID());
    }

    private static boolean canRead(UUID viewer, Mail m) {
        return m.to == null || m.to.equals(viewer);
    }

    public int count(Claim c) {
        return data().mailbox(c.id).size();
    }

    public int unreadFor(UUID player, Claim c) {
        int n = 0;
        for (Mail m : data().mailbox(c.id)) if (canRead(player, m) && !m.readBy.contains(player)) n++;
        return n;
    }

    private static String nameOf(Claim c, @Nullable UUID id) {
        if (id == null) return "Everyone";
        if (c.owner.equals(id)) return c.ownerName;
        Claim.Member m = c.members.get(id);
        return m != null ? m.name : "(former member)";
    }

    // ------------------------------------------------------------------ snapshot

    void open(ServerPlayer player, Claim c, BlockPos stone) {
        send(player, c, stone, true, false, "");
    }

    private void send(ServerPlayer player, Claim c, BlockPos stone, boolean open, boolean sent, String message) {
        UUID me = player.getUUID();
        boolean member = member(player, c);
        List<MailSnapshot.Recipient> recipients = new ArrayList<>();
        recipients.add(new MailSnapshot.Recipient(c.owner, c.ownerName));
        c.members.forEach((id, m) -> recipients.add(new MailSnapshot.Recipient(id, m.name)));
        recipients.removeIf(r -> r.id().equals(me));

        List<MailSnapshot.Message> msgs = new ArrayList<>();
        if (member) {
            long now = System.currentTimeMillis();
            List<Mail> box = data().mailbox(c.id);
            for (int i = box.size() - 1; i >= 0; i--) { // newest first
                Mail m = box.get(i);
                // Their own messages to one person show too, as "sent", until they hide them.
                boolean sentByMe = m.to != null && m.from.equals(me) && !m.to.equals(me);
                if (sentByMe ? m.hiddenBy.contains(me) : !canRead(me, m)) continue;
                boolean fromMember = !m.isSystem() && c.isTrusted(m.from) && !m.from.equals(me);
                List<ItemStack> items = new ArrayList<>();
                for (ItemStack s : m.items) if (!s.isEmpty()) items.add(s.copy());
                msgs.add(new MailSnapshot.Message(m.id, m.fromName + (m.isSystem() || c.isTrusted(m.from) ? "" : " (visitor)"),
                        nameOf(c, m.to), m.subject, m.body, Math.max(0, (now - m.sentAt) / 1000), items, !m.readBy.contains(me),
                        sentByMe || canDelete(player, c, m), sentByMe ? MailAction.EVERYONE : fromMember ? m.from : MailAction.EVERYONE,
                        sentByMe, !sentByMe, m.pos, m.posDimension));
            }
        }
        long postage = member ? 0 : ClaimsConfig.MAIL_POSTAGE.get();
        PacketDistributor.sendToPlayer(player, new MailSnapshot(open, c.id, c.ownerName, stone, member, recipients, msgs,
                ClaimsConfig.MAIL_MAX_LENGTH.get(), postage, Coins.wallet(player), sent, message));
    }

    /** Personal mail: its recipient. Claim-wide mail: managers, or the member who wrote it. */
    private static boolean canDelete(ServerPlayer p, Claim c, Mail m) {
        if (m.to != null) return m.to.equals(p.getUUID());
        return c.isManager(p.getUUID()) || m.from.equals(p.getUUID());
    }

    // ------------------------------------------------------------------ actions

    public void handle(ServerPlayer player, MailAction a) {
        Claim c = claims.claim(a.claimId());
        if (c == null || !c.hasStone(a.stone()) || !player.level().dimension().equals(c.dimension)) return;
        boolean member = member(player, c);
        boolean near = member ? ClaimManager.nearClaim(player, c)
                : player.position().distanceToSqr(a.stone().getX() + 0.5, a.stone().getY() + 0.5, a.stone().getZ() + 0.5)
                        <= OUTSIDER_REACH * OUTSIDER_REACH;
        if (!near) {
            player.displayClientMessage(Component.literal("Move closer to the Claim Stone to use the mailbox."), true);
            return;
        }
        String msg = "";
        boolean sent = false;
        List<Mail> box = data().mailbox(c.id);
        switch (a.kind()) {
            case OPEN_INBOX -> {}
            case SEND -> {
                String why = sendMail(player, c, a);
                sent = why == null;
                msg = sent ? "Message sent." : why;
            }
            case READ -> {
                Mail m = find(box, a.mail());
                if (m != null && member && canRead(player.getUUID(), m) && m.readBy.add(player.getUUID())) data().setDirty();
            }
            case TAKE -> {
                Mail m = find(box, a.mail());
                if (m == null || !member || !canRead(player.getUUID(), m)) break;
                int n = 0;
                for (ItemStack s : m.items) {
                    if (s.isEmpty()) continue;
                    n++;
                    ItemStack give = s.copy();
                    if (!player.getInventory().add(give) && !give.isEmpty()) player.drop(give, false);
                }
                m.items.clear();
                data().setDirty();
                msg = n == 0 ? "" : "Took the attached items.";
            }
            case DELETE -> {
                Mail m = find(box, a.mail());
                if (m == null || !member) break;
                if (m.to != null && m.from.equals(player.getUUID()) && !m.to.equals(player.getUUID())) {
                    // Sender tidying their sent view: the recipient keeps it.
                    m.hiddenBy.add(player.getUUID());
                    data().setDirty();
                    msg = "Removed from your view.";
                    break;
                }
                if (!canRead(player.getUUID(), m)) break;
                if (!canDelete(player, c, m)) msg = "Only managers or its writer can delete a message to everyone.";
                else if (m.hasItems()) msg = "Take the attached items first.";
                else {
                    box.remove(m);
                    data().setDirty();
                    msg = "Message deleted.";
                }
            }
        }
        send(player, c, a.stone(), a.kind() == MailAction.Kind.OPEN_INBOX, sent, msg);
    }

    private static @Nullable Mail find(List<Mail> box, UUID id) {
        for (Mail m : box) if (m.id.equals(id)) return m;
        return null;
    }

    /** Sends the message, taking the attached stacks out of the sender's inventory. Returns why it failed, or null. */
    private @Nullable String sendMail(ServerPlayer player, Claim c, MailAction a) {
        boolean member = member(player, c);
        UUID me = player.getUUID();
        List<Mail> box = data().mailbox(c.id);
        String subject = a.subject().strip();
        String body = a.body().strip();
        if (subject.length() > MailAction.MAX_SUBJECT) subject = subject.substring(0, MailAction.MAX_SUBJECT);
        if (body.length() > ClaimsConfig.MAIL_MAX_LENGTH.get()) return "The message is too long (max " + ClaimsConfig.MAIL_MAX_LENGTH.get() + " characters).";

        UUID to = MailAction.EVERYONE.equals(a.to()) ? null : a.to();
        if (to != null && !c.isTrusted(to)) return "That player isn't in this claim any more.";

        // Validate the attachments before taking anything.
        Inventory inv = player.getInventory();
        Set<Integer> slots = new HashSet<>();
        for (int slot : a.slots()) {
            if (slot < 0 || slot >= inv.items.size() || !slots.add(slot)) return "Invalid attachment.";
            if (inv.items.get(slot).isEmpty()) return "An attached item is no longer in your inventory.";
        }
        if (slots.size() > Mail.MAX_ITEMS) return "You can attach at most " + Mail.MAX_ITEMS + " items.";
        if (subject.isEmpty() && body.isEmpty() && slots.isEmpty()) return "Write something or attach an item first.";

        if (box.size() >= ClaimsConfig.MAIL_MAX_MESSAGES.get()) return "This mailbox is full.";
        if (!member) {
            long mine = box.stream().filter(m -> m.from.equals(me)).count();
            if (mine >= ClaimsConfig.MAIL_MAX_FROM_OUTSIDER.get()) return "You already have " + mine + " messages waiting in this mailbox.";
            if (!Coins.pay(player, ClaimsConfig.MAIL_POSTAGE.get())) return "You can't afford the postage.";
        }

        Mail m = new Mail(UUID.randomUUID(), me, player.getGameProfile().getName(), to,
                subject.isEmpty() ? "(no subject)" : subject, body, System.currentTimeMillis());
        for (int slot : a.slots()) {
            m.items.add(inv.items.get(slot).copy());
            inv.items.set(slot, ItemStack.EMPTY);
        }
        inv.setChanged();
        m.readBy.add(me);
        box.add(m);
        data().setDirty();
        announce(c, m);
        return null;
    }

    /** Tells online recipients a message arrived. */
    private void announce(Claim c, Mail m) {
        String text = "[Mail] New message from " + m.fromName + " in " + c.ownerName + "'s claim mailbox: " + m.subject
                + (m.hasItems() ? " (with items)" : "");
        if (m.to != null) {
            if (!m.to.equals(m.from)) claims.notify(m.to, text);
        } else {
            claims.notifyTrusted(c, text, m.from);
        }
    }

    /** A message from the claim itself (siege reports), to everyone in it. */
    public void postSystem(Claim c, String subject, String body) {
        postSystemTo(c, null, subject, body, null);
    }

    /** A message from the claim itself to one member (or everyone if {@code to} is null), optionally about a place. */
    public void postSystemTo(Claim c, @Nullable UUID to, String subject, String body, @Nullable BlockPos about) {
        List<Mail> box = data().mailbox(c.id);
        // System notices never fill the box past its limit: drop the oldest itemless system notice instead.
        if (box.size() >= ClaimsConfig.MAIL_MAX_MESSAGES.get()) {
            for (int i = 0; i < box.size(); i++) {
                if (box.get(i).isSystem() && !box.get(i).hasItems()) { box.remove(i); break; }
            }
        }
        Mail m = new Mail(UUID.randomUUID(), Mail.SYSTEM, "Claim Stone", to, subject, body, System.currentTimeMillis());
        if (about != null) {
            m.pos = about.immutable();
            m.posDimension = c.dimension.location().toString();
        }
        box.add(m);
        data().setDirty();
        if (to != null) claims.notify(to, "[Mail] New message in your claim mailbox: " + subject);
    }

    // ------------------------------------------------------------------ claim lifecycle

    /** A member left: their personal mail goes to the owner so nothing (or no item) is lost. */
    void onMemberRemoved(Claim c, UUID member) {
        for (Mail m : data().mailbox(c.id)) {
            if (member.equals(m.to)) {
                m.to = c.owner;
                m.readBy.remove(c.owner);
            }
        }
        data().setDirty();
    }

    /** Two claims merged: one mailbox. */
    void onMerged(Claim into, Claim from) {
        List<Mail> moved = data().mail.remove(from.id);
        if (moved == null) return;
        List<Mail> box = data().mailbox(into.id);
        box.addAll(moved);
        box.sort((x, y) -> Long.compare(x.sentAt, y.sentAt));
        data().setDirty();
    }

    /** The claim's last stone is gone: drop every attached item where that stone stood. */
    void onClaimDeleted(Claim c, ServerLevel level, BlockPos lastStone) {
        List<Mail> box = data().mail.remove(c.id);
        if (box == null) return;
        for (Mail m : box) {
            for (ItemStack s : m.items) {
                if (!s.isEmpty()) Containers.dropItemStack(level, lastStone.getX() + 0.5, lastStone.getY() + 0.5, lastStone.getZ() + 0.5, s.copy());
            }
        }
        data().setDirty();
    }

    /** On login: one line per claim with unread mail for this player. */
    void loginNotice(ServerPlayer player) {
        for (Claim c : data().claims.values()) {
            if (!c.isTrusted(player.getUUID())) continue;
            int n = unreadFor(player.getUUID(), c);
            if (n > 0) player.sendSystemMessage(Component.literal("[Mail] You have " + n + " unread message" + (n == 1 ? "" : "s")
                    + " in " + c.ownerName + "'s claim mailbox. Right-click any of its Claim Stones to read them."));
        }
    }
}

package dev.curatorium.claims.net;

import dev.curatorium.claims.CuratoriumClaims;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.item.ItemStack;

/**
 * Server -> client: a claim's mailbox as one player may see it. Non-members get no messages,
 * only what they need to write one.
 */
public record MailSnapshot(
        boolean open,
        UUID claimId,
        String ownerName,
        BlockPos stone,
        /** Owner or member: may read the mailbox. */
        boolean member,
        List<Recipient> recipients,
        List<Message> messages,
        int maxLength,
        long postage,
        long wallet,
        /** The last SEND succeeded: clear the compose form. */
        boolean sent,
        String message) implements CustomPacketPayload {

    public record Recipient(UUID id, String name) {}

    public record Message(UUID id, String from, String to, String subject, String body, long ageSeconds, List<ItemStack> items,
                          boolean unread, boolean canDelete, UUID replyTo, boolean sent, boolean canTake,
                          /** A place the message is about, or null. */ @javax.annotation.Nullable BlockPos pos, String dimension) {}

    public int unread() {
        int n = 0;
        for (Message m : messages) if (m.unread()) n++;
        return n;
    }

    public static final Type<MailSnapshot> TYPE = new Type<>(CuratoriumClaims.id("mail"));

    public static final StreamCodec<RegistryFriendlyByteBuf, MailSnapshot> STREAM_CODEC = StreamCodec.of(
            (buf, s) -> {
                buf.writeBoolean(s.open);
                buf.writeUUID(s.claimId);
                buf.writeUtf(s.ownerName);
                buf.writeBlockPos(s.stone);
                buf.writeBoolean(s.member);
                buf.writeVarInt(s.recipients.size());
                for (Recipient r : s.recipients) { buf.writeUUID(r.id); buf.writeUtf(r.name); }
                buf.writeVarInt(s.messages.size());
                for (Message m : s.messages) {
                    buf.writeUUID(m.id);
                    buf.writeUtf(m.from);
                    buf.writeUtf(m.to);
                    buf.writeUtf(m.subject);
                    buf.writeUtf(m.body, 8192);
                    buf.writeVarLong(m.ageSeconds);
                    ItemStack.OPTIONAL_LIST_STREAM_CODEC.encode(buf, m.items);
                    buf.writeBoolean(m.unread);
                    buf.writeBoolean(m.canDelete);
                    buf.writeUUID(m.replyTo);
                    buf.writeBoolean(m.sent);
                    buf.writeBoolean(m.canTake);
                    buf.writeBoolean(m.pos != null);
                    if (m.pos != null) { buf.writeBlockPos(m.pos); buf.writeUtf(m.dimension); }
                }
                buf.writeVarInt(s.maxLength);
                buf.writeVarLong(s.postage);
                buf.writeVarLong(s.wallet);
                buf.writeBoolean(s.sent);
                buf.writeUtf(s.message);
            },
            buf -> {
                boolean open = buf.readBoolean();
                UUID claim = buf.readUUID();
                String owner = buf.readUtf();
                BlockPos stone = buf.readBlockPos();
                boolean member = buf.readBoolean();
                int nr = buf.readVarInt();
                List<Recipient> rs = new ArrayList<>();
                for (int i = 0; i < nr; i++) rs.add(new Recipient(buf.readUUID(), buf.readUtf()));
                int nm = buf.readVarInt();
                List<Message> ms = new ArrayList<>();
                for (int i = 0; i < nm; i++) {
                    ms.add(new Message(buf.readUUID(), buf.readUtf(), buf.readUtf(), buf.readUtf(), buf.readUtf(8192), buf.readVarLong(),
                            ItemStack.OPTIONAL_LIST_STREAM_CODEC.decode(buf), buf.readBoolean(), buf.readBoolean(), buf.readUUID(), buf.readBoolean(),
                            buf.readBoolean(), null, ""));
                    if (buf.readBoolean()) {
                        MailSnapshot.Message last = ms.remove(ms.size() - 1);
                        ms.add(new Message(last.id(), last.from(), last.to(), last.subject(), last.body(), last.ageSeconds(), last.items(),
                                last.unread(), last.canDelete(), last.replyTo(), last.sent(), last.canTake(), buf.readBlockPos(), buf.readUtf()));
                    }
                }
                return new MailSnapshot(open, claim, owner, stone, member, rs, ms, buf.readVarInt(), buf.readVarLong(), buf.readVarLong(),
                        buf.readBoolean(), buf.readUtf());
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}

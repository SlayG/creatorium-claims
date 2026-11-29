package dev.curatorium.claims.client;

import dev.curatorium.claims.text.Msg;
import dev.curatorium.claims.net.MailAction;
import dev.curatorium.claims.net.MailSnapshot;
import dev.ithundxr.createnumismatics.content.backend.Coin;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * A claim's mailbox. Members get an inbox (read, take attachments, reply, delete) and a
 * Write tab; everyone else only gets the Write form.
 */
public class MailScreen extends Screen {
    private static final int W = 256, H = 256, ROWS = 8, ROW_H = 20;
    private static final int INBOX = 0, VIEW = 1, COMPOSE = 2;
    private static final int BG = 0xF0201C24, PANEL = 0xFF2C2733, HOVER = 0xFF3A3442, TEXT = 0xFFE8E2D0, DIM = 0xFF9A9282,
            GOLD = 0xFFE2B64A, BAD = 0xFFE06050, SLOT = 0xFF17141B, SLOT_EDGE = 0xFF5A4E36;

    private MailSnapshot data;
    private int mode;
    private int left, top, scroll, bodyScroll;
    private @Nullable UUID viewing;
    private String status = "";
    private long statusUntil;

    // Compose form (kept across widget rebuilds).
    private int toIndex;
    private String subject = "", body = "";
    private final List<Integer> attached = new ArrayList<>();

    public static void onSnapshot(MailSnapshot s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof MailScreen screen && screen.data.claimId().equals(s.claimId()) && !s.open()) screen.update(s);
        else if (s.open()) mc.setScreen(new MailScreen(s));
    }

    public MailScreen(MailSnapshot data) {
        super(Msg.component("ui.mail.screen"));
        this.data = data;
        this.mode = data.member() ? INBOX : COMPOSE;
    }

    private void update(MailSnapshot s) {
        data = s;
        if (!s.message().isEmpty()) {
            status = s.message();
            statusUntil = System.currentTimeMillis() + 6000;
        }
        if (s.sent()) {
            subject = "";
            body = "";
            attached.clear();
            toIndex = 0;
        }
        if (mode == VIEW && viewed() == null) mode = INBOX;
        toIndex = Math.min(toIndex, s.recipients().size());
        scroll = Math.max(0, Math.min(scroll, Math.max(0, s.messages().size() - ROWS)));
        rebuildWidgets();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void act(MailAction.Kind kind, UUID mail) {
        PacketDistributor.sendToServer(MailAction.simple(kind, data.claimId(), data.stone(), mail));
    }

    private @Nullable MailSnapshot.Message viewed() {
        if (viewing == null) return null;
        for (MailSnapshot.Message m : data.messages()) if (m.id().equals(viewing)) return m;
        return null;
    }

    private void open(MailSnapshot.Message m) {
        viewing = m.id();
        mode = VIEW;
        bodyScroll = 0;
        if (m.unread()) act(MailAction.Kind.READ, m.id());
        rebuildWidgets();
    }

    // ------------------------------------------------------------------ widgets

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        if (data.member()) {
            int unread = data.unread();
            Button inbox = addRenderableWidget(Button.builder(Component.literal(unread > 0 ? Msg.get("ui.mail.inbox_unread", "count", unread) : Msg.get("ui.mail.inbox")), b -> {
                mode = INBOX;
                rebuildWidgets();
            }).bounds(left + 6, top + 20, 121, 16).build());
            inbox.active = mode != INBOX;
            Button write = addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.mail.write")), b -> {
                mode = COMPOSE;
                rebuildWidgets();
            }).bounds(left + 129, top + 20, 121, 16).build());
            write.active = mode != COMPOSE;
        }
        switch (mode) {
            case VIEW -> initView();
            case COMPOSE -> initCompose();
            default -> {}
        }
    }

    private void initView() {
        MailSnapshot.Message m = viewed();
        if (m == null) return;
        int y = top + H - 22, x = left + 6;
        int bw = UiText.buttonWidth(font, Msg.get("ui.mail.back"), 58);
        addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.mail.back")), b -> { mode = INBOX; rebuildWidgets(); }).bounds(x, y, bw, 16).build());
        x += bw + 4;
        if (!m.items().isEmpty() && m.canTake()) {
            bw = UiText.buttonWidth(font, Msg.get("ui.mail.take_items"), 66);
            addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.mail.take_items")), b -> act(MailAction.Kind.TAKE, m.id())).bounds(x, y, bw, 16).build());
            x += bw + 4;
        }
        if (!m.replyTo().equals(MailAction.EVERYONE)) {
            bw = UiText.buttonWidth(font, Msg.get("ui.mail.reply"), 52);
            addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.mail.reply")), b -> reply(m)).bounds(x, y, bw, 16).build());
            x += bw + 4;
        }
        if (m.pos() != null) {
            net.minecraft.core.BlockPos p = m.pos();
            Button wp = addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.mail.waypoint")), b -> {
                boolean ok = ClientClaims.dioramaLoaded() && DioramaClaims.addTemporary(Msg.get("ui.mail.waypoint_name"), p, m.dimension());
                if (minecraft != null && minecraft.player != null) minecraft.player.displayClientMessage(Msg.chat(ok ? "ui.mail.waypoint_set" : "ui.mail.waypoint_failed",
                        "x", p.getX(), "y", p.getY(), "z", p.getZ()), false);
                b.active = !ok;
            }).bounds(x, y, UiText.buttonWidth(font, Msg.get("ui.mail.waypoint"), 62), 16).build());
            wp.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Msg.component(ClientClaims.dioramaLoaded() ? "ui.mail.waypoint_tip" : "ui.mail.waypoint_no_diorama")));
            wp.active = ClientClaims.dioramaLoaded();
        }
        int dw = UiText.buttonWidth(font, Msg.get("ui.mail.delete"), 52);
        Button del = addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.mail.delete")), b -> act(MailAction.Kind.DELETE, m.id()))
                .bounds(left + W - 6 - dw, y, dw, 16).build());
        del.active = m.canDelete() && (m.sent() || m.items().isEmpty());
        if (!m.items().isEmpty() && !m.sent()) del.setTooltip(net.minecraft.client.gui.components.Tooltip.create(Component.literal(Msg.get("ui.mail.take_first"))));
    }

    private void reply(MailSnapshot.Message m) {
        toIndex = 0;
        for (int i = 0; i < data.recipients().size(); i++) if (data.recipients().get(i).id().equals(m.replyTo())) toIndex = i + 1;
        String re = Msg.get("ui.mail.reply_prefix");
        String s = m.subject().startsWith(re) ? m.subject() : re + m.subject();
        subject = s.length() > MailAction.MAX_SUBJECT ? s.substring(0, MailAction.MAX_SUBJECT) : s;
        mode = COMPOSE;
        rebuildWidgets();
    }

    private String recipientLabel() {
        if (toIndex == 0) return Msg.get(data.member() ? "ui.mail.to_everyone" : "ui.mail.to_everyone_visitor");
        return Msg.get("ui.mail.to", "player", data.recipients().get(toIndex - 1).name());
    }

    private void initCompose() {
        int y0 = top + 40;
        // As wide as the longest label it can show, up to the Msg.get("ui.mail.attach") label beside it.
        int widest = UiText.buttonWidth(font, recipientLabel(), 120);
        for (var r : data.recipients()) widest = Math.max(widest, UiText.buttonWidth(font, Msg.get("ui.mail.to", "player", r.name()), 120));
        int rw = Math.min(widest, attachLabelX() - 4 - (left + 8));
        addRenderableWidget(Button.builder(Component.literal(recipientLabel()), b -> {
            toIndex = (toIndex + 1) % (data.recipients().size() + 1);
            b.setMessage(Component.literal(recipientLabel()));
        }).bounds(left + 8, y0, rw, 16).build());

        EditBox subj = new EditBox(font, left + 8, y0 + 22, W - 16, 16, Component.literal(Msg.get("ui.mail.subject")));
        subj.setMaxLength(MailAction.MAX_SUBJECT);
        subj.setHint(Component.literal(Msg.get("ui.mail.subject")).withStyle(ChatFormatting.DARK_GRAY));
        subj.setValue(subject);
        subj.setResponder(s -> subject = s);
        addRenderableWidget(subj);

        MultiLineEditBox text = new MultiLineEditBox(font, left + 8, y0 + 42, W - 16, 52,
                Msg.component("ui.mail.message_hint").withStyle(ChatFormatting.DARK_GRAY), Msg.component("ui.mail.message"));
        text.setCharacterLimit(data.maxLength());
        text.setValue(body);
        text.setValueListener(s -> body = s);
        addRenderableWidget(text);

        Button send = addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.mail.send")), b -> {
            pruneAttached();
            MailAction.Kind k = MailAction.Kind.SEND;
            UUID to = toIndex == 0 ? MailAction.EVERYONE : data.recipients().get(toIndex - 1).id();
            PacketDistributor.sendToServer(new MailAction(k, data.claimId(), data.stone(), MailAction.EVERYONE, to, subject, body, List.copyOf(attached)));
        }).bounds(left + W - 6 - UiText.buttonWidth(font, Msg.get("ui.mail.send"), 60), top + H - 22, UiText.buttonWidth(font, Msg.get("ui.mail.send"), 60), 16).build());
        send.active = data.wallet() >= data.postage();
    }

    private int attachLabelX() {
        return left + W - 8 - 60 - font.width(Msg.get("ui.mail.attach")) - 4;
    }

    // ------------------------------------------------------------------ inventory picking (compose)

    private static final int GRID_W = 9 * 18;

    private int gridLeft() {
        return left + (W - GRID_W) / 2;
    }

    private int gridTop() {
        return top + 148;
    }

    /** Screen position of inventory slot {@code slot} (0-8 hotbar at the bottom, 9-35 above it like vanilla). */
    private int[] slotXY(int slot) {
        int col = slot % 9;
        int y = slot < 9 ? gridTop() + 3 * 18 + 4 : gridTop() + (slot / 9 - 1) * 18;
        return new int[] {gridLeft() + col * 18, y};
    }

    private int[] attachXY(int i) {
        return new int[] {left + W - 8 - (3 - i) * 20 + 2, top + 39};
    }

    private List<ItemStack> inventory() {
        var player = Minecraft.getInstance().player;
        return player == null ? List.of() : player.getInventory().items;
    }

    private void pruneAttached() {
        List<ItemStack> inv = inventory();
        attached.removeIf(i -> i < 0 || i >= inv.size() || inv.get(i).isEmpty());
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (super.mouseClicked(mx, my, button)) return true;
        if (mode == INBOX) {
            int listTop = top + 42;
            for (int i = 0; i < ROWS; i++) {
                int idx = i + scroll;
                if (idx >= data.messages().size()) break;
                if (inside(mx, my, left + 6, listTop + i * ROW_H, W - 12, ROW_H)) { open(data.messages().get(idx)); return true; }
            }
        } else if (mode == COMPOSE) {
            pruneAttached();
            for (int i = 0; i < attached.size(); i++) {
                int[] p = attachXY(i);
                if (inside(mx, my, p[0], p[1], 18, 18)) { attached.remove(i); return true; }
            }
            List<ItemStack> inv = inventory();
            for (int slot = 0; slot < Math.min(36, inv.size()); slot++) {
                int[] p = slotXY(slot);
                if (!inside(mx, my, p[0], p[1], 18, 18)) continue;
                if (attached.contains(slot)) attached.remove(Integer.valueOf(slot));
                else if (!inv.get(slot).isEmpty() && attached.size() < 3) attached.add(slot);
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        if (mode == INBOX) {
            scroll = Math.max(0, Math.min(scroll - (int) Math.signum(dy), Math.max(0, data.messages().size() - ROWS)));
            return true;
        }
        if (mode == VIEW) {
            bodyScroll = Math.max(0, bodyScroll - (int) Math.signum(dy));
            return true;
        }
        return super.mouseScrolled(mx, my, dx, dy);
    }

    // ------------------------------------------------------------------ rendering

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        super.renderBackground(g, mx, my, pt);
        g.fill(left, top, left + W, top + H, BG);
        g.renderOutline(left, top, W, H, 0xFF5A4E36);
        if (mode == INBOX) g.fill(left + 6, top + 41, left + W - 6, top + 43 + ROWS * ROW_H, PANEL);
        if (mode == VIEW) g.fill(left + 6, top + 68, left + W - 6, top + 186, PANEL);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        super.render(g, mx, my, pt);
        UiText.line(g, font, Msg.get("ui.mail.title", "owner", data.ownerName()), left + 8, top + 7, W - 16, GOLD);
        if (!data.member()) {
            UiText.wrap(g, font, Msg.get("ui.mail.visitor_hint"), left + 8, top + 22, W - 16, DIM, 2);
        }
        switch (mode) {
            case INBOX -> renderInbox(g, mx, my);
            case VIEW -> renderView(g, mx, my);
            case COMPOSE -> renderCompose(g, mx, my);
            default -> {}
        }
        if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
            // Compose has the inventory grid low down, so its status line sits beside the Send button.
            int sy = mode == COMPOSE ? top + H - 29 : top + H - 36;
            UiText.line(g, font, status, left + 8, sy, mode == COMPOSE ? W - 80 : W - 16, GOLD);
        }
    }

    /** The mailbox sends "Everyone" for messages to the whole claim; show it in the server's wording. */
    private static String shownName(String to) {
        return "Everyone".equals(to) ? Msg.get("ui.mail.everyone") : to;
    }

    private static String age(long s) {
        if (s < 60) return Msg.get("ui.mail.age.now");
        if (s < 3600) return Msg.get("ui.mail.age.minutes", "minutes", s / 60);
        if (s < 86400) return Msg.get("ui.mail.age.hours", "hours", s / 3600);
        return Msg.get("ui.mail.age.days", "days", s / 86400);
    }

    private void renderInbox(GuiGraphics g, int mx, int my) {
        int listTop = top + 42;
        if (data.messages().isEmpty()) {
            g.drawString(font, Msg.get("ui.mail.none"), left + 10, listTop + 6, DIM, false);
            return;
        }
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.messages().size()) break;
            MailSnapshot.Message m = data.messages().get(idx);
            int y = listTop + i * ROW_H;
            if (inside(mx, my, left + 6, y, W - 12, ROW_H)) g.fill(left + 6, y, left + W - 6, y + ROW_H, HOVER);
            if (m.unread()) g.fill(left + 9, y + 4, left + 13, y + 8, GOLD);
            String who = m.sent() ? Msg.get("ui.mail.sent_to", "player", shownName(m.to()))
                    : m.to().equals("Everyone") ? Msg.get("ui.mail.from_to_everyone", "player", m.from()) : m.from();
            String a = age(m.ageSeconds());
            int ax = left + W - 10 - font.width(a);
            UiText.line(g, font, who, left + 17, y + 2, ax - 6 - (left + 17), m.unread() ? GOLD : TEXT);
            g.drawString(font, a, ax, y + 2, DIM, false);
            int iconsW = m.items().size() * 12;
            UiText.line(g, font, m.subject(), left + 17, y + 11, left + W - 10 - iconsW - 4 - (left + 17), DIM);
            for (int k = 0; k < m.items().size(); k++) smallItem(g, m.items().get(k), left + W - 10 - iconsW + k * 12, y + 8);
        }
        if (data.messages().size() > ROWS) {
            g.drawString(font, Msg.get("ui.mail.page", "first", scroll + 1, "last", Math.min(data.messages().size(), scroll + ROWS), "count", data.messages().size()),
                    left + 8, top + H - 20, DIM, false);
        }
    }

    private void renderView(GuiGraphics g, int mx, int my) {
        MailSnapshot.Message m = viewed();
        if (m == null) return;
        int x = left + 10, y = top + 42;
        String a = age(m.ageSeconds());
        int ax = left + W - 10 - font.width(a);
        UiText.line(g, font, Msg.get("ui.mail.from_to", "from", m.from(), "to", shownName(m.to())), x, y, ax - 6 - x, TEXT);
        g.drawString(font, a, ax, y, DIM, false);
        UiText.line(g, font, m.subject(), x, y + 13, W - 20, GOLD);

        List<FormattedCharSequence> lines = font.split(Component.literal(m.body()), W - 20);
        int visible = 11;
        bodyScroll = Math.min(bodyScroll, Math.max(0, lines.size() - visible));
        for (int i = 0; i < visible && i + bodyScroll < lines.size(); i++) {
            g.drawString(font, lines.get(i + bodyScroll), x, top + 72 + i * 10, TEXT, false);
        }
        if (lines.size() > visible) g.drawString(font, "↕", left + W - 14, top + 174, DIM, false);

        String att = m.items().isEmpty() ? Msg.get("ui.mail.no_attachments") : Msg.get("ui.mail.attachments");
        g.drawString(font, att, x, top + 196, DIM, false);
        int itemsX = Math.max(left + 90, x + font.width(att) + 6);
        for (int i = 0; i < m.items().size(); i++) {
            int sx = itemsX + i * 20, sy = top + 191;
            slotBox(g, sx, sy);
            g.renderItem(m.items().get(i), sx + 1, sy + 1);
            g.renderItemDecorations(font, m.items().get(i), sx + 1, sy + 1);
            if (inside(mx, my, sx, sy, 18, 18)) g.renderTooltip(font, m.items().get(i), mx, my);
        }
    }

    private void renderCompose(GuiGraphics g, int mx, int my) {
        pruneAttached();
        List<ItemStack> inv = inventory();
        g.drawString(font, Msg.get("ui.mail.attach"), attachLabelX(), top + 44, DIM, false);
        ItemStack hover = ItemStack.EMPTY;
        for (int i = 0; i < 3; i++) {
            int[] p = attachXY(i);
            slotBox(g, p[0], p[1]);
            if (i < attached.size()) {
                ItemStack s = inv.get(attached.get(i));
                g.renderItem(s, p[0] + 1, p[1] + 1);
                g.renderItemDecorations(font, s, p[0] + 1, p[1] + 1);
                if (inside(mx, my, p[0], p[1], 18, 18)) hover = s;
            }
        }
        UiText.line(g, font, Msg.get("ui.mail.attach_hint"), left + 8, top + 137, W - 16, DIM);
        for (int slot = 0; slot < Math.min(36, inv.size()); slot++) {
            int[] p = slotXY(slot);
            slotBox(g, p[0], p[1]);
            ItemStack s = inv.get(slot);
            if (s.isEmpty()) continue;
            g.renderItem(s, p[0] + 1, p[1] + 1);
            g.renderItemDecorations(font, s, p[0] + 1, p[1] + 1);
            if (attached.contains(slot)) g.fill(p[0] + 1, p[1] + 1, p[0] + 17, p[1] + 17, 0xA0101010);
            if (inside(mx, my, p[0], p[1], 18, 18)) hover = s;
        }
        int bodyLeft = data.maxLength() - body.length();
        String left_ = Msg.get("ui.mail.chars_left", "count", bodyLeft);
        g.drawString(font, left_, left + 8, top + H - 18, bodyLeft < 20 ? BAD : DIM, false);
        if (data.postage() > 0) {
            int px = Math.max(left + 110, left + 8 + font.width(left_) + 10);
            g.drawString(font, Msg.get("ui.mail.postage"), px, top + H - 18, DIM, false);
            renderPrice(g, px + font.width(Msg.get("ui.mail.postage")) + 6, top + H - 22, data.postage());
        }
        if (!hover.isEmpty()) g.renderTooltip(font, hover, mx, my);
    }

    private static void slotBox(GuiGraphics g, int x, int y) {
        g.fill(x, y, x + 18, y + 18, SLOT_EDGE);
        g.fill(x + 1, y + 1, x + 17, y + 17, SLOT);
    }

    private void smallItem(GuiGraphics g, ItemStack s, int x, int y) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(0.75F, 0.75F, 1F);
        g.renderItem(s, 0, 0);
        g.pose().popPose();
    }

    private void renderPrice(GuiGraphics g, int x, int y, long spurs) {
        int amount = (int) Math.min(Integer.MAX_VALUE, spurs);
        for (Map.Entry<Coin, Integer> e : Coin.getCoinsFromSpurAmount(amount)) {
            if (e.getValue() <= 0) continue;
            ItemStack icon = e.getKey().asStack(1);
            g.pose().pushPose();
            g.pose().translate(x, y, 0);
            g.pose().scale(0.75F, 0.75F, 1F);
            g.renderItem(icon, 0, 0);
            g.renderItemDecorations(font, icon, 0, 0, String.valueOf(e.getValue()));
            g.pose().popPose();
            x += 14;
        }
    }
}

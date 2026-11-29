package dev.curatorium.claims.client;

import dev.curatorium.claims.text.Msg;
import dev.curatorium.claims.net.ClaimAction;
import dev.curatorium.claims.net.ClaimSnapshot;
import dev.ithundxr.createnumismatics.content.backend.Coin;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Claim management for owners and managers. Three tabs:
 * Members (add/remove, promote to manager with confirmation), Stones (expand each stone's
 * radius separately), Settings (fire spread, enderman griefing).
 */
public class ClaimScreen extends Screen {
    private static final int W = 248, H = 256, ROWS = 8, ROW_H = 15;
    private static final int TAB_MEMBERS = 0, TAB_STONES = 1, TAB_SETTINGS = 2;
    private static final int BG = 0xF0201C24, PANEL = 0xFF2C2733, ROW_FOCUS = 0xFF4A4030, TEXT = 0xFFE8E2D0, DIM = 0xFF9A9282,
            GOLD = 0xFFE2B64A, MANAGER = 0xFF7FC8FF, GOOD = 0xFF8BD17C, BAD = 0xFFE06050;

    private ClaimSnapshot data;
    /** The stone this screen was opened from (the mailbox is reached through it). */
    private final net.minecraft.core.BlockPos openedAt;
    private int tab = TAB_MEMBERS;
    private int left, top, scroll;
    private EditBox nameBox;
    private String nameText = "";
    private Button addButton;
    private String status = "";
    private long statusUntil;

    public static void onSnapshot(ClaimSnapshot s) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen instanceof ClaimScreen screen) screen.update(s);
        else if (s.open()) mc.setScreen(new ClaimScreen(s));
    }

    public ClaimScreen(ClaimSnapshot data) {
        super(Component.translatable("screen.creatorium_claims.title"));
        this.data = data;
        this.openedAt = data.focusedStone();
        if (data.viewer() == ClaimSnapshot.MEMBER) tab = TAB_STONES;
        // Open on the Stones tab scrolled to the stone that was clicked.
        for (int i = 0; i < data.stones().size(); i++) {
            if (data.stones().get(i).pos().equals(data.focusedStone())) scroll = Math.max(0, i - ROWS / 2);
        }
    }

    private void update(ClaimSnapshot s) {
        data = s;
        if (!s.message().isEmpty()) {
            status = s.message();
            statusUntil = System.currentTimeMillis() + 6000;
        }
        clampScroll();
        rebuildWidgets();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private int rowCount() {
        return tab == TAB_MEMBERS ? data.members().size() : tab == TAB_STONES ? data.stones().size() : 0;
    }

    private void clampScroll() {
        scroll = Math.max(0, Math.min(scroll, Math.max(0, rowCount() - ROWS)));
    }

    private void send(ClaimAction a) {
        PacketDistributor.sendToServer(a);
    }

    // ------------------------------------------------------------------ widgets

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        String[] tabs = {Msg.get("ui.claim.tab.members"), Msg.get("ui.claim.tab.stones"), Msg.get("ui.claim.tab.settings")};
        for (int i = 0; i < 3; i++) {
            final int t = i;
            Button b = addRenderableWidget(Button.builder(Component.literal(tabs[i]), x -> {
                tab = t;
                scroll = 0;
                rebuildWidgets();
            }).bounds(left + 6 + i * 79, top + 20, 78, 16).build());
            b.active = i != tab;
        }
        int listTop = top + 60;
        switch (tab) {
            case TAB_MEMBERS -> initMembers(listTop);
            case TAB_STONES -> initStones(listTop);
            case TAB_SETTINGS -> initSettings();
            default -> {}
        }
        String mail = mailLabel();
        int mw = UiText.buttonWidth(font, mail, 56);
        addRenderableWidget(Button.builder(Component.literal(mail), b -> PacketDistributor.sendToServer(
                dev.curatorium.claims.net.MailAction.simple(dev.curatorium.claims.net.MailAction.Kind.OPEN_INBOX, data.claimId(),
                        openedAt, dev.curatorium.claims.net.MailAction.EVERYONE)))
                .bounds(left + W - 6 - mw, top + 3, mw, 14).build());
        int sw = UiText.buttonWidth(font, Msg.get("ui.claim.show_border"), 78);
        addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.claim.show_border")),
                b -> send(ClaimAction.of(ClaimAction.Kind.SHOW_BORDER, data.claimId()))).bounds(left + W - 6 - sw, top + H - 22, sw, 16).build());
    }

    private String mailLabel() {
        return data.unreadMail() > 0 ? Msg.get("ui.claim.mail_unread", "count", data.unreadMail()) : Msg.get("ui.claim.mail");
    }

    // Row buttons sit at the right edge, sized to their labels; text in the row stops before them.
    private int removeWidth() {
        return UiText.buttonWidth(font, 52, Msg.get("ui.claim.remove"));
    }

    private int roleWidth() {
        return UiText.buttonWidth(font, 52, Msg.get("ui.claim.promote"), Msg.get("ui.claim.demote"));
    }

    /** Where the buttons of a member row start (the name must end before it). */
    private int memberButtonsX() {
        int removeX = left + W - 6 - removeWidth();
        return data.viewerIsOwnerOrAdmin() ? removeX - 2 - roleWidth() : removeX;
    }

    private int stoneButtonWidth() {
        return UiText.buttonWidth(font, 52, Msg.get("ui.claim.repair"), Msg.get("ui.claim.expand"), Msg.get("ui.claim.max"));
    }

    /** The settings tab's buttons: one width that fits every label they can show. */
    private int settingsButtonWidth() {
        return UiText.buttonWidth(font, 78, Msg.get("ui.claim.protected"), Msg.get("ui.claim.unprotected"), Msg.get("ui.claim.allowed"), Msg.get("ui.claim.blocked"), Msg.get("ui.claim.anyone"), Msg.get("ui.claim.members_only"), Msg.get("ui.claim.change"), Msg.get("ui.claim.transfer_button"));
    }

    private void initMembers(int listTop) {
        if (!data.viewerCanManage()) return; // regular members only see the list
        int aw = UiText.buttonWidth(font, Msg.get("ui.claim.add_member"), 58);
        nameBox = new EditBox(font, left + 8, top + 40, W - 6 - aw - 4 - 8, 16, Component.literal(Msg.get("ui.claim.player_name")));
        nameBox.setMaxLength(16);
        nameBox.setHint(Component.literal(Msg.get("ui.claim.player_name")).withStyle(ChatFormatting.DARK_GRAY));
        nameBox.setValue(nameText);
        nameBox.setResponder(s -> nameText = s);
        addRenderableWidget(nameBox);
        addButton = addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.claim.add_member")), b -> {
            String n = nameText.trim();
            if (n.isEmpty()) return;
            send(new ClaimAction(ClaimAction.Kind.ADD_MEMBER, data.claimId(), n, data.claimId(), net.minecraft.core.BlockPos.ZERO));
            nameText = "";
            nameBox.setValue("");
        }).bounds(left + W - 6 - aw, top + 40, aw, 16).build());

        boolean owner = data.viewerIsOwnerOrAdmin();
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.members().size()) break;
            ClaimSnapshot.Member mem = data.members().get(idx);
            int y = listTop + i * ROW_H + 1;
            if (owner) {
                int rx = memberButtonsX();
                if (mem.manager()) {
                    addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.claim.demote")),
                            b -> send(ClaimAction.member(ClaimAction.Kind.DEMOTE, data.claimId(), mem.id()))).bounds(rx, y, roleWidth(), 13).build());
                } else {
                    addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.claim.promote")), b -> confirmPromote(mem))
                            .bounds(rx, y, roleWidth(), 13).build());
                }
            }
            Button remove = addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.claim.remove")),
                    b -> send(ClaimAction.member(ClaimAction.Kind.REMOVE_MEMBER, data.claimId(), mem.id())))
                    .bounds(left + W - 6 - removeWidth(), y, removeWidth(), 13).build());
            remove.active = owner || !mem.manager();
        }
    }

    /** Promotion hands over real power, so ask first. */
    private void confirmPromote(ClaimSnapshot.Member mem) {
        Minecraft mc = Minecraft.getInstance();
        Screen back = this;
        mc.setScreen(new ConfirmScreen(yes -> {
            if (yes) send(ClaimAction.member(ClaimAction.Kind.PROMOTE, data.claimId(), mem.id()));
            mc.setScreen(back);
        },
                Msg.component("ui.claim.promote.title", "member", mem.name()),
                Msg.component("ui.claim.promote.body"),
                Msg.component("ui.claim.promote.confirm"), Msg.component("ui.cancel")));
    }

    private void initStones(int listTop) {
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.stones().size()) break;
            ClaimSnapshot.Stone s = data.stones().get(idx);
            int y = listTop + i * ROW_H + 1;
            if (s.disabled()) {
                // Any member can pay to bring a sieged stone back.
                Button b = addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.claim.repair")),
                        x -> send(ClaimAction.stone(ClaimAction.Kind.REPAIR_STONE, data.claimId(), s.pos())))
                        .bounds(left + W - 6 - stoneButtonWidth(), y, stoneButtonWidth(), 13).build());
                b.active = data.wallet() >= s.repairCost();
            } else if (data.viewerCanManage()) {
                Button b = addRenderableWidget(Button.builder(Component.literal(s.canExpand() ? Msg.get("ui.claim.expand") : Msg.get("ui.claim.max")),
                        x -> send(ClaimAction.stone(ClaimAction.Kind.EXPAND_STONE, data.claimId(), s.pos())))
                        .bounds(left + W - 6 - stoneButtonWidth(), y, stoneButtonWidth(), 13).build());
                b.active = s.canExpand() && data.wallet() >= s.cost();
            }
        }
    }

    private static final int SET_Y0 = 46, SET_STEP = 26;

    private void initSettings() {
        if (!data.viewerCanManage()) return; // regular members can see settings but not change them
        int bw = settingsButtonWidth(), bx = left + W - 6 - bw;
        addRenderableWidget(Button.builder(Component.literal(data.protectPassives() ? Msg.get("ui.claim.protected") : Msg.get("ui.claim.unprotected")),
                b -> send(ClaimAction.of(ClaimAction.Kind.TOGGLE_PASSIVES, data.claimId()))).bounds(bx, top + SET_Y0, bw, 16).build());
        addRenderableWidget(Button.builder(Component.literal(data.fireSpread() ? Msg.get("ui.claim.allowed") : Msg.get("ui.claim.blocked")),
                b -> send(ClaimAction.of(ClaimAction.Kind.TOGGLE_FIRE, data.claimId()))).bounds(bx, top + SET_Y0 + SET_STEP, bw, 16).build());
        addRenderableWidget(Button.builder(Component.literal(data.endermanGriefing() ? Msg.get("ui.claim.allowed") : Msg.get("ui.claim.blocked")),
                b -> send(ClaimAction.of(ClaimAction.Kind.TOGGLE_ENDERMAN, data.claimId()))).bounds(bx, top + SET_Y0 + 2 * SET_STEP, bw, 16).build());
        addRenderableWidget(Button.builder(Component.literal(data.publicUse() ? Msg.get("ui.claim.anyone") : Msg.get("ui.claim.members_only")),
                b -> send(ClaimAction.of(ClaimAction.Kind.TOGGLE_USE, data.claimId()))).bounds(bx, top + SET_Y0 + 3 * SET_STEP, bw, 16).build());
        int y = top + SET_Y0 + 4 * SET_STEP;
        Button shorter = addRenderableWidget(Button.builder(Component.literal("-"),
                x -> send(ClaimAction.of(ClaimAction.Kind.BORDER_SHORTER, data.claimId()))).bounds(bx, y, 20, 16).build());
        Button longer = addRenderableWidget(Button.builder(Component.literal("+"),
                x -> send(ClaimAction.of(ClaimAction.Kind.BORDER_LONGER, data.claimId()))).bounds(left + W - 26, y, 20, 16).build());
        shorter.active = data.borderSeconds() > 1;
        longer.active = data.borderSeconds() < data.maxBorderSeconds();
        addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.claim.change")),
                b -> send(ClaimAction.of(ClaimAction.Kind.CYCLE_COLOR, data.claimId()))).bounds(bx, top + SET_Y0 + 5 * SET_STEP, bw, 16).build());
        if (data.viewerIsOwnerOrAdmin()) {
            Button t = addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.claim.transfer_button")),
                    b -> Minecraft.getInstance().setScreen(new TransferScreen(this))).bounds(bx, top + SET_Y0 + 6 * SET_STEP, bw, 16).build());
            t.active = !data.members().isEmpty();
        }
    }

    /** Picks the member to hand the claim to, then asks for confirmation. */
    private final class TransferScreen extends Screen {
        private static final int PER_PAGE = 8;
        private final Screen back;
        private int page;

        TransferScreen(Screen back) {
            super(Component.literal(Msg.get("ui.claim.transfer.screen")));
            this.back = back;
        }

        @Override
        protected void init() {
            int x = width / 2 - 80, y = height / 2 - 70;
            List<ClaimSnapshot.Member> ms = data.members();
            for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < ms.size(); i++) {
                ClaimSnapshot.Member mem = ms.get(page * PER_PAGE + i);
                addRenderableWidget(Button.builder(Component.literal(mem.manager() ? Msg.get("ui.claim.transfer.member_manager", "member", mem.name()) : mem.name()), b -> confirm(mem))
                        .bounds(x, y + 16 + i * 18, 160, 16).build());
            }
            int by = y + 16 + PER_PAGE * 18 + 4;
            Button prev = addRenderableWidget(Button.builder(Component.literal("<"), b -> { page--; rebuildWidgets(); }).bounds(x, by, 20, 16).build());
            prev.active = page > 0;
            Button next = addRenderableWidget(Button.builder(Component.literal(">"), b -> { page++; rebuildWidgets(); }).bounds(x + 140, by, 20, 16).build());
            next.active = (page + 1) * PER_PAGE < ms.size();
            addRenderableWidget(Button.builder(Component.literal(Msg.get("ui.cancel")), b -> Minecraft.getInstance().setScreen(back)).bounds(x + 30, by, 100, 16).build());
        }

        private void confirm(ClaimSnapshot.Member mem) {
            Minecraft mc = Minecraft.getInstance();
            mc.setScreen(new ConfirmScreen(yes -> {
                if (yes) send(ClaimAction.member(ClaimAction.Kind.TRANSFER, data.claimId(), mem.id()));
                mc.setScreen(back);
            },
                    Msg.component("ui.claim.transfer.title", "member", mem.name()),
                    Msg.component("ui.claim.transfer.body", "member", mem.name()),
                    Msg.component("ui.claim.transfer.confirm"), Msg.component("ui.cancel")));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            super.render(g, mx, my, pt);
            g.drawCenteredString(font, Msg.get("ui.claim.transfer.pick"), width / 2, height / 2 - 70, GOLD);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public void onClose() {
            Minecraft.getInstance().setScreen(back);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        int before = scroll;
        scroll -= (int) Math.signum(dy);
        clampScroll();
        if (scroll != before) rebuildWidgets();
        return true;
    }

    // ------------------------------------------------------------------ rendering

    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float pt) {
        super.renderBackground(g, mx, my, pt);
        g.fill(left, top, left + W, top + H, BG);
        g.renderOutline(left, top, W, H, 0xFF5A4E36);
        if (tab != TAB_SETTINGS) g.fill(left + 6, top + 59, left + W - 6, top + 61 + ROWS * ROW_H, PANEL);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        if (addButton != null && tab == TAB_MEMBERS) addButton.active = !nameText.trim().isEmpty();
        super.render(g, mx, my, pt);

        String role = switch (data.viewer()) {
            case ClaimSnapshot.OWNER -> "";
            case ClaimSnapshot.MANAGER -> Msg.get("ui.claim.role.manager");
            case ClaimSnapshot.MEMBER -> Msg.get("ui.claim.role.member");
            default -> Msg.get("ui.claim.role.admin");
        };
        int titleRoom = W - 6 - UiText.buttonWidth(font, mailLabel(), 56) - 4 - 8;
        UiText.line(g, font, Msg.get("ui.claim.title", "owner", data.ownerName(), "role", role), left + 8, top + 7, titleRoom, GOLD);

        int listTop = top + 60;
        switch (tab) {
            case TAB_MEMBERS -> renderMembers(g, listTop);
            case TAB_STONES -> renderStones(g, listTop);
            case TAB_SETTINGS -> renderSettings(g);
            default -> {}
        }

        g.drawString(font, Msg.get("ui.wallet"), left + 8, top + H - 18, DIM, false);
        renderPrice(g, left + 8 + font.width(Msg.get("ui.wallet")) + 6, top + H - 22, data.wallet());
        if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
            UiText.line(g, font, status, left + 8, top + H - 34, W - 16, GOLD);
        }
    }

    private void renderMembers(GuiGraphics g, int listTop) {
        if (data.members().isEmpty()) {
            UiText.wrap(g, font, Msg.get("ui.claim.no_members"), left + 10, listTop + 4, W - 20, DIM, 4);
            return;
        }
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.members().size()) break;
            ClaimSnapshot.Member mem = data.members().get(idx);
            int y = listTop + i * ROW_H;
            PlayerSkin skin = Minecraft.getInstance().getSkinManager().getInsecureSkin(new com.mojang.authlib.GameProfile(mem.id(), mem.name()));
            PlayerFaceRenderer.draw(g, skin, left + 10, y + 3, 8);
            // Members without buttons (viewed by a plain member) can use the whole row.
            int room = (data.viewerCanManage() ? memberButtonsX() : left + W - 6) - 4 - (left + 22);
            String name = UiText.fit(font, mem.name(), room);
            g.drawString(font, name, left + 22, y + 4, TEXT, false);
            int after = font.width(name) + 5;
            if (mem.manager() && after + font.width(Msg.get("ui.claim.manager")) <= room) g.drawString(font, Msg.get("ui.claim.manager"), left + 22 + after, y + 4, MANAGER, false);
        }
    }

    private void renderStones(GuiGraphics g, int listTop) {
        UiText.line(g, font, Msg.get("ui.claim.stones_header", "count", data.stones().size(), "max", data.maxStones()), left + 8, top + 44, W - 16, DIM);
        int end = left + W - 6 - stoneButtonWidth() - 4;
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.stones().size()) break;
            ClaimSnapshot.Stone s = data.stones().get(idx);
            int y = listTop + i * ROW_H;
            if (s.pos().equals(data.focusedStone())) g.fill(left + 6, y, left + W - 6, y + ROW_H, ROW_FOCUS);
            // Columns follow each other by measured width, so wide fonts push rather than overlap.
            int x = left + 10;
            x = cell(g, s.pos().getX() + ", " + s.pos().getZ(), x, y, 62, end, s.disabled() ? BAD : TEXT);
            x = cell(g, Msg.get("ui.claim.radius_short", "radius", s.radius()), x, y, 24, end, s.disabled() ? DIM : GOLD);
            if (s.disabled()) {
                x = cell(g, Msg.get("ui.claim.disabled"), x, y, 50, end, BAD);
                if (x + 14 <= end) renderPrice(g, x, y + 1, s.repairCost());
            } else {
                x = cell(g, s.hits() > 0 ? s.hits() + "/" + data.hitsToDisable() : "", x, y, 24, end, BAD);
                if (s.canExpand() && data.viewerCanManage()) {
                    x = cell(g, "\u2192" + s.nextRadius(), x, y, 26, end, DIM);
                    if (x + 14 <= end) renderPrice(g, x, y + 1, s.cost());
                }
            }
        }
    }

    private void renderSettings(GuiGraphics g) {
        settingRow(g, 0, Msg.get("ui.claim.setting.passives"), Msg.get("ui.claim.setting.passives.desc"), data.protectPassives() ? Msg.get("ui.claim.safe") : Msg.get("ui.claim.open"), data.protectPassives());
        settingRow(g, 1, Msg.get("ui.claim.setting.fire"), Msg.get("ui.claim.setting.fire.desc"), data.fireSpread() ? Msg.get("ui.claim.on") : Msg.get("ui.claim.off"), !data.fireSpread());
        settingRow(g, 2, Msg.get("ui.claim.setting.enderman"), Msg.get("ui.claim.setting.enderman.desc"), data.endermanGriefing() ? Msg.get("ui.claim.on") : Msg.get("ui.claim.off"), !data.endermanGriefing());
        settingRow(g, 3, Msg.get("ui.claim.setting.use"), Msg.get("ui.claim.setting.use.desc"), data.publicUse() ? Msg.get("ui.claim.anyone") : Msg.get("ui.claim.members_only"), !data.publicUse());
        int bx = left + W - 6 - settingsButtonWidth(), room = bx - 4 - (left + 10);
        int y = top + SET_Y0 + 4 * SET_STEP;
        UiText.line(g, font, Msg.get("ui.claim.setting.border"), left + 10, y, room, TEXT);
        UiText.line(g, font, Msg.get("ui.claim.setting.border.desc"), left + 10, y + 11, room, DIM);
        g.drawCenteredString(font, Msg.get("ui.claim.border_seconds", "seconds", data.borderSeconds()), (bx + 20 + left + W - 26) / 2, y + 4, GOLD);
        int cy = top + SET_Y0 + 5 * SET_STEP;
        int swatch = data.color() < 0 ? font.width(Msg.get("ui.claim.auto")) + 6 : 22;
        UiText.line(g, font, Msg.get("ui.claim.setting.colour"), left + 10, cy, room - swatch, TEXT);
        UiText.line(g, font, Msg.get("ui.claim.setting.colour.desc"), left + 10, cy + 11, room - swatch, DIM);
        if (data.color() < 0) {
            g.drawString(font, Msg.get("ui.claim.auto"), bx - font.width(Msg.get("ui.claim.auto")) - 6, cy + 4, DIM, false);
        } else {
            int sx = bx - 22;
            g.fill(sx, cy + 2, sx + 16, cy + 14, 0xFF000000);
            g.fill(sx + 1, cy + 3, sx + 15, cy + 13, 0xFF000000 | data.color());
        }
        if (data.viewerIsOwnerOrAdmin()) {
            int ty = top + SET_Y0 + 6 * SET_STEP;
            UiText.line(g, font, Msg.get("ui.claim.setting.ownership"), left + 10, ty, room, TEXT);
            UiText.line(g, font, Msg.get("ui.claim.setting.ownership.desc"), left + 10, ty + 11, room, DIM);
        }
    }

    /** Draws one column of a stone row: at least {@code minW} wide, never past {@code end}. Returns the next column's x. */
    private int cell(GuiGraphics g, String text, int x, int y, int minW, int end, int color) {
        if (x >= end) return x;
        String t = UiText.fit(font, text, end - x);
        g.drawString(font, t, x, y + 4, color, false);
        return x + Math.max(minW, font.width(t) + 6);
    }

    /** One labelled setting; {@code safe} colours the state green (protected) or red (open). */
    private void settingRow(GuiGraphics g, int row, String title, String desc, String state, boolean safe) {
        int y = top + SET_Y0 + row * SET_STEP;
        int bx = left + W - 6 - settingsButtonWidth(), stateX = bx - font.width(state) - 6;
        UiText.line(g, font, title, left + 10, y, stateX - 4 - (left + 10), TEXT);
        UiText.line(g, font, desc, left + 10, y + 11, bx - 4 - (left + 10), DIM);
        g.drawString(font, state, stateX, y, safe ? GOOD : BAD, false);
    }

    /** Coin icons with counts, largest coin first, scaled to fit a row. */
    private void renderPrice(GuiGraphics g, int x, int y, long spurs) {
        if (spurs <= 0) { g.drawString(font, "0", x, y + 4, TEXT, false); return; }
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

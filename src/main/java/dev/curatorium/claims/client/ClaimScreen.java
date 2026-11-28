package dev.curatorium.claims.client;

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
        String[] tabs = {"Members", "Stones", "Settings"};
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
        String mail = data.unreadMail() > 0 ? "Mail (" + data.unreadMail() + ")" : "Mail";
        addRenderableWidget(Button.builder(Component.literal(mail), b -> PacketDistributor.sendToServer(
                dev.curatorium.claims.net.MailAction.simple(dev.curatorium.claims.net.MailAction.Kind.OPEN_INBOX, data.claimId(),
                        openedAt, dev.curatorium.claims.net.MailAction.EVERYONE)))
                .bounds(left + W - 62, top + 3, 56, 14).build());
        addRenderableWidget(Button.builder(Component.literal("Show border"),
                b -> send(ClaimAction.of(ClaimAction.Kind.SHOW_BORDER, data.claimId()))).bounds(left + W - 84, top + H - 22, 78, 16).build());
    }

    private void initMembers(int listTop) {
        if (!data.viewerCanManage()) return; // regular members only see the list
        nameBox = new EditBox(font, left + 8, top + 40, 172, 16, Component.literal("Player name"));
        nameBox.setMaxLength(16);
        nameBox.setHint(Component.literal("Player name").withStyle(ChatFormatting.DARK_GRAY));
        nameBox.setValue(nameText);
        nameBox.setResponder(s -> nameText = s);
        addRenderableWidget(nameBox);
        addButton = addRenderableWidget(Button.builder(Component.literal("Add member"), b -> {
            String n = nameText.trim();
            if (n.isEmpty()) return;
            send(new ClaimAction(ClaimAction.Kind.ADD_MEMBER, data.claimId(), n, data.claimId(), net.minecraft.core.BlockPos.ZERO));
            nameText = "";
            nameBox.setValue("");
        }).bounds(left + 184, top + 40, 58, 16).build());

        boolean owner = data.viewerIsOwnerOrAdmin();
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.members().size()) break;
            ClaimSnapshot.Member mem = data.members().get(idx);
            int y = listTop + i * ROW_H + 1;
            if (owner) {
                if (mem.manager()) {
                    addRenderableWidget(Button.builder(Component.literal("Demote"),
                            b -> send(ClaimAction.member(ClaimAction.Kind.DEMOTE, data.claimId(), mem.id()))).bounds(left + W - 112, y, 52, 13).build());
                } else {
                    addRenderableWidget(Button.builder(Component.literal("Promote"), b -> confirmPromote(mem))
                            .bounds(left + W - 112, y, 52, 13).build());
                }
            }
            Button remove = addRenderableWidget(Button.builder(Component.literal("Remove"),
                    b -> send(ClaimAction.member(ClaimAction.Kind.REMOVE_MEMBER, data.claimId(), mem.id()))).bounds(left + W - 58, y, 52, 13).build());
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
                Component.literal("Make " + mem.name() + " a manager?"),
                Component.literal("Managers can add and remove members, place new Claim Stones into this claim, "
                        + "spend their coins expanding stones, and change the claim's settings. "
                        + "Only you can change roles, remove managers or break Claim Stones."),
                Component.literal("Make manager"), Component.literal("Cancel")));
    }

    private void initStones(int listTop) {
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.stones().size()) break;
            ClaimSnapshot.Stone s = data.stones().get(idx);
            int y = listTop + i * ROW_H + 1;
            if (s.disabled()) {
                // Any member can pay to bring a sieged stone back.
                Button b = addRenderableWidget(Button.builder(Component.literal("Repair"),
                        x -> send(ClaimAction.stone(ClaimAction.Kind.REPAIR_STONE, data.claimId(), s.pos()))).bounds(left + W - 58, y, 52, 13).build());
                b.active = data.wallet() >= s.repairCost();
            } else if (data.viewerCanManage()) {
                Button b = addRenderableWidget(Button.builder(Component.literal(s.canExpand() ? "Expand" : "Max"),
                        x -> send(ClaimAction.stone(ClaimAction.Kind.EXPAND_STONE, data.claimId(), s.pos()))).bounds(left + W - 58, y, 52, 13).build());
                b.active = s.canExpand() && data.wallet() >= s.cost();
            }
        }
    }

    private static final int SET_Y0 = 46, SET_STEP = 26;

    private void initSettings() {
        if (!data.viewerCanManage()) return; // regular members can see settings but not change them
        int bx = left + W - 84;
        addRenderableWidget(Button.builder(Component.literal(data.protectPassives() ? "Protected" : "Unprotected"),
                b -> send(ClaimAction.of(ClaimAction.Kind.TOGGLE_PASSIVES, data.claimId()))).bounds(bx, top + SET_Y0, 78, 16).build());
        addRenderableWidget(Button.builder(Component.literal(data.fireSpread() ? "Allowed" : "Blocked"),
                b -> send(ClaimAction.of(ClaimAction.Kind.TOGGLE_FIRE, data.claimId()))).bounds(bx, top + SET_Y0 + SET_STEP, 78, 16).build());
        addRenderableWidget(Button.builder(Component.literal(data.endermanGriefing() ? "Allowed" : "Blocked"),
                b -> send(ClaimAction.of(ClaimAction.Kind.TOGGLE_ENDERMAN, data.claimId()))).bounds(bx, top + SET_Y0 + 2 * SET_STEP, 78, 16).build());
        addRenderableWidget(Button.builder(Component.literal(data.publicUse() ? "Anyone" : "Members"),
                b -> send(ClaimAction.of(ClaimAction.Kind.TOGGLE_USE, data.claimId()))).bounds(bx, top + SET_Y0 + 3 * SET_STEP, 78, 16).build());
        int y = top + SET_Y0 + 4 * SET_STEP;
        Button shorter = addRenderableWidget(Button.builder(Component.literal("-"),
                x -> send(ClaimAction.of(ClaimAction.Kind.BORDER_SHORTER, data.claimId()))).bounds(bx, y, 20, 16).build());
        Button longer = addRenderableWidget(Button.builder(Component.literal("+"),
                x -> send(ClaimAction.of(ClaimAction.Kind.BORDER_LONGER, data.claimId()))).bounds(left + W - 26, y, 20, 16).build());
        shorter.active = data.borderSeconds() > 1;
        longer.active = data.borderSeconds() < data.maxBorderSeconds();
        addRenderableWidget(Button.builder(Component.literal("Change"),
                b -> send(ClaimAction.of(ClaimAction.Kind.CYCLE_COLOR, data.claimId()))).bounds(bx, top + SET_Y0 + 5 * SET_STEP, 78, 16).build());
        if (data.viewerIsOwnerOrAdmin()) {
            Button t = addRenderableWidget(Button.builder(Component.literal("Transfer..."),
                    b -> Minecraft.getInstance().setScreen(new TransferScreen(this))).bounds(bx, top + SET_Y0 + 6 * SET_STEP, 78, 16).build());
            t.active = !data.members().isEmpty();
        }
    }

    /** Picks the member to hand the claim to, then asks for confirmation. */
    private final class TransferScreen extends Screen {
        private static final int PER_PAGE = 8;
        private final Screen back;
        private int page;

        TransferScreen(Screen back) {
            super(Component.literal("Transfer ownership"));
            this.back = back;
        }

        @Override
        protected void init() {
            int x = width / 2 - 80, y = height / 2 - 70;
            List<ClaimSnapshot.Member> ms = data.members();
            for (int i = 0; i < PER_PAGE && page * PER_PAGE + i < ms.size(); i++) {
                ClaimSnapshot.Member mem = ms.get(page * PER_PAGE + i);
                addRenderableWidget(Button.builder(Component.literal(mem.name() + (mem.manager() ? " (manager)" : "")), b -> confirm(mem))
                        .bounds(x, y + 16 + i * 18, 160, 16).build());
            }
            int by = y + 16 + PER_PAGE * 18 + 4;
            Button prev = addRenderableWidget(Button.builder(Component.literal("<"), b -> { page--; rebuildWidgets(); }).bounds(x, by, 20, 16).build());
            prev.active = page > 0;
            Button next = addRenderableWidget(Button.builder(Component.literal(">"), b -> { page++; rebuildWidgets(); }).bounds(x + 140, by, 20, 16).build());
            next.active = (page + 1) * PER_PAGE < ms.size();
            addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> Minecraft.getInstance().setScreen(back)).bounds(x + 30, by, 100, 16).build());
        }

        private void confirm(ClaimSnapshot.Member mem) {
            Minecraft mc = Minecraft.getInstance();
            mc.setScreen(new ConfirmScreen(yes -> {
                if (yes) send(ClaimAction.member(ClaimAction.Kind.TRANSFER, data.claimId(), mem.id()));
                mc.setScreen(back);
            },
                    Component.literal("Give this claim to " + mem.name() + "?"),
                    Component.literal(mem.name() + " becomes the owner, with full control: roles, members, settings and breaking "
                            + "Claim Stones. You stay on as a manager. Only they can give it back."),
                    Component.literal("Transfer"), Component.literal("Cancel")));
        }

        @Override
        public void render(GuiGraphics g, int mx, int my, float pt) {
            super.render(g, mx, my, pt);
            g.drawCenteredString(font, "Hand the claim to which member?", width / 2, height / 2 - 70, GOLD);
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
            case ClaimSnapshot.MANAGER -> "  (you: manager)";
            case ClaimSnapshot.MEMBER -> "  (you: member)";
            default -> "  (admin)";
        };
        g.drawString(font, data.ownerName() + "'s claim" + role, left + 8, top + 7, GOLD, false);

        int listTop = top + 60;
        switch (tab) {
            case TAB_MEMBERS -> renderMembers(g, listTop);
            case TAB_STONES -> renderStones(g, listTop);
            case TAB_SETTINGS -> renderSettings(g);
            default -> {}
        }

        g.drawString(font, "Wallet:", left + 8, top + H - 18, DIM, false);
        renderPrice(g, left + 44, top + H - 22, data.wallet());
        if (!status.isEmpty() && System.currentTimeMillis() < statusUntil) {
            g.drawString(font, font.plainSubstrByWidth(status, W - 16), left + 8, top + H - 34, GOLD, false);
        }
    }

    private void renderMembers(GuiGraphics g, int listTop) {
        if (data.members().isEmpty()) {
            g.drawString(font, "No members yet - only the owner can build here.", left + 10, listTop + 4, DIM, false);
            return;
        }
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.members().size()) break;
            ClaimSnapshot.Member mem = data.members().get(idx);
            int y = listTop + i * ROW_H;
            PlayerSkin skin = Minecraft.getInstance().getSkinManager().getInsecureSkin(new com.mojang.authlib.GameProfile(mem.id(), mem.name()));
            PlayerFaceRenderer.draw(g, skin, left + 10, y + 3, 8);
            g.drawString(font, mem.name(), left + 22, y + 4, TEXT, false);
            if (mem.manager()) g.drawString(font, "Manager", left + 22 + font.width(mem.name()) + 5, y + 4, MANAGER, false);
        }
    }

    private void renderStones(GuiGraphics g, int listTop) {
        g.drawString(font, "Stones " + data.stones().size() + "/" + data.maxStones() + " - each has its own radius", left + 8, top + 44, DIM, false);
        for (int i = 0; i < ROWS; i++) {
            int idx = i + scroll;
            if (idx >= data.stones().size()) break;
            ClaimSnapshot.Stone s = data.stones().get(idx);
            int y = listTop + i * ROW_H;
            if (s.pos().equals(data.focusedStone())) g.fill(left + 6, y, left + W - 6, y + ROW_H, ROW_FOCUS);
            g.drawString(font, s.pos().getX() + ", " + s.pos().getZ(), left + 10, y + 4, s.disabled() ? BAD : TEXT, false);
            g.drawString(font, "r" + s.radius(), left + 72, y + 4, s.disabled() ? DIM : GOLD, false);
            if (s.disabled()) {
                g.drawString(font, "DISABLED", left + 96, y + 4, BAD, false);
                renderPrice(g, left + 146, y + 1, s.repairCost());
            } else {
                if (s.hits() > 0) g.drawString(font, s.hits() + "/" + data.hitsToDisable(), left + 96, y + 4, BAD, false);
                if (s.canExpand() && data.viewerCanManage()) {
                    g.drawString(font, "\u2192" + s.nextRadius(), left + 120, y + 4, DIM, false);
                    renderPrice(g, left + 146, y + 1, s.cost());
                }
            }
        }
    }

    private void renderSettings(GuiGraphics g) {
        settingRow(g, 0, "Passive mobs", "Hurting animals, villagers etc.", data.protectPassives() ? "Safe" : "Open", data.protectPassives());
        settingRow(g, 1, "Fire spread", "Fire spreading or burning blocks", data.fireSpread() ? "On" : "Off", !data.fireSpread());
        settingRow(g, 2, "Enderman griefing", "Endermen moving blocks", data.endermanGriefing() ? "On" : "Off", !data.endermanGriefing());
        settingRow(g, 3, "Doors & switches", "Who can use doors, buttons, levers", data.publicUse() ? "Anyone" : "Members", !data.publicUse());
        int y = top + SET_Y0 + 4 * SET_STEP;
        g.drawString(font, "Border display", left + 10, y, TEXT, false);
        g.drawString(font, "How long 'Show border' lasts", left + 10, y + 11, DIM, false);
        g.drawCenteredString(font, data.borderSeconds() + "s", left + W - 45, y + 4, GOLD);
        int cy = top + SET_Y0 + 5 * SET_STEP;
        g.drawString(font, "Map colour", left + 10, cy, TEXT, false);
        g.drawString(font, "How the claim shows on the map", left + 10, cy + 11, DIM, false);
        if (data.color() < 0) {
            g.drawString(font, "Auto", left + W - 84 - font.width("Auto") - 6, cy + 4, DIM, false);
        } else {
            int sx = left + W - 84 - 22;
            g.fill(sx, cy + 2, sx + 16, cy + 14, 0xFF000000);
            g.fill(sx + 1, cy + 3, sx + 15, cy + 13, 0xFF000000 | data.color());
        }
        if (data.viewerIsOwnerOrAdmin()) {
            int ty = top + SET_Y0 + 6 * SET_STEP;
            g.drawString(font, "Ownership", left + 10, ty, TEXT, false);
            g.drawString(font, "Hand the claim to a member", left + 10, ty + 11, DIM, false);
        }
    }

    /** One labelled setting; {@code safe} colours the state green (protected) or red (open). */
    private void settingRow(GuiGraphics g, int row, String title, String desc, String state, boolean safe) {
        int y = top + SET_Y0 + row * SET_STEP;
        g.drawString(font, title, left + 10, y, TEXT, false);
        g.drawString(font, desc, left + 10, y + 11, DIM, false);
        g.drawString(font, state, left + W - 84 - font.width(state) - 6, y, safe ? GOOD : BAD, false);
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

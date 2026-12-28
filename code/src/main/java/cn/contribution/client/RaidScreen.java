package cn.contribution.client;

import static cn.contribution.client.UiKit.*;

import cn.contribution.raid.RaidFrame;
import cn.contribution.raid.RaidNetwork;

import com.mojang.blaze3d.platform.InputConstants;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.time.Duration;

/**
 * Optional client side. Vanilla clients receive a real menu using the exact same cell identifiers.
 */
final class RaidScreen extends Screen {
    private final RaidFrame frame;
    private final long shown = System.nanoTime();
    private RaidScreenLayout grid;
    private boolean sent;
    private int outstanding;
    private int lifetime;

    static void register() {
        RaidLootOverlay.register();
        ClientPlayNetworking.registerGlobalReceiver(
                RaidNetwork.Board.TYPE,
                (payload, ctx) -> {
                    var client = ctx.client();
                    client.execute(
                            () -> {
                                if (client.level == null || client.player == null) return;
                                var frame = payload.frame();
                                if (frame.cells().isEmpty()) {
                                    if (client.gui.screen() instanceof RaidScreen current
                                            && current.frame.token().equals(frame.token()))
                                        client.gui.setScreen(null);
                                } else client.gui.setScreen(new RaidScreen(frame));
                            });
                });
    }

    private RaidScreen(RaidFrame frame) {
        super(Component.literal(frame.title()));
        this.frame = frame;
    }

    @Override
    protected void init() {
        grid = RaidScreenLayout.place(width, height, frame.cells());
        for (var c : frame.cells()) addRenderableWidget(new Card(c, grid.boxes().get(c.slot())));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (++lifetime >= 2380 || sent && ++outstanding >= 100) onClose();
    }

    private boolean guard(RaidFrame.Cell cell) {
        return cell.slot() == 49
                && cell.name().startsWith("确认")
                && System.nanoTime() - shown < CONFIRM_DELAY_NANOS;
    }

    private void choose(RaidFrame.Cell cell) {
        if (!cell.action() || sent || guard(cell)) return;
        if (cell.slot() == 8) {
            onClose();
            return;
        }
        if (!ClientPlayNetworking.canSend(RaidNetwork.Input.TYPE)) {
            onClose();
            return;
        }
        sent = true;
        ClientPlayNetworking.send(new RaidNetwork.Input(frame.token(), cell.slot()));
    }

    @Override
    public void onClose() {
        if (!sent && ClientPlayNetworking.canSend(RaidNetwork.Input.TYPE))
            ClientPlayNetworking.send(new RaidNetwork.Input(frame.token(), 255));
        super.onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        int slot =
                switch (key.key()) {
                    case InputConstants.KEY_BACKSPACE -> 45;
                    case InputConstants.KEY_PAGEUP -> 46;
                    case InputConstants.KEY_PAGEDOWN -> 52;
                    default -> -1;
                };
        if (slot >= 0)
            for (var c : frame.cells())
                if (c.slot() == slot && c.action()) {
                    choose(c);
                    return true;
                }
        return super.keyPressed(key);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
        int x = grid.x(), y = grid.y(), w = grid.w(), h = grid.h();
        g.fillGradient(0, 0, width, height, 0xAC0D1016, 0xD112151C);
        g.fill(x + 3, y + 4, x + w + 3, y + h + 4, 0x70000000);
        panel(g, x, y, w, h, BG, EDGE);
        g.fillGradient(x + 1, y + 1, x + w - 1, y + 55, 0xFF273642, 0xFF191E26);
        g.fill(x + 10, y + 10, x + 13, y + 22, JADE);
        int max = w - 60;
        String balance = fit(font, frame.balance(), Math.min(200, max * 54 / 100));
        int bw = font.width(balance);
        label(g, font, frame.title(), x + 20, y + 12, max - bw - 5, TEXT);
        g.text(font, balance, x + w - 41 - bw, y + 12, GOLD, false);
        label(g, font, frame.note(), x + 11, y + 59, w - 22, MUTED);
        if (font.width(frame.note()) > w - 22 && my >= y + 56 && my < y + 72)
            g.setTooltipForNextFrame(Component.literal(frame.note()), mx, my);
        g.fill(x + 10, y + h - 38, x + w - 10, y + h - 37, EDGE);
        if (sent) label(g, font, "正在处理…", x + 12, y + h - 24, 90, JADE);
        super.extractRenderState(g, mx, my, delta);
    }

    private final class Card extends Button {
        private final RaidFrame.Cell cell;
        private final ItemStack art;

        Card(RaidFrame.Cell cell, RaidScreenLayout.Box rect) {
            super(
                    rect.x(),
                    rect.y(),
                    rect.w(),
                    rect.h(),
                    Component.literal(cell.name()),
                    b -> choose(cell),
                    DEFAULT_NARRATION);
            this.cell = cell;
            this.active = cell.action();
            var id = Identifier.tryParse(cell.icon());
            art =
                    new ItemStack(
                            id == null
                                    ? Items.PAPER
                                    : BuiltInRegistries.ITEM.getOptional(id).orElse(Items.PAPER));
            cn.contribution.raid.RaidArt.style(art, cell.name());
            String text = cell.name() + (cell.caption().isBlank() ? "" : "\n" + cell.caption());
            for (var line : cell.lines()) text += "\n" + line;
            // Do not obscure fully readable cards with an identical tooltip.
            int iconWidth =
                    rect.h() >= 62 && rect.w() >= 114
                            ? 30
                            : rect.h() >= 42 && rect.w() >= 96 ? 22 : 16;
            int usable = rect.w() - iconWidth - (rect.w() >= 115 ? 22 : 16);
            int extra = rect.h() >= 67 ? 2 : rect.h() >= 51 ? 1 : 0;
            boolean missing =
                    cell.lines().size() > extra
                            || font.width(cell.name()) > usable
                            || font.width(cell.caption()) > usable
                            || cell.lines().stream().anyMatch(l -> font.width(l) > usable);
            if (cell.slot() < 9
                    ? cell.slot() != 8
                            && (cell.selected() || !cell.lines().isEmpty() || !cell.action())
                    : cell.slot() >= 45 || missing) {
                setTooltip(Tooltip.create(Component.literal(text)));
                setTooltipDelay(Duration.ofMillis(390));
            }
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mx, int my, float delta) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            int slot = cell.slot();
            boolean focus = isHoveredOrFocused() && active && !sent;
            boolean main = slot == 49 && active;
            int color =
                    switch (cell.tone()) {
                        case NORMAL -> TEXT;
                        case QUIET -> MUTED;
                        case GOLD -> GOLD;
                        case JADE -> JADE;
                        case WARN -> RED;
                    };
            if (slot < 9 || slot >= 45) {
                boolean danger = cell.tone() == RaidFrame.Tone.WARN;
                int edge = main ? color : focus || cell.selected() ? JADE : EDGE;
                int fill =
                        main && !danger
                                ? (focus ? 0xFFB2F2DC : JADE)
                                : danger
                                        ? (focus ? 0xFF6C363B : 0xFF482D32)
                                        : cell.selected() ? 0xFF244740 : focus ? SELECTED : ALT;
                if (guard(cell) || sent) {
                    fill = ALT;
                    edge = EDGE;
                }
                panel(g, x, y, w, h, fill, edge);
                if (cell.selected()) g.fill(x + 3, y + h - 3, x + w - 3, y + h - 2, JADE);
                String title =
                        switch (slot) {
                            case 8 -> "×";
                            case 46 -> "‹";
                            case 52 -> "›";
                            default -> cell.name();
                        };
                boolean icon = w >= font.width(title) + 27 && slot != 8 && slot != 46 && slot != 52;
                String line = fit(font, title, w - (icon ? 23 : 6));
                int sx = x + (w - font.width(line) - (icon ? 19 : 0)) / 2;
                if (icon) g.item(art, sx, y + (h - 16) / 2);
                int ink =
                        sent || guard(cell) ? MUTED : main && !danger ? INK : focus ? TEXT : color;
                g.text(font, line, sx + (icon ? 19 : 0), y + (h - 8) / 2, ink, false);
                return;
            }
            panel(g, x, y, w, h, focus ? SELECTED : active ? PANEL : ALT, focus ? JADE : EDGE);
            int side = h >= 62 && w >= 114 ? 30 : h >= 42 && w >= 96 ? 22 : 16;
            int ix = x + 7, iy = y + (h - side) / 2;
            if (w >= 115) {
                panel(g, ix - 3, iy - 3, side + 6, side + 6, INK, focus ? JADE : EDGE);
                ix++;
            }
            largeItem(g, art, ix, iy, side);
            int tx = ix + side + (w >= 115 ? 9 : 4), tw = x + w - tx - 5;
            int more = Math.min(cell.lines().size(), h >= 67 ? 2 : h >= 51 ? 1 : 0);
            int ty = y + (h - 21 - more * 12) / 2;
            label(g, font, cell.name(), tx, ty, tw, color);
            label(g, font, cell.caption(), tx, ty + 13, tw, MUTED);
            for (int k = 0; k < more; k++)
                label(
                        g,
                        font,
                        cell.lines().get(k),
                        tx,
                        ty + 25 + k * 12,
                        tw,
                        k == 0 ? 0xFFB6C2CF : MUTED);
            if (focus) g.fill(x + 1, y + 3, x + 3, y + h - 3, JADE);
        }
    }
}

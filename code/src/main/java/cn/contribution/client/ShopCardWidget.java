package cn.contribution.client;

import cn.contribution.shop.ShopOffer;
import cn.contribution.text.DisplayText;

import com.mojang.blaze3d.platform.cursor.CursorTypes;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.function.Consumer;

/** The catalog rebinds the visible slots only when scrolling or changing the filter. */
final class ShopCardWidget extends AbstractWidget {
    private final Font font;
    private final Consumer<ShopOffer> select;
    private ShopOffer offer;
    private ItemStack item = ItemStack.EMPTY;
    private String status = "", displayName = "";
    private int nameInset, statusInset;
    private int color;
    private boolean selected;

    ShopCardWidget(Font font, int x, int y, int width, int height, Consumer<ShopOffer> select) {
        super(x, y, width, height, Component.empty());
        this.font = font;
        this.select = select;
    }

    void bind(ShopOffer next, long selectedId) {
        selected = next != null && next.id() == selectedId;
        visible = active = next != null;
        if (offer == next) return;
        offer = next;
        displayName = next == null ? "" : DisplayText.label(next.name()).getString();
        item = next == null ? ItemStack.EMPTY : ShopScreen.preview(next);
        if (next == null) {
            setMessage(Component.empty());
            setTooltip(null);
            return;
        }
        status =
                next.owned()
                        ? (next.equipped() ? "展示中" : "已拥有")
                        : !next.listed() ? "已下架" : next.price() + " 点";
        color = next.owned() ? UiKit.JADE : next.listed() ? UiKit.GOLD : UiKit.RED;
        var cosmetic = next.cosmetic();
        boolean armor = cosmetic != null && cosmetic.armor();
        boolean wings = cosmetic != null && cosmetic.wings();
        boolean hat = cosmetic != null && cosmetic.hat();
        setMessage(
                Component.literal(
                        displayName
                                + " · "
                                + status
                                + "  #"
                                + next.id()
                                + (wings
                                        ? "\n鞘翅或普通添翼胸甲 · 只换翅膀"
                                        : hat
                                                ? "\n独立头饰 · 戴上头盔或海龟壳"
                                                : armor ? "\n整套解锁四部位 · 穿戴栏一键换装" : "")));
        // A slot is recreated when its grid resizes. Shape the labels once per binding.
        int available = width - 8;
        int nameWidth = font.width(displayName), statusWidth = font.width(status);
        nameInset = (width - Math.min(nameWidth, available)) / 2;
        statusInset = (width - Math.min(statusWidth, available)) / 2;
        boolean cropped = nameWidth > available || statusWidth > available;
        if (nameWidth > available) displayName = UiKit.fit(font, displayName, available);
        if (statusWidth > available) status = UiKit.fit(font, status, available);
        setTooltip(wings || hat || armor || cropped ? Tooltip.create(getMessage()) : null);
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean doubleClick) {
        if (offer != null) select.accept(offer);
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (!active || offer == null || !key.isSelection()) return super.keyPressed(key);
        select.accept(offer);
        return true;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        if (offer == null) return;
        boolean hover = isHoveredOrFocused();
        if (hover) g.requestCursor(CursorTypes.POINTING_HAND);
        int left = getX(), top = getY();
        g.fillGradient(
                left,
                top,
                getRight(),
                getBottom(),
                selected ? UiKit.SELECTED : hover ? UiKit.RAISED : UiKit.PANEL,
                selected ? UiKit.PANEL : UiKit.ALT);
        if (selected) g.fill(left, top, getRight(), top + 2, UiKit.GOLD);
        if (hover) g.outline(left, top, width, height, UiKit.GOLD);
        int side = Math.min(height - 34, width - 12);
        if (!item.isEmpty()) {
            int ix = getX() + (width - side) / 2;
            UiKit.largeItem(g, item, ix, getY() + (height - 26 - side) / 2, side);
        }
        g.text(
                font,
                displayName,
                left + nameInset,
                getBottom() - 25,
                selected ? UiKit.GOLD : UiKit.TEXT,
                false);
        g.text(font, status, left + statusInset, getBottom() - 13, color, false);
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}

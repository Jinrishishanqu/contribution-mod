package cn.contribution.client;

import cn.contribution.shop.ShopOffer;
import cn.contribution.shop.SkinPreview;
import cn.contribution.text.DisplayText;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.ClientMannequin;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.player.PlayerSkin;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Local dressing room. Detached preview equipment never enters the player's inventory. */
final class SkinPreviewScreen extends Screen {
    private final ShopScreen parent;
    private final Mannequin model;
    private final ShopOffer offer;
    private int left, right, top, bottom, stageRight;
    private Button spin, wingToggle;
    private boolean spread = true;
    private float zoom = 1;
    private final PreviewRotation rotation;

    SkinPreviewScreen(ShopScreen parent, ShopOffer offer) {
        super(DisplayText.of("试衣间 · " + offer.name()));
        this.parent = parent;
        this.offer = offer;
        rotation = new PreviewRotation(offer.cosmetic().wearable());
        if (offer.cosmetic().wings()) rotation.face(180);
        var player = Minecraft.getInstance().player;
        // A detached mannequin never runs world physics or ClientMannequin.tick().
        // Reuse the local player's skin and arm shape without another profile lookup.
        model =
                new ClientMannequin(
                        player.level(), Minecraft.getInstance().playerSkinRenderCache()) {
                    @Override
                    public PlayerSkin getSkin() {
                        return player.getSkin();
                    }

                    @Override
                    public Component belowNameDisplay() {
                        return null;
                    }
                };
        // The renderer seeds item models with a nonzero entity ID. This local model
        // is never registered with the level or used as a network target.
        model.setId(-1);
        model.setSilent(true);
        model.setPos(player.position());
        for (var pair : SkinPreview.gear(offer.cosmetic()))
            model.setItemSlot(pair.getFirst(), pair.getSecond());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        minecraft.gui.setScreen(minecraft.level == model.level() ? parent : null);
    }

    @Override
    protected void init() {
        int w = Math.min(width - 20, 740);
        left = (width - w) / 2;
        right = left + w;
        stageRight = w >= 430 ? right - Math.clamp(w / 3, 138, 214) : right;
        top = 34;
        bottom = height - 52;
        rotation.release();
        setDragging(false);
        int unit = (stageRight - left) / (offer.cosmetic().wings() ? 6 : 5);
        int y = height - 29;
        addRenderableWidget(UiKit.closeButton(width - 8, () -> minecraft.gui.setScreen(null)));
        addRenderableWidget(UiKit.homeButton(width - 8));
        addRenderableWidget(
                UiKit.button(Component.literal("返回"), b -> onClose())
                        .tooltip(Tooltip.create(Component.literal("返回商店，保留当前商品和筛选条件")))
                        .bounds(width - 118, 4, 34, 18)
                        .build());
        String[] presets = {"正面", "侧面", "背面"};
        float[] degrees = {0, -90, 180};
        for (int i = 0; i < presets.length; i++) {
            float target = degrees[i];
            addRenderableWidget(
                    new ShopTab(
                            left + unit * i,
                            y,
                            unit - 3,
                            20,
                            presets[i],
                            null,
                            true,
                            () -> rotation.facing(target),
                            b -> face(target)));
        }
        int spinColumn = 3;
        if (offer.cosmetic().wings()) {
            wingToggle =
                    addRenderableWidget(
                            UiKit.button(
                                            wingLabel(),
                                            b -> {
                                                spread = !spread;
                                                b.setMessage(wingLabel());
                                            })
                                    .bounds(left + unit * 3, y, unit - 3, 20)
                                    .build());
            spinColumn++;
        }
        spin =
                addRenderableWidget(
                        UiKit.button(
                                        toggleLabel(),
                                        b -> {
                                            rotation.toggle();
                                            spin.setMessage(toggleLabel());
                                        })
                                .bounds(left + unit * spinColumn, y, unit - 3, 20)
                                .build());
        int resetX = left + unit * (spinColumn + 1);
        addRenderableWidget(
                UiKit.button(Component.literal("重置"), b -> reset())
                        .bounds(resetX, y, stageRight - resetX, 20)
                        .build());
    }

    private void reset() {
        zoom = 1;
        setDragging(false);
        if (offer.cosmetic().wings()) {
            rotation.face(180);
            spread = true;
            wingToggle.setMessage(wingLabel());
        } else rotation.reset();
        spin.setMessage(toggleLabel());
    }

    @Override
    public boolean keyPressed(KeyEvent key) {
        if (key.key() == InputConstants.KEY_R) {
            reset();
            return true;
        }
        return super.keyPressed(key);
    }

    private Component wingLabel() {
        return Component.literal(spread ? "收翅" : "展翅");
    }

    private Component toggleLabel() {
        return Component.literal(rotation.spinning() ? "暂停旋转" : "自动旋转");
    }

    private void face(float degrees) {
        rotation.face(degrees);
        spin.setMessage(toggleLabel());
    }

    private boolean inside(double x, double y) {
        return x >= left && x < right && y >= top && y < bottom;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean twice) {
        if (e.button() == 0 && inside(e.x(), e.y())) {
            beginDrag(e);
            return true;
        }
        return super.mouseClicked(e, twice);
    }

    void beginDrag(MouseButtonEvent event) {
        rotation.press(event.x(), event.y());
        setDragging(true);
        spin.setMessage(toggleLabel());
    }

    @Override
    public void mouseMoved(double x, double y) {
        rotation.move(x, y);
        super.mouseMoved(x, y);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!rotation.dragging() || event.button() != 0) return super.mouseDragged(event, dx, dy);
        rotation.move(event.x(), event.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        if (!rotation.dragging()) return super.mouseReleased(e);
        if (e.button() != 0) return false;
        rotation.move(e.x(), e.y());
        rotation.release();
        setDragging(false);
        return true;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (dy == 0 || !inside(x, y)) return super.mouseScrolled(x, y, dx, dy);
        zoom = Math.clamp(zoom + (float) dy * .1f, .65f, 1.65f);
        return true;
    }

    @Override
    public void tick() {
        if (minecraft.level != model.level() || minecraft.player == null) {
            minecraft.gui.setScreen(null);
            return;
        }
        model.tickCount++;
        rotation.tick();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int x, int y, float delta) {
        UiKit.background(g, width, height);
        var status = offer.owned() ? "已拥有" : offer.price() + " 点";
        UiKit.header(
                g,
                font,
                0,
                0,
                width,
                "skin",
                getTitle().getString(),
                width - 124,
                status,
                offer.owned() ? UiKit.JADE : UiKit.GOLD);
        g.fillGradient(left, top, stageRight, bottom, UiKit.ALT, UiKit.RAISED);
        if (stageRight < right) drawProduct(g, x, y);
        int center = (left + stageRight) / 2;
        // The tallest hat reaches nine skin pixels above the player head.
        boolean raised = offer.cosmetic().modeledHead();
        boolean wings = offer.cosmetic().wings();
        int scale =
                Math.max(
                        1,
                        Math.min(
                                (stageRight - left - 12) / (wings ? 4 : 3),
                                (bottom - top - 14) * (raised ? 36 : 45) / 100));
        float pivot = raised ? 1.16f : .9f;
        int base = (top + bottom) / 2 + (int) (scale * pivot);
        g.fill(center - scale, base, center + scale, base + 1, UiKit.EDGE);
        UiKit.label(
                g,
                font,
                wings
                        ? (spread ? "展翅预览" : "收翅预览")
                        : offer.cosmetic().hat()
                                ? "头饰试戴"
                                : offer.cosmetic().armor() ? "整套试穿" : "主手试用",
                left + 8,
                top + 8,
                80,
                UiKit.JADE);
        var percent = Math.round(zoom * 100) + "%";
        g.text(font, percent, stageRight - font.width(percent) - 8, top + 8, UiKit.MUTED, false);
        var renderer = minecraft.getEntityRenderDispatcher().getRenderer(model);
        var state = renderer.createRenderState(model, 1f);
        state.shadowPieces.clear();
        state.outlineColor = 0;
        state.nameTag = null;
        if (state instanceof LivingEntityRenderState living) {
            living.bodyRot = 180 + rotation.yaw(delta);
            living.yRot = 0;
            living.xRot = 0;
        }
        // The detached mannequin has no flight physics. Pose the existing vanilla wing joints.
        if (wings
                && state
                        instanceof
                        net.minecraft.client.renderer.entity.state.HumanoidRenderState humanoid) {
            humanoid.elytraRotX = (float) Math.toRadians(spread ? 20 : 15);
            humanoid.elytraRotY = 0;
            humanoid.elytraRotZ = (float) Math.toRadians(spread ? -86 : -15);
        }
        g.entity(
                state,
                scale * zoom,
                new Vector3f(0, raised ? pivot : state.boundingBoxHeight / 2f, 0),
                new Quaternionf()
                        .rotationZ((float) Math.PI)
                        .rotateX((float) Math.toRadians(rotation.pitch())),
                new Quaternionf(),
                left + 2,
                top + 2,
                stageRight - 2,
                bottom - 2);
        g.centeredText(
                font,
                UiKit.fit(font, "左右旋转  ·  上下俯仰  ·  滚轮缩放  ·  R 重置", stageRight - left),
                center,
                bottom + 7,
                UiKit.MUTED);
        super.extractRenderState(g, x, y, delta);
    }

    private void drawProduct(GuiGraphicsExtractor g, int x, int y) {
        int start = stageRight + 8, inside = right - start - 20;
        int side = Math.min(inside, Math.min(150, bottom - top - 88));
        int ix = start + 10 + (inside - side) / 2;
        g.fill(start, top, right, bottom, UiKit.PANEL);
        var item = ShopScreen.preview(offer);
        UiKit.largeItem(g, item, ix, top + 10, side);
        if (!rotation.dragging()
                && !item.isEmpty()
                && x >= ix
                && x < ix + side
                && y >= top + 10
                && y < top + 10 + side) g.setTooltipForNextFrame(font, item, x, y);
        int pos = top + side + 19;
        UiKit.label(
                g,
                font,
                DisplayText.label(offer.name()).getString(),
                start + 10,
                pos,
                inside,
                UiKit.TEXT);
        boolean armor = offer.cosmetic().armor();
        UiKit.label(
                g,
                font,
                offer.cosmetic().category() + (armor ? " · 四部位" : ""),
                start + 10,
                pos + 15,
                inside,
                UiKit.GOLD);
        UiKit.label(
                g,
                font,
                offer.cosmetic().wings()
                        ? "穿好鞘翅或添翼胸甲"
                        : offer.cosmetic().hat() ? "戴上头盔或海龟壳" : armor ? "穿好盔甲，一键换装" : "自备匹配的主手装备",
                start + 10,
                pos + 35,
                inside,
                UiKit.MUTED);
        UiKit.label(
                g,
                font,
                offer.owned() ? "返回商店应用外观" : "返回商店后可购买",
                start + 10,
                pos + 49,
                inside,
                UiKit.MUTED);
    }
}

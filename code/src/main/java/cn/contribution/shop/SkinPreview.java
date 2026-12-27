package cn.contribution.shop;

import cn.contribution.ContributionMod;
import cn.contribution.runtime.ContributionRuntime;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.*;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * A detached mannequin. Only the viewer receives packets; the world and inventories never own it.
 */
public final class SkinPreview {
    private SkinPreview() {}

    static final int LIFETIME = 240;
    private static final Map<UUID, Session> ACTIVE = new HashMap<>();

    private record Session(ServerPlayer viewer, Mannequin model, int started, float yaw) {}

    public static List<Pair<EquipmentSlot, ItemStack>> gear(Cosmetic skin) {
        if (skin == null || !skin.skin() || !skin.equals(Cosmetic.catalog().get(skin.key())))
            throw new IllegalArgumentException("Unknown skin");
        if (skin.wings()) return List.of(part(EquipmentSlot.CHEST, Items.ELYTRA, skin));
        if (skin.hat()) return List.of(part(EquipmentSlot.HEAD, Items.DIAMOND_HELMET, skin));
        if (skin.armor())
            return List.of(
                    part(EquipmentSlot.HEAD, Items.DIAMOND_HELMET, skin),
                    part(EquipmentSlot.CHEST, Items.DIAMOND_CHESTPLATE, skin),
                    part(EquipmentSlot.LEGS, Items.DIAMOND_LEGGINGS, skin),
                    part(EquipmentSlot.FEET, Items.DIAMOND_BOOTS, skin));
        return List.of(
                part(
                        EquipmentSlot.MAINHAND,
                        BuiltInRegistries.ITEM.getValue(Identifier.parse(skin.icon())),
                        skin));
    }

    private static Pair<EquipmentSlot, ItemStack> part(
            EquipmentSlot slot, Item base, Cosmetic skin) {
        var stack = Wardrobe.apply(new ItemStack(base), skin);
        if (stack.isEmpty()) throw new IllegalArgumentException("No preview for " + skin.key());
        return Pair.of(slot, stack);
    }

    private static Mannequin mannequin(Level world, GameProfile profile) {
        var model = Mannequin.create(EntityTypes.MANNEQUIN, world);
        model.setSilent(true);
        model.setNoGravity(true);
        model.setComponent(DataComponents.PROFILE, ResolvableProfile.createResolved(profile));
        return model;
    }

    public static void request(CommandSourceStack source, long id) {
        var player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("请在游戏中试穿"));
            return;
        }
        long token = ShopUiNetwork.request(player);
        var world = player.level();
        ContributionRuntime.shop()
                .preview(player.getUUID(), id)
                .whenComplete(
                        (offer, error) ->
                                source.getServer()
                                        .execute(
                                                () -> {
                                                    if (!ShopUiNetwork.current(player, token)
                                                            || player.level() != world
                                                            || !player.isAlive()) return;
                                                    if (error != null
                                                            || offer == null
                                                            || offer.cosmetic() == null
                                                            || !offer.cosmetic().skin()) {
                                                        source.sendFailure(
                                                                Component.literal("该商品没有可试穿的皮肤。"));
                                                        return;
                                                    }
                                                    try {
                                                        show(player, offer);
                                                    } catch (RuntimeException ex) {
                                                        remove(player);
                                                        ContributionMod.LOGGER.warn(
                                                                "Could not open skin preview for"
                                                                        + " offer {}",
                                                                id,
                                                                ex);
                                                        source.sendFailure(
                                                                Component.literal(
                                                                        "试穿暂时不可用，请返回商品详情。"));
                                                    }
                                                }));
    }

    static Vec3 anchor(Vec3 eye, float yaw) {
        double angle = Math.toRadians(yaw);
        return eye.add(-Math.sin(angle) * 2.8, -1.25, Math.cos(angle) * 2.8);
    }

    private static void show(ServerPlayer player, ShopOffer offer) {
        var outfit = gear(offer.cosmetic());
        float yaw = player.getYRot() + (offer.cosmetic().wings() ? 0 : 180);
        var model = mannequin(player.level(), player.getGameProfile());
        var pos = anchor(player.getEyePosition(), player.getYRot());
        model.setPos(pos);
        model.setYRot(yaw);
        model.setYHeadRot(yaw);
        var packet =
                new ClientboundAddEntityPacket(
                        model.getId(),
                        model.getUUID(),
                        pos.x,
                        pos.y,
                        pos.z,
                        0,
                        yaw,
                        EntityTypes.MANNEQUIN,
                        0,
                        Vec3.ZERO,
                        yaw);
        var data = model.getEntityData().getNonDefaultValues();
        remove(player);
        ACTIVE.put(
                player.getUUID(),
                new Session(player, model, player.level().getServer().getTickCount(), yaw));
        player.connection.send(packet);
        if (data != null && !data.isEmpty())
            player.connection.send(new ClientboundSetEntityDataPacket(model.getId(), data));
        player.connection.send(new ClientboundSetEquipmentPacket(model.getId(), outfit));
        player.sendSystemMessage(
                Component.literal("试穿 · " + offer.name() + "  ")
                        .withColor(0xFFD482)
                        .append(link("结束试穿", "/shop try stop"))
                        .append("  ")
                        .append(link("返回商品", "/shop preview " + offer.id())));
        player.sendOverlayMessage(
                Component.literal("仅自己可见 · 12 秒后收起 · 请在开阔处查看").withColor(0x67E1BE));
    }

    private static Component link(String title, String target) {
        return Component.literal("[" + title + "]")
                .withColor(0x67E1BE)
                .withStyle(s -> s.withClickEvent(new ClickEvent.RunCommand(target)));
    }

    private static void despawn(Session session) {
        if (session != null && !session.viewer.hasDisconnected())
            session.viewer.connection.send(
                    new ClientboundRemoveEntitiesPacket(session.model.getId()));
    }

    public static void remove(ServerPlayer player) {
        despawn(ACTIVE.remove(player.getUUID()));
    }

    public static void stop(CommandSourceStack source) {
        var player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("请在游戏中结束试穿"));
            return;
        }
        ShopUiNetwork.request(player);
        remove(player);
        player.sendOverlayMessage(Component.literal("试穿已结束"));
    }

    public static void forget(UUID id) {
        ACTIVE.remove(id);
    }

    public static void clear() {
        ACTIVE.values().forEach(SkinPreview::despawn);
        ACTIVE.clear();
    }

    static boolean finished(int age, double distanceSquared) {
        return age >= LIFETIME || age < 0 || distanceSquared > 64 || distanceSquared < 1;
    }

    static float turn(int age) {
        return Math.clamp(age - 20, 0, 200) * 1.8f;
    }

    public static void tick(MinecraftServer server) {
        if (ACTIVE.isEmpty()) return;
        int now = server.getTickCount();
        for (var it = ACTIVE.values().iterator(); it.hasNext(); ) {
            var s = it.next();
            var player = s.viewer;
            int age = now - s.started;
            if (player.hasDisconnected()
                    || !player.isAlive()
                    || player.level() != s.model.level()
                    || server.getPlayerList().getPlayer(player.getUUID()) != player
                    || finished(age, player.distanceToSqr(s.model))) {
                it.remove();
                despawn(s);
            } else if (age > 20 && age <= 220 && age % 4 == 0) {
                byte angle = Mth.packDegrees(s.yaw + turn(age));
                player.connection.send(
                        new ClientboundMoveEntityPacket.Rot(
                                s.model.getId(), angle, (byte) 0, true));
                player.connection.send(new ClientboundRotateHeadPacket(s.model, angle));
            }
        }
    }
}

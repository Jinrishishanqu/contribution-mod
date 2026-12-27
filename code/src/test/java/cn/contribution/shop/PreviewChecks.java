package cn.contribution.shop;

import cn.contribution.ui.ShopDialogs;
import cn.contribution.ui.ShopSection;

import com.mojang.serialization.JsonOps;

import io.netty.buffer.Unpooled;

import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.*;

public final class PreviewChecks {
    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var lookup =
                VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(lookup)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        var ops = RegistryOps.create(JsonOps.INSTANCE, lookup);
        int skins = 0, suits = 0, animated = 0;
        for (var cosmetic : Cosmetic.catalog().values()) {
            var listing =
                    new ShopOffer(
                            45L,
                            cosmetic.name(),
                            cosmetic.icon(),
                            1,
                            cosmetic.price(),
                            cosmetic.description(),
                            true,
                            1,
                            3L,
                            cosmetic.previewSpec(),
                            cosmetic.key(),
                            false,
                            false);
            var preview = ItemStackSpec.parse(lookup, listing.itemSpec());
            var data =
                    Dialog.DIRECT_CODEC
                            .encodeStart(ops, ShopDialogs.previewDialog(listing, preview))
                            .getOrThrow();
            Dialog.DIRECT_CODEC.parse(ops, data).getOrThrow();
            check(
                    data.toString().contains("/shop try 45") == cosmetic.skin(),
                    "skin-only action " + cosmetic.key());
            if (!cosmetic.skin()) {
                try {
                    SkinPreview.gear(cosmetic);
                    throw new AssertionError("vanity must be rejected");
                } catch (IllegalArgumentException expected) {
                }
                continue;
            }
            skins++;
            if (cosmetic.armor()) suits++;
            if (ShopSection.animated(listing)) animated++;
            var gear = SkinPreview.gear(cosmetic);
            check(gear.size() == (cosmetic.armor() ? 4 : 1), "parts");
            var packet = new ClientboundSetEquipmentPacket(811, gear);
            var buf =
                    new RegistryFriendlyByteBuf(
                            Unpooled.buffer(),
                            RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY));
            try {
                ClientboundSetEquipmentPacket.STREAM_CODEC.encode(buf, packet);
                var decoded = ClientboundSetEquipmentPacket.STREAM_CODEC.decode(buf);
                check(
                        decoded.getEntity() == 811 && decoded.getSlots().size() == gear.size(),
                        "viewer equipment");
                var slots = EnumSet.noneOf(EquipmentSlot.class);
                for (var pair : decoded.getSlots()) {
                    var item = pair.getSecond();
                    check(slots.add(pair.getFirst()), "repeated slot");
                    var model = item.get(DataComponents.ITEM_MODEL);
                    check(
                            !item.isEmpty()
                                    && item.getCount() == 1
                                    && model != null
                                    && model.toString()
                                            .startsWith("contribution:wardrobe/" + cosmetic.key()),
                            "model " + cosmetic.key());
                    if (cosmetic.modeledHead() && pair.getFirst() == EquipmentSlot.HEAD) {
                        var equippable = item.get(DataComponents.EQUIPPABLE);
                        check(
                                equippable.slot() == EquipmentSlot.HEAD
                                        && equippable.assetId().isEmpty(),
                                "render head item");
                    } else if (cosmetic.wings()) {
                        check(
                                pair.getFirst() == EquipmentSlot.CHEST
                                        && item.is(net.minecraft.world.item.Items.ELYTRA)
                                        && item.has(DataComponents.GLIDER)
                                        && ItemStack.matches(
                                                cn.contribution.shop.Wardrobe.restore(item),
                                                new net.minecraft.world.item.ItemStack(
                                                        net.minecraft.world.item.Items.ELYTRA)),
                                "elytra preview uses wearable item and no other part");
                    } else if (cosmetic.armor()) {
                        var equippable = item.get(DataComponents.EQUIPPABLE);
                        check(
                                equippable != null
                                        && equippable.slot() == pair.getFirst()
                                        && equippable
                                                .assetId()
                                                .orElseThrow()
                                                .identifier()
                                                .toString()
                                                .equals(
                                                        "contribution:"
                                                                + cosmetic.key()
                                                                        .substring(
                                                                                "skin/armor/"
                                                                                        .length())),
                                "suit part");
                    } else
                        check(
                                pair.getFirst() == EquipmentSlot.MAINHAND
                                        && ItemStack.matches(preview, item),
                                "real tool preview");
                }
                if (cosmetic.hat())
                    check(slots.equals(EnumSet.of(EquipmentSlot.HEAD)), "hat preview");
                if (cosmetic.armor())
                    check(
                            slots.equals(
                                    EnumSet.of(
                                            EquipmentSlot.HEAD,
                                            EquipmentSlot.CHEST,
                                            EquipmentSlot.LEGS,
                                            EquipmentSlot.FEET)),
                            "all four armor slots");
            } finally {
                buf.release();
            }
            gear.getFirst().getSecond().shrink(1);
            check(!SkinPreview.gear(cosmetic).getFirst().getSecond().isEmpty(), "no shared stacks");
        }
        check(skins == 161 && suits == 14 && animated == 56, "skin catalog");
        check(
                SkinPreview.finished(240, 8)
                        && !SkinPreview.finished(239, 8)
                        && SkinPreview.finished(24, 65)
                        && SkinPreview.finished(24, .8),
                "timer and radius");
        check(
                SkinPreview.turn(0) == 0
                        && SkinPreview.turn(120) == 180
                        && SkinPreview.turn(239) == 360,
                "front / back / front");
        check(
                SkinPreview.anchor(Vec3.ZERO, 0).distanceToSqr(new Vec3(0, -1.25, 2.8)) < .001,
                "south");
        check(
                SkinPreview.anchor(Vec3.ZERO, 90).distanceToSqr(new Vec3(-2.8, -1.25, 0)) < .001,
                "west");
        System.out.println(
                "SKIN_PREVIEW_PASS: "
                        + skins
                        + " skins, "
                        + suits
                        + " full suits, "
                        + animated
                        + " animated, packet and dialog round trips, independent models");
    }
}

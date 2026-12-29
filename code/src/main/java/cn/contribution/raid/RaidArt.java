package cn.contribution.raid;

import cn.contribution.raid.world.RaidGround;

import com.google.gson.Gson;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Only explicitly marked stacks match the optional art. A stock client keeps the real base item.
 */
public final class RaidArt {
    private record Asset(String base, String key, boolean worn) {}

    private static final Map<String, Asset> PIECES = new HashMap<>();
    private static final Map<String, Asset> LABELS = new HashMap<>();

    static {
        try (var stream = RaidArt.class.getResourceAsStream("/assets/contribution/raid-art.json")) {
            if (stream == null) throw new IOException("Raid art index missing");
            var index =
                    new Gson()
                            .fromJson(
                                    new InputStreamReader(stream, StandardCharsets.UTF_8),
                                    Asset[].class);
            for (var asset : index) {
                if (PIECES.put(asset.key, asset) != null)
                    throw new IllegalStateException("Duplicate raid art " + asset.key);
            }
            for (var g : Goods.values()) {
                var asset = PIECES.get(g.key());
                if (asset == null
                        || !asset.base.equals(g.icon)
                        || asset.worn != (g.type == Goods.Type.ARMOR))
                    throw new IllegalStateException("Art base for " + g.key());
                LABELS.put(g.title, asset);
            }
            for (var threat : RaidThreat.values()) {
                LABELS.put(threat.heading(), maskAsset(threat));
            }
            LABELS.put("拆障短斧", PIECES.get(RaidEquipment.AXE));
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    private RaidArt() {}

    public static void style(ItemStack stack, String label) {
        var asset = LABELS.get(label);
        if (asset != null
                && BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals(asset.base))
            mark(stack, asset);
    }

    // Physical equipment and loot are identified by their stable id, never by a localized title.
    static void issue(ItemStack stack, String slot) {
        var key = slot.startsWith("loot/") ? slot.substring(5) : slot;
        var asset = PIECES.get(key);
        if (asset == null
                || !Identifier.withDefaultNamespace(asset.base)
                        .equals(stack.get(DataComponents.ITEM_MODEL)))
            throw new IllegalStateException("Wrong raid item model " + key);
        mark(stack, asset);
        if (!asset.worn) return;
        var current = stack.get(DataComponents.EQUIPPABLE);
        if (current == null) throw new IllegalStateException("Unwearable raid armor " + key);
        var layer = Identifier.fromNamespaceAndPath("contribution", "raid/" + key);
        stack.set(
                DataComponents.EQUIPPABLE,
                new Equippable(
                        current.slot(),
                        current.equipSound(),
                        Optional.of(ResourceKey.create(EquipmentAssets.ROOT_ID, layer)),
                        current.cameraOverlay(),
                        current.allowedEntities(),
                        current.dispensable(),
                        current.swappable(),
                        current.damageOnHurt(),
                        current.equipOnInteract(),
                        current.canBeSheared(),
                        current.shearingSound()));
    }

    private static void mark(ItemStack stack, Asset asset) {
        stack.set(
                DataComponents.CUSTOM_MODEL_DATA,
                new CustomModelData(
                        List.of(),
                        List.of(),
                        List.of("contribution:raid/" + asset.key),
                        List.of()));
    }

    private static ItemStack piece(String key) {
        var asset = PIECES.get(key);
        if (asset == null) throw new IllegalArgumentException("Unknown raid decoration " + key);
        if (asset.base.equals("air")) {
            // A real, non-empty stack with an empty vanilla fallback for markers and staff caps.
            var marker = new ItemStack(Items.PAPER);
            marker.set(DataComponents.ITEM_MODEL, Identifier.withDefaultNamespace("air"));
            mark(marker, asset);
            return marker;
        }
        var item =
                BuiltInRegistries.ITEM
                        .getOptional(Identifier.withDefaultNamespace(asset.base))
                        .orElseThrow();
        var stack = new ItemStack(item);
        mark(stack, asset);
        return stack;
    }

    private static Asset maskAsset(RaidThreat enemy) {
        return PIECES.get("face_" + enemy.key());
    }

    static String face(RaidThreat enemy) {
        return maskAsset(enemy).base;
    }

    public static ItemStack clerkHat(int id) {
        return piece("clerk_" + id);
    }

    public static Display.ItemDisplay display(ServerLevel level, String key) {
        var prop = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
        prop.setItemStack(piece(key));
        prop.setItemTransform(ItemDisplayContext.NONE);
        prop.setNoGravity(true);
        prop.addTag(RaidGround.TAG);
        prop.addTag("contribution.raid.art");
        return prop;
    }
}

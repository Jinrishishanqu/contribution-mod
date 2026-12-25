package cn.contribution.industry;

import cn.contribution.industry.activity.ActivityRules;
import cn.contribution.runtime.CaptureMixinPlugin;

import com.google.gson.JsonParser;

import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Runs after the registry bootstrap performed by ActivityRuleChecks. */
public final class CaptureChecks {
    private CaptureChecks() {}

    static void run() throws Exception {
        verifyMachinePolicy();
        verifyFurnaceCache();
        var recipient = java.util.UUID.randomUUID();
        require(
                CompletedCombat.treatmentAllowed(recipient, 0)
                        && !CompletedCombat.treatmentAllowed(recipient, 11999)
                        && CompletedCombat.treatmentAllowed(recipient, 12000),
                "treatment recipient cooldown");
        CompletedCombat.forget(recipient);
        var window = new CompletedCombat.Window();
        require(
                window.accept(20) && !window.accept(20) && !window.accept(29) && window.accept(30),
                "one direct kill per rolling 10 ticks");
        var repeater = Blocks.REPEATER.defaultBlockState();
        var adjusted = repeater.setValue(RepeaterBlock.DELAY, 3);
        require(
                CompletedBlockInteractions.acceptsBlock(repeater),
                "block in hand can tune a repeater");
        require(
                "contribution:tech/repeater"
                        .equals(
                                CompletedBlockInteractions.changed(
                                        repeater, adjusted, Items.AIR, false, false)),
                "manual delay edit");
        require(
                CompletedBlockInteractions.changed(
                                repeater,
                                repeater.cycle(BlockStateProperties.POWERED),
                                Items.AIR,
                                false,
                                false)
                        == null,
                "signal-only update");
        var bush = Blocks.SWEET_BERRY_BUSH.defaultBlockState();
        require(
                "contribution:farm/berry"
                        .equals(
                                CompletedBlockInteractions.changed(
                                        bush.setValue(SweetBerryBushBlock.AGE, 3),
                                        bush.setValue(SweetBerryBushBlock.AGE, 1),
                                        Items.AIR,
                                        false,
                                        false)),
                "harvest");
        require(
                CompletedBlockInteractions.changed(
                                bush, bush.cycle(SweetBerryBushBlock.AGE), Items.AIR, false, false)
                        == null,
                "growth");
        require(DiscoveryEvents.event("recipes/misc/diamond") == null, "recipe unlock excluded");
        for (var location :
                Set.of(
                        "adventure/adventuring_time",
                        "nether/explore_nether",
                        "story/enter_the_nether",
                        "story/enter_the_end",
                        "story/follow_ender_eye",
                        "nether/find_bastion",
                        "nether/find_fortress",
                        "end/find_end_city",
                        "adventure/minecraft_trials_edition")) {
            require(
                    ActivityRules.event(DiscoveryEvents.event(location)) != null,
                    "discovery rule " + location);
            require(
                    CaptureChecks.class.getResource(
                                    "/data/minecraft/advancement/" + location + ".json")
                            != null,
                    "vanilla advancement " + location);
        }
        method("server/PlayerAdvancements", "award", null);
        method("world/item/ProjectileWeaponItem", "useAmmo", "world/item/ItemStack.split");
        method("world/item/FireworkRocketItem", "use", "world/item/ItemStack.consume");
        method(
                "world/item/BottleItem",
                "turnBottleIntoItem",
                "world/item/ItemUtils.createFilledResult");
        method("world/item/BucketItem", "use", "world/item/ItemUtils.createFilledResult");
        method("world/entity/Bucketable", "bucketMobPickup", "world/entity/LivingEntity.discard");
        method(
                "world/entity/animal/golem/IronGolem",
                "mobInteract",
                "world/item/ItemStack.consume");
        method(
                "world/entity/projectile/throwableitemprojectile/ThrownSplashPotion",
                "onHitAsPotion",
                "world/effect/MobEffect.applyInstantaneousEffect");
        method(
                "world/level/block/entity/BrushableBlockEntity",
                "dropContent",
                "server/level/ServerLevel.addFreshEntity");
        method("world/level/block/entity/SignBlockEntity", "updateSignText", null);
        method(
                "world/level/block/entity/BrewingStandBlockEntity",
                "doBrew",
                "world/item/crafting/BrewingRecipe.assemble");
        method(
                "server/network/ServerGamePacketListenerImpl",
                "handleContainerSlotStateChanged",
                "world/level/block/entity/CrafterBlockEntity.setSlotState");
        method(
                "server/network/ServerGamePacketListenerImpl",
                "signBook",
                "world/entity/player/Inventory.setItem");
        System.out.println(
                "CAPTURE_PASS machine injection policy, completed actions, discovery, pinned"
                        + " hooks");
    }

    private static void verifyFurnaceCache() {
        var cache = new ProductionClassifier.FurnaceCache();
        var first = new RuleSnapshot();
        String mineral = "contribution:process/furnace/mineral_output";
        String food = "contribution:process/furnace/food_output";
        first.production.put("minecraft:iron_ingot", mineral);
        var second = new RuleSnapshot();
        second.production.put("minecraft:cooked_cod", food);
        for (int n = 0; n < 1000; n++) {
            require(
                    mineral.equals(cache.lookup(first, Items.IRON_INGOT)),
                    "repeated furnace match");
            require(cache.lookup(first, Items.COOKED_COD) == null, "repeated furnace miss");
        }
        require(food.equals(cache.lookup(second, Items.COOKED_COD)), "invalidate old furnace miss");
        require(cache.lookup(second, Items.IRON_INGOT) == null, "invalidate old furnace match");
        require(
                mineral.equals(cache.lookup(first, Items.IRON_INGOT)),
                "return to original snapshot");
    }

    private static void verifyMachinePolicy() throws Exception {
        var config =
                JsonParser.parseString(
                                Files.readString(
                                        Path.of("src/main/resources/contribution.mixins.json")))
                        .getAsJsonObject();
        require(
                config.get("plugin").getAsString().equals(CaptureMixinPlugin.class.getName()),
                "plugin registration");
        var skipped = new HashSet<String>();
        var old = System.getProperty(CaptureMixinPlugin.OBSERVATIONS);
        try {
            System.clearProperty(CaptureMixinPlugin.OBSERVATIONS);
            var production = new CaptureMixinPlugin();
            System.setProperty(CaptureMixinPlugin.OBSERVATIONS, "true");
            var diagnostic = new CaptureMixinPlugin();
            for (var mixin : config.getAsJsonArray("mixins")) {
                String name = config.get("package").getAsString() + "." + mixin.getAsString();
                if (!production.shouldApplyMixin("", name)) skipped.add(mixin.getAsString());
                require(diagnostic.shouldApplyMixin("", name), "diagnostic registration " + name);
            }
        } finally {
            if (old == null) System.clearProperty(CaptureMixinPlugin.OBSERVATIONS);
            else System.setProperty(CaptureMixinPlugin.OBSERVATIONS, old);
        }
        require(
                skipped.equals(
                        Set.of(
                                "PistonObservationMixin",
                                "HopperObservationMixin",
                                "DispenserObservationMixin")),
                "only diagnostic mixins skipped by default");
        for (var id :
                Set.of(
                        "auto/hopper_transfer",
                        "device/piston_move",
                        "auto/dropper_fire",
                        "auto/dispenser_fire"))
            require(GameEventRules.loadBuiltIn().rule("contribution:" + id).unitValue() == 0, id);
    }

    private static void method(String owner, String method, String call) throws Exception {
        var node = new ClassNode();
        try (var stream =
                CaptureChecks.class.getResourceAsStream("/net/minecraft/" + owner + ".class")) {
            require(stream != null, owner);
            new ClassReader(stream).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        for (var candidate : node.methods) {
            if (!candidate.name.equals(method)) continue;
            if (call == null) return;
            for (var instruction : candidate.instructions)
                if (instruction instanceof MethodInsnNode invoke
                        && (invoke.owner + "." + invoke.name).equals("net/minecraft/" + call))
                    return;
        }
        throw new AssertionError("Missing 26.3 hook " + owner + "." + method + " -> " + call);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}

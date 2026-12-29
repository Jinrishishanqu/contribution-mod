package cn.contribution.raid;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.LodestoneTracker;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class RaidFrameChecks {
    private static void verifyName(ItemStack stack, String name, String key) {
        var title = stack.get(DataComponents.ITEM_NAME);
        var icon = stack.get(DataComponents.CUSTOM_MODEL_DATA);
        var lore = stack.get(DataComponents.LORE);
        if (title == null
                || !title.getString().equals(name)
                || stack.has(DataComponents.CUSTOM_NAME)
                || stack.getStyledHoverName().getStyle().isItalic()
                || !name.equals(stack.getHoverName().getString())
                || icon == null
                || !icon.strings().equals(List.of("contribution:raid/" + key))
                || lore == null
                || lore.lines().stream().anyMatch(line -> line.getStyle().isItalic())) {
            throw new AssertionError("Unexpected item title or icon for " + key + " " + stack);
        }
    }

    private static void terminal() {
        // A lodestone target must not change the rendered item name to the vanilla compass name.
        var guide = RaidGear.make(UUID.randomUUID(), "guide", "compass", "行动终端", "右键查看路线");
        guide.set(
                DataComponents.LODESTONE_TRACKER,
                new LodestoneTracker(
                        Optional.of(GlobalPos.of(Level.OVERWORLD, BlockPos.ZERO)), false));
        verifyName(guide, "行动终端", "guide");
        var custom = net.minecraft.network.chat.Component.literal("自己的名字");
        guide.set(DataComponents.CUSTOM_NAME, custom);
        if (!guide.getHoverName().equals(custom)) throw new AssertionError("Player rename lost");
        guide.remove(DataComponents.CUSTOM_NAME);
        verifyName(guide, "行动终端", "guide");
    }

    public static void main(String[] args) {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        var registries =
                VanillaRegistries.createReloadableLookup(VanillaRegistries.createWorldLookup());
        net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                .build(registries)
                .forEach(
                        net.minecraft.core.component.DataComponentInitializers.PendingComponents
                                ::apply);
        terminal();
        for (var tab : RaidPages.Page.values()) RaidGear.icon(tab.icon);
        for (var foe : RaidThreat.values()) {
            var cell =
                    new RaidFrame.Cell(
                            10,
                            RaidArt.face(foe),
                            foe.heading(),
                            RaidPursuit.pace(foe).label,
                            List.of(foe.mechanic()),
                            RaidFrame.Tone.GOLD,
                            true,
                            false);
            var frame = new RaidFrame(UUID.randomUUID(), "敌人图鉴", "", "", List.of(cell));
            verifyName(RaidChest.contents(frame).getItem(10), foe.heading(), "face_" + foe.key());
        }
        for (var g : Goods.values()) {
            var cell =
                    new RaidFrame.Cell(
                            49,
                            g.icon,
                            g.title,
                            g.type.name,
                            List.of(g.use),
                            RaidFrame.Tone.JADE,
                            true,
                            true);
            var frame = new RaidFrame(UUID.randomUUID(), "战备补给", "请核对", "战备 0", List.of(cell));
            var buf =
                    new net.minecraft.network.RegistryFriendlyByteBuf(
                            io.netty.buffer.Unpooled.buffer(),
                            net.minecraft.core.RegistryAccess.EMPTY);
            try {
                RaidNetwork.Board.CODEC.encode(buf, new RaidNetwork.Board(frame));
                if (!frame.equals(RaidNetwork.Board.CODEC.decode(buf).frame()) || buf.isReadable())
                    throw new AssertionError("frame mismatch");
                var input = new RaidNetwork.Input(frame.token(), 49);
                RaidNetwork.Input.CODEC.encode(buf, input);
                if (!input.equals(RaidNetwork.Input.CODEC.decode(buf)) || buf.isReadable())
                    throw new AssertionError("input mismatch");
            } finally {
                buf.release();
            }
            var contents = RaidChest.contents(frame);
            verifyName(contents.getItem(49), "◆ " + g.title, g.key());
            var run = UUID.randomUUID();
            verifyName(RaidGear.supply(run, g), g.title, g.key());
            verifyName(
                    RaidGear.make(run, "loot/" + g.key(), g.icon, g.title, g.use),
                    g.title,
                    g.key());
            if (contents.getContainerSize() != 54
                    || contents.getItem(49).getCount() != 1
                    || !contents.getItem(49).has(DataComponents.LORE)
                    || !contents.getItem(49).getHoverName().getString().contains(g.title))
                throw new AssertionError(g.name());
            try {
                new RaidFrame(UUID.randomUUID(), "", "", "", List.of(cell, cell));
                throw new AssertionError("duplicate");
            } catch (IllegalArgumentException ok) {
            }
        }
        System.out.println(
                "Raid frame: all " + Goods.values().length + " cards and tab icons ready");
    }
}

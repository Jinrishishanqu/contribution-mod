package cn.contribution.raid;

import net.minecraft.SharedConstants;
import net.minecraft.core.component.DataComponents;
import net.minecraft.data.registries.VanillaRegistries;
import net.minecraft.server.Bootstrap;

import java.util.List;
import java.util.UUID;

public final class RaidFrameChecks {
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
        for (var tab : RaidPages.Page.values()) RaidGear.icon(tab.icon);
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

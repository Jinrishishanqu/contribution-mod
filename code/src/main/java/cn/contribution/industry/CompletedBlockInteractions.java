package cn.contribution.industry;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.HoneycombItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CaveVines;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.JukeboxBlock;
import net.minecraft.world.level.block.LecternBlock;
import net.minecraft.world.level.block.NoteBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** Only invoked from the player's successful use-on-block call, never on neighbour updates. */
public final class CompletedBlockInteractions {
    private CompletedBlockInteractions() {}

    public static boolean acceptsBlock(BlockState state) {
        return state.is(Blocks.REDSTONE_WIRE)
                || state.is(Blocks.COMPARATOR)
                || state.is(Blocks.REPEATER)
                || state.is(Blocks.LEVER)
                || state.is(Blocks.NOTE_BLOCK)
                || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(BlockTags.CAVE_VINES)
                || state.is(BlockTags.BUTTONS);
    }

    public static void completed(
            StatisticsService service,
            ServerPlayer player,
            BlockPos pos,
            BlockState before,
            BlockState after,
            Item used,
            boolean consumed,
            boolean axe) {
        String event = changed(before, after, used, consumed, axe);
        if (event != null) {
            service.activityAt(player, pos, event);
        } else if (consumed) {
            // Entity placement and ignitions use the clicked anchor, not an entity scan.
            if (used == Items.END_CRYSTAL)
                service.activityAt(player, pos, "contribution:tech/crystal");
            else if (used instanceof MinecartItem)
                service.activityAt(player, pos, "contribution:logistics/deploy");
            else if (used == Items.ITEM_FRAME
                    || used == Items.GLOW_ITEM_FRAME
                    || used == Items.PAINTING
                    || used == Items.ARMOR_STAND)
                service.activityAt(player, pos, "contribution:culture/display");
            else if (used == Items.FIREWORK_ROCKET)
                service.activity(player, "contribution:culture/firework", 1);
            else if (used == Items.FIRE_CHARGE)
                service.usedItem(player, used.getDefaultInstance(), 1);
        }
    }

    static String changed(
            BlockState before, BlockState after, Item used, boolean consumed, boolean axe) {
        if (before.getBlock() == after.getBlock()) {
            if (before.is(Blocks.REPEATER)
                    && before.getValue(RepeaterBlock.DELAY) != after.getValue(RepeaterBlock.DELAY))
                return "contribution:tech/repeater";
            if (before.is(Blocks.COMPARATOR)
                    && before.getValue(ComparatorBlock.MODE)
                            != after.getValue(ComparatorBlock.MODE))
                return "contribution:tech/comparator";
            if (before.is(Blocks.REDSTONE_WIRE) && before != after && !consumed)
                return "contribution:tech/wire";
            if ((before.is(Blocks.LEVER) || before.is(BlockTags.BUTTONS))
                    && before.hasProperty(BlockStateProperties.POWERED)
                    && before.getValue(BlockStateProperties.POWERED)
                            != after.getValue(BlockStateProperties.POWERED))
                return "contribution:tech/controls";
            if (before.is(Blocks.NOTE_BLOCK)
                    && before.getValue(NoteBlock.NOTE) != after.getValue(NoteBlock.NOTE))
                return "contribution:culture/tune";
            if (before.is(Blocks.LECTERN)
                    && !before.getValue(LecternBlock.HAS_BOOK)
                    && after.getValue(LecternBlock.HAS_BOOK)) return "contribution:support/lectern";
            if (before.is(Blocks.JUKEBOX)
                    && !before.getValue(JukeboxBlock.HAS_RECORD)
                    && after.getValue(JukeboxBlock.HAS_RECORD)) return "contribution:support/music";
            if ((before.is(Blocks.SWEET_BERRY_BUSH)
                            && before.getValue(SweetBerryBushBlock.AGE) >= 2
                            && after.getValue(SweetBerryBushBlock.AGE) == 1)
                    || (CaveVines.hasGlowBerries(before) && !CaveVines.hasGlowBerries(after)))
                return "contribution:farm/berry";
            if (consumed && before.is(BlockTags.ALL_SIGNS)) {
                if (used == Items.HONEYCOMB) return "contribution:build/wax";
                if (used == Items.INK_SAC
                        || used == Items.GLOW_INK_SAC
                        || used.builtInRegistryHolder().is(ItemTags.DYES))
                    return "contribution:culture/dye_sign";
            }
            return null;
        }
        if (after.is(Blocks.FARMLAND) && used.builtInRegistryHolder().is(ItemTags.HOES))
            return "contribution:farm/till";
        if (after.is(Blocks.DIRT_PATH) && used.builtInRegistryHolder().is(ItemTags.SHOVELS))
            return "contribution:build/path";
        if (used == Items.SHEARS && before.is(Blocks.PUMPKIN) && after.is(Blocks.CARVED_PUMPKIN))
            return "contribution:entity/shear_block";
        if (before.is(Blocks.TNT)
                && after.isAir()
                && (used == Items.FLINT_AND_STEEL || used == Items.FIRE_CHARGE))
            return "contribution:energy/ignite";
        if ((used == Items.HONEYCOMB
                        && consumed
                        && HoneycombItem.WAXABLES.get().get(before.getBlock()) == after.getBlock())
                || (axe
                        && HoneycombItem.WAX_OFF_BY_BLOCK.get().get(before.getBlock())
                                == after.getBlock())) return "contribution:build/wax";
        return null;
    }
}

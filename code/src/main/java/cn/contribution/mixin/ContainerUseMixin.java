package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Both successful use branches perform this exchange, including stacked empty buckets. */
@Mixin(BucketItem.class)
public abstract class ContainerUseMixin {
    @WrapOperation(
            method = "use",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/ItemUtils;createFilledResult(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"))
    private ItemStack contribution$exchanged(
            ItemStack input, Player player, ItemStack output, Operation<ItemStack> original) {
        boolean lava = input.is(Items.BUCKET) && output.is(Items.LAVA_BUCKET);
        boolean water =
                input.is(Items.BUCKET) && output.is(Items.WATER_BUCKET)
                        || input.is(Items.WATER_BUCKET) && output.is(Items.BUCKET);
        ItemStack result = original.call(input, player, output);
        var service = ContributionRuntime.statistics();
        if (service != null && player instanceof ServerPlayer actor) {
            if (lava)
                service.gameEvent(
                        actor.level().getServer(), "contribution:collect/lava_bucket", 1, actor);
            else if (water)
                service.activityAt(actor, actor.blockPosition(), "contribution:build/liquid");
        }
        return result;
    }
}

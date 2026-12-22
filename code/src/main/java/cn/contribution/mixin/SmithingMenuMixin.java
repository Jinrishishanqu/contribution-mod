package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Objects;

@Mixin(SmithingMenu.class)
public abstract class SmithingMenuMixin {
    // onTake shrinks the actual inputs. Compare the result to its base before that happens.
    @Inject(method = "onTake", at = @At("HEAD"))
    private void contribution$classify(Player player, ItemStack result, CallbackInfo callback) {
        var service = ContributionRuntime.statistics();
        if (!(player instanceof ServerPlayer actor) || service == null) return;
        ItemStack base = ((SmithingMenu) (Object) this).getSlot(SmithingMenu.BASE_SLOT).getItem();
        ItemStack output = cn.contribution.industry.ResultTransferContext.result(result);
        if (base.isEmpty() || output.isEmpty()) return;
        if (output.has(DataComponents.TRIM)
                && !Objects.equals(
                        output.get(DataComponents.TRIM), base.get(DataComponents.TRIM))) {
            service.activity(actor, "contribution:culture/trim", 1);
        } else if (base.getItem() != output.getItem()
                || (output.has(DataComponents.GLIDER) && !base.has(DataComponents.GLIDER))
                || (output.has(DataComponents.TOOL)
                        && !Objects.equals(
                                output.get(DataComponents.TOOL), base.get(DataComponents.TOOL)))
                || !Objects.equals(
                        output.get(DataComponents.ATTRIBUTE_MODIFIERS),
                        base.get(DataComponents.ATTRIBUTE_MODIFIERS))) {
            service.activity(
                    actor,
                    output.is(ItemTags.DURABILITY_ENCHANTABLE)
                            ? "contribution:modify/smithing_equipment"
                            : "contribution:modify/smithing",
                    1);
        }
    }

    @Inject(method = "onTake", at = @At("TAIL"))
    private void contribution$afterSmithing(
            Player player, ItemStack result, CallbackInfo callback) {
        result = cn.contribution.industry.ResultTransferContext.result(result);
        if (player instanceof ServerPlayer serverPlayer
                && !result.isEmpty()
                && ContributionRuntime.statistics() != null) {
            ContributionRuntime.statistics()
                    .gameEvent(
                            serverPlayer.level().getServer(),
                            result.is(ItemTags.DURABILITY_ENCHANTABLE)
                                    ? "contribution:modify/smithing_equipment"
                                    : "contribution:modify/smithing",
                            result.getCount(),
                            serverPlayer);
        }
    }
}

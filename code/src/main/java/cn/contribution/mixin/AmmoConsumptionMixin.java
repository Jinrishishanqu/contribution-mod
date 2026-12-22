package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** useAmmo returns an intangible copy for Infinity and duplicate Multishot projectiles. */
@Mixin(ProjectileWeaponItem.class)
public abstract class AmmoConsumptionMixin {
    @Inject(method = "useAmmo", at = @At("RETURN"))
    private static void contribution$ammo(
            ItemStack weapon,
            ItemStack ammo,
            LivingEntity shooter,
            boolean extra,
            CallbackInfoReturnable<ItemStack> callback) {
        if (extra || !(shooter instanceof ServerPlayer player)) return;
        ItemStack spent = callback.getReturnValue();
        if (spent.isEmpty() || spent.has(DataComponents.INTANGIBLE_PROJECTILE)) return;
        var service = ContributionRuntime.statistics();
        if (service == null) return;
        if (spent.is(Items.FIREWORK_ROCKET))
            service.activity(player, "contribution:combat/rocket", spent.getCount());
        else if (spent.is(Items.ARROW)
                || spent.is(Items.TIPPED_ARROW)
                || spent.is(Items.SPECTRAL_ARROW))
            service.usedItem(player, spent, spent.getCount());
    }
}

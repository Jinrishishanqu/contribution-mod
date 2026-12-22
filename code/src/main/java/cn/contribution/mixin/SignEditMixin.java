package cn.contribution.mixin;

import cn.contribution.runtime.ContributionRuntime;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.FilteredText;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignTextSlot;

import org.spongepowered.asm.mixin.Mixin;

import java.util.List;

@Mixin(SignBlockEntity.class)
public abstract class SignEditMixin {
    @WrapMethod(method = "updateSignText")
    private void contribution$sign(
            Player player, SignTextSlot side, List<FilteredText> lines, Operation<Void> original) {
        var sign = (SignBlockEntity) (Object) this;
        var before = sign.getText(side);
        original.call(player, side, lines);
        var after = sign.getText(side);
        if (before == after
                || !(player instanceof ServerPlayer actor)
                || !after.hasMessage(false)
                || before.getMessages(false).equals(after.getMessages(false))) return;
        var service = ContributionRuntime.statistics();
        if (service != null)
            service.activityAt(actor, sign.getBlockPos(), "contribution:culture/sign_edit");
    }
}

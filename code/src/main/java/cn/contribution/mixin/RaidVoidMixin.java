package cn.contribution.mixin;

import cn.contribution.raid.RaidWorld;
import cn.contribution.raid.world.VoidWorld;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelResource;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.Map;
import java.util.Set;

/** Leave the registry intact. Only suppress construction of secondary worlds in a marked void. */
@Mixin(MinecraftServer.class)
public abstract class RaidVoidMixin {
    @ModifyExpressionValue(
            method = "createLevels",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/core/Registry;entrySet()Ljava/util/Set;"))
    private Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> contribution$raidDimension(
            Set<Map.Entry<ResourceKey<LevelStem>, LevelStem>> entries) {
        var server = (MinecraftServer) (Object) this;
        if (!RaidWorld.raidMarker(server.getWorldPath(LevelResource.ROOT).resolve("contribution")))
            return entries;
        for (var entry : entries) {
            if (entry.getKey().equals(LevelStem.OVERWORLD)
                    && VoidWorld.empty(entry.getValue().generator())) return Set.of(entry);
        }
        return entries;
    }
}

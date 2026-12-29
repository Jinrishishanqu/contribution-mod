package smoke.timing;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.storage.LevelStorageSource.LevelStorageAccess;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import smoke.ArenaTimings;

/** Only packed in a throwaway dedicated test server, never shipped with the mod. */
@Mixin(MinecraftServer.class)
abstract class TickTiming {
    @Inject(method = "processPacketsAndTick", at = @At("HEAD"))
    private void timings$start(CallbackInfo ci) {
        ArenaTimings.start();
    }

    @Inject(method = "processPacketsAndTick", at = @At("RETURN"))
    private void timings$finish(CallbackInfo ci) {
        ArenaTimings.finish();
    }

    @Inject(method = "autoSave", at = @At("HEAD"))
    private void timings$saveIn(CallbackInfo ci) {
        ArenaTimings.saveIn();
    }

    @Inject(method = "autoSave", at = @At("RETURN"))
    private void timings$saveOut(CallbackInfo ci) {
        ArenaTimings.saveOut();
    }

    @Inject(method = "stopServer", at = @At("HEAD"))
    private void timings$save(CallbackInfo ci) throws java.io.IOException {
        ArenaTimings.save();
    }
}

@Mixin(targets = "cn.contribution.raid.RaidEngine", remap = false)
abstract class EngineTiming {
    @Inject(method = "tick", at = @At("HEAD"))
    private void timings$engineIn(CallbackInfo ci) {
        ArenaTimings.engineIn();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void timings$engineOut(CallbackInfo ci) {
        ArenaTimings.engineOut();
    }
}

@Mixin(targets = "cn.contribution.raid.world.RaidGround", remap = false)
abstract class PrintTiming {
    @Inject(method = "advance", at = @At("HEAD"))
    private void timings$printIn(CallbackInfo ci) {
        ArenaTimings.printIn();
    }

    @Inject(method = "advance", at = @At("RETURN"))
    private void timings$printOut(CallbackInfo ci) {
        ArenaTimings.printOut();
    }
}

@Mixin(targets = "cn.contribution.raid.RaidGuards", remap = false)
abstract class GuardTiming {
    @Inject(method = "tick", at = @At("HEAD"))
    private void timings$guardsIn(CallbackInfo ci) {
        ArenaTimings.guardsIn();
    }

    @Inject(method = "tick", at = @At("RETURN"))
    private void timings$guardsOut(CallbackInfo ci) {
        ArenaTimings.guardsOut();
    }
}

@Mixin(targets = "cn.contribution.raid.RaidOverseer", remap = false)
abstract class CastTiming {
    @Inject(method = "charge", at = @At("HEAD"))
    private void timings$charge(CallbackInfo ci) {
        ArenaTimings.charge();
    }

    @Inject(method = "release", at = @At("HEAD"))
    private void timings$release(CallbackInfo ci) {
        ArenaTimings.release();
    }
}

@Mixin(PlayerList.class)
abstract class PlayerSaveTiming {
    @Inject(method = "saveAll", at = @At("HEAD"))
    private void timings$begin(CallbackInfo ci) {
        ArenaTimings.saveStepIn(0);
    }

    @Inject(method = "saveAll", at = @At("RETURN"))
    private void timings$end(CallbackInfo ci) {
        ArenaTimings.saveStepOut(0);
    }
}

@Mixin(ServerChunkCache.class)
abstract class ChunkSaveTiming {
    @Inject(method = "save", at = @At("HEAD"))
    private void timings$begin(CallbackInfo ci) {
        ArenaTimings.saveStepIn(1);
    }

    @Inject(method = "save", at = @At("RETURN"))
    private void timings$end(CallbackInfo ci) {
        ArenaTimings.saveStepOut(1);
    }
}

@Mixin(PersistentEntitySectionManager.class)
abstract class EntitySaveTiming {
    @Inject(method = "autoSave", at = @At("HEAD"))
    private void timings$begin(CallbackInfo ci) {
        ArenaTimings.saveStepIn(2);
    }

    @Inject(method = "autoSave", at = @At("RETURN"))
    private void timings$end(CallbackInfo ci) {
        ArenaTimings.saveStepOut(2);
    }
}

@Mixin(ServerLevel.class)
abstract class MetadataTiming {
    @Inject(method = "saveLevelData", at = @At("HEAD"))
    private void timings$begin(CallbackInfo ci) {
        ArenaTimings.saveStepIn(3);
    }

    @Inject(method = "saveLevelData", at = @At("RETURN"))
    private void timings$end(CallbackInfo ci) {
        ArenaTimings.saveStepOut(3);
    }
}

@Mixin(LevelStorageAccess.class)
abstract class LevelFileTiming {
    @Inject(
            method = "saveDataTag(Lnet/minecraft/world/level/storage/WorldData;Ljava/util/UUID;)V",
            at = @At("HEAD"))
    private void timings$begin(CallbackInfo ci) {
        ArenaTimings.saveStepIn(4);
    }

    @Inject(
            method = "saveDataTag(Lnet/minecraft/world/level/storage/WorldData;Ljava/util/UUID;)V",
            at = @At("RETURN"))
    private void timings$end(CallbackInfo ci) {
        ArenaTimings.saveStepOut(4);
    }
}

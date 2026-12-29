package cn.contribution.raid;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/** One short, non-musical warning and one impact cue. No client sound registry. */
final class RaidVoice {
    private RaidVoice() {}

    static SoundEvent windup(RaidThreat foe, boolean second) {
        return switch (foe.habit) {
            case CRASH, PISTON, RUSH, WINCH -> SoundEvents.PISTON_EXTEND;
            case TUSK -> SoundEvents.RAVAGER_ROAR;
            case LID -> SoundEvents.CHEST_OPEN;
            case SURF -> SoundEvents.PLAYER_SPLASH;
            case WICK -> SoundEvents.FIRE_AMBIENT;
            case SPOOL -> SoundEvents.SPIDER_AMBIENT;
            case ICE, RIME, HINGE, PLATE -> SoundEvents.AMETHYST_BLOCK_CHIME;
            case POLAR, REFLECT, TRACE, ECLIPTIC -> SoundEvents.ENCHANTMENT_TABLE_USE;
            case BREATH, SKATE, TIDE, BUOY -> SoundEvents.BREEZE_INHALE;
            case HEAT, CINDERS, POOL, KILN -> SoundEvents.FIRECHARGE_USE;
            case DRUM ->
                    second
                            ? SoundEvents.NOTE_BLOCK_HAT.value()
                            : SoundEvents.NOTE_BLOCK_BASEDRUM.value();
            case QUAKE, WHEEL, BREAKER -> SoundEvents.RAVAGER_STEP;
            case SAND, SPROUT, NURSE, ROOT, BURROW -> SoundEvents.SCULK_CLICKING;
            case STILL, SPORE, KITE, FLARE, DIVE -> SoundEvents.PHANTOM_FLAP;
            case GAZE, LURE, MIRAGE, HUNT, SCOUT -> SoundEvents.BELL_BLOCK;
            case BLOTTING, JAWS -> SoundEvents.FROG_TONGUE;
            case SHIELD, SENTINEL, SCISSOR -> SoundEvents.IRON_GOLEM_STEP;
        };
    }

    static SoundEvent strike(RaidThreat foe) {
        return switch (foe.theme) {
            case DEPOT -> SoundEvents.IRON_GOLEM_ATTACK;
            case FROST -> SoundEvents.TURTLE_EGG_CRACK;
            case FORGE -> SoundEvents.FIRE_EXTINGUISH;
            case GROVE -> SoundEvents.BEE_STING;
            case DUNE -> SoundEvents.RAVAGER_STEP;
            case REEF -> SoundEvents.SLIME_JUMP;
            case BLOOM ->
                    foe == RaidThreat.TAIKO
                            ? SoundEvents.NOTE_BLOCK_BASEDRUM.value()
                            : SoundEvents.FOX_BITE;
            case ARCHIVE -> SoundEvents.EVOKER_CAST_SPELL;
        };
    }
}

package cn.contribution.raid;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Zoglin;

import java.util.HashSet;
import java.util.UUID;

/**
 * The one attackable body of a rig. Its wire identity, bounding box, melee, arrow and knockback
 * handling are vanilla. Only path navigation runs here. RaidOverseer owns decisions and contact
 * windows, so vanilla brain attacks cannot occur in a windup, parry or stagger.
 */
final class RaidBody extends Zoglin {
    private LivingEntity focus;
    private boolean assembled = true;
    private boolean trackingChanged;
    private final HashSet<UUID> viewers = new HashSet<>();

    @Override
    public void startSeenByPlayer(ServerPlayer player) {
        super.startSeenByPlayer(player);
        if (viewers.add(player.getUUID())) trackingChanged = true;
    }

    @Override
    public void stopSeenByPlayer(ServerPlayer player) {
        if (viewers.remove(player.getUUID())) trackingChanged = true;
        super.stopSeenByPlayer(player);
    }

    boolean consumeTrackingChange() {
        boolean changed = trackingChanged;
        trackingChanged = false;
        return changed;
    }

    boolean trackedBy(ServerPlayer player) {
        return viewers.contains(player.getUUID());
    }

    boolean tracked() {
        return !viewers.isEmpty();
    }

    RaidBody(ServerLevel level, RaidThreat foe) {
        super(EntityTypes.ZOGLIN, level);
        setBaby(false);
        getAttribute(Attributes.SCALE).setBaseValue(foe.boss() ? 1.28 : .86);
        setInvisible(true);
        setSilent(true);
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {}

    @Override
    public LivingEntity getTarget() {
        return focus;
    }

    @Override
    public void setTarget(LivingEntity target) {
        focus = target;
    }

    @Override
    protected void updateInvisibilityStatus() {
        super.updateInvisibilityStatus();
        if (assembled) setInvisible(true);
    }

    // Send the outline on the mesh, never the invisible carrier silhouette.
    boolean outline() {
        return super.isCurrentlyGlowing();
    }

    @Override
    public boolean isCurrentlyGlowing() {
        return !assembled && outline();
    }

    void assembled(boolean visibleRig) {
        assembled = visibleRig;
        setInvisible(visibleRig);
        setCustomNameVisible(!visibleRig);
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }
}

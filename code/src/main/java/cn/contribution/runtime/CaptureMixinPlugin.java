package cn.contribution.runtime;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Omit the diagnostic bytecode entirely on production servers, including wrappers and callbacks.
 */
public final class CaptureMixinPlugin implements IMixinConfigPlugin {
    public static final String OBSERVATIONS = "contribution.machineObservations";
    private final boolean observe = Boolean.getBoolean(OBSERVATIONS);

    @Override
    public boolean shouldApplyMixin(String target, String mixin) {
        return switch (mixin) {
            case "cn.contribution.mixin.HopperObservationMixin",
                    "cn.contribution.mixin.PistonObservationMixin",
                    "cn.contribution.mixin.DispenserObservationMixin" ->
                    observe;
            default -> true;
        };
    }

    @Override
    public void onLoad(String mixinPackage) {}

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> mine, Set<String> others) {}

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String name, ClassNode target, String mixin, IMixinInfo info) {}

    @Override
    public void postApply(String name, ClassNode target, String mixin, IMixinInfo info) {}
}

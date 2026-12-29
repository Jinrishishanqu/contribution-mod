package cn.contribution.raid;

import com.mojang.math.Transformation;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;

import org.joml.Vector3f;

import java.util.Locale;

/** One flat, static projection, anchored at the locked cast, never a moving hitbox. */
final class RaidWarning {
    private RaidWarning() {}

    static Display.ItemDisplay draw(ServerLevel level, RaidStrike.Aim aim, boolean ice) {
        String name = ice ? "ice" : aim.spell().shape.name().toLowerCase(Locale.ROOT);
        return project(level, aim, name, ice);
    }

    static Display.ItemDisplay remnant(
            ServerLevel level, RaidStrike.Aim aim, RaidRemnant.Kind kind) {
        return project(level, aim, kind.name().toLowerCase(Locale.ROOT), true);
    }

    private static Display.ItemDisplay project(
            ServerLevel level, RaidStrike.Aim aim, String name, boolean lower) {
        var plane = RaidArt.display(level, "tell_" + name);
        var x = aim.x() + aim.forwardX() * aim.centerOffset();
        var z = aim.z() + aim.forwardZ() * aim.centerOffset();
        // Keep the remnant slightly below live warnings to avoid fighting for the same surface.
        var y = Math.round(aim.y() * 2) * .5 + (lower ? .033 : .058);
        plane.snapTo(x, y, z, RaidStrike.yaw(aim.forwardX(), aim.forwardZ()), 0);
        plane.setTransformation(new Transformation(null, null, new Vector3f(16, 1, 16), null));
        plane.setBrightnessOverride(Brightness.FULL_BRIGHT);
        plane.setWidth(23);
        plane.setHeight(.25F);
        plane.setViewRange(.65F);
        if (level.addFreshEntity(plane)) return plane;
        plane.discard();
        return null;
    }
}

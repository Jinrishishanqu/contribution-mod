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

    static Display.ItemDisplay draw(ServerLevel level, RaidStrike.Aim aim, int slot) {
        String name = aim.spell().shape.name().toLowerCase(Locale.ROOT);
        return project(level, aim, name, false, slot);
    }

    static Display.ItemDisplay remnant(
            ServerLevel level, RaidStrike.Aim aim, RaidRemnant.Kind kind, int slot) {
        return project(level, aim, kind.name().toLowerCase(Locale.ROOT), true, slot);
    }

    // Three named guards can each have a live attack and one persistent patch.
    // Slots belong to the encounter, independent of network entity ids and cast order.
    static double height(double floor, boolean lower, int slot) {
        if (slot < 0 || slot > 2) throw new IllegalArgumentException("Invalid warning slot");
        return Math.round(floor * 2) * .5 + (2 + slot + (lower ? 0 : 3)) / 96.0;
    }

    private static Display.ItemDisplay project(
            ServerLevel level, RaidStrike.Aim aim, String name, boolean lower, int slot) {
        var plane = RaidArt.display(level, "tell_" + name);
        var x = aim.x() + aim.forwardX() * aim.centerOffset();
        var z = aim.z() + aim.forwardZ() * aim.centerOffset();
        // Keep the remnant slightly below live warnings to avoid fighting for the same surface.
        var y = height(aim.y(), lower, slot);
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

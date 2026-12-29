package cn.contribution.raid;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;

/** Shared atlas and voxel pivots from the same source as the item-display models. */
record RaidRig(String key, RaidThreat.Body body, List<Bone> bones) {
    enum Joint {
        CORE,
        HEAD,
        HIND,
        LEG,
        TREAD,
        WHEEL,
        HORN,
        TAIL,
        FIN,
        WING,
        SAIL,
        EAR,
        RIBBON,
        HOOD,
        JAW,
        UPPER,
        TONGUE,
        CROWN,
        VISOR,
        TENDRIL,
        SCROLL,
        PETAL,
        LURE,
        LEAF,
        STING,
        MAGNET,
        SPIN,
        ORBIT,
        VANE,
        VENT,
        BELLOWS,
        PINCER,
        RAM,
        PISTON,
        WINCH,
        HOOK,
        PRESS,
        HAMMER,
        DRUM,
        MALLET
    }

    record Bone(Joint motion, int x, int y, int z, int side) {
        Bone {
            if (motion == null
                    || Math.abs(side) > 1
                    || Math.abs(x) > 24
                    || Math.abs(z) > 24
                    || y < 0
                    || y > 24) throw new IllegalArgumentException("Bad joint " + motion);
        }
    }

    private static final EnumMap<RaidThreat, RaidRig> ALL = new EnumMap<>(RaidThreat.class);

    static {
        try (var stream =
                RaidRig.class.getResourceAsStream("/assets/contribution/raid-rigs.json")) {
            if (stream == null) throw new IOException("Missing raid-rigs.json");
            var list =
                    new Gson()
                            .fromJson(
                                    new InputStreamReader(stream, StandardCharsets.UTF_8),
                                    RaidRig[].class);
            for (var rig : list) {
                var foe = RaidThreat.valueOf(rig.key.toUpperCase(Locale.ROOT));
                if (foe.body != rig.body || ALL.put(foe, rig) != null)
                    throw new IOException(rig.key);
            }
            if (ALL.size() != RaidThreat.values().length) throw new IOException("Incomplete rigs");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }

    RaidRig {
        bones = List.copyOf(bones);
        if (bones.size() < 4 || bones.size() > 7 || bones.getFirst().motion() != Joint.CORE)
            throw new IllegalArgumentException(key);
    }

    static RaidRig forEnemy(RaidThreat foe) {
        return ALL.get(foe);
    }

    String part(int i) {
        return "beast_" + key + "_" + i;
    }
}

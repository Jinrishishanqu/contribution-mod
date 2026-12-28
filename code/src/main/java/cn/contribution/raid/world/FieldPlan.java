package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.List;

/**
 * Authored macro layout in blocks, relative to the centre of a leased area. Odd chunk counts centre
 * the whole field on the same chunk as the previous round. A landmark, two outlying objectives, six
 * approaches and three extractions are permanent. Buildings and cover are generated separately.
 * Each seed selects a group landing or a full set of separate competitive starts.
 */
public record FieldPlan(
        int chunksX,
        int chunksZ,
        Spot landmark,
        Kind remote,
        Spot west,
        Spot east,
        List<Spot> drops,
        List<Site> gates,
        String advice) {
    private static final int MAX_CHUNKS = 23;
    static final int MAX_RADIUS = MAX_CHUNKS * 8 - 1;

    private static final FieldPlan YARD =
            new FieldPlan(
                    17,
                    17,
                    p(0, -32),
                    Kind.POWER,
                    p(-88, 16),
                    p(88, -64),
                    List.of(
                            p(-108, 110),
                            p(110, -108),
                            p(-104, -106),
                            p(110, 106),
                            p(-116, -34),
                            p(112, 12)),
                    List.of(
                            gate(30, 119, 0, "南门 · 排水口"),
                            gate(-44, -119, 1, "北门 · 货运列车"),
                            gate(119, 55, 2, "东门 · 升降机")),
                    "沿轨道找货场，穿车厢断口换线。两座电站分居西站与东北岔道。");
    private static final FieldPlan PORT =
            new FieldPlan(
                    23,
                    17,
                    p(-24, 0),
                    Kind.CONTROL,
                    p(-128, -54),
                    p(112, 52),
                    List.of(
                            p(154, 103),
                            p(-148, -96),
                            p(-150, 103),
                            p(148, -103),
                            p(-158, 10),
                            p(161, -12)),
                    List.of(
                            gate(31, -118, 0, "北岸 · 破冰艇"),
                            gate(-166, 62, 1, "西岸 · 救生筏"),
                            gate(166, -67, 2, "东岸 · 索道")),
                    "东南气象站先开暖气，沿栈桥横渡冰海。西侧灯塔供电，货轮上方可俯瞰冰道。");
    private static final FieldPlan FURNACE =
            new FieldPlan(
                    17,
                    21,
                    p(0, -64),
                    Kind.CONTROL,
                    p(-79, -2),
                    p(73, 90),
                    List.of(
                            p(-103, 142),
                            p(104, -143),
                            p(-109, -134),
                            p(105, 135),
                            p(-114, 32),
                            p(111, -21)),
                    List.of(
                            gate(115, 71, 0, "东侧 · 出料井"),
                            gate(-94, -150, 1, "北侧 · 检修台"),
                            gate(9, 151, 2, "南侧 · 货梯")),
                    "东南启泵，穿炉墙转西泵，再向北进主炉。墙下看条纹缺口，高处过检修桥。");
    private static final FieldPlan GARDEN =
            new FieldPlan(
                    21,
                    21,
                    p(0, 0),
                    Kind.POWER,
                    p(-100, -60),
                    p(100, 60),
                    List.of(
                            p(124, 140),
                            p(-118, -137),
                            p(135, -133),
                            p(-132, 132),
                            p(-142, 18),
                            p(143, -12)),
                    List.of(
                            gate(-149, -96, 0, "西北 · 藤桥"),
                            gate(149, 96, 1, "东门 · 树屋"),
                            gate(4, -150, 2, "北门 · 古井")),
                    "两侧树台的木梯都能登上电源。走树冠看得远，林下靠树根躲箭。");
    private static final FieldPlan TOMB =
            new FieldPlan(
                    23,
                    23,
                    p(0, 56),
                    Kind.CONTROL,
                    p(-116, -48),
                    p(116, -91),
                    List.of(
                            p(147, -146),
                            p(-148, 145),
                            p(-144, -145),
                            p(145, 143),
                            p(-154, 44),
                            p(158, -12)),
                    List.of(
                            gate(-164, -46, 0, "西门 · 驼队"),
                            gate(165, 67, 1, "东门 · 石碑"),
                            gate(12, 165, 2, "南门 · 沙舟")),
                    "先选一侧方尖碑开锁，再沿河谷南下。靠同侧配电室进陵，避开空旷沙脊。");
    private static final FieldPlan REEF =
            new FieldPlan(
                    19,
                    19,
                    p(0, 0),
                    Kind.CONTROL,
                    p(-103, 42),
                    p(105, -39),
                    List.of(
                            p(-126, -14),
                            p(127, 14),
                            p(-118, -121),
                            p(117, 121),
                            p(-119, 120),
                            p(121, -116)),
                    List.of(
                            gate(0, 23, 0, "内环 · 潜艇"),
                            gate(131, -92, 1, "东北 · 潮闸"),
                            gate(0, -134, 2, "北门 · 升降井")),
                    "穿错位拱门进环心。内环潜艇常开，取核心还要配电和对岸的引潮台。");
    private static final FieldPlan TOWN =
            new FieldPlan(
                    21,
                    17,
                    p(20, 0),
                    Kind.CONTROL,
                    p(-99, -67),
                    p(93, 74),
                    List.of(
                            p(-139, -106),
                            p(141, 107),
                            p(139, -106),
                            p(-137, 106),
                            p(-143, 9),
                            p(145, -12)),
                    List.of(
                            gate(149, 56, 0, "东门 · 渡口"),
                            gate(-46, 118, 1, "南门 · 钟亭"),
                            gate(-146, -52, 2, "西门 · 山道")),
                    "在西北或东南街口点灯，穿过河岸集市到钟楼。街角挡箭，屋脊可绕后。");
    private static final FieldPlan LIBRARY =
            new FieldPlan(
                    17,
                    19,
                    p(0, 0),
                    Kind.CONTROL,
                    p(-63, 97),
                    p(69, -94),
                    List.of(
                            p(99, 123),
                            p(-106, -121),
                            p(111, -117),
                            p(-104, 121),
                            p(-115, 14),
                            p(114, -9)),
                    List.of(
                            gate(-55, -129, 0, "西北 · 还书口"),
                            gate(-119, -54, 1, "西门 · 螺旋梯"),
                            gate(118, 62, 2, "东门 · 观星台")),
                    "南北分馆查索引，进中庭按白楣穿门。星页所在的藏品间每局变化。");

    public static FieldPlan of(Theme t) {
        return switch (t) {
            case DEPOT -> YARD;
            case FROST -> PORT;
            case FORGE -> FURNACE;
            case GROVE -> GARDEN;
            case DUNE -> TOMB;
            case REEF -> REEF;
            case BLOOM -> TOWN;
            case ARCHIVE -> LIBRARY;
        };
    }

    public int radiusX() {
        return chunksX * 8 - 1;
    }

    public int radiusZ() {
        return chunksZ * 8 - 1;
    }

    public String size() {
        return chunksX + " × " + chunksZ + " 区块";
    }

    private static Spot p(int x, int z) {
        return new Spot(x, z);
    }

    private static Site gate(int x, int z, int cost, String name) {
        return new Site(p(x, z), Kind.EXIT, name, cost);
    }
}

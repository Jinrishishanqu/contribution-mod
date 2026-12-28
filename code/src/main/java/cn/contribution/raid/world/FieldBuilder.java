package cn.contribution.raid.world;

import cn.contribution.raid.world.RaidLayout.CacheRole;
import cn.contribution.raid.world.RaidLayout.Kind;
import cn.contribution.raid.world.RaidLayout.Site;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Compose a regional map around the main encounter without stretching its indoor geometry. */
final class FieldBuilder extends MapBrush {
    static final int OUTPOSTS = 12;
    private final FieldPlan plan;
    private final PlotGrid grid;

    FieldBuilder(RaidLayout map) {
        super(map, new Random(map.seed() ^ 0x3D27FC9134L));
        plan = map.theme().field();
        grid = new PlotGrid(map);
    }

    void build(RaidLayout landmark) {
        grid.claim(plan.landmark(), 56);
        var centers = new ArrayList<>(List.of(plan.landmark(), plan.west(), plan.east()));
        for (var p : plan.drops()) {
            int dx = p.x() > 0 ? -1 : 1, dz = p.z() > 0 ? -1 : 1;
            grid.claim(p.x() - dx * 6, p.z() - dz * 6, p.x() + dx * 23, p.z() + dz * 21);
            centers.add(p);
        }
        for (var s : plan.gates()) {
            grid.claim(s.at(), 8);
            centers.add(s.at());
        }
        for (var p : List.of(plan.west(), plan.east())) grid.claim(p, 17);

        var towns = new ArrayList<Spot>(OUTPOSTS);
        for (int i = 0; i < OUTPOSTS; i++) {
            var point = grid.settlement(rng, centers);
            grid.claim(point, 11);
            centers.add(point);
            towns.add(point);
        }

        var terrain = new FieldTerrain(l, grid);
        terrain.build();
        l.placeLandmark(landmark);
        for (var p : plan.drops()) landing(p);
        for (int side : SIDES) station(side, side < 0 ? plan.west() : plan.east());
        var names = new ArrayList<>(names());
        Collections.shuffle(names, rng);
        var buildings = new FieldBuildings(l, rng);
        for (int i = 0; i < towns.size(); i++) {
            var point = towns.get(i);
            buildings.build(point.x(), point.z(), names.get(i), i);
        }
        for (var s : plan.gates()) exit(s.at().x(), s.at().z(), s.value(), s.name());
    }

    private List<String> names() {
        String names =
                switch (theme) {
                    case DEPOT -> "转运一站 卸载棚 箱检棚 集装库 信号房 备货所 空轨站 箱号库 夜班站 分包仓 料单房 邮袋库";
                    case FROST -> "冰网铺 灯油仓 海图所 雪橇屋 风帆坞 潮痕哨 鲸骨亭 引水屋 索具库 冬泊所 瞭冰站 白桦坞";
                    case FORGE -> "还原炉 料斗间 鼓风间 铁水罐 炉压站 风冷塔 除渣站 旧锅炉 引流井 油泵间 铸模所 副熔炉";
                    case GROVE -> "蜂巢树屋 花粉站 嫩芽所 琥珀树庭 长蔓居 花萼台 落籽亭 繁叶台 蝶翼园 藤根阁 月露台 森语阁";
                    case DUNE -> "祭火坛 盐商墓 猎鹰龛 陪陵 哨骑墓 石像园 文官墓 旅者陵 西风龛 砂金陵 井神殿 守陵台";
                    case REEF -> "沉星庭 海螺厅 听潮廊 断柱庭 珍珠台 鲸歌亭 白浪殿 灯鱼井 海盐厅 月贝庭 滤潮间 古潜台";
                    case BLOOM -> "绸庄 竹器行 茶肆 雨具铺 糖坊 夜粥店 琴行 行脚客栈 铜镜铺 果子店 纸伞行 桃花酒坊";
                    case ARCHIVE -> "航历馆 新月厅 时计室 天文台 铭文馆 光谱所 守夜堂 古地图馆 星沙馆 天琴厅 缺页馆 借阅室";
                };
        return List.of(names.split(" "));
    }

    // Every approach has a short scavenging line. No station or exit sits in a deployment pad.
    private void landing(Spot p) {
        int dx = p.x() > 0 ? -1 : 1, dz = p.z() > 0 ? -1 : 1;
        int x = p.x() + dx * 13, z = p.z() + dz * 11;
        for (int i = -3; i <= 3; i++) {
            at(x + i, 0, z, theme.paint);
            at(x, 0, z + i, theme.paint);
            if (i % 3 == 0) at(x + i, 4, z, theme.wall);
        }
        for (int s : SIDES) {
            lamp(x + s * 4, z, 5, theme.wall);
            box(x + s * 4, 1, z - 2, x + s * 4, 1, z + 2, theme.wall);
        }
        box(x - 4, 4, z - 1, x + 4, 4, z + 1, theme.wall);
        box(x - 2, 4, z, x + 2, 4, z, theme.paint);
        at(x, 3, z, LIGHT);
        supply(x - 2 * dx, z - 2 * dz, CacheRole.PATROL, "前哨巡检箱");
        supply(x + 2 * dx, z + 5 * dz, CacheRole.TRANSPORT, "前哨运输箱");
    }

    private void supply(int x, int z, CacheRole role, String name) {
        at(x, 0, z, "white_concrete");
        at(x, 1, z, "barrel");
        l.site(new Site(new Spot(x, z), Kind.CACHE, name, 0, 1, role));
    }

    private void station(int s, Spot p) {
        int x = p.x(), z = p.z();
        boolean tower = theme == Theme.GROVE;
        String wall = tower ? "stripped_jungle_log" : theme.wall;
        String accent = s < 0 ? "light_blue_concrete" : "yellow_concrete";
        for (int dx : SIDES)
            for (int dz : SIDES) {
                int a = x + dx * 6, b = z + dz * 6;
                column(a, b, tower ? 12 : 9, wall);
                at(a, 3, b, LIGHT);
                at(a, 7, b, theme.paint);
                box(a, 9, b, x, 9, b, wall);
                box(a, 9, b, a, 9, z, wall);
                box(a, 10, b, x, 10, b, accent);
                if (!tower) box(a, 1, b - dz, a, 2, b - 3 * dz, wall);
                if (theme == Theme.DUNE) {
                    column(a, b, 14, "cut_sandstone");
                    at(a, 14, b, GOLD);
                    at(a, 12, b, WARM);
                }
                if (theme == Theme.ARCHIVE) box(a - dx, 1, b, a - 3 * dx, 4, b, "bookshelf");
                if (theme == Theme.FORGE)
                    box(a - 2 * dx, 5, b, a - 2 * dx, 8, b, "waxed_cut_copper");
                if (theme == Theme.BLOOM) at(a, 8, b - dz, "lantern@hanging");
            }
        for (int i : SIDES) {
            cache(x + i * 4, z + i * 4, i < 0 ? 0 : 1, i < 0 ? "补给桶" : "站务备件");
            box(x + i * 2, 0, z - 6, x + i * 2, 0, z + 6, accent);
        }
        if (plan.remote() == Kind.CONTROL) {
            control(s, x, z);
            l.zone(x, z, (s < 0 ? "西" : "东") + theme.control());
        } else {
            if (tower) {
                for (int i : SIDES)
                    for (int k : SIDES) {
                        disk(x + i * 6, 12, z + k * 6, 5, "jungle_leaves");
                        disk(x + i * 6, 13, z + k * 6, 4, "flowering_azalea_leaves");
                    }
                bridge(x, z, true, 14, "jungle_planks", "jungle_fence_ew");
                bridge(x, z, false, 14, "jungle_planks", "jungle_fence_ns");
                box(x - 4, 5, z - 4, x + 4, 5, z + 4, "jungle_planks");
                box(x - 4, 6, z - 4, x + 4, 6, z + 4, null);
            } else {
                disk(x, 10, z, 5, "waxed_copper_grate");
                for (int a : SIDES)
                    for (int b : SIDES)
                        box(x + 5 * a, 1, z + 4 * b, x + 6 * a, 3, z + 4 * b, "waxed_cut_copper");
            }
            int h = tower ? 6 : 1;
            String title = (s < 0 ? "西" : "东") + (tower ? "树冠配电台" : "货场配电室");
            at(x, h - 1, z, accent);
            at(x, h, z, "lodestone");
            l.site(new Site(p, Kind.POWER, title, s < 0 ? 1 : 2, h, CacheRole.STANDARD));
            l.zone(x, z, title);
        }
    }
}

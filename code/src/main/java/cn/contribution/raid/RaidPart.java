package cn.contribution.raid;

import cn.contribution.raid.world.RaidLayout.Theme;

/** Mutually exclusive field use or resale. The stable storage key is always the original good. */
enum RaidPart {
    SNARE("绊索", "脚下设伏 45 秒，首个踩中的普通守卫定身 5 秒"),
    ARROWS("改装箭头", "给本局箭槽补 6 支箭，不生成可带出物资"),
    BYPASS("旁路接线", "下次亲自通电时不招增援，不会阻止其他人触发警报"),
    DRILL("液压开矿", "靠近可见铜矿破矿，损毁副格，发光 6 秒并惊动守卫"),
    SCAN("货单扫描", "追踪 80 格内未开过的普通或中级桶中总卖价最高的一桶"),
    PASS("撤离存根", "同一绿垫累计可离开 5 秒，离垫暂停，换垫清零");
    final String title, detail;

    RaidPart(String title, String detail) {
        this.title = title;
        this.detail = detail;
    }

    /**
     * The outer transport bin teaches a useful local choice. Its side slots still roll normally.
     */
    static Goods transport(Theme theme) {
        return switch (theme) {
            case DEPOT -> Goods.FUSE;
            case FROST -> Goods.TICKET;
            case FORGE -> Goods.GAUGE;
            case GROVE -> Goods.CABLE;
            case DUNE -> Goods.BOLT;
            case REEF -> Goods.SEAL;
            case BLOOM -> Goods.BELT;
            case ARCHIVE -> Goods.SHARD;
        };
    }
}

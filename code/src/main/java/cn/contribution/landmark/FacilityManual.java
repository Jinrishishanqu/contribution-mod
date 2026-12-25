package cn.contribution.landmark;

import static cn.contribution.landmark.Landmark.*;

import java.util.*;

/** The same field definitions drive validation, the editor and the read-only view. */
record FacilityManual(
        Landmark item,
        long revision,
        String editor,
        long updated,
        String placeServer,
        String placeDimension,
        Map<String, String> fields) {

    static final int NOTE_LENGTH = 168;

    record Field(String key, String label, int length) {}

    enum Chapter {
        GOODS(
                "物资",
                "物品用顿号分隔。名称和物品 ID 都可以填写，主副产物可用来反查设施。",
                new Field("products", "主要产物", 62),
                new Field("byproducts", "副产物", 40),
                new Field("materials", "原料与耗材", 50),
                new Field("rate_text", "参考效率与单位", 26)),
        STORAGE(
                "仓储",
                "只填对外供应的库存和物资别名。核实后可标记日期，不代表实时有货。",
                new Field("stored_goods", "仓储物资", 88),
                new Field("product_aliases", "物资别名", 62)),
        PLACES(
                "位置",
                "填写 X Y Z 三个整数，用空格分隔。留空可清除位置。",
                new Field("entrance", "入口", 30),
                new Field("controls", "开关", 30),
                new Field("waiting", "挂机点", 30),
                new Field("pickup", "取货点", 30)),
        STEPS(
                "启停",
                "建议写明准备步骤、停止条件和安全停机顺序。",
                new Field("turn_on", "启动说明", 88),
                new Field("turn_off", "停机说明", 88)),
        RULES(
                "须知",
                "说明使用限制、依赖的其他设施编号或维护联系方式。",
                new Field("precautions", "注意事项", 88),
                new Field("dependencies", "关联设施与维护", 86));

        final String label;
        final String hint;
        final List<Field> fields;

        Chapter(String label, String hint, Field... fields) {
            this.label = label;
            this.hint = hint;
            this.fields = List.of(fields);
        }

        static Chapter parse(String name) {
            for (var ch : values()) if (ch.key().equals(name)) return ch;
            throw new IllegalArgumentException("请选择物资、仓储、位置、启停或须知。");
        }

        String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    record Note(long id, UUID author, String name, long posted, String message) {
        boolean removable(Landmark item, Player viewer) {
            return item.archived() == 0
                    && !message.isEmpty()
                    && (author.equals(viewer.id()) || item.manage(viewer));
        }
    }

    record Notes(Landmark item, List<Note> entries, boolean more) {}

    record Matches(String keyword, List<MaterialNavigation.Result> entries, boolean more) {}

    String value(Field field) {
        return fields.getOrDefault(field.key(), "");
    }

    boolean moved() {
        var p = item.data().point();
        return Boolean.parseBoolean(fields.get("place_review"))
                || !placeServer.isEmpty()
                        && (!p.server().equals(placeServer)
                                || !p.dimension().equals(placeDimension));
    }

    String placesRealm() {
        return placeServer.isEmpty()
                ? item.data().point().realm()
                : new Point(placeServer, placeDimension, 0, 0, 0).realm();
    }

    static List<String> validate(Chapter chapter, List<String> values) {
        if (chapter.fields.size() != values.size())
            throw new IllegalArgumentException("表单内容不完整。请勿输入竖线。");
        var result = new ArrayList<String>();
        for (int i = 0; i < values.size(); i++) {
            var f = chapter.fields.get(i);
            String value = text(f.label(), values.get(i), f.length());
            if (chapter == Chapter.PLACES && !value.isEmpty()) value = position(f.label(), value);
            result.add(value);
        }
        return List.copyOf(result);
    }

    private static String position(String label, String value) {
        String[] xyz = value.split("[\\s,，]+");
        try {
            if (xyz.length == 3) {
                int x = Integer.parseInt(xyz[0]),
                        y = Integer.parseInt(xyz[1]),
                        z = Integer.parseInt(xyz[2]);
                if (Math.abs((long) x) <= 30_000_000
                        && Math.abs((long) z) <= 30_000_000
                        && y >= -2048
                        && y <= 2047) return x + " " + y + " " + z;
            }
        } catch (NumberFormatException invalid) {
            // Return the same correction for non-integers and out-of-range coordinates.
        }
        throw new IllegalArgumentException(label + "坐标无效，请按 X Y Z 填写三个有效整数。");
    }

    static String noteText(String value) {
        String message = text("手写记录", value, NOTE_LENGTH);
        if (message.isEmpty()) throw new IllegalArgumentException("记录内容不能为空。");
        return message;
    }
}

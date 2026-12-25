package cn.contribution.landmark;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/** The server owns the creator, realm, revision and collaborator permissions. */
record Landmark(
        long id,
        long revision,
        UUID owner,
        String creator,
        String lastEditor,
        int archived,
        long created,
        long updated,
        Details data,
        Map<UUID, String> collaborators) {
    static final List<String> TYPES =
            List.of("建筑", "机器", "功能设施", "交通", "仓储", "农场", "景观", "遗址", "其他");
    static final List<String> ACCESS = List.of("开放", "请先联系", "维护中", "暂停参观");
    static final List<String> SCOPES = List.of("全部", "我能编辑", "已归档");
    static final int PAGE_SIZE = 6;
    private static final ZoneOffset ZONE = ZoneOffset.ofHours(8);
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
                    .withResolverStyle(ResolverStyle.STRICT);

    record Player(UUID id, boolean admin) {}

    record Point(String server, String dimension, int x, int y, int z) {
        Point {
            if (server == null
                    || !server.matches("[a-zA-Z0-9_.-]{1,64}")
                    || dimension == null
                    || dimension.length() > 256
                    || !dimension.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))
                throw new IllegalArgumentException("服务端或维度标识无效。");
            if (Math.abs((long) x) > 30_000_000
                    || Math.abs((long) z) > 30_000_000
                    || y < -2048
                    || y > 2047)
                throw new IllegalArgumentException("坐标超出范围，横坐标和纵坐标限正负三千万，高度限 -2048 至 2047。");
        }

        String realm() {
            return server
                    + " · "
                    + switch (dimension) {
                        case "minecraft:overworld" -> "主世界";
                        case "minecraft:the_nether" -> "下界";
                        case "minecraft:the_end" -> "末地";
                        default -> dimension;
                    };
        }

        String position() {
            return x + " " + y + " " + z;
        }
    }

    /** Builder and designer credits can name external authors who have never joined. */
    record Details(
            String name,
            String type,
            String access,
            Point point,
            long completion,
            String builders,
            String designers,
            String introduction,
            String instructions) {
        Details {
            name = text("名称", name, 40);
            if (name.isEmpty()) throw new IllegalArgumentException("请填写名称。");
            choice(type, TYPES);
            choice(access, ACCESS);
            if (point == null || completion < 0 || completion > Instant.now().getEpochSecond() + 60)
                throw new IllegalArgumentException("落成时间须在 1970 年至当前之间。");
            builders = names(builders, false);
            designers = names(designers, false);
            introduction = text("介绍", introduction, 90);
            instructions = text("须知", instructions, 90);
        }
    }

    record Query(String keyword, String server, String type, String access, String scope) {
        static final Query ALL = new Query("", "", "全部", "全部", "全部");
        static final Query HISTORY = new Query("", "", "全部", "全部", "已归档");

        Query {
            keyword = text("关键词", keyword, 40);
            server = text("服务器", server, 64);
            if (!server.isEmpty() && !server.matches("[A-Za-z0-9_.-]{1,64}"))
                throw new IllegalArgumentException("请填写服务器编号或留空。");
            if (!"全部".equals(type)) choice(type, TYPES);
            if (!"全部".equals(access)) choice(access, ACCESS);
            choice(scope, SCOPES);
        }
    }

    record Card(long id, String name, String type, String access, Point point, int archived) {}

    record Page(List<Card> cards, boolean next) {}

    record Receipt(long id, boolean ok, String message) {}

    boolean manage(Player viewer) {
        return viewer.admin || owner.equals(viewer.id);
    }

    boolean edit(Player viewer) {
        return archived == 0 && (manage(viewer) || collaborators.containsKey(viewer.id));
    }

    boolean visible(Player viewer) {
        return archived != 2 || manage(viewer);
    }

    boolean canArchive(Player viewer) {
        return manage(viewer) && (archived != 2 || viewer.admin);
    }

    String editors() {
        return String.join(",", collaborators.values());
    }

    static String date(long time) {
        return DATE.format(Instant.ofEpochSecond(time).atOffset(ZONE));
    }

    static long parseDate(String value) {
        try {
            return LocalDateTime.parse(value.trim(), DATE).toEpochSecond(ZONE);
        } catch (DateTimeParseException bad) {
            throw new IllegalArgumentException("请按 年-月-日 时:分 填写北京时间。");
        }
    }

    static String text(String label, String input, int limit) {
        if (input == null
                || input.length() > limit
                || input.codePoints()
                        .anyMatch(
                                c ->
                                        c == '|'
                                                || c == '§'
                                                || Character.isISOControl(c)
                                                || Character.getType(c) == Character.FORMAT
                                                || Character.getType(c) == Character.SURROGATE
                                                || Character.getType(c) == Character.LINE_SEPARATOR
                                                || Character.getType(c)
                                                        == Character.PARAGRAPH_SEPARATOR))
            throw new IllegalArgumentException(label + "最多 " + limit + " 字，不接受竖线、换行、格式符或控制字符。");
        return input.strip();
    }

    static String names(String value, boolean permission) {
        int limit = permission ? 80 : 64;
        String source = text(permission ? "共同编辑人" : "署名", value, limit);
        var result = new LinkedHashMap<String, String>();
        for (String portion : source.split("[,，、]")) {
            String name = portion.strip();
            if (name.isBlank()) continue;
            if (permission && !name.matches("[A-Za-z0-9_]{1,16}"))
                throw new IllegalArgumentException("共同编辑人须填已有账户的游戏名，多人用逗号隔开。");
            result.putIfAbsent(name.toLowerCase(Locale.ROOT), name);
        }
        if (permission && result.size() > 4) throw new IllegalArgumentException("最多添加四位共同编辑人。");
        return String.join(",", result.values());
    }

    static List<String> collaborators(String names) {
        String list = names(names, true);
        return list.isEmpty() ? List.of() : Arrays.asList(list.split(","));
    }

    static void choice(String value, List<String> options) {
        if (value == null || !options.contains(value))
            throw new IllegalArgumentException("请使用列表内的选项。");
    }
}

package cn.contribution.event;

import static cn.contribution.chronicle.ChronicleService.ZONE;

import java.time.*;
import java.time.format.*;
import java.util.*;

final class EventModel {
    private EventModel() {}

    enum Action {
        JOIN,
        LEAVE,
        ARRIVE
    }

    enum ListKind {
        UPCOMING,
        MINE,
        HISTORY
    }

    record Place(String server, String dimension, int x, int y, int z) {
        Place {
            if (Math.abs((long) x) > 30000000
                    || Math.abs((long) z) > 30000000
                    || y < -2048
                    || y > 2047) throw new IllegalArgumentException("坐标超出服务器范围");
        }

        String coords() {
            return x + " " + y + " " + z;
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

        String display() {
            return realm() + " · " + coords();
        }

        boolean near(Place p) {
            long dx = x - p.x, dy = y - p.y, dz = z - p.z;
            return server.equals(p.server)
                    && dimension.equals(p.dimension)
                    && dx * dx + dy * dy + dz * dz <= 32L * 32;
        }
    }

    record Actor(UUID id, boolean admin, Place here) {}

    record Plan(
            String title,
            String description,
            long start,
            long end,
            int capacity,
            long facility,
            Place place) {
        Plan {
            title = clean(title, 32);
            description = clean(description, 96);
            if (title.isEmpty()) throw new IllegalArgumentException("请填写活动标题");
            if (capacity < 1 || capacity > 64) throw new IllegalArgumentException("名额范围为 1 至 64 人");
            if (facility < 0) throw new IllegalArgumentException("设施编号无效");
            if (start < 0 || end <= start || end - start > 604800)
                throw new IllegalArgumentException("时长须为 1 至 10080 分钟");
        }

        Plan resolved(Place p) {
            return new Plan(title, description, start, end, capacity, facility, p);
        }

        String venue() {
            return facility > 0 ? "#" + facility : place.coords();
        }
    }

    record Guest(UUID id, String name, boolean arrived) {}

    record Event(
            long id,
            long revision,
            String creator,
            Plan plan,
            boolean cancelled,
            boolean recorded) {
        boolean active(long now) {
            return !cancelled && !recorded && now < plan.end;
        }

        String status(long now) {
            if (cancelled) return "已取消";
            if (!active(now)) return "已结束";
            return now < plan.start ? "报名中" : "进行中";
        }
    }

    record Card(Event event, int joined, boolean mine) {}

    record Page(ListKind kind, int page, List<Card> cards, boolean more, long now) {}

    record Detail(Event event, List<Guest> guests, long now) {
        Guest participant(UUID who) {
            return guests.stream().filter(p -> p.id.equals(who)).findFirst().orElse(null);
        }

        long attended() {
            return guests.stream().filter(Guest::arrived).count();
        }
    }

    record Receipt(long id, boolean ok, String message, boolean retryable) {
        Receipt(long id, boolean ok, String message) {
            this(id, ok, message, false);
        }
    }

    static Receipt correction(long id, String reason) {
        return new Receipt(id, false, reason, true);
    }

    static Receipt fail(long id, String message) {
        return new Receipt(id, false, message);
    }

    static String clean(String raw, int max) {
        if (raw.length() > max
                || raw.indexOf('|') >= 0
                || raw.indexOf('§') >= 0
                || raw.codePoints()
                        .anyMatch(
                                cp ->
                                        Character.isISOControl(cp)
                                                || Character.getType(cp) == Character.FORMAT
                                                || Character.getType(cp) == Character.SURROGATE
                                                || Character.getType(cp) == Character.LINE_SEPARATOR
                                                || Character.getType(cp)
                                                        == Character.PARAGRAPH_SEPARATOR))
            throw new IllegalArgumentException("请使用单行纯文本，不要填写竖线或格式控制符");
        return raw.strip();
    }

    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
                    .withResolverStyle(ResolverStyle.STRICT);

    static String date(long second) {
        return DATE.format(Instant.ofEpochSecond(second).atZone(ZONE));
    }

    static Plan parse(String text, Place base, Place here) {
        String[] parts = text.split("\\|", -1);
        if (parts.length != 7 || !parts[6].equals("."))
            throw new IllegalArgumentException("请核对活动表单，内容不能包含竖线");
        try {
            long start = LocalDateTime.parse(parts[1].strip(), DATE).atZone(ZONE).toEpochSecond();
            long end = start + Integer.parseInt(parts[2].strip()) * 60L;
            int capacity = Integer.parseInt(parts[3].strip());
            String venue = parts[4].strip();
            long facility = 0;
            Place place = base;
            if (venue.startsWith("#")) {
                facility = Long.parseLong(venue.substring(1));
                if (facility <= 0) throw new IllegalArgumentException("设施编号应为正整数");
            } else if (venue.equals("这里")) place = here;
            else {
                var coords = venue.split("[,，\\s]+");
                if (coords.length != 3) throw new IllegalArgumentException("位置请填 XYZ、#设施编号或「这里」");
                place =
                        new Place(
                                base.server,
                                base.dimension,
                                Integer.parseInt(coords[0]),
                                Integer.parseInt(coords[1]),
                                Integer.parseInt(coords[2]));
            }
            return new Plan(parts[0], parts[5], start, end, capacity, facility, place);
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("开始时间请按北京时间填写，例如 2027-01-01 19:30");
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("时长、名额、设施编号和坐标须填写整数");
        }
    }
}

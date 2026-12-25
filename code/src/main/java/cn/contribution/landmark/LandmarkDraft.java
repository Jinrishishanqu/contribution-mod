package cn.contribution.landmark;

import static cn.contribution.landmark.Landmark.*;

import java.time.Instant;
import java.util.Arrays;
import java.util.UUID;

/** A per-connection form. No world interaction or authority comes from a text field. */
final class LandmarkDraft {
    enum Step {
        BASICS,
        NOTES,
        CREDITS,
        REVIEW,
        ARCHIVE,
        DELETE,
        SEAL
    }

    final long id;
    final long revision;
    final boolean manage;
    final String creator;
    final boolean restore;
    final UUID request = UUID.randomUUID();
    Step step = Step.BASICS;
    Point point;
    String name = "";
    String type = TYPES.getFirst();
    String access = ACCESS.getFirst();
    long completion;
    String builders = "";
    String designers = "";
    String editors = "";
    String intro = "";
    String rules = "";

    LandmarkDraft(String author, Point location) {
        id = revision = 0;
        manage = true;
        creator = author;
        point = location;
        completion = Instant.now().getEpochSecond();
        restore = false;
    }

    LandmarkDraft(Landmark source, Player actor, boolean archive) {
        id = source.id();
        revision = source.revision();
        manage = source.manage(actor);
        creator = source.creator();
        Details d = source.data();
        name = d.name();
        type = d.type();
        access = d.access();
        point = d.point();
        completion = d.completion();
        builders = d.builders();
        designers = d.designers();
        editors = source.editors();
        intro = d.introduction();
        rules = d.instructions();
        restore = source.archived() != 0;
        if (archive) step = Step.ARCHIVE;
    }

    Details details() {
        return new Details(
                name, type, access, point, completion, builders, designers, intro, rules);
    }

    // Use a trailing marker to preserve empty optional fields through vanilla command trimming.
    static String[] fields(String input, int count) {
        String[] parts = input.split("\\|", -1);
        if (parts.length != count + 2 || !".".equals(parts[count + 1]))
            throw new IllegalArgumentException("输入格式有误，不能包含半角竖线。");
        return Arrays.copyOfRange(parts, 1, parts.length - 1);
    }

    static Query filter(String input) {
        String[] f = fields(input, 5);
        return new Query(f[0], f[1], f[2], f[3], f[4]);
    }

    void next(String input, Point current) {
        if ("back".equals(input)) {
            step =
                    switch (step) {
                        case NOTES -> Step.BASICS;
                        case CREDITS -> Step.NOTES;
                        case REVIEW -> manage ? Step.CREDITS : Step.NOTES;
                        default -> throw new IllegalArgumentException("请重新打开编辑页。");
                    };
            return;
        }
        switch (step) {
            case BASICS -> {
                String[] f = fields(input, 7);
                choice(f[1], TYPES);
                choice(f[2], ACCESS);
                name = text("名称", f[0], 40);
                type = f[1];
                access = f[2];
                if (input.startsWith("here|")) {
                    completion = parseDate(f[6]);
                    point = current;
                    return;
                }
                if (name.isEmpty()) throw new IllegalArgumentException("请填写设施名称。");
                try {
                    point =
                            new Point(
                                    point.server(),
                                    point.dimension(),
                                    Integer.parseInt(f[3].strip()),
                                    Integer.parseInt(f[4].strip()),
                                    Integer.parseInt(f[5].strip()));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("坐标必须是三个整数。");
                }
                completion = parseDate(f[6]);
                details();
                step = Step.NOTES;
            }
            case NOTES -> {
                String[] f = fields(input, 2);
                intro = text("介绍", f[0], 90);
                rules = text("须知", f[1], 90);
                step = manage ? Step.CREDITS : Step.REVIEW;
            }
            case CREDITS -> {
                String[] f = fields(input, 3);
                builders = names(f[0], false);
                designers = names(f[1], false);
                editors = names(f[2], true);
                step = Step.REVIEW;
            }
            default -> throw new IllegalArgumentException("请使用核对页上的确认按钮。");
        }
    }
}

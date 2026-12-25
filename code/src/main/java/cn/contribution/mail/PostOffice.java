package cn.contribution.mail;

import static cn.contribution.account.AccountService.uuidBytes;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Types;
import java.util.Map;
import java.util.UUID;

/**
 * Transactional outbox. No server callbacks, recipients enumeration or network I/O in a producer.
 */
public final class PostOffice {
    private PostOffice() {}

    static final Map<String, String> labels =
            Map.ofEntries(
                    Map.entry("weekly", "服务器周报"),
                    Map.entry("event", "活动中心"),
                    Map.entry("auction", "三日拍卖"),
                    Map.entry("stock", "股票市场"),
                    Map.entry("profile", "个人主页"),
                    Map.entry("facility", "设施管理"),
                    Map.entry("task", "任务大厅"),
                    Map.entry("award", "荣誉与收藏"),
                    Map.entry("admin", "管理组"),
                    Map.entry("letter", "玩家来信"));

    public static void send(
            Connection c,
            UUID recipient,
            String key,
            String category,
            String subject,
            String body,
            String action)
            throws SQLException {
        if (!labels.containsKey(category) || "letter".equals(category) || "admin".equals(category))
            throw new IllegalArgumentException("Invalid system sender");
        insert(
                c,
                key,
                category,
                null,
                labels.get(category),
                recipient,
                "",
                limit(subject, 64),
                limit(body, 512),
                action == null ? "" : action);
    }

    private static String limit(String text, int max) {
        if (text.length() <= max) return text;
        int i = max - 1;
        if (Character.isHighSurrogate(text.charAt(i - 1))) i--;
        return text.substring(0, i) + "…";
    }

    // Only internal, read-only routes can be followed directly. Text entered by a player is never a
    // command.
    static boolean destination(String action) {
        return action.isEmpty()
                || action.matches(
                        "(?:weekly|event) view [0-9]{1,19}|stock(?: watch| portfolio| album|"
                            + " record)?|shop auction|profile(?: album)?|facility"
                            + " (?:todo|reported|ticket [0-9]+)|task(?: challenge)?|honor|chronicle"
                            + " tickets");
    }

    static void insert(
            Connection c,
            String key,
            String category,
            UUID sender,
            String from,
            UUID receiver,
            String to,
            String subject,
            String body,
            String action)
            throws SQLException {
        if (!key.matches("[A-Za-z0-9_.:-]{1,180}")
                || !destination(action)
                || subject.length() > 64
                || body.length() > 512
                || from.length() > 32
                || to.length() > 16
                || action.length() > 128)
            throw new IllegalArgumentException("Invalid postal envelope");
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " post_letter(source_key,category,sender_uuid,sender_name,receiver_uuid,receiver_name,subject,message,destination,posted_at)"
                            + " VALUES(?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP(6)) ON DUPLICATE KEY"
                            + " UPDATE source_key=VALUES(source_key)")) {
            q.setString(1, key);
            q.setString(2, category);
            if (sender == null) q.setNull(3, Types.BINARY);
            else q.setBytes(3, uuidBytes(sender));
            q.setString(4, from);
            if (receiver == null) q.setNull(5, Types.BINARY);
            else q.setBytes(5, uuidBytes(receiver));
            q.setString(6, to);
            q.setString(7, subject);
            q.setString(8, body);
            q.setString(9, action);
            q.executeUpdate();
        }
    }
}

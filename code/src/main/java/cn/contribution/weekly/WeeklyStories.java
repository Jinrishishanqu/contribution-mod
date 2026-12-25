package cn.contribution.weekly;

import static cn.contribution.weekly.WeeklyService.*;

import java.sql.*;
import java.util.*;

/** Resolve public links again when an edition is opened. No copies of names survive removal. */
final class WeeklyStories {
    private WeeklyStories() {}

    static List<Story> links(Connection c, long week, long until) throws SQLException {
        var out = new ArrayList<Story>();
        select(
                c,
                out,
                week,
                until,
                "SELECT event_id,occurred_at,headline FROM community_event WHERE hidden=FALSE AND"
                        + " category IN ('manual','milestone') AND occurred_at>=? AND occurred_at<?"
                        + " ORDER BY occurred_at DESC,event_id DESC LIMIT 2",
                "大事记",
                "chronicle view ");
        select(
                c,
                out,
                week,
                until,
                "SELECT landmark_id,created_at,name FROM landmark WHERE archived=0 AND"
                    + " created_at>=? AND created_at<? ORDER BY created_at DESC,landmark_id DESC"
                    + " LIMIT 2",
                "新登记",
                "facility view ");
        select(
                c,
                out,
                week,
                until,
                "SELECT f.repair_id,f.closed_at,l.name FROM facility_repair f JOIN landmark l ON"
                        + " l.landmark_id=f.landmark_id WHERE l.archived=0 AND f.closed_at>=? AND"
                        + " f.closed_at<? ORDER BY f.closed_at DESC,f.repair_id DESC LIMIT 1",
                "已修复",
                "facility ticket ");
        select(
                c,
                out,
                week,
                until,
                "SELECT event_id,starts_at,title FROM server_event WHERE cancelled=FALSE AND"
                    + " starts_at>=? AND starts_at<? ORDER BY starts_at DESC,event_id DESC LIMIT 1",
                "活动",
                "event view ");
        select(
                c,
                out,
                until,
                until + WEEK,
                "SELECT event_id,starts_at,title FROM server_event WHERE cancelled=FALSE AND"
                        + " starts_at>=? AND starts_at<? ORDER BY starts_at,event_id LIMIT 2",
                "预告",
                "event view ");
        return List.copyOf(out);
    }

    private static void select(
            Connection c,
            List<Story> out,
            long start,
            long end,
            String sql,
            String tag,
            String path)
            throws SQLException {
        try (var q = c.prepareStatement(sql)) {
            q.setLong(1, start);
            q.setLong(2, end);
            try (var r = q.executeQuery()) {
                while (r.next())
                    out.add(new Story(tag, r.getLong(2), r.getString(3), path + r.getLong(1)));
            }
        }
    }
}

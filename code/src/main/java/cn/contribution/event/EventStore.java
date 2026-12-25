package cn.contribution.event;

import static cn.contribution.account.AccountService.*;
import static cn.contribution.event.EventModel.*;

import java.sql.*;
import java.util.*;

final class EventStore {
    private EventStore() {}

    static String account(Connection c, UUID id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT player_name FROM contribution_account WHERE player_uuid=? AND"
                                + " LEFT(player_name_normalized,4)<>'bot_' FOR UPDATE")) {
            q.setBytes(1, uuidBytes(id));
            try (var r = q.executeQuery()) {
                return r.next() ? r.getString(1) : null;
            }
        }
    }

    static Place point(ResultSet r) throws SQLException {
        return new Place(
                r.getString("server_id"),
                r.getString("dimension_id"),
                r.getInt("block_x"),
                r.getInt("block_y"),
                r.getInt("block_z"));
    }

    static Place facility(Connection c, long id) throws SQLException {
        try (var q = c.prepareStatement("SELECT * FROM landmark WHERE landmark_id=? FOR UPDATE")) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                return r.next() && r.getInt("archived") == 0 ? point(r) : null;
            }
        }
    }

    private static Event read(ResultSet r) throws SQLException {
        var plan =
                new Plan(
                        r.getString("title"),
                        r.getString("description"),
                        r.getLong("starts_at"),
                        r.getLong("ends_at"),
                        r.getInt("capacity"),
                        r.getLong("landmark_id"),
                        point(r));
        return new Event(
                r.getLong("event_id"),
                r.getLong("revision"),
                r.getString("creator_name"),
                plan,
                r.getBoolean("cancelled"),
                r.getBoolean("recorded"));
    }

    static Event event(Connection c, long id, boolean lock) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT * FROM server_event WHERE event_id=?"
                                + (lock ? " FOR UPDATE" : ""))) {
            q.setLong(1, id);
            try (var r = q.executeQuery()) {
                return r.next() ? read(r) : null;
            }
        }
    }

    static Page list(Connection c, ListKind kind, int page, UUID viewer, long now)
            throws SQLException {
        boolean history = kind == ListKind.HISTORY;
        String filter =
                switch (kind) {
                    case UPCOMING -> "e.cancelled=FALSE AND e.ends_at>?";
                    case MINE -> "mine.player_uuid IS NOT NULL";
                    case HISTORY -> "(e.cancelled=TRUE OR e.ends_at<=?)";
                };
        String sort =
                history
                        ? "e.starts_at DESC,e.event_id DESC"
                        : kind == ListKind.MINE
                                ? "CASE WHEN e.ends_at>? AND e.cancelled=FALSE THEN 0 ELSE 1"
                                        + " END,e.starts_at DESC,e.event_id DESC"
                                : "e.starts_at,e.event_id";
        try (var q =
                c.prepareStatement(
                        "SELECT e.*,mine.player_uuid AS me,(SELECT COUNT(*) FROM server_event_guest"
                            + " g WHERE g.event_id=e.event_id) AS total FROM server_event e LEFT"
                            + " JOIN server_event_guest mine ON mine.event_id=e.event_id AND"
                            + " mine.player_uuid=? WHERE "
                                + filter
                                + " ORDER BY "
                                + sort
                                + " LIMIT 7 OFFSET ?")) {
            q.setBytes(1, uuidBytes(viewer));
            q.setLong(2, now);
            q.setLong(3, (page - 1L) * 6);
            var cards = new ArrayList<Card>();
            try (var r = q.executeQuery()) {
                while (r.next())
                    cards.add(new Card(read(r), r.getInt("total"), r.getBytes("me") != null));
            }
            boolean more = cards.size() > 6;
            if (more) cards.removeLast();
            return new Page(kind, page, List.copyOf(cards), more, now);
        }
    }

    static List<Guest> guests(Connection c, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT g.player_uuid,g.checked_at,a.player_name FROM server_event_guest g"
                            + " JOIN contribution_account a ON a.player_uuid=g.player_uuid WHERE"
                            + " g.event_id=? ORDER BY g.joined_at,a.player_name,g.player_uuid")) {
            q.setLong(1, id);
            var data = new ArrayList<Guest>();
            try (var r = q.executeQuery()) {
                while (r.next())
                    data.add(
                            new Guest(
                                    bytesUuid(r.getBytes(1)),
                                    r.getString(3),
                                    r.getObject(2) != null));
            }
            return List.copyOf(data);
        }
    }

    private static int fields(PreparedStatement q, Plan plan) throws SQLException {
        q.setString(1, plan.title());
        q.setString(2, plan.description());
        q.setLong(3, plan.start());
        q.setLong(4, plan.end());
        q.setInt(5, plan.capacity());
        if (plan.facility() == 0) q.setNull(6, Types.BIGINT);
        else q.setLong(6, plan.facility());
        q.setString(7, plan.place().server());
        q.setString(8, plan.place().dimension());
        q.setInt(9, plan.place().x());
        q.setInt(10, plan.place().y());
        q.setInt(11, plan.place().z());
        q.setLong(12, plan.start() - EventService.LEAD);
        return 13;
    }

    static long existing(Connection c, UUID token) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "SELECT event_id FROM server_event WHERE creation_token=? FOR UPDATE")) {
            q.setBytes(1, uuidBytes(token));
            try (var r = q.executeQuery()) {
                return r.next() ? r.getLong(1) : 0;
            }
        }
    }

    static long create(Connection c, Actor actor, String creator, UUID token, Plan p)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " server_event(title,description,starts_at,ends_at,capacity,landmark_id,server_id,dimension_id,block_x,block_y,block_z,next_action,creator_uuid,creator_name,creation_token,revision)"
                            + " VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,1)",
                        Statement.RETURN_GENERATED_KEYS)) {
            int index = fields(q, p);
            q.setBytes(index++, uuidBytes(actor.id()));
            q.setString(index++, creator);
            q.setBytes(index, uuidBytes(token));
            q.executeUpdate();
            try (var rows = q.getGeneratedKeys()) {
                if (!rows.next()) throw new SQLException("Missing event id");
                return rows.getLong(1);
            }
        }
    }

    static void update(Connection c, long id, Plan p) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "UPDATE server_event SET"
                            + " title=?,description=?,starts_at=?,ends_at=?,capacity=?,landmark_id=?,server_id=?,dimension_id=?,block_x=?,block_y=?,block_z=?,next_action=?,revision=revision+1"
                            + " WHERE event_id=?")) {
            q.setLong(fields(q, p), id);
            q.executeUpdate();
        }
    }

    static void cancel(Connection c, long id) throws SQLException {
        try (var q =
                c.prepareStatement(
                        "UPDATE server_event SET"
                                + " cancelled=TRUE,revision=revision+1,next_action=NULL WHERE"
                                + " event_id=?")) {
            q.setLong(1, id);
            q.executeUpdate();
        }
    }

    static void guest(Connection c, long id, UUID player, Action action, long now)
            throws SQLException {
        String sql =
                switch (action) {
                    case JOIN ->
                            "INSERT INTO server_event_guest(event_id,player_uuid,joined_at)"
                                    + " VALUES(?,?,?)";
                    case LEAVE ->
                            "DELETE FROM server_event_guest WHERE event_id=? AND player_uuid=? AND"
                                    + " checked_at IS NULL";
                    case ARRIVE ->
                            "UPDATE server_event_guest SET checked_at=? WHERE event_id=? AND"
                                    + " player_uuid=? AND checked_at IS NULL";
                };
        try (var q = c.prepareStatement(sql)) {
            int index = 1;
            if (action == Action.ARRIVE) q.setLong(index++, now);
            q.setLong(index++, id);
            q.setBytes(index++, uuidBytes(player));
            if (action == Action.JOIN) q.setLong(index, now);
            if (q.executeUpdate() != 1) throw new SQLException("Missing participant row");
        }
    }
}

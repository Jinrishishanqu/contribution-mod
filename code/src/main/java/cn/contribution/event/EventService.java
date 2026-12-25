package cn.contribution.event;

import static cn.contribution.account.AccountService.uuidBytes;
import static cn.contribution.event.EventModel.*;

import cn.contribution.chronicle.ChronicleService;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.mail.PostOffice;

import net.minecraft.server.MinecraftServer;

import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Each event is serialized by its own row. Neither registration nor attendance modifies wallets.
 */
public final class EventService {
    static final int LEAD = 15 * 60;
    private final DatabaseService db;
    private final boolean main;
    final String server;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean();

    interface Clock {
        long now(Connection c) throws SQLException;
    }

    public EventService(DatabaseService db, ServerConfig config) {
        this(db, config, ChronicleService::time);
    }

    EventService(DatabaseService db, ServerConfig config, Clock clock) {
        this.db = db;
        this.main = config.mainServer;
        this.server = config.serverId;
        this.clock = clock;
    }

    CompletableFuture<Page> list(UUID actor, ListKind kind, int page) {
        return db.transaction(c -> EventStore.list(c, kind, page, actor, clock.now(c)));
    }

    CompletableFuture<Detail> detail(long id) {
        return db.transaction(
                c -> {
                    var event = EventStore.event(c, id, false);
                    return event == null
                            ? null
                            : new Detail(event, EventStore.guests(c, id), clock.now(c));
                });
    }

    CompletableFuture<Receipt> save(Actor actor, long id, long revision, UUID token, Plan input) {
        if (!actor.admin()) return CompletableFuture.completedFuture(fail(id, "仅管理员可发布和修改活动"));
        return db.transaction(
                c -> {
                    String name = EventStore.account(c, actor.id());
                    if (name == null) return fail(id, "账户尚未就绪");
                    // Lock the linked facility before the event, in the same order as facility
                    // deletion.
                    Place venue =
                            input.facility() > 0
                                    ? EventStore.facility(c, input.facility())
                                    : input.place();
                    if (venue == null) return correction(id, "设施不存在或未开放登记，请改用其他设施或直接填写坐标");
                    var plan = input.resolved(venue);
                    var current = id == 0 ? null : EventStore.event(c, id, true);
                    long now = clock.now(c);
                    if (id == 0) {
                        long previous = EventStore.existing(c, token);
                        if (previous > 0) return fail(previous, "该活动已经发布，请勿重复提交");
                        if (revision != 0) return fail(id, "新建表单无效");
                    } else {
                        if (current == null || current.revision() != revision)
                            return fail(id, "活动已变化，请重新查看");
                        if (!current.active(now) || now >= current.plan().start())
                            return fail(id, "活动已开始或关闭，无法修改");
                        if (EventStore.guests(c, id).size() > plan.capacity())
                            return correction(id, "名额不能少于当前报名人数");
                        if (current.plan().equals(plan)) return fail(id, "活动信息没有变化");
                    }
                    if (plan.start() <= now) return correction(id, "开始时间必须晚于当前北京时间");
                    long number = id;
                    if (id == 0) number = EventStore.create(c, actor, name, token, plan);
                    else EventStore.update(c, id, plan);
                    String lead = id == 0 ? "新活动" : "活动调整";
                    PostOffice.send(
                            c,
                            null,
                            "event:"
                                    + (id == 0 ? "open" : "edit")
                                    + ":"
                                    + number
                                    + ":"
                                    + (revision + 1),
                            "event",
                            lead + " · " + plan.title(),
                            date(plan.start())
                                    + " 开始，至 "
                                    + date(plan.end())
                                    + "。"
                                    + plan.place().display()
                                    + "。名额 "
                                    + plan.capacity()
                                    + " 人。"
                                    + plan.description(),
                            "event view " + number);
                    return new Receipt(number, true, lead + "已发布，全服可在邮局查看");
                });
    }

    CompletableFuture<Receipt> cancel(Actor actor, long id, long revision) {
        if (!actor.admin()) return CompletableFuture.completedFuture(fail(id, "仅管理员可取消活动"));
        return db.transaction(
                c -> {
                    if (EventStore.account(c, actor.id()) == null) return fail(id, "账户尚未就绪");
                    var event = EventStore.event(c, id, true);
                    if (event == null || event.revision() != revision)
                        return fail(id, "活动已变化，请重新查看");
                    if (!event.active(clock.now(c))) return fail(id, "活动已经关闭");
                    EventStore.cancel(c, id);
                    PostOffice.send(
                            c,
                            null,
                            "event:cancel:" + id + ":" + (revision + 1),
                            "event",
                            "活动取消 · " + event.plan().title(),
                            "原定于 " + date(event.plan().start()) + " 举行的活动已取消。报名和到场记录保留，不发放活动纪念票。",
                            "event view " + id);
                    return new Receipt(id, true, "活动已取消，已向全服寄出通知");
                });
    }

    CompletableFuture<Receipt> participate(Actor actor, long id, long revision, Action action) {
        return db.transaction(
                c -> {
                    if (EventStore.account(c, actor.id()) == null) return fail(id, "账户尚未就绪");
                    var event = EventStore.event(c, id, true);
                    long now = clock.now(c);
                    if (event == null || event.revision() != revision)
                        return fail(id, "活动已调整，请核对最新信息再操作");
                    if (!event.active(now)) return fail(id, "活动已取消或结束");
                    var detail = new Detail(event, EventStore.guests(c, id), now);
                    var guest = detail.participant(actor.id());
                    var plan = event.plan();
                    if (action == Action.JOIN) {
                        if (guest != null) return fail(id, "已经报名");
                        if (detail.guests().size() >= plan.capacity()) return fail(id, "报名已满");
                    } else {
                        if (guest == null) return fail(id, "你尚未报名");
                        if (guest.arrived()) return fail(id, "已经签到，不能重复签到或退出");
                        if (action == Action.ARRIVE) {
                            if (now < plan.start()) return fail(id, "尚未开场，请在活动期间签到");
                            if (!plan.place().near(actor.here()))
                                return fail(id, "请到 " + plan.place().display() + " 的 32 格内签到");
                        }
                    }
                    EventStore.guest(c, id, actor.id(), action, now);
                    if (action == Action.JOIN && plan.start() > now && plan.start() - now <= LEAD)
                        remind(c, event, actor.id());
                    return new Receipt(
                            id,
                            true,
                            switch (action) {
                                case JOIN -> "报名成功。活动期间请在集合点 32 格内点击签到";
                                case LEAVE -> "已退出，名额已释放";
                                case ARRIVE -> "现场签到成功。活动正常结束后将自动发放纪念票";
                            });
                });
    }

    private static void remind(Connection c, Event e, UUID player) throws SQLException {
        var p = e.plan();
        PostOffice.send(
                c,
                player,
                "event:remind:" + e.id() + ":" + e.revision() + ":" + player,
                "event",
                "活动提醒 · " + p.title(),
                "你报名的活动将于 " + date(p.start()) + " 开始。请到 " + p.place().display() + " 附近，开场后点击现场签到。",
                "event view " + e.id());
    }

    private record Due(long id, long facility, long revision) {}

    public void tick(MinecraftServer server) {
        if (!main || db.state() != DatabaseState.AVAILABLE || !running.compareAndSet(false, true))
            return;
        process()
                .whenComplete(
                        (v, e) -> {
                            running.set(false);
                            if (e != null)
                                org.slf4j.LoggerFactory.getLogger(EventService.class)
                                        .warn("Activity processing deferred", e);
                        });
    }

    // One small indexed query per run. Each due event gets its own atomic transaction.
    CompletableFuture<Void> process() {
        if (!main) return CompletableFuture.completedFuture(null);
        return db.transaction(
                        c -> {
                            var batch = new ArrayList<Due>();
                            try (var q =
                                    c.prepareStatement(
                                            "SELECT event_id,landmark_id,revision FROM server_event"
                                                    + " WHERE next_action<=? ORDER BY"
                                                    + " next_action,event_id LIMIT 4")) {
                                q.setLong(1, clock.now(c));
                                try (var rows = q.executeQuery()) {
                                    while (rows.next())
                                        batch.add(
                                                new Due(
                                                        rows.getLong(1),
                                                        rows.getLong(2),
                                                        rows.getLong(3)));
                                }
                            }
                            return batch;
                        })
                .thenCompose(
                        batch ->
                                CompletableFuture.allOf(
                                        batch.stream()
                                                .map(this::finish)
                                                .toArray(CompletableFuture[]::new)));
    }

    private CompletableFuture<Void> finish(Due due) {
        return db.transaction(
                c -> {
                    long id = due.id;
                    boolean link = due.facility > 0 && EventStore.facility(c, due.facility) != null;
                    var e = EventStore.event(c, id, true);
                    if (e == null || e.cancelled() || e.recorded() || e.revision() != due.revision)
                        return null;
                    long now = clock.now(c);
                    try (var q =
                            c.prepareStatement(
                                    "SELECT next_action FROM server_event WHERE event_id=? AND"
                                            + " next_action<=?")) {
                        q.setLong(1, id);
                        q.setLong(2, now);
                        try (var rows = q.executeQuery()) {
                            if (!rows.next()) return null;
                        }
                    }
                    var guests = EventStore.guests(c, id);
                    if (e.plan().end() <= now) {
                        var present = guests.stream().filter(Guest::arrived).toList();
                        if (!present.isEmpty()) record(c, e, present, link);
                        try (var q =
                                c.prepareStatement(
                                        "UPDATE server_event SET recorded=TRUE,next_action=NULL"
                                                + " WHERE event_id=?")) {
                            q.setLong(1, id);
                            q.executeUpdate();
                        }
                    } else {
                        if (now < e.plan().start())
                            for (var guest : guests) remind(c, e, guest.id());
                        try (var q =
                                c.prepareStatement(
                                        "UPDATE server_event SET next_action=ends_at WHERE"
                                                + " event_id=?")) {
                            q.setLong(1, id);
                            q.executeUpdate();
                        }
                    }
                    return null;
                });
    }

    private static void record(Connection c, Event e, List<Guest> present, boolean link)
            throws SQLException {
        long chronicle;
        var plan = e.plan();
        try (var q =
                c.prepareStatement(
                        "INSERT INTO"
                            + " community_event(event_key,category,occurred_at,headline,narrative,landmark_id,author_name)"
                            + " VALUES(?,'activity',?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
            q.setString(1, "activity:" + e.id());
            q.setLong(2, plan.end());
            q.setString(3, plan.title());
            q.setString(
                    4,
                    date(plan.start()) + " 开场 · " + present.size() + " 人到场。" + plan.description());
            q.setLong(5, link ? plan.facility() : 0);
            q.setString(6, e.creator());
            q.executeUpdate();
            try (var rows = q.getGeneratedKeys()) {
                if (!rows.next()) throw new SQLException("Missing activity chronicle");
                chronicle = rows.getLong(1);
            }
        }
        try (var q =
                c.prepareStatement(
                        "INSERT INTO community_ticket(player_uuid,event_id,signature)"
                                + " VALUES(?,?,?)")) {
            for (var guest : present) {
                q.setBytes(1, uuidBytes(guest.id()));
                q.setLong(2, chronicle);
                q.setString(3, guest.name());
                q.addBatch();
            }
            q.executeBatch();
        }
        for (var guest : present)
            PostOffice.send(
                    c,
                    guest.id(),
                    "event:ticket:" + e.id() + ":" + e.revision() + ":" + guest.id(),
                    "event",
                    "活动纪念票 · " + plan.title(),
                    "活动已结束，感谢到场！你的纪念票已收录到个人图鉴。",
                    "chronicle tickets");
    }

    public static boolean hasIdentity(Connection c, UUID id) throws SQLException {
        for (String sql :
                List.of(
                        "SELECT 1 FROM server_event WHERE creator_uuid=? LIMIT 1 FOR UPDATE",
                        "SELECT 1 FROM server_event_guest WHERE player_uuid=? LIMIT 1 FOR"
                                + " UPDATE")) {
            try (var q = c.prepareStatement(sql)) {
                q.setBytes(1, uuidBytes(id));
                try (var r = q.executeQuery()) {
                    if (r.next()) return true;
                }
            }
        }
        return false;
    }

    public static void moveIdentity(Connection c, UUID source, UUID target) throws SQLException {
        for (String sql :
                List.of(
                        "UPDATE server_event SET creator_uuid=? WHERE creator_uuid=?",
                        "UPDATE server_event_guest SET player_uuid=? WHERE player_uuid=?")) {
            try (var q = c.prepareStatement(sql)) {
                q.setBytes(1, uuidBytes(target));
                q.setBytes(2, uuidBytes(source));
                q.executeUpdate();
            }
        }
    }
}

package cn.contribution.raid;

import cn.contribution.ContributionMod;
import cn.contribution.database.DatabaseService;
import cn.contribution.raid.RaidRun.Outcome;
import cn.contribution.raid.RaidRun.Report;
import cn.contribution.raid.world.RaidConstruction;
import cn.contribution.raid.world.RaidGround;
import cn.contribution.raid.world.RaidLayout;
import cn.contribution.raid.world.RaidLayout.Spot;
import cn.contribution.raid.world.RaidLayout.Theme;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.LevelData;

import java.time.Clock;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

/**
 * All session transitions run on the owning server thread. Only immutable commands cross to SQL.
 */
public final class RaidEngine implements AutoCloseable {
    private static volatile RaidEngine current;
    final MinecraftServer server;
    final ServerLevel level;
    final RaidStore store;
    final RaidGround hub;
    final RaidConsole console;
    final RaidParties parties = new RaidParties();
    private final RaidConstruction construction = new RaidConstruction();
    private final RaidSession[] arenas = new RaidSession[RaidGround.MAX_ARENAS + 1];
    private final Set<Integer> reserved = new HashSet<>();
    private final Map<UUID, RaidSession> active = new HashMap<>();
    private final Set<UUID> registered = new HashSet<>();
    private final Set<UUID> present = new HashSet<>();
    private final Set<UUID> busy = new HashSet<>();
    private final Set<UUID> orders = new HashSet<>();
    private final Map<UUID, Pending> pending = new HashMap<>();
    private int tick;
    private boolean ready;

    record Pending(UUID run, Report report, RaidObservation observation) {}

    private RaidEngine(MinecraftServer server, DatabaseService db, Clock clock) {
        this.server = server;
        level = server.overworld();
        store = new RaidStore(db, clock);
        var rules = level.getGameRules();
        rules.set(GameRules.SPAWN_MOBS, false, server);
        rules.set(GameRules.MOB_DROPS, false, server);
        rules.set(GameRules.MOB_GRIEFING, false, server);
        rules.set(GameRules.SPAWN_PATROLS, false, server);
        rules.set(GameRules.SPAWN_PHANTOMS, false, server);
        rules.set(GameRules.SPAWN_WANDERING_TRADERS, false, server);
        rules.set(GameRules.ADVANCE_WEATHER, false, server);
        rules.set(GameRules.RESPAWN_RADIUS, 0, server);
        level.resetWeatherCycle();
        if (level.getLevelData().getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL)
            server.setDifficulty(net.minecraft.world.Difficulty.NORMAL, true);
        ContributionMod.LOGGER.info(
                "Raid void dimension count={} levels={}",
                server.levelKeys().size(),
                server.levelKeys());
        hub = new RaidGround(level, 0, RaidLayout.lobby());
        console = new RaidConsole(this);
    }

    public static void start(MinecraftServer server, DatabaseService db, Clock clock) {
        if (current != null) throw new IllegalStateException("Previous raid server still active");
        current = new RaidEngine(server, db, clock);
    }

    public static RaidEngine current() {
        return current;
    }

    public static boolean locked(ServerPlayer player) {
        var engine = current;
        return engine != null && engine.active(player) != null;
    }

    static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(
                Component.literal("〔行动〕")
                        .withStyle(ChatFormatting.GOLD)
                        .append(Component.literal(text).withStyle(ChatFormatting.WHITE)));
    }

    static void overlay(ServerPlayer p, String text) {
        p.sendOverlayMessage(Component.literal(text).withStyle(ChatFormatting.AQUA));
    }

    static void move(ServerPlayer p, RaidEngine engine, BlockPos pos, float yaw) {
        p.teleportTo(
                engine.level, pos.getX() + .5, pos.getY(), pos.getZ() + .5, Set.of(), yaw, 0, true);
        p.setDeltaMovement(0, 0, 0);
        p.resetFallDistance();
    }

    boolean online(ServerPlayer p) {
        return current == this
                && !p.hasDisconnected()
                && server.getPlayerList().getPlayer(p.getUUID()) == p;
    }

    RaidSession active(ServerPlayer player) {
        return active.get(player.getUUID());
    }

    ServerPlayer player(UUID id) {
        return server.getPlayerList().getPlayer(id);
    }

    public void joined(ServerPlayer p) {
        p.setGameMode(GameType.ADVENTURE);
        RaidGear.clean(p);
        if (ready) arrive(p);
    }

    private void arrive(ServerPlayer p) {
        if (!present.add(p.getUUID())) return;
        home(p);
        tell(p, "调度站 · 右键北侧柜台或 /raid 打开行动终端。巡检包装备免费。");
    }

    private void home(ServerPlayer p) {
        RaidGear.restore(p);
        move(p, this, hub.pos(arrival(p), 1), 180);
    }

    private Spot arrival(ServerPlayer p) {
        for (var spot : RaidLayout.ARRIVALS) {
            var pos = hub.pos(spot, 1);
            if (server.getPlayerList().getPlayers().stream()
                    .noneMatch(
                            other ->
                                    p != other
                                            && other.level() == level
                                            && other.distanceToSqr(
                                                            pos.getX() + .5,
                                                            pos.getY(),
                                                            pos.getZ() + .5)
                                                    < 2.25)) return spot;
        }
        return RaidLayout.ARRIVALS.getFirst();
    }

    public void registered(ServerPlayer p) {
        var id = p.getUUID();
        if (current != this
                || active.containsKey(id)
                || busy.contains(id)
                || pending.containsKey(id)
                || registered.contains(id)) return;
        busy.add(id);
        store.recover(id)
                .whenComplete(
                        (answer, error) ->
                                server.execute(
                                        () -> {
                                            if (current != this) return;
                                            busy.remove(id);
                                            var user = player(id);
                                            if (error != null) {
                                                failure(user, error);
                                                return;
                                            }
                                            if (user != null) {
                                                if (answer.ok()) registered.add(id);
                                                if (!answer.message().isEmpty())
                                                    tell(user, answer.message());
                                            }
                                        }));
    }

    public void left(ServerPlayer p) {
        var id = p.getUUID();
        registered.remove(id);
        present.remove(id);
        console.disconnected(id);
        disbandOrLeave(id);
        var s = active.remove(id);
        if (s != null) {
            if (!s.live) s.abort("地图准备期间有队员离场，取消本次出击");
            else s.end(id, Report.lost(Outcome.ABANDONED, "掉线离场 · 本局物资遗失"));
        }
    }

    int now() {
        return tick;
    }

    boolean pvp() {
        return level.getGameRules().get(GameRules.PVP);
    }

    void changed(RaidParties.Room room, UUID except, String text) {
        for (var id : room.members()) {
            if (id.equals(except)) continue;
            var p = player(id);
            if (p == null || !online(p)) continue;
            if (!text.isBlank()) tell(p, text);
            console.refresh(id);
        }
    }

    void disbandOrLeave(UUID id) {
        var room = parties.find(id);
        if (room == null) return;
        parties.leave(id, tick);
        changed(room, id, room.ledBy(id) ? "队长离开，队伍已解散" : "成员离开，请重新确认配装和出击");
    }

    public void tick() {
        tick++;
        long deadline = System.nanoTime() + RaidConstruction.BUDGET_NS;
        if (!ready) {
            hub.advance(deadline);
            if (!hub.ready()) {
                for (var p : server.getPlayerList().getPlayers()) {
                    p.setDeltaMovement(0, 0, 0);
                    p.resetFallDistance();
                    if (p.getY() < RaidGround.FLOOR + 2)
                        move(p, this, hub.pos(RaidLayout.ARRIVALS.getFirst(), 5), 180);
                    if (tick % 10 == 0) overlay(p, "准备集结大厅 · " + hub.progress() + "%");
                }
                return;
            }
            hub.open();
            ready = true;
            level.setRespawnData(
                    LevelData.RespawnData.of(
                            level.dimension(), hub.pos(RaidLayout.ARRIVALS.getFirst(), 1), 180, 0));
            for (var player : server.getPlayerList().getPlayers()) arrive(player);
            ContributionMod.LOGGER.info("Raid hub ready ticks={} writes={}", tick, hub.changes());
        }
        construction.advance(deadline);
        for (int i = 1; i < arenas.length; i++) {
            var a = arenas[i];
            if (a == null) continue;
            try {
                if (!a.closed) a.tick();
            } catch (RuntimeException e) {
                ContributionMod.LOGGER.error("Raid session aborted", e);
                a.abort("场地运行中断");
            }
            if (a.closed) arenas[i] = null;
        }
        if (tick % 10 == 0) {
            for (var p : server.getPlayerList().getPlayers()) {
                var s = active(p);
                if (s != null && s.live) continue;
                if (p.level() != level || !hub.contains(p.getX(), p.getY(), p.getZ())) home(p);
                if (tick % 100 == 0
                        && !registered.contains(p.getUUID())
                        && !busy.contains(p.getUUID())
                        && !pending.containsKey(p.getUUID()))
                    cn.contribution.runtime.ContributionRuntime.registerOnlinePlayer(server, p);
            }
        }
        if (tick % 100 == 0) for (var id : List.copyOf(pending.keySet())) retry(id);
        if (tick % 20 == 0)
            for (var room : parties.expire(tick))
                changed(
                        room,
                        null,
                        parties.find(room.host()) == null ? "集结已超时，队伍解散" : "有队员准备超时，请重新确认");
        console.tick(tick);
    }

    boolean block(ServerPlayer p, BlockPos pos) {
        var session = active(p);
        if (session != null) {
            if (!session.block(p, pos)) session.item(p, InteractionHand.MAIN_HAND);
            // No vanilla workstations, barrel inventories or block placement on a managed field.
            return true;
        }
        if (!ready || p.level() != level || !p.isWithinBlockInteractionRange(pos, 0)) return true;
        var site = hub.layout().sites().get(new Spot(pos.getX() - hub.x(), pos.getZ() - hub.z()));
        if (site != null && pos.getY() == RaidGround.FLOOR + 1) console.desk(p, site.value());
        return true;
    }

    boolean item(ServerPlayer p, InteractionHand hand) {
        var session = active(p);
        return session == null || session.item(p, hand);
    }

    void show(ServerPlayer p, boolean vanilla) {
        console.open(p, vanilla);
    }

    void failure(ServerPlayer p, Throwable error) {
        ContributionMod.LOGGER.error("Raid operation failed", error);
        if (p != null && online(p)) tell(p, "战备账本暂不可用，请稍后重试");
    }

    boolean available(ServerPlayer p) {
        var id = p.getUUID();
        return ready
                && registered.contains(id)
                && !busy.contains(id)
                && !pending.containsKey(id)
                && online(p)
                && !active.containsKey(id);
    }

    void query(ServerPlayer p, Consumer<RaidAccount> reply) {
        if (!available(p)) {
            tell(p, "场地或账本正在准备，请稍后重试");
            return;
        }
        var id = p.getUUID();
        busy.add(id);
        store.open(id)
                .whenComplete(
                        (view, error) ->
                                server.execute(
                                        () -> {
                                            if (current != this) return;
                                            busy.remove(id);
                                            if (error != null) failure(p, error);
                                            else if (available(p)) reply.accept(view);
                                        }));
    }

    boolean orderPending(UUID id) {
        return orders.contains(id);
    }

    void order(
            ServerPlayer p,
            RaidAccount view,
            RaidStore.Action action,
            Goods item,
            Consumer<RaidStore.Result> callback) {
        if (!available(p)) {
            tell(p, "请等待上一笔结算");
            return;
        }
        var id = p.getUUID();
        busy.add(id);
        if (parties.unready(id)) {
            changed(parties.find(id), id, "有人调整了战备，需要重新准备");
            tell(p, "已取消准备，完成调整后请回队伍重新确认");
        }
        orders.add(id);
        store.order(id, view.revision(), action, item, UUID.randomUUID())
                .whenComplete(
                        (result, error) ->
                                server.execute(
                                        () -> {
                                            if (current != this) return;
                                            orders.remove(id);
                                            busy.remove(id);
                                            if (error != null) failure(p, error);
                                            else if (available(p)) callback.accept(result);
                                        }));
    }

    private int reserve() {
        for (int i = 1; i < arenas.length; i++) if (arenas[i] == null && reserved.add(i)) return i;
        return -1;
    }

    void launch(
            List<ServerPlayer> party, Map<UUID, Long> expected, Theme theme, boolean contested) {
        var roster =
                party.stream()
                        .map(ServerPlayer::getUUID)
                        .collect(java.util.stream.Collectors.toSet());
        if (party.isEmpty()
                || party.size() > RaidParties.MAX
                || party.size() != roster.size()
                || !expected.keySet().equals(roster)
                || contested && party.size() < 2)
            throw new IllegalArgumentException("Inconsistent deployment roster");
        var host = party.getFirst().getUUID();
        var group = parties.find(host);
        if (group == null
                ? party.size() > 1
                : !parties.deployment(host, group, expected.get(host), tick).equals(expected)
                        || contested != group.contested()
                        || group.theme() != null && group.theme() != theme) {
            tell(party.getFirst(), "队伍或准备状态已变，请重新核对");
            return;
        }
        if (contested && !pvp()) {
            tell(party.getFirst(), "本服已关闭玩家对战");
            return;
        }
        for (var p : party)
            if (!available(p) || !RaidGear.empty(p)) {
                for (var user : party) tell(user, "请确保全员在线、背包和装备栏为空且没有待结算的行动");
                return;
            }
        int slot = reserve();
        if (slot < 0) {
            for (var p : party) tell(p, "四个场地都在使用，请稍后重试");
            return;
        }
        parties.leave(host, tick);
        var run =
                new RaidRun(
                        UUID.randomUUID(),
                        theme.name().toLowerCase(Locale.ROOT),
                        ThreadLocalRandom.current().nextLong(),
                        contested);
        for (var p : party) {
            busy.add(p.getUUID());
            console.departing(p);
        }
        store.launch(run, expected)
                .whenComplete(
                        (result, error) ->
                                server.execute(
                                        () -> {
                                            if (current != this) return;
                                            reserved.remove(slot);
                                            for (var user : party) busy.remove(user.getUUID());
                                            if (error != null) {
                                                for (var user : party) {
                                                    registered.remove(user.getUUID());
                                                    failure(user, error);
                                                }
                                                return;
                                            }
                                            if (!result.ok()) {
                                                for (var p : party)
                                                    if (online(p)) tell(p, result.error());
                                                return;
                                            }
                                            RaidGround field = null;
                                            try {
                                                if (party.stream()
                                                        .anyMatch(
                                                                p ->
                                                                        !online(p)
                                                                                || !RaidGear.empty(
                                                                                        p)))
                                                    throw new IllegalStateException(
                                                            "Roster changed");
                                                field =
                                                        new RaidGround(
                                                                level,
                                                                slot,
                                                                RaidLayout.create(
                                                                        theme, run.seed()));
                                                var session =
                                                        new RaidSession(
                                                                this,
                                                                run,
                                                                field,
                                                                party,
                                                                result.members());
                                                construction.submit(
                                                        field, session::constructionFailed);
                                                arenas[slot] = session;
                                                for (var p : party)
                                                    active.put(p.getUUID(), session);
                                                ContributionMod.LOGGER.info(
                                                        "Raid preparing theme={} slot={}"
                                                                + " members={}",
                                                        run.theme(),
                                                        slot,
                                                        party.size());
                                            } catch (RuntimeException ex) {
                                                ContributionMod.LOGGER.warn(
                                                        "Raid deployment interrupted", ex);
                                                if (field != null) field.close();
                                                for (var member : party)
                                                    settle(
                                                            member.getUUID(),
                                                            run.id(),
                                                            Report.lost(
                                                                    Outcome.INTERRUPTED,
                                                                    "未能出发，已退回配装"),
                                                            RaidObservation.UNAVAILABLE);
                                            }
                                        }));
    }

    void finish(RaidSession s, ServerPlayer p, Report report, RaidObservation observation) {
        var id = p.getUUID();
        active.remove(id, s);
        console.forget(id);
        RaidGear.clean(p);
        if (online(p)) home(p);
        settle(id, s.run.id(), report, observation);
    }

    private void settle(UUID id, UUID run, Report report, RaidObservation observation) {
        if (pending.putIfAbsent(id, new Pending(run, report, observation)) != null)
            throw new IllegalStateException("Unsettled session");
        retry(id);
    }

    private void retry(UUID id) {
        var task = pending.get(id);
        if (task == null || !busy.add(id)) return;
        store.settle(id, task.run(), task.report(), task.observation())
                .whenComplete(
                        (settlement, error) ->
                                server.execute(
                                        () -> {
                                            if (current != this) return;
                                            busy.remove(id);
                                            var p = player(id);
                                            if (error != null) {
                                                failure(p, error);
                                                return;
                                            }
                                            var result = settlement.result();
                                            if (!result.ok()
                                                    && task.run()
                                                            .equals(result.account().activeRun()))
                                                return;
                                            pending.remove(id);
                                            if (p != null) {
                                                registered.add(id);
                                                tell(p, result.message());
                                                if (result.ok())
                                                    console.report(
                                                            p,
                                                            result.account(),
                                                            task.report(),
                                                            settlement.earned());
                                            }
                                        }));
    }

    @Override
    public void close() {
        if (current != this) return;
        current = null;
        for (var s : arenas)
            if (s != null) {
                for (var m : s.runners.values()) RaidGear.clean(m.player);
                s.close();
            }
        hub.close();
    }
}

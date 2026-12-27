package cn.contribution.runtime;

import cn.contribution.ContributionMod;
import cn.contribution.account.AccountIdentityService;
import cn.contribution.account.AccountService;
import cn.contribution.account.LeaderboardService;
import cn.contribution.account.TransactionArchive;
import cn.contribution.api.ContributionApi;
import cn.contribution.auction.AuctionService;
import cn.contribution.chronicle.ChronicleService;
import cn.contribution.config.ConfigLoader;
import cn.contribution.config.ServerConfig;
import cn.contribution.database.DatabaseService;
import cn.contribution.database.DatabaseState;
import cn.contribution.event.EventService;
import cn.contribution.hub.HubService;
import cn.contribution.industry.DevelopmentRewardService;
import cn.contribution.industry.IndustrySettlement;
import cn.contribution.industry.RuleManager;
import cn.contribution.industry.StatisticsService;
import cn.contribution.landmark.FacilityManualService;
import cn.contribution.landmark.FacilityMonitor;
import cn.contribution.landmark.FacilityWorkService;
import cn.contribution.landmark.LandmarkService;
import cn.contribution.mail.MailService;
import cn.contribution.monthly.MonthlyService;
import cn.contribution.profile.ProfileService;
import cn.contribution.raid.RaidEngine;
import cn.contribution.raid.RaidWorld;
import cn.contribution.reward.CheckinService;
import cn.contribution.reward.DeliveryService;
import cn.contribution.reward.EventCheckinService;
import cn.contribution.reward.RewardConfigGuard;
import cn.contribution.shop.LotteryService;
import cn.contribution.shop.ShopService;
import cn.contribution.shop.SkinAudit;
import cn.contribution.shop.SkinPreview;
import cn.contribution.stock.MarketInsights;
import cn.contribution.stock.StockService;
import cn.contribution.task.TaskService;
import cn.contribution.telemetry.ServerSamples;
import cn.contribution.telemetry.Telemetry;
import cn.contribution.title.TitleNameplates;
import cn.contribution.title.TitleService;
import cn.contribution.weekly.WeeklyService;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ContributionRuntime {
    private static DatabaseService database;
    private static AccountService accounts;
    private static LeaderboardService leaderboards;
    private static StatisticsService statistics;
    private static IndustrySettlement settlement;
    private static StockService stocks;
    private static DevelopmentRewardService developmentRewards;
    private static CheckinService checkins;
    private static TaskService tasks;
    private static ProfileService profiles;
    private static LandmarkService landmarks;
    private static FacilityManualService facilityManual;
    private static FacilityWorkService facilityWork;
    private static FacilityMonitor monitor;
    private static ChronicleService chronicle;
    private static MailService mail;
    private static EventService events;
    private static WeeklyService weekly;
    private static MonthlyService monthly;
    private static HubService hub;
    private static MarketInsights insights;
    private static EventCheckinService eventCheckins;
    private static DeliveryService deliveries;
    private static ShopService shop;
    private static volatile SkinAudit skinAudit;
    private static TitleService titles;
    private static TitleNameplates nameplates;
    private static AuctionService auctions;
    private static LotteryService lottery;
    private static TransactionArchive archive;
    private static int lastDatabaseRetryTick;
    private static ServerConfig activeConfig;
    private static RuntimeDiagnostics diagnostics = new RuntimeDiagnostics();
    private static MaintenanceDiagnostics maintenance = new MaintenanceDiagnostics();

    private ContributionRuntime() {}

    public static synchronized void start(MinecraftServer server) {
        if (database != null) {
            return;
        }
        MixinLinkageCheck.verify();
        diagnostics = new RuntimeDiagnostics();
        maintenance = new MaintenanceDiagnostics();
        try {
            ServerConfig config = ConfigLoader.load();
            lastDatabaseRetryTick = 0;
            Path dataDirectory =
                    server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                            .resolve("contribution");
            Files.createDirectories(dataDirectory);
            var mode =
                    RaidWorld.resolve(
                            dataDirectory,
                            FabricLoader.getInstance().getGameDir(),
                            server.isDedicatedServer(),
                            config);
            if (mode.raid()) cn.contribution.raid.world.VoidWorld.check(server);
            activeConfig = config;
            ContributionMod.LOGGER.info(
                    "CONTRIBUTION_WORLD mode={} server={}",
                    mode.raid() ? "raid" : "survival",
                    config.serverId);
            Path journalDirectory = dataDirectory.resolve("statistics-journal");
            Path previousJournal =
                    FabricLoader.getInstance()
                            .getConfigDir()
                            .resolve("contribution/statistics-journal");
            if (!mode.raid() && Files.exists(previousJournal)) {
                if (Files.exists(journalDirectory)) {
                    throw new IOException(
                            "Both old and new statistics journals exist; preserve both and resolve"
                                    + " before starting");
                }
                Files.move(previousJournal, journalDirectory);
                ContributionMod.LOGGER.info(
                        "Moved statistics recovery journal into world/contribution");
            }
            database = new DatabaseService(config, mode.ledger());
            ServerSamples.start(dataDirectory, config);
            accounts = new AccountService(database, config.serverId);
            leaderboards = new LeaderboardService(database);
            archive = config.mainServer ? new TransactionArchive(database) : null;
            stocks = new StockService(database, config);
            developmentRewards =
                    config.mainServer ? new DevelopmentRewardService(database, config) : null;
            checkins = new CheckinService(database, config);
            tasks = new TaskService(database, config);
            profiles = new ProfileService(database, config);
            landmarks = new LandmarkService(database, config);
            facilityManual = new FacilityManualService(database, config);
            facilityWork = new FacilityWorkService(database, config);
            monitor = new FacilityMonitor(database, config.serverId);
            chronicle = new ChronicleService(database, config);
            mail = new MailService(database);
            events = new EventService(database, config);
            weekly = new WeeklyService(database, config);
            monthly = new MonthlyService(database, config);
            hub = new HubService(database);
            insights = new MarketInsights(database);
            eventCheckins = new EventCheckinService(database, config);
            deliveries = new DeliveryService(database, !mode.raid());
            shop = new ShopService(database, config);
            skinAudit = new SkinAudit(server, database);
            titles = new TitleService(database);
            nameplates = new TitleNameplates(server, titles);
            auctions = new AuctionService(database, config);
            lottery = new LotteryService(database, config.serverId);
            ContributionApi.install(accounts);
            try {
                cn.contribution.industry.activity.ActivityRules.bootstrap();
                RuleManager.start(server, config);
                statistics =
                        mode.raid()
                                ? null
                                : new StatisticsService(database, config, journalDirectory);
                settlement = config.mainServer ? new IndustrySettlement(database, config) : null;
            } catch (RuntimeException error) {
                statistics = null;
                settlement = null;
                ContributionMod.LOGGER.error(
                        "Statistics are paused because industry rules or recovery data are invalid",
                        error);
            }
            if (mode.raid())
                RaidEngine.start(server, database, java.time.Clock.system(displayZone()));
            connect(server, database, config);
        } catch (IOException | IllegalArgumentException exception) {
            ContributionMod.LOGGER.error(
                    "Contribution runtime configuration could not be loaded", exception);
        }
    }

    public static synchronized void stop(MinecraftServer server) {
        if (RaidEngine.current() != null) RaidEngine.current().close();
        PlayerSessions.clear();
        if (skinAudit != null) skinAudit.clear();
        skinAudit = null;
        if (database == null) {
            activeConfig = null;
            return;
        }
        ServerSamples.flush(server, database, statistics);
        if (statistics != null) {
            statistics.close();
        }
        if (checkins != null) {
            try {
                checkins.shutdown(server);
            } catch (RuntimeException error) {
                ContributionMod.LOGGER.error("Pending check-in time could not be flushed", error);
            }
        }
        if (monitor != null) monitor.close();
        database.close();
        Telemetry.stop();
        database = null;
        activeConfig = null;
        accounts = null;
        leaderboards = null;
        statistics = null;
        settlement = null;
        stocks = null;
        developmentRewards = null;
        checkins = null;
        tasks = null;
        profiles = null;
        landmarks = null;
        facilityManual = null;
        facilityWork = null;
        monitor = null;
        chronicle = null;
        mail = null;
        events = null;
        weekly = null;
        monthly = null;
        hub = null;
        insights = null;
        eventCheckins = null;
        deliveries = null;
        shop = null;
        titles = null;
        if (nameplates != null) nameplates.clear();
        nameplates = null;
        auctions = null;
        lottery = null;
        archive = null;
        lastDatabaseRetryTick = 0;
        ContributionApi.install(null);
    }

    public static synchronized DatabaseService database() {
        if (database == null) {
            throw new IllegalStateException("Contribution runtime has not started");
        }
        return database;
    }

    public static boolean raidWorld() {
        return activeConfig != null && activeConfig.raidWorld;
    }

    public static AccountService accounts() {
        return accounts;
    }

    public static LeaderboardService leaderboards() {
        return leaderboards;
    }

    public static StatisticsService statistics() {
        return statistics;
    }

    public static StockService stocks() {
        return stocks;
    }

    public static CheckinService checkins() {
        return checkins;
    }

    public static ProfileService profiles() {
        return profiles;
    }

    public static FacilityManualService facilityManual() {
        return facilityManual;
    }

    public static FacilityWorkService facilityWork() {
        return facilityWork;
    }

    public static FacilityMonitor monitor() {
        return monitor;
    }

    public static LandmarkService landmarks() {
        return landmarks;
    }

    public static MailService mail() {
        return mail;
    }

    public static EventService events() {
        return events;
    }

    public static MonthlyService monthly() {
        return monthly;
    }

    public static HubService hub() {
        return hub;
    }

    public static WeeklyService weekly() {
        return weekly;
    }

    public static ChronicleService chronicle() {
        return chronicle;
    }

    public static MarketInsights insights() {
        return insights;
    }

    public static TaskService tasks() {
        return tasks;
    }

    public static EventCheckinService eventCheckins() {
        return eventCheckins;
    }

    public static DeliveryService deliveries() {
        return deliveries;
    }

    public static void refreshTitle(ServerPlayer player) {
        if (nameplates != null && player != null) nameplates.changed(player);
    }

    public static void skinUnlocked(DatabaseService source, java.util.UUID player, String key) {
        var audit = skinAudit;
        if (audit != null) audit.unlocked(source, player, key);
    }

    static void disconnectPlayer(ServerPlayer player) {
        if (skinAudit != null) skinAudit.left(player);
        if (nameplates != null) nameplates.left(player);
    }

    public static TitleService titles() {
        return titles;
    }

    public static AuctionService auctions() {
        return auctions;
    }

    public static LotteryService lottery() {
        return lottery;
    }

    public static ShopService shop() {
        return shop;
    }

    public static boolean isMainServer() {
        return activeConfig != null && activeConfig.mainServer;
    }

    public static java.time.ZoneId displayZone() {
        return java.time.ZoneId.of(
                activeConfig == null ? "Asia/Shanghai" : activeConfig.rewards.timeZone);
    }

    public static int diagnose(net.minecraft.commands.CommandSourceStack source) {
        java.util.function.Consumer<String> output =
                message ->
                        source.sendSuccess(
                                () ->
                                        net.minecraft.network.chat.Component.literal(
                                                "[贡献诊断] " + message),
                                false);
        if (database == null || activeConfig == null) {
            output.accept("运行时未启动，无法自动修复；请检查server.json和服务端启动日志。");
            return 0;
        }
        boolean reconnecting = database.state() != DatabaseState.AVAILABLE;
        MinecraftServer server = source.getServer();
        return maintenance.request(
                server,
                database,
                activeConfig,
                statistics,
                output,
                () -> {
                    if (reconnecting) {
                        RewardConfigGuard.initialize(database, activeConfig)
                                .exceptionally(
                                        error -> {
                                            ContributionMod.LOGGER.warn(
                                                    "Diagnostic reconnect reward configuration"
                                                            + " check failed",
                                                    error);
                                            return null;
                                        });
                        registerOnlinePlayers(server);
                    }
                    if (statistics != null) {
                        RuleManager.requestRecovery();
                        statistics.requestRecovery(server);
                        RuleManager.tick(server, database, activeConfig, statistics);
                        if (settlement != null) {
                            settlement.requestRecovery();
                            settlement.tick(server, statistics);
                        }
                    }
                    if (stocks != null) {
                        stocks.requestRecovery();
                        stocks.tick(server);
                    }
                });
    }

    public static void tick(MinecraftServer server) {
        long began = Telemetry.enabled() ? System.nanoTime() : 0;
        if (RaidEngine.current() != null) RaidEngine.current().tick();
        tickServices(server);
        if (began != 0) ServerSamples.finishTick(server, began, database, statistics);
    }

    public static void flushSamples(MinecraftServer server) {
        ServerSamples.flush(server, database, statistics);
    }

    private static void tickServices(MinecraftServer server) {
        if (database != null && activeConfig != null)
            maintenance.tick(server, database, activeConfig);
        SkinPreview.tick(server);
        int tick = server.getTickCount();
        if (skinAudit != null) skinAudit.tick(tick);
        if (monitor != null) monitor.tick(tick);
        if (tick % 20 == 0 && database != null && database.state() == DatabaseState.AVAILABLE) {
            if (nameplates != null) nameplates.tick(tick);
            if (mail != null) mail.tick(server);
            if (events != null && tick % 200 == 0) events.tick(server);
            if (weekly != null && activeConfig.mainServer && tick % 1200 == 0) weekly.tick(server);
            if (monthly != null && activeConfig.mainServer && tick % 12000 == 0) monthly.tick();
            if (facilityWork != null) facilityWork.tick(server);
        }
        if (archive != null) archive.tick(server);
        if (stocks != null && tick % 20 == 0) stocks.tick(server);
        if (stocks != null) stocks.tickNotices(server);
        if (developmentRewards != null) developmentRewards.tick(server);
        if (checkins != null) checkins.tick(server);
        if (tasks != null && tick % 200 == 0) tasks.tick(server);
        if (chronicle != null && tick % 12000 == 0) chronicle.tick();
        if (auctions != null && tick % 600 == 0) auctions.tick(server);
        DatabaseService current = database;
        if (current != null
                && current.state() == DatabaseState.UNAVAILABLE
                && tick - lastDatabaseRetryTick >= 600) {
            lastDatabaseRetryTick = tick;
            connect(server, current, activeConfig);
        }
        StatisticsService active = statistics;
        if (active != null) {
            if (current != null && activeConfig != null)
                diagnostics.tick(server, current, activeConfig, active);
            active.tick(server);
            RuleManager.tick(server, current, activeConfig, active);
            if (settlement != null && tick % 20 == 0) {
                settlement.tick(server, active);
            }
        }
    }

    private static void connect(
            MinecraftServer server, DatabaseService instance, ServerConfig config) {
        instance.start()
                .thenAccept(
                        state -> {
                            if (state != DatabaseState.AVAILABLE) return;
                            RewardConfigGuard.initialize(instance, config)
                                    .whenComplete(
                                            (unused, failure) -> {
                                                if (failure != null)
                                                    ContributionMod.LOGGER.error(
                                                            "Reward configuration could not be"
                                                                    + " published",
                                                            failure);
                                                server.execute(
                                                        () ->
                                                                onConnected(
                                                                        server,
                                                                        instance,
                                                                        config,
                                                                        failure == null));
                                            });
                        });
    }

    private static void onConnected(
            MinecraftServer server,
            DatabaseService instance,
            ServerConfig config,
            boolean rewardsReady) {
        if (database != instance) return;
        registerOnlinePlayers(server);
        if (events != null) events.tick(server);
        if (weekly != null && config.mainServer) weekly.tick(server);
        if (monthly != null && config.mainServer) monthly.tick();
        if (chronicle != null) chronicle.tick();
        if (rewardsReady && auctions != null) auctions.tick(server);
    }

    private static void registerOnlinePlayers(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            registerOnlinePlayer(server, player);
        }
    }

    /** Starting the server or reconnecting JDBC can finish after the join event. */
    public static void registerOnlinePlayer(MinecraftServer server, ServerPlayer player) {
        var service = accounts;
        if (service == null || database.state() != DatabaseState.AVAILABLE) return;
        var name = player.getGameProfile().name();
        if (AccountIdentityService.isBotName(name)) return;
        var id = player.getUUID();
        service.registerPlayer(id, name)
                .whenComplete(
                        (unused, error) -> {
                            if (error != null) {
                                ContributionMod.LOGGER.warn(
                                        "Player account registration is pending: {}",
                                        error.toString());
                                return;
                            }
                            server.execute(
                                    () -> {
                                        if (accounts != service
                                                || server.getPlayerList().getPlayer(id) != player
                                                || player.hasDisconnected()) return;
                                        if (RaidEngine.current() != null)
                                            RaidEngine.current().registered(player);
                                        if (nameplates != null) nameplates.joined(player);
                                        if (skinAudit != null) skinAudit.joined(player);
                                        if (facilityWork != null) facilityWork.joined();
                                        if (mail != null) mail.joined(id);
                                        if (deliveries != null) deliveries.claim(player);
                                        if (stocks != null)
                                            stocks.claim(id, java.util.UUID.randomUUID());
                                    });
                        });
    }
}

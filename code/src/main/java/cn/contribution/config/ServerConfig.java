package cn.contribution.config;

public final class ServerConfig {
    public String serverId = "survival";
    public boolean mainServer = true;

    /** Derived from the current save only. Never persist in the instance-wide server.json. */
    public transient boolean raidWorld;

    public String[] statisticsServers = {"survival"};
    public int databaseThreads = 2;
    public int databaseQueueCapacity = 1_024;
    public DatabaseConfig database = new DatabaseConfig();
    public RewardConfig rewards = new RewardConfig();
    public cn.contribution.shop.LotteryService.Pool lottery =
            new cn.contribution.shop.LotteryService.Pool(0, java.util.Map.of());
}

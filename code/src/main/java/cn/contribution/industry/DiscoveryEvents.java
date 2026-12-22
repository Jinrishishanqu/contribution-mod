package cn.contribution.industry;

/** 26.3 vanilla one-criterion locations and individual biome criteria. No search or ticking. */
public final class DiscoveryEvents {
    private DiscoveryEvents() {}

    public static String event(String path) {
        return switch (path) {
            case "adventure/adventuring_time", "nether/explore_nether" ->
                    "contribution:explore/biome";
            case "story/enter_the_nether", "story/enter_the_end" ->
                    "contribution:explore/dimension";
            case "story/follow_ender_eye",
                    "nether/find_bastion",
                    "nether/find_fortress",
                    "end/find_end_city",
                    "adventure/minecraft_trials_edition" ->
                    "contribution:explore/structure";
            default -> null;
        };
    }
}

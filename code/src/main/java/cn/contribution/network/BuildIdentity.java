package cn.contribution.network;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Same build identity on dedicated servers and optional clients. Never query a world to get it. */
public final class BuildIdentity {
    private BuildIdentity() {}

    public static final int SCHEMA = 53;
    public static final String ID = readStamp();

    private static String readStamp() {
        try (var in = BuildIdentity.class.getResourceAsStream("/contribution-build.txt")) {
            if (in == null) return "dev";
            String hash = new String(in.readAllBytes(), StandardCharsets.US_ASCII).strip();
            if (!hash.matches("[0-9a-f]{64}"))
                throw new IllegalStateException("Invalid build stamp");
            return hash.substring(0, 16);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}

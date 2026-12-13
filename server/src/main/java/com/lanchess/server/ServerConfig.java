package com.lanchess.server;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

public record ServerConfig(
        int port,
        int discoveryPort,
        String dbPath,
        int eloRange,
        int disconnectGraceSec,
        int awaySec,
        int pingIntervalSec,
        int pingTimeoutSec) {

    /** Bundled defaults, overridden by ./server.properties if it exists. */
    public static ServerConfig load() throws IOException {
        Properties p = new Properties();
        try (InputStream in = ServerConfig.class.getResourceAsStream("/server.properties")) {
            if (in != null) p.load(in);
        }
        Path local = Path.of("server.properties");
        if (Files.isRegularFile(local)) {
            try (Reader r = Files.newBufferedReader(local, StandardCharsets.UTF_8)) {
                p.load(r);
            }
        }
        return new ServerConfig(
                intProp(p, "port", 5555),
                intProp(p, "discoveryPort", 5556),
                p.getProperty("dbPath", "lanchess.db"),
                intProp(p, "eloRange", 200),
                intProp(p, "disconnectGraceSec", 30),
                intProp(p, "awaySec", 300),
                intProp(p, "pingIntervalSec", 5),
                intProp(p, "pingTimeoutSec", 15));
    }

    private static int intProp(Properties p, String key, int def) {
        String v = p.getProperty(key);
        return v == null ? def : Integer.parseInt(v.trim());
    }

    /** Tests use port 0 and turn discovery off (discoveryPort 0) so parallel servers do not clash. */
    public ServerConfig withPort(int newPort) {
        return new ServerConfig(newPort, newPort == 0 ? 0 : discoveryPort, dbPath, eloRange, disconnectGraceSec, awaySec,
                pingIntervalSec, pingTimeoutSec);
    }

    public ServerConfig withDbPath(String newDbPath) {
        return new ServerConfig(port, discoveryPort, newDbPath, eloRange, disconnectGraceSec, awaySec,
                pingIntervalSec, pingTimeoutSec);
    }

    public ServerConfig withAwaySec(int newAwaySec) {
        return new ServerConfig(port, discoveryPort, dbPath, eloRange, disconnectGraceSec, newAwaySec,
                pingIntervalSec, pingTimeoutSec);
    }

    public ServerConfig withDisconnectGraceSec(int sec) {
        return new ServerConfig(port, discoveryPort, dbPath, eloRange, sec, awaySec, pingIntervalSec, pingTimeoutSec);
    }
}

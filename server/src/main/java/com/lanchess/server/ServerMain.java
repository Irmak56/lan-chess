package com.lanchess.server;

public final class ServerMain {
    private ServerMain() {}

    public static void main(String[] args) throws Exception {
        ServerConfig config = ServerConfig.load();
        if (args.length > 0) config = config.withPort(Integer.parseInt(args[0]));
        ChessServer server = new ChessServer(config);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                server.close();
            } catch (Exception ignored) {
                // shutting down
            }
        }));
        server.start();
    }
}

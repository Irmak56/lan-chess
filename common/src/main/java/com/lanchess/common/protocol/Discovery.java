package com.lanchess.common.protocol;

/** UDP broadcast handshake used by "Sunucu bul". */
public final class Discovery {
    private Discovery() {}

    public static final int DEFAULT_PORT = 5556;
    public static final String QUERY = "LANCHESS_DISCOVER";
    /** Reply: "LANCHESS_SERVER <tcpPort> <name>". */
    public static final String REPLY_PREFIX = "LANCHESS_SERVER ";
}

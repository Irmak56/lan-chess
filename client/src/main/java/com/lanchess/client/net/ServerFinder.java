package com.lanchess.client.net;

import com.lanchess.common.protocol.Discovery;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds servers on the LAN by UDP broadcast. Blocking; call off the FX thread. */
public final class ServerFinder {
    private ServerFinder() {}

    public record Found(String host, int port, String name) {
        @Override
        public String toString() {
            return name + "  (" + host + ":" + port + ")";
        }
    }

    public static List<Found> find(int udpPort, int waitMs) throws IOException {
        Map<String, Found> found = new LinkedHashMap<>();
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            byte[] q = Discovery.QUERY.getBytes(StandardCharsets.UTF_8);
            for (InetAddress target : targets()) {
                try {
                    s.send(new DatagramPacket(q, q.length, target, udpPort));
                } catch (IOException ignored) {
                    // some interfaces refuse broadcasts
                }
            }
            long deadline = System.currentTimeMillis() + waitMs;
            byte[] buf = new byte[256];
            while (true) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) break;
                s.setSoTimeout((int) left);
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    break;
                }
                String text = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
                if (!text.startsWith(Discovery.REPLY_PREFIX)) continue;
                String[] parts = text.substring(Discovery.REPLY_PREFIX.length()).split(" ", 2);
                try {
                    int port = Integer.parseInt(parts[0]);
                    String host = p.getAddress().getHostAddress();
                    String name = parts.length > 1 ? parts[1] : host;
                    // the same server answers on loopback and on its LAN address: keep one, prefer the LAN one
                    String key = name + ":" + port;
                    Found prev = found.get(key);
                    if (prev == null || (prev.host().startsWith("127.") && !p.getAddress().isLoopbackAddress())) {
                        found.put(key, new Found(host, port, name));
                    }
                } catch (NumberFormatException ignored) {
                    // not ours
                }
            }
        }
        return new ArrayList<>(found.values());
    }

    private static Set<InetAddress> targets() throws IOException {
        Set<InetAddress> out = new LinkedHashSet<>();
        out.add(InetAddress.getByName("255.255.255.255"));
        out.add(InetAddress.getLoopbackAddress());
        for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!ni.isUp() || ni.isLoopback()) continue;
            for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                if (ia.getBroadcast() != null) out.add(ia.getBroadcast());
            }
        }
        return out;
    }
}

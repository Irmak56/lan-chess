package com.lanchess.server.net;

import com.lanchess.common.protocol.Discovery;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.logging.Logger;

/** Answers UDP broadcasts from clients looking for a server on the LAN. */
public final class DiscoveryResponder implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(DiscoveryResponder.class.getName());

    private final DatagramSocket socket;
    private final byte[] reply;

    public DiscoveryResponder(int udpPort, int tcpPort) throws SocketException {
        this.socket = new DatagramSocket(udpPort);
        String name;
        try {
            name = InetAddress.getLocalHost().getHostName();
        } catch (IOException e) {
            name = "Chess 2.0";
        }
        this.reply = (Discovery.REPLY_PREFIX + tcpPort + " " + name).getBytes(StandardCharsets.UTF_8);
        Thread.ofPlatform().name("discovery").daemon(true).start(this::run);
        LOG.info("Discovery listening on UDP " + udpPort);
    }

    private void run() {
        byte[] buf = new byte[256];
        while (!socket.isClosed()) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                socket.receive(p);
                String text = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).trim();
                if (Discovery.QUERY.equals(text)) {
                    socket.send(new DatagramPacket(reply, reply.length, p.getAddress(), p.getPort()));
                }
            } catch (IOException e) {
                if (!socket.isClosed()) LOG.fine("Discovery error: " + e.getMessage());
            }
        }
    }

    public int port() {
        return socket.getLocalPort();
    }

    @Override
    public void close() {
        socket.close();
    }
}

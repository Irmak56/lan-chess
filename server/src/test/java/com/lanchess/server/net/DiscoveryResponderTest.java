package com.lanchess.server.net;

import com.lanchess.common.protocol.Discovery;
import org.junit.jupiter.api.Test;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscoveryResponderTest {
    @Test
    void answersQueryWithTcpPort() throws Exception {
        try (DiscoveryResponder r = new DiscoveryResponder(0, 5555); DatagramSocket s = new DatagramSocket()) {
            s.setSoTimeout(3000);
            byte[] q = Discovery.QUERY.getBytes(StandardCharsets.UTF_8);
            s.send(new DatagramPacket(q, q.length, InetAddress.getLoopbackAddress(), r.port()));
            DatagramPacket p = new DatagramPacket(new byte[256], 256);
            s.receive(p);
            String reply = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8);
            assertTrue(reply.startsWith(Discovery.REPLY_PREFIX + "5555 "), reply);
        }
    }
}

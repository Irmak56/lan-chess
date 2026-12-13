package com.lanchess.server;

import com.lanchess.common.protocol.JsonLineChannel;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;

import java.io.IOException;
import java.net.Socket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Headless protocol client for integration tests. Answers PINGs, queues everything else. */
final class TestClient implements AutoCloseable {
    private final JsonLineChannel channel;
    private final BlockingQueue<Message> inbox = new LinkedBlockingQueue<>();
    private final AtomicLong reqIds = new AtomicLong();

    TestClient(int port) throws IOException {
        channel = new JsonLineChannel(new Socket("127.0.0.1", port));
        Thread.ofVirtual().start(() -> {
            try {
                Message m;
                while ((m = channel.receive()) != null) {
                    if (MsgType.PING.equals(m.type())) {
                        channel.send(new Message(MsgType.PONG, null, null));
                    } else {
                        inbox.add(m);
                    }
                }
            } catch (IOException ignored) {
                // closed
            }
        });
    }

    /** Sends a request and waits for the reply carrying its reqId. Pushes received meanwhile stay queued. */
    Message request(String type, Object payload) throws Exception {
        long id = reqIds.incrementAndGet();
        channel.send(Message.request(type, id, payload));
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            for (Message m : inbox) {
                if (m.reqId() != null && m.reqId() == id) {
                    inbox.remove(m);
                    return m;
                }
            }
            Thread.sleep(10);
        }
        throw new AssertionError("No reply to " + type);
    }

    /** Waits for the next push of the given type. */
    Message await(String type) throws Exception {
        long deadline = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < deadline) {
            for (Message m : inbox) {
                if (type.equals(m.type())) {
                    inbox.remove(m);
                    return m;
                }
            }
            Thread.sleep(10);
        }
        throw new AssertionError("No " + type + " received");
    }

    Message poll(long ms) throws InterruptedException {
        return inbox.poll(ms, TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
        channel.close();
    }
}

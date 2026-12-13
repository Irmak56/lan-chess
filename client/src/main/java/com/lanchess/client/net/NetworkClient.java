package com.lanchess.client.net;

import com.lanchess.common.protocol.ErrorPayload;
import com.lanchess.common.protocol.JsonLineChannel;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import javafx.application.Platform;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Connection to the server. Replies complete the future returned by request(); pushes and the
 * disconnect notice are delivered on the JavaFX thread.
 */
public final class NetworkClient {
    private static final int CONNECT_TIMEOUT_MS = 4000;
    private static final long SERVER_SILENCE_MS = 20_000;

    private final AtomicLong reqIds = new AtomicLong();
    private final Map<Long, CompletableFuture<Message>> pending = new ConcurrentHashMap<>();
    private volatile JsonLineChannel channel;
    private volatile long lastSeen;
    private volatile Consumer<Message> pushListener = m -> {};
    private volatile Runnable disconnectListener = () -> {};
    private volatile boolean closingOnPurpose;

    public void connect(String host, int port) throws IOException {
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        channel = new JsonLineChannel(s);
        lastSeen = System.currentTimeMillis();
        closingOnPurpose = false;
        Thread.ofVirtual().name("net-reader").start(this::readLoop);
        Thread.ofVirtual().name("net-watchdog").start(this::watchdog);
    }

    private void readLoop() {
        JsonLineChannel ch = channel;
        try {
            Message m;
            while ((m = ch.receive()) != null) {
                lastSeen = System.currentTimeMillis();
                if (MsgType.PING.equals(m.type())) {
                    ch.send(new Message(MsgType.PONG, null, null));
                    continue;
                }
                CompletableFuture<Message> f = m.reqId() == null ? null : pending.remove(m.reqId());
                if (f != null) {
                    f.complete(m);
                } else {
                    Message push = m;
                    Platform.runLater(() -> pushListener.accept(push));
                }
            }
        } catch (Exception ignored) {
            // falls through to disconnect handling
        } finally {
            ch.close();
            IOException gone = new IOException("Sunucu bağlantısı koptu.");
            pending.values().forEach(f -> f.completeExceptionally(gone));
            pending.clear();
            if (!closingOnPurpose) Platform.runLater(() -> disconnectListener.run());
        }
    }

    /** Server pings every few seconds; if it goes silent, treat the link as dead. */
    private void watchdog() {
        JsonLineChannel ch = channel;
        while (!ch.isClosed()) {
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                return;
            }
            if (System.currentTimeMillis() - lastSeen > SERVER_SILENCE_MS) ch.close();
        }
    }

    /** Sends a request; the future completes with the reply, or fails with ServerError / IOException. */
    public CompletableFuture<Message> request(String type, Object payload) {
        JsonLineChannel ch = channel;
        CompletableFuture<Message> f = new CompletableFuture<>();
        if (ch == null || ch.isClosed()) {
            f.completeExceptionally(new IOException("Sunucuya bağlı değilsin."));
            return f;
        }
        long id = reqIds.incrementAndGet();
        pending.put(id, f);
        try {
            ch.send(Message.request(type, id, payload));
        } catch (IOException e) {
            pending.remove(id);
            f.completeExceptionally(e);
            return f;
        }
        return f.orTimeout(10, TimeUnit.SECONDS).thenApply(m -> {
            if (MsgType.ERROR.equals(m.type())) {
                throw new ServerError(m.payloadAs(ErrorPayload.class));
            }
            return m;
        });
    }

    public void onPush(Consumer<Message> listener) {
        this.pushListener = listener;
    }

    public void onDisconnect(Runnable listener) {
        this.disconnectListener = listener;
    }

    public boolean isConnected() {
        JsonLineChannel ch = channel;
        return ch != null && !ch.isClosed();
    }

    public void close() {
        closingOnPurpose = true;
        JsonLineChannel ch = channel;
        if (ch != null) ch.close();
    }
}

package com.lanchess.server.net;

import com.lanchess.common.protocol.JsonLineChannel;
import com.lanchess.common.protocol.Message;
import com.lanchess.common.protocol.MsgType;
import com.lanchess.common.protocol.ProtocolException;

import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * One connected client. A reader and a writer virtual thread do the I/O; incoming messages are
 * handed to the event loop, outgoing ones are queued so a slow client never blocks the loop.
 */
public final class ClientConnection {
    private static final Logger LOG = Logger.getLogger(ClientConnection.class.getName());
    private static final Message POISON = new Message("__CLOSE__", null, null);
    private static final AtomicLong IDS = new AtomicLong();

    private final long id = IDS.incrementAndGet();
    private final JsonLineChannel channel;
    private final LinkedBlockingQueue<Message> outbox = new LinkedBlockingQueue<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private volatile long lastSeen = System.currentTimeMillis();

    /** Logged-in user id; only touched on the event loop. */
    private Long userId;

    public ClientConnection(JsonLineChannel channel) {
        this.channel = channel;
    }

    /**
     * @param onMessage called on the reader thread for every non-heartbeat message
     * @param onClose   called once on the reader thread after the connection ended
     */
    public void start(BiConsumer<ClientConnection, Message> onMessage, Consumer<ClientConnection> onClose) {
        Thread.ofVirtual().name("writer-" + id).start(this::writeLoop);
        Thread.ofVirtual().name("reader-" + id).start(() -> {
            try {
                Message m;
                while ((m = channel.receive()) != null) {
                    lastSeen = System.currentTimeMillis();
                    if (MsgType.PONG.equals(m.type())) continue;
                    if (MsgType.PING.equals(m.type())) {
                        send(new Message(MsgType.PONG, m.reqId(), null));
                        continue;
                    }
                    onMessage.accept(this, m);
                }
            } catch (ProtocolException e) {
                LOG.warning("Protocol error from " + channel.remoteAddress() + ": " + e.getMessage());
            } catch (IOException e) {
                LOG.fine("Connection " + id + " ended: " + e.getMessage());
            } finally {
                close();
                onClose.accept(this);
            }
        });
    }

    private void writeLoop() {
        try {
            while (true) {
                Message m = outbox.take();
                if (m == POISON) return;
                channel.send(m);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException e) {
            LOG.log(Level.FINE, "Write failed on connection " + id, e);
            close();
        }
    }

    public void send(Message message) {
        if (!closed.get()) outbox.add(message);
    }

    public void close() {
        if (closed.compareAndSet(false, true)) {
            outbox.add(POISON);
            channel.close();
        }
    }

    public boolean isClosed() {
        return closed.get();
    }

    public long id() {
        return id;
    }

    public long lastSeen() {
        return lastSeen;
    }

    public Long userId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String remoteAddress() {
        return channel.remoteAddress();
    }
}

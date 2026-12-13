package com.lanchess.common.protocol;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Newline-delimited JSON over a TCP socket. send() is thread-safe; receive() must be called from one thread. */
public final class JsonLineChannel implements Closeable {
    /** Upper bound for one line, guards against a peer sending endless data. */
    private static final int MAX_LINE = 1 << 20;

    private final Socket socket;
    private final BufferedReader in;
    private final BufferedWriter out;

    public JsonLineChannel(Socket socket) throws IOException {
        this.socket = socket;
        socket.setTcpNoDelay(true);
        this.in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        this.out = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
    }

    public synchronized void send(Message message) throws IOException {
        out.write(Json.encode(message));
        out.write('\n');
        out.flush();
    }

    /** @return next message, or null when the peer closed the connection. */
    public Message receive() throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') {
                if (sb.isEmpty()) continue;
                return Json.decode(sb.toString(), Message.class);
            }
            if (c != '\r') sb.append((char) c);
            if (sb.length() > MAX_LINE) throw new ProtocolException("Line too long");
        }
        return null;
    }

    public String remoteAddress() {
        return String.valueOf(socket.getRemoteSocketAddress());
    }

    public boolean isClosed() {
        return socket.isClosed();
    }

    @Override
    public void close() {
        try {
            socket.close();
        } catch (IOException ignored) {
            // closing anyway
        }
    }
}

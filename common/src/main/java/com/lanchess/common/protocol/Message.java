package com.lanchess.common.protocol;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Wire envelope. Every line on the socket is one JSON-encoded Message.
 * reqId is set by the requester and echoed in the direct reply; pushes have reqId == null.
 */
public record Message(String type, Long reqId, JsonNode payload) {

    public static Message of(String type, Object payload) {
        return new Message(type, null, Json.tree(payload));
    }

    public static Message request(String type, long reqId, Object payload) {
        return new Message(type, reqId, Json.tree(payload));
    }

    /** Reply to a request, echoing its reqId. */
    public static Message reply(Message request, String type, Object payload) {
        return new Message(type, request.reqId(), Json.tree(payload));
    }

    public <T> T payloadAs(Class<T> cls) {
        return Json.convert(payload, cls);
    }
}

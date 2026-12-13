package com.lanchess.common.protocol;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.NullNode;

public final class Json {
    public static final ObjectMapper MAPPER = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    private Json() {}

    public static String encode(Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON encode failed", e);
        }
    }

    public static <T> T decode(String text, Class<T> cls) {
        try {
            return MAPPER.readValue(text, cls);
        } catch (JsonProcessingException e) {
            throw new ProtocolException("Invalid JSON: " + e.getOriginalMessage(), e);
        }
    }

    public static JsonNode tree(Object value) {
        return value == null ? NullNode.getInstance() : MAPPER.valueToTree(value);
    }

    public static <T> T convert(JsonNode node, Class<T> cls) {
        if (node == null || node.isNull()) {
            throw new ProtocolException("Missing payload for " + cls.getSimpleName());
        }
        try {
            return MAPPER.treeToValue(node, cls);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new ProtocolException("Bad payload for " + cls.getSimpleName(), e);
        }
    }
}

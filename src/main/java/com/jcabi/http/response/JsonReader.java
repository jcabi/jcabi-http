/*
 * SPDX-FileCopyrightText: Copyright (c) 2011-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.jcabi.http.response;

import java.io.IOException;
import java.util.Arrays;
import tools.jackson.core.JacksonException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * A tree representation views of JSON documents.
 *
 * @since 1.17.1
 */
public final class JsonReader {

    /**
     * Jackson's immutable mapper. Preserve Jackson 2 parsing defaults for
     * control characters and trailing tokens.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder()
        .enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS)
        .disable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
        .build();

    /**
     * Response body.
     */
    private final transient byte[] body;

    /**
     * Public constructor.
     *
     * @param bytes The HTTP response body as an array of bytes
     */
    public JsonReader(final byte[] bytes) {
        this.body = Arrays.copyOf(bytes, bytes.length);
    }

    /**
     * Returns a mutable JSON array node, if the parsed JSON is a valid
     * array.
     *
     * @return JSON array node
     * @throws IOException If the body is not a valid JSON or JSON array.
     */
    public ArrayNode readArray() throws IOException {
        final JsonNode node = this.read();
        if (!node.isArray()) {
            throw new IOException(
                "Cannot read as an array. The JSON is not a valid array."
            );
        }
        return (ArrayNode) node;
    }

    /**
     * Returns a mutable JSON object node, if the parsed JSON is a valid
     * object.
     *
     * @return JSON object node
     * @throws IOException If the body is not a valid JSON or JSON object.
     */
    public ObjectNode readObject() throws IOException {
        final JsonNode node = this.read();
        if (!node.isObject()) {
            throw new IOException(
                "Cannot read as an object. The JSON is not a valid object."
            );
        }
        return (ObjectNode) node;
    }

    /**
     * Returns a mutable JSON node.
     *
     * @return JSON node
     * @throws IOException If the body is not a valid JSON.
     */
    public JsonNode read() throws IOException {
        try {
            return JsonReader.MAPPER.readTree(this.body);
        } catch (final JacksonException err) {
            throw new IOException(err.getMessage(), err);
        }
    }
}

/*
 * SPDX-FileCopyrightText: Copyright (c) 2011-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.jcabi.http.response;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.hamcrest.MatcherAssert;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests for {@link JsonReader} across Jackson versions.
 *
 * @since 2.0
 */
final class JsonReaderTest {

    /**
     * Jackson parsing failures retain the checked exception contract.
     */
    @Test
    void wrapsParsingFailures() {
        final JsonReader reader = new JsonReader(
            "{broken}".getBytes(StandardCharsets.UTF_8)
        );
        final IOException error = Assertions.assertThrows(
            IOException.class, reader::read
        );
        Assertions.assertAll(
            () -> MatcherAssert.assertThat(
                "The original Jackson failure must remain available",
                error.getCause(), Matchers.instanceOf(JacksonException.class)
            ),
            () -> MatcherAssert.assertThat(
                "The parser diagnostic must be preserved",
                error.getMessage(), Matchers.is(error.getCause().getMessage())
            ),
            () -> Assertions.assertThrows(IOException.class, reader::readArray),
            () -> Assertions.assertThrows(IOException.class, reader::readObject)
        );
    }

    /**
     * Reading a tree continues to consume only the first JSON value.
     *
     * @throws IOException If parsing fails
     */
    @Test
    void permitsTrailingTokens() throws IOException {
        MatcherAssert.assertThat(
            "Trailing tokens must retain Jackson 2 behavior",
            new JsonReader("[1] [2]".getBytes(StandardCharsets.UTF_8))
                .readArray().get(0).asInt(),
            Matchers.is(1)
        );
    }

    /**
     * Empty input remains a missing node and cannot be read as a container.
     *
     * @param body Empty document
     * @throws IOException If parsing fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"", " \t"})
    void readsEmptyInput(final String body) throws IOException {
        final JsonReader reader = new JsonReader(
            body.getBytes(StandardCharsets.UTF_8)
        );
        Assertions.assertAll(
            () -> MatcherAssert.assertThat(
                "An empty tree must be represented by a missing node",
                reader.read().isMissingNode(), Matchers.is(true)
            ),
            () -> Assertions.assertThrows(IOException.class, reader::readArray),
            () -> Assertions.assertThrows(IOException.class, reader::readObject)
        );
    }

    /**
     * Scalars are valid trees but cannot be read as objects or arrays.
     *
     * @param body Scalar JSON document
     * @throws IOException If parsing fails
     */
    @ParameterizedTest
    @ValueSource(strings = {"null", "42", "true", "\"hello\""})
    void readsScalars(final String body) throws IOException {
        final JsonReader reader = new JsonReader(
            body.getBytes(StandardCharsets.UTF_8)
        );
        Assertions.assertAll(
            () -> MatcherAssert.assertThat(
                "The scalar value must survive parsing",
                reader.read().toString(), Matchers.is(body)
            ),
            () -> Assertions.assertThrows(IOException.class, reader::readArray),
            () -> Assertions.assertThrows(IOException.class, reader::readObject)
        );
    }

    /**
     * Input and returned trees can be changed without affecting later reads.
     *
     * @throws IOException If parsing fails
     */
    @Test
    void isolatesMutableTreesAndInput() throws IOException {
        final byte[] body = "{\"value\":1}".getBytes(StandardCharsets.UTF_8);
        final JsonReader reader = new JsonReader(body);
        body[0] = '[';
        final ObjectNode first = reader.readObject();
        first.put("value", 2);
        MatcherAssert.assertThat(
            "Each read must parse the original copied bytes into a fresh tree",
            reader.readObject().get("value").asInt(), Matchers.is(1)
        );
    }
}

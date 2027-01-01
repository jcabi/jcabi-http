/*
 * SPDX-FileCopyrightText: Copyright (c) 2011-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.jcabi.http.request;

import com.jcabi.http.Request;
import com.jcabi.http.Response;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Test case for {@link JdkRequest} against a local HTTP server.
 *
 * @since 2.1.0
 */
final class JdkRequestTest {

    @ParameterizedTest
    @CsvSource({"gzip,200", "x-gzip,200", "GZIP,404", "deflate,200", "deflate,404"})
    void decodesCompressedResponses(final String encoding, final int status) throws IOException {
        final String content = "{\"message\":\"café\"}";
        final Response response = JdkRequestTest.fetch(
            encoding, status,
            JdkRequestTest.compressed(encoding, content.getBytes(StandardCharsets.UTF_8)),
            Request.GET
        );
        Assertions.assertAll(
            () -> Assertions.assertEquals(status, response.status(), "Status must be preserved"),
            () -> Assertions.assertArrayEquals(
                content.getBytes(StandardCharsets.UTF_8), response.binary(),
                "Binary response must contain the decoded payload"
            ),
            () -> Assertions.assertEquals(
                content, response.body(), "Text response must contain the decoded payload"
            )
        );
    }

    @Test
    void preservesPlainResponse() throws IOException {
        final byte[] content = {1, 2, 3};
        Assertions.assertArrayEquals(
            content,
            JdkRequestTest.fetch("", HttpURLConnection.HTTP_OK, content, Request.GET).binary(),
            "A response without content encoding must not change"
        );
    }

    @Test
    void preservesEmptyErrorResponse() throws IOException {
        Assertions.assertArrayEquals(
            new byte[0],
            JdkRequestTest.fetch(
                "gzip", HttpURLConnection.HTTP_NOT_FOUND, new byte[0], Request.GET
            ).binary(),
            "An empty error response must remain empty"
        );
    }

    @Test
    void preservesEmptyHeadResponse() throws IOException {
        Assertions.assertArrayEquals(
            new byte[0],
            JdkRequestTest.fetch(
                "gzip", HttpURLConnection.HTTP_OK, new byte[0], Request.HEAD
            ).binary(),
            "A HEAD response may advertise the encoding but has no payload"
        );
    }

    private static byte[] compressed(final String encoding,
        final byte[] content) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        if ("deflate".equals(encoding)) {
            try (OutputStream zip = new DeflaterOutputStream(bytes)) {
                zip.write(content);
            }
        } else {
            try (OutputStream zip = new GZIPOutputStream(bytes)) {
                zip.write(content);
            }
        }
        return bytes.toByteArray();
    }

    private static Response fetch(final String encoding, final int status,
        final byte[] content, final String method) throws IOException {
        final HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext(
            "/", exchange -> {
                if (!encoding.isEmpty()) {
                    exchange.getResponseHeaders().set("Content-Encoding", encoding);
                }
                long length = -1L;
                if (content.length > 0) {
                    length = content.length;
                }
                exchange.sendResponseHeaders(status, length);
                try (OutputStream output = exchange.getResponseBody()) {
                    output.write(content);
                }
            }
        );
        server.start();
        try {
            return new JdkRequest(
                String.format("http://localhost:%d/", server.getAddress().getPort())
            ).method(method).timeout(2000, 2000).fetch();
        } finally {
            server.stop(0);
        }
    }
}

/*
 * SPDX-FileCopyrightText: Copyright (c) 2011-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.jcabi.http.request;

import com.jcabi.http.Request;
import com.jcabi.http.Response;
import com.jcabi.http.wire.AutoRedirectingWire;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.hamcrest.MatcherAssert;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Local compatibility tests for the Apache HttpClient transport.
 *
 * @since 2.0
 */
final class ApacheRequestTest {

    @Test
    void preservesCustomMethodBodyUriAndHeaders() throws Exception {
        final HttpServer server = ApacheRequestTest.server();
        final AtomicReference<String> method = new AtomicReference<>();
        final AtomicReference<String> uri = new AtomicReference<>();
        final AtomicReference<List<String>> headers = new AtomicReference<>();
        final byte[] body = {0, 1, -1, 42};
        final AtomicBoolean closed = new AtomicBoolean();
        final ByteArrayInputStream content = new ByteArrayInputStream(body) {
            @Override
            public void close() {
                closed.set(true);
            }
        };
        server.createContext(
            "/", exchange -> {
                method.set(exchange.getRequestMethod());
                uri.set(exchange.getRequestURI().toASCIIString());
                headers.set(exchange.getRequestHeaders().get("X-Request"));
                final byte[] received = exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().add("X-Response", "first");
                exchange.getResponseHeaders().add("X-Response", "second");
                exchange.sendResponseHeaders(HttpURLConnection.HTTP_OK, received.length);
                exchange.getResponseBody().write(received);
                exchange.close();
            }
        );
        server.start();
        try {
            final Response response = new ApacheRequest(
                ApacheRequestTest.home(server).resolve("/a%2Fb?q=a%2Bb&empty=")
            ).method("CUSTOM").header("X-Request", "one").header("X-Request", "two")
                .fetch(content);
            Assertions.assertAll(
                () -> Assertions.assertEquals("CUSTOM", method.get()),
                () -> Assertions.assertEquals("/a%2Fb?q=a%2Bb&empty=", uri.get()),
                () -> MatcherAssert.assertThat(
                    "Repeated request headers must survive", headers.get(),
                    Matchers.contains("one", "two")
                ),
                () -> Assertions.assertArrayEquals(body, response.binary()),
                () -> Assertions.assertTrue(
                    closed.get(), "Buffered request streams must be closed"
                ),
                () -> Assertions.assertEquals("OK", response.reason()),
                () -> MatcherAssert.assertThat(
                    "Repeated response headers must survive",
                    response.headers().get("X-Response"),
                    Matchers.contains("first", "second")
                )
            );
        } finally {
            server.stop(0);
        }
    }

    @Test
    void authenticatesUriCredentialsAfterChallenge() throws Exception {
        final HttpServer server = ApacheRequestTest.server();
        final AtomicInteger challenges = new AtomicInteger();
        server.createContext(
            "/", exchange -> {
                if ("Basic dXNlcjpwYXNz".equals(
                    exchange.getRequestHeaders().getFirst("Authorization")
                )) {
                    exchange.sendResponseHeaders(HttpURLConnection.HTTP_OK, -1);
                } else {
                    challenges.incrementAndGet();
                    exchange.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"test\"");
                    exchange.sendResponseHeaders(HttpURLConnection.HTTP_UNAUTHORIZED, -1);
                }
                exchange.close();
            }
        );
        server.start();
        try {
            final Response response = new ApacheRequest(
                String.format("http://user:pass@localhost:%d/", server.getAddress().getPort())
            ).fetch();
            Assertions.assertAll(
                () -> Assertions.assertEquals(
                    HttpURLConnection.HTTP_OK, response.status(),
                    "URI credentials must still answer authentication challenges"
                ),
                () -> Assertions.assertEquals(1, challenges.get())
            );
        } finally {
            server.stop(0);
        }
    }

    @Test
    void leavesRedirectsToTheWire() throws Exception {
        final HttpServer server = ApacheRequestTest.server();
        final AtomicInteger followed = new AtomicInteger();
        server.createContext(
            "/redirect", exchange -> {
                exchange.getResponseHeaders().add("Location", "/target");
                exchange.sendResponseHeaders(HttpURLConnection.HTTP_MOVED_TEMP, -1);
                exchange.close();
            }
        );
        server.createContext(
            "/target", exchange -> {
                followed.incrementAndGet();
                exchange.sendResponseHeaders(HttpURLConnection.HTTP_NO_CONTENT, -1);
                exchange.close();
            }
        );
        server.start();
        try {
            final Request request = new ApacheRequest(
                ApacheRequestTest.home(server).resolve("/redirect")
            );
            final Response redirect = request.fetch();
            final int initial = followed.get();
            final Response response = request.through(AutoRedirectingWire.class).fetch();
            Assertions.assertAll(
                () -> Assertions.assertEquals(HttpURLConnection.HTTP_MOVED_TEMP, redirect.status()),
                () -> Assertions.assertEquals(0, initial),
                () -> Assertions.assertEquals(HttpURLConnection.HTTP_NO_CONTENT, response.status()),
                () -> Assertions.assertArrayEquals(new byte[0], response.binary()),
                () -> Assertions.assertEquals(1, followed.get())
            );
        } finally {
            server.stop(0);
        }
    }

    @Test
    void timesOutWhileWaitingForResponseHeaders() throws Exception {
        final HttpServer server = ApacheRequestTest.server();
        server.createContext("/", exchange -> { });
        server.start();
        try {
            Assertions.assertThrows(
                SocketTimeoutException.class,
                () -> new ApacheRequest(ApacheRequestTest.home(server))
                    .timeout(1000, 100).fetch(),
                "Read timeout must apply before response headers arrive"
            );
        } finally {
            server.stop(0);
        }
    }

    @Test
    void timesOutWhileReadingResponseBody() throws Exception {
        final HttpServer server = ApacheRequestTest.server();
        server.createContext(
            "/", exchange -> {
                exchange.sendResponseHeaders(HttpURLConnection.HTTP_OK, 2);
                exchange.getResponseBody().write(1);
                exchange.getResponseBody().flush();
            }
        );
        server.start();
        try {
            Assertions.assertThrows(
                SocketTimeoutException.class,
                () -> new ApacheRequest(ApacheRequestTest.home(server))
                    .timeout(1000, 100).fetch(),
                "Read timeout must apply while consuming the response body"
            );
        } finally {
            server.stop(0);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void acceptsUnlimitedTimeoutsAndEmptyHeadResponses(final int timeout) throws Exception {
        final HttpServer server = ApacheRequestTest.server();
        server.createContext(
            "/", exchange -> {
                exchange.sendResponseHeaders(HttpURLConnection.HTTP_OK, -1);
                exchange.close();
            }
        );
        server.start();
        try {
            Assertions.assertArrayEquals(
                new byte[0],
                new ApacheRequest(ApacheRequestTest.home(server))
                    .timeout(timeout, timeout).method(Request.HEAD).fetch().binary(),
                "Unlimited timeouts must remain valid and HEAD must have an empty body"
            );
        } finally {
            server.stop(0);
        }
    }

    private static HttpServer server() throws Exception {
        return HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    }

    private static URI home(final HttpServer server) {
        return URI.create(String.format("http://localhost:%d/", server.getAddress().getPort()));
    }
}

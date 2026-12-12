/*
 * SPDX-FileCopyrightText: Copyright (c) 2011-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.jcabi.http.request;

import com.jcabi.aspects.Immutable;
import com.jcabi.aspects.Loggable;
import com.jcabi.http.ImmutableHeader;
import com.jcabi.http.Request;
import com.jcabi.http.RequestBody;
import com.jcabi.http.RequestURI;
import com.jcabi.http.Response;
import com.jcabi.http.Wire;
import com.jcabi.immutable.Array;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import javax.net.ssl.SSLContext;
import lombok.EqualsAndHashCode;
import lombok.ToString;
import org.apache.hc.client5.http.auth.AuthScope;
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.auth.CredentialsProviderBuilder;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.ssl.ClientTlsStrategyBuilder;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.BufferedHttpEntity;
import org.apache.hc.core5.http.io.entity.EntityUtils;
import org.apache.hc.core5.http.io.entity.InputStreamEntity;
import org.apache.hc.core5.net.URIBuilder;
import org.apache.hc.core5.util.Timeout;

/**
 * Implementation of {@link Request},
 * based on Apache HttpClient 5.
 *
 * <p>The class is immutable and thread-safe.</p>
 *
 * @since 0.8
 */
@Immutable
@EqualsAndHashCode(of = "base")
@ToString(of = "base")
@Loggable(Loggable.DEBUG)
public final class ApacheRequest implements Request {

    /**
     * The wire to use.
     *
     * @checkstyle AnonInnerLength (200 lines)
     */
    private static final Wire WIRE = new Wire() {
        @Override
        public Response send(final Request req, final String home,
            final String method,
            final Collection<Map.Entry<String, String>> headers,
            final InputStream content,
            final int connect,
            final int read) throws IOException {
            final ClientTlsStrategyBuilder tls = ClientTlsStrategyBuilder.create()
                .useSystemProperties();
            req.sslContext().ifPresent(tls::setSslContext);
            final HttpClientBuilder builder = HttpClients.custom().useSystemProperties();
            final URI uri = URI.create(home);
            if (uri.getUserInfo() != null) {
                final String[] parts = uri.getUserInfo().split(":", 2);
                final String password;
                if (parts.length > 1) {
                    password = parts[1];
                } else {
                    password = "";
                }
                builder.setDefaultCredentialsProvider(
                    CredentialsProviderBuilder.create().add(
                        new AuthScope(uri.getHost(), uri.getPort()),
                        parts[0], password.toCharArray()
                    ).build()
                );
            }
            try (
                CloseableHttpClient client = builder.setConnectionManager(
                    PoolingHttpClientConnectionManagerBuilder.create().useSystemProperties()
                        .setTlsSocketStrategy(tls.buildClassic()).setDefaultConnectionConfig(
                            ConnectionConfig.custom()
                                .setConnectTimeout(Timeout.ofMilliseconds(Math.max(0, connect)))
                                .setSocketTimeout(Timeout.ofMilliseconds(Math.max(0, read)))
                                .build()
                        )
                        .build()
                ).build()
            ) {
                return client.execute(
                    this.httpRequest(home, method, headers, content, read),
                    response -> new DefaultResponse(
                        req,
                        response.getCode(),
                        response.getReasonPhrase(),
                        this.headers(response.getHeaders()),
                        this.consume(response.getEntity())
                    )
                );
            }
        }

        /*
         * Create request without user-info, which HttpClient 5 rejects.
         * @param home Home URI
         * @param method Method to use
         * @param headers HTTP Headers to use
         * @param content Content to send
         * @param read Read timeout (nonpositive values mean unlimited)
         * @return Request
         * @throws IOException If an IO Exception occurs
         * @checkstyle ParameterNumber (5 lines)
         */
        HttpUriRequestBase httpRequest(final String home,
            final String method,
            final Collection<Map.Entry<String, String>> headers,
            final InputStream content,
            final int read) throws IOException {
            final HttpUriRequestBase req = new HttpUriRequestBase(
                method,
                URI.create(new URIBuilder(URI.create(home)).setUserInfo(null).toString())
            );
            req.setConfig(
                RequestConfig.custom()
                    .setCircularRedirectsAllowed(false)
                    .setRedirectsEnabled(false)
                    .setResponseTimeout(Timeout.ofMilliseconds(Math.max(0, read)))
                    .build()
            );
            req.setEntity(
                new BufferedHttpEntity(new InputStreamEntity(content, null))
            );
            for (final Map.Entry<String, String> header : headers) {
                req.addHeader(header.getKey(), header.getValue());
            }
            return req;
        }

        /*
         * Fetch body from http entity.
         * @param entity HTTP entity
         * @return Body in UTF-8
         * @throws IOException If fails
         */
        private byte[] consume(final HttpEntity entity) throws IOException {
            final byte[] body;
            if (entity == null) {
                body = new byte[0];
            } else {
                body = EntityUtils.toByteArray(entity);
            }
            return body;
        }

        /*
         * Make a list of all hdrs.
         * @param list Apache HTTP hdrs
         * @return Body in UTF-8
         */
        private Array<Map.Entry<String, String>> headers(final Header... list) {
            final Collection<Map.Entry<String, String>> headers =
                new ArrayList<>(0);
            for (final Header header : list) {
                headers.add(
                    new ImmutableHeader(
                        header.getName(),
                        header.getValue()
                    )
                );
            }
            return new Array<Map.Entry<String, String>>(headers);
        }
    };

    /**
     * Base request.
     */
    private final transient Request base;

    /**
     * Public ctor.
     *
     * @param url The resource to work with
     */
    public ApacheRequest(final URL url) {
        this(url.toString());
    }

    /**
     * Public ctor.
     *
     * @param uri The resource to work with
     */
    public ApacheRequest(final URI uri) {
        this(uri.toString());
    }

    /**
     * Public ctor.
     *
     * @param uri The resource to work with
     */
    public ApacheRequest(final String uri) {
        this.base = new BaseRequest(ApacheRequest.WIRE, uri);
    }

    @Override
    public Optional<SSLContext> sslContext() {
        return this.base.sslContext();
    }

    @Override
    public Request sslContext(final SSLContext context) {
        return this.base.sslContext(context);
    }

    @Override
    public RequestURI uri() {
        return this.base.uri();
    }

    @Override
    public Request header(final String name, final Object value) {
        return this.base.header(name, value);
    }

    @Override
    public Request reset(final String name) {
        return this.base.reset(name);
    }

    @Override
    public RequestBody body() {
        return this.base.body();
    }

    @Override
    public RequestBody multipartBody() {
        return this.base.multipartBody();
    }

    @Override
    public Request method(final String method) {
        return this.base.method(method);
    }

    @Override
    public Request timeout(final int connect, final int read) {
        return this.base.timeout(connect, read);
    }

    @Override
    public Response fetch() throws IOException {
        return this.base.fetch();
    }

    @Override
    public Response fetch(final InputStream stream) throws IOException {
        return this.base.fetch(stream);
    }

    @Override
    public <T extends Wire> Request through(final Class<T> type,
        final Object... args) {
        return this.base.through(type, args);
    }

    @Override
    public Request through(final Wire wire) {
        return this.base.through(wire);
    }
}

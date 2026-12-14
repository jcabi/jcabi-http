/*
 * SPDX-FileCopyrightText: Copyright (c) 2011-2026 Yegor Bugayenko
 * SPDX-License-Identifier: MIT
 */
package com.jcabi.http.request;

import com.jcabi.http.Request;
import com.jcabi.http.Wire;
import com.jcabi.http.mock.MkAnswer;
import com.jcabi.http.mock.MkContainer;
import com.jcabi.http.mock.MkGrizzlyContainer;
import com.jcabi.http.wire.AutoRedirectingWire;
import com.jcabi.immutable.ArrayMap;
import jakarta.json.Json;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import java.io.IOException;
import javax.net.ssl.SSLContext;
import org.hamcrest.MatcherAssert;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mockito;

/**
 * Test case for {@link BaseRequest}.
 *
 * @since 1.0
 */
final class BaseRequestTest {

    /**
     * Property name of Exception.
     */
    private static final String MESSAGE = "message";

    /**
     * Derived requests retain their SSL context.
     *
     * @throws Exception If something goes wrong
     */
    @Test
    void preservesSslContext() throws Exception {
        final SSLContext context = SSLContext.getDefault();
        final Wire wire = Mockito.mock(Wire.class);
        final Request request = new BaseRequest(wire, "https://localhost/");
        Assertions.assertAll(
            () -> MatcherAssert.assertThat(
                "No SSL context is configured by default",
                request.sslContext().isPresent(),
                Matchers.is(false)
            ),
            () -> MatcherAssert.assertThat(
                "All request transformations must retain the SSL context",
                request.sslContext(context)
                    .header("X-Test", "value").reset("X-Test")
                    .method(Request.POST).timeout(100, 200)
                    .uri().path("test").back()
                    .body().set("body").back()
                    .through(wire).sslContext().orElseThrow(),
                Matchers.sameInstance(context)
            ),
            () -> MatcherAssert.assertThat(
                "Configuring SSL must leave the original request unchanged",
                request.sslContext().isPresent(),
                Matchers.is(false)
            )
        );
    }

    /**
     * BaseRequest can build the right destination URI.
     */
    @Test
    void buildsDestinationUri() {
        MatcherAssert.assertThat(
            "should has the right destination URI",
            new BaseRequest(Mockito.mock(Wire.class), "http://localhost:88/t/f")
                .uri().path("/bar").queryParam("u1", "€")
                .queryParams(new ArrayMap<String, String>().with("u2", ""))
                .userInfo("hey:€").back().uri().get(),
            Matchers.hasToString(
                "http://hey:%E2%82%AC@localhost:88/t/f/bar?u1=%E2%82%AC&u2="
            )
        );
    }

    /**
     * BaseRequest can set body to JSON.
     */
    @Test
    void printsJsonInBody() {
        MatcherAssert.assertThat(
            "should equals to '{\"foo\":\"test 1\"}'",
            new BaseRequest(
                Mockito.mock(Wire.class), "http://localhost:88/x"
            ).body().set(
                Json.createObjectBuilder().add("foo", "test 1").build()
            ).get(),
            Matchers.equalTo("{\"foo\":\"test 1\"}")
        );
    }

    /**
     * BaseRequest can include the port number.
     */
    @Test
    void includesPort() {
        MatcherAssert.assertThat(
            "should has 'http://localhost:8080/'",
            new BaseRequest(Mockito.mock(Wire.class), "http://localhost")
                .uri().port(8080).back().uri().get(),
            Matchers.hasToString("http://localhost:8080/")
        );
    }

    /**
     * FakeRequest can identify itself uniquely.
     */
    @Test
    void identifiesUniquely() {
        final Wire wire = Mockito.mock(Wire.class);
        Assertions.assertAll(
            () -> MatcherAssert.assertThat(
                "should not equals",
                new BaseRequest(wire, "").header("header-1", "value-1"),
                Matchers.not(
                    Matchers.equalTo(
                        new BaseRequest(wire, "").header("header-2", "value-2")
                    )
                )
            ),
            () -> MatcherAssert.assertThat(
                "should equals",
                new BaseRequest(wire, ""),
                Matchers.equalTo(new BaseRequest(wire, ""))
            )
        );
    }

    /**
     * Throws exception when using formParam on multipart-body without
     * content-type defined.
     */
    @Test
    void exceptionWhenMissingContentType() {
        final Wire wire = Mockito.mock(Wire.class);
        MatcherAssert.assertThat(
            "should be error when multipart-body without content-type",
            BaseRequestTest.thrown(
                IllegalStateException.class,
                () -> new BaseRequest(wire, "")
                    .multipartBody()
                    .formParam("a", "value")
                    .back()
            ),
            Matchers.hasProperty(
                BaseRequestTest.MESSAGE,
                Matchers.is(BaseRequestTest.boundaryErrorMesg())
            )
        );
    }

    /**
     * Throws exception when using formParam on multipartbody without boundary
     * provided in content-type defined.
     */
    @Test
    void exceptionWhenMissingBoundary() {
        final Wire wire = Mockito.mock(Wire.class);
        MatcherAssert.assertThat(
            "should be error when multipart-body without content-type",
            BaseRequestTest.thrown(
                IllegalStateException.class,
                () -> new BaseRequest(wire, "").header(
                    HttpHeaders.CONTENT_TYPE,
                    MediaType.MULTIPART_FORM_DATA
                )
                .multipartBody().formParam("b", "val").back()
            ),
            Matchers.hasProperty(
                BaseRequestTest.MESSAGE,
                Matchers.is(BaseRequestTest.boundaryErrorMesg())
            )
        );
    }

    @Test
    void sendsCorrectFormParameters() throws IOException {
        final MkContainer srv = new MkGrizzlyContainer()
            .next(new MkAnswer.Simple("OK")).start();
        new JdkRequest(srv.home())
            .body()
            .formParam("foo1", "bar1")
            .back()
            .body()
            .formParam("foo2", "bar2")
            .back()
            .body()
            .formParam("foo3", "bar3")
            .formParam("foo4", "bar4")
            .back()
            .method(Request.POST)
            .fetch();
        MatcherAssert.assertThat(
            "should be match to 'foo1=bar1&foo2=bar2&foo3=bar3&foo4=bar4'",
            srv.take().body(),
            Matchers.is("foo1=bar1&foo2=bar2&foo3=bar3&foo4=bar4")
        );
    }

    /**
     * Wire constructors with primitive arguments still match boxed values.
     *
     * @throws IOException If the fake request fails
     */
    @Test
    void decoratesWireWithPrimitiveArgument() throws IOException {
        MatcherAssert.assertThat(
            "A primitive constructor argument must accept its boxed value",
            new FakeRequest().withBody("wrapped")
                .through(AutoRedirectingWire.class, 2).fetch().body(),
            Matchers.is("wrapped")
        );
    }

    private static Throwable thrown(final Class<? extends Throwable> type,
        final Executable exec) {
        return Assertions.assertThrows(type, exec);
    }

    private static String boundaryErrorMesg() {
        return "Content-Type: multipart/form-data requires boundary";
    }
}

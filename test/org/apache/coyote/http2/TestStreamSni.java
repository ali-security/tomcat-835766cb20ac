/*
 *  Licensed to the Apache Software Foundation (ASF) under one or more
 *  contributor license agreements.  See the NOTICE file distributed with
 *  this work for additional information regarding copyright ownership.
 *  The ASF licenses this file to You under the Apache License, Version 2.0
 *  (the "License"); you may not use this file except in compliance with
 *  the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package org.apache.coyote.http2;

import org.junit.Assert;
import org.junit.Test;

import org.apache.tomcat.util.net.NioChannel;
import org.apache.tomcat.util.net.NioEndpoint;
import org.apache.tomcat.util.net.SSLHostConfig;

/**
 * Tests that the HTTP/2 <code>:authority</code> pseudo header is matched with
 * the SNI host name used for the TLS handshake.
 *
 * <p>
 * Without that matching a client can complete the TLS handshake against the
 * <code>SSLHostConfig</code> of one virtual host - for example one that does
 * not request a client certificate - and then send HTTP/2 requests for a
 * different virtual host that is protected by a <code>SSLHostConfig</code>
 * that does require one.
 */
public class TestStreamSni {

    private static Http2UpgradeHandler createHandler(String sniHostName, boolean sslEnabled,
            boolean strictSni) {
        NioEndpoint endpoint = new NioEndpoint();
        endpoint.setSSLEnabled(sslEnabled);
        // A default configuration is always present when SSL is in use
        addSslHostConfig(endpoint, endpoint.getDefaultSSLHostConfigName());
        addSslHostConfig(endpoint, "localhost");
        addSslHostConfig(endpoint, "foobar");
        if (!strictSni) {
            Assert.assertTrue(endpoint.setProperty("strictSni", "false"));
        }

        NioEndpoint.NioSocketWrapper socketWrapper =
                new NioEndpoint.NioSocketWrapper(new NioChannel(null, null), endpoint);
        // The SNI host name the client sent in the TLS handshake
        socketWrapper.setSniHostName(sniHostName);

        Http2UpgradeHandler handler = new Http2UpgradeHandler(null, null);
        handler.setSocketWrapper(socketWrapper);
        return handler;
    }


    private static void addSslHostConfig(NioEndpoint endpoint, String hostName) {
        SSLHostConfig sslHostConfig = new SSLHostConfig();
        sslHostConfig.setHostName(hostName);
        endpoint.addSslHostConfig(sslHostConfig);
    }


    private static Stream startRequest(Http2UpgradeHandler handler) throws Exception {
        Stream stream = new Stream(Integer.valueOf(1), handler);
        stream.receivedStartOfHeaders(true);
        stream.emitHeader(":method", "GET");
        stream.emitHeader(":scheme", "https");
        stream.emitHeader(":path", "/");
        return stream;
    }


    private static void assertRejected(Stream stream, String message) {
        try {
            stream.validateHeaders();
            stream.receivedEndOfHeaders();
            Assert.fail(message);
        } catch (StreamException expected) {
            // Expected - the stream is reset
        }
    }


    @Test
    public void testSniHostNameExposedByHandler() {
        Http2UpgradeHandler handler = createHandler("localhost", true, true);
        Assert.assertEquals("localhost", handler.getSniHostName());
    }


    /**
     * The vulnerability. The TLS handshake selects the SSLHostConfig for
     * [localhost] but the request then claims to be for the virtual host
     * [foobar] which has a different - potentially more strictly protected -
     * SSLHostConfig. This has to be rejected.
     */
    @Test
    public void testAuthorityDoesNotMatchSniIsRejected() throws Exception {
        Stream stream = startRequest(createHandler("localhost", true, true));
        stream.emitHeader(":authority", "foobar");
        assertRejected(stream, "The :authority [foobar] must not be accepted with the SNI host name [localhost]");
    }


    @Test
    public void testAuthorityWithPortDoesNotMatchSniIsRejected() throws Exception {
        Stream stream = startRequest(createHandler("localhost", true, true));
        stream.emitHeader(":authority", "foobar:8443");
        assertRejected(stream, "The :authority [foobar:8443] must not be accepted with the SNI host name [localhost]");
    }


    /**
     * The same bypass, but attempted without sending SNI at all so that the
     * connection uses the default SSLHostConfig.
     */
    @Test
    public void testNoSniAndAuthorityIsNotTheDefaultConfigIsRejected() throws Exception {
        Stream stream = startRequest(createHandler(null, true, true));
        stream.emitHeader(":authority", "foobar");
        assertRejected(stream, "The :authority [foobar] must not be accepted without SNI");
    }


    /**
     * Host names are not case sensitive so an upper case :authority still
     * selects the non default SSLHostConfig for [foobar].
     */
    @Test
    public void testNoSniAndUpperCaseAuthorityIsNotTheDefaultConfigIsRejected() throws Exception {
        Stream stream = startRequest(createHandler(null, true, true));
        stream.emitHeader(":authority", "FooBar");
        assertRejected(stream, "The :authority [FooBar] must not be accepted without SNI");
    }


    /**
     * The absolute host name [foobar.] still selects the non default
     * SSLHostConfig for [foobar].
     */
    @Test
    public void testNoSniAndAuthorityTrailingDotIsNotTheDefaultConfigIsRejected() throws Exception {
        Stream stream = startRequest(createHandler(null, true, true));
        stream.emitHeader(":authority", "foobar.");
        assertRejected(stream, "The :authority [foobar.] must not be accepted without SNI");
    }


    /**
     * Omitting :authority means the request is processed for the default
     * host. That has to match SNI as well.
     */
    @Test
    public void testNoAuthorityAndSniIsNotTheDefaultConfigIsRejected() throws Exception {
        Stream stream = startRequest(createHandler("foobar", true, true));
        // A host header does not set the server name for HTTP/2 here
        stream.emitHeader("host", "foobar");
        assertRejected(stream, "A request without :authority must not be accepted with the SNI host name [foobar]");
    }


    @Test
    public void testNoAuthorityAndNoSniIsAllowed() throws Exception {
        Stream stream = startRequest(createHandler(null, true, true));
        stream.emitHeader("host", "localhost");
        stream.validateHeaders();
        Assert.assertTrue(stream.receivedEndOfHeaders());
    }


    @Test
    public void testNoAuthorityAndNoHostIsRejected() throws Exception {
        Stream stream = startRequest(createHandler(null, true, true));
        assertRejected(stream, "A request without :authority and host must not be accepted");
    }


    @Test
    public void testAuthorityMatchesSniIsAllowed() throws Exception {
        Stream stream = startRequest(createHandler("localhost", true, true));
        stream.emitHeader(":authority", "localhost:8443");
        stream.validateHeaders();
        Assert.assertTrue(stream.receivedEndOfHeaders());
        Assert.assertEquals("localhost", stream.getCoyoteRequest().serverName().toString());
        Assert.assertEquals(8443, stream.getCoyoteRequest().getServerPort());

        // Host names are not case sensitive
        stream = startRequest(createHandler("localhost", true, true));
        stream.emitHeader(":authority", "LocalHost");
        stream.validateHeaders();
        Assert.assertTrue(stream.receivedEndOfHeaders());
        Assert.assertEquals("LocalHost", stream.getCoyoteRequest().serverName().toString());
    }


    @Test
    public void testSameSslHostConfigIsAllowed() throws Exception {
        // Neither name has a dedicated configuration so both use the default
        Stream stream = startRequest(createHandler("unknown1", true, true));
        stream.emitHeader(":authority", "unknown2");
        stream.validateHeaders();
        Assert.assertTrue(stream.receivedEndOfHeaders());
        Assert.assertEquals("unknown2", stream.getCoyoteRequest().serverName().toString());
    }


    @Test
    public void testStrictSniDisabled() throws Exception {
        // The check is opt-out for users that relied on the old behaviour
        Stream stream = startRequest(createHandler("localhost", true, false));
        stream.emitHeader(":authority", "foobar");
        stream.validateHeaders();
        Assert.assertTrue(stream.receivedEndOfHeaders());
        Assert.assertEquals("foobar", stream.getCoyoteRequest().serverName().toString());
    }


    @Test
    public void testNotSslEnabled() throws Exception {
        // Nothing to check on a plain text (h2c) connection
        Stream stream = startRequest(createHandler(null, false, true));
        stream.emitHeader(":authority", "foobar");
        stream.validateHeaders();
        Assert.assertTrue(stream.receivedEndOfHeaders());
        Assert.assertEquals("foobar", stream.getCoyoteRequest().serverName().toString());
    }
}

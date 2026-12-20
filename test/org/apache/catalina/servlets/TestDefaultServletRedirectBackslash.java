/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.catalina.servlets;

import java.io.File;

import org.junit.Assert;
import org.junit.Test;

import org.apache.catalina.startup.SimpleHttpClient;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.startup.TomcatBaseTest;

public class TestDefaultServletRedirectBackslash extends TomcatBaseTest {

    @Test
    public void testRedirectDoubleSlashNotProtocolRelative() throws Exception {
        doTestRedirect("//jsp");
    }


    @Test
    public void testRedirectTripleSlashNotProtocolRelative() throws Exception {
        doTestRedirect("///jsp");
    }


    private void doTestRedirect(String uri) throws Exception {
        Tomcat tomcat = getTomcatInstance();

        // The default web.xml maps the DefaultServlet to "/"
        File appDir = new File("test/webapp");
        tomcat.addWebapp(null, "", appDir.getAbsolutePath());

        tomcat.start();

        // Raw request so the leading slashes reach the server unmodified
        RedirectClient client = new RedirectClient(getPort());
        String request = "GET " + uri + " HTTP/1.1" + SimpleHttpClient.CRLF + "Host: localhost:" + getPort() +
                SimpleHttpClient.CRLF + "Connection: close" + SimpleHttpClient.CRLF + SimpleHttpClient.CRLF;
        client.setRequest(new String[] { request });
        client.connect();
        client.processRequest(false);

        Assert.assertEquals("302", client.getResponseLine().split(" ")[1]);
        Assert.assertTrue(client.getResponseHeaders().toString(),
                client.getResponseHeaders().contains("Location: /jsp/"));
    }


    private static class RedirectClient extends SimpleHttpClient {

        RedirectClient(int port) {
            setPort(port);
        }

        @Override
        public boolean isResponseBodyOK() {
            return true;
        }
    }
}

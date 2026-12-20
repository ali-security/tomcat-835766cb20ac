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
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import javax.servlet.http.HttpServletResponse;

import org.junit.Assert;
import org.junit.Assume;
import org.junit.Test;

import org.apache.catalina.Context;
import org.apache.catalina.Wrapper;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.startup.TomcatBaseTest;
import org.apache.tomcat.util.buf.ByteChunk;

/*
 * The CGI scripts used by these tests are "executed" with cat so that no
 * script interpreter is required. cat writes the script content, which is a
 * valid CGI response, to stdout.
 */
public class TestCGIServlet extends TomcatBaseTest {

    private static final String CGI_SCRIPT_CONTENT = "Content-Type: text/plain\r\n\r\nCGI-OK";

    private static final boolean IS_WINDOWS =
            System.getProperty("os.name").toLowerCase(Locale.ENGLISH).startsWith("windows");

    private static final String CGI_MARKER = "CGI-ARGS-OK";

    private static final String ARGS_SCRIPT_FILE = "args.sh";

    private static final String ARGS_SCRIPT =
            "#!/bin/sh" + "\n" +
            "echo \"Content-Type: text/plain\"" + "\n" +
            "echo \"\"" + "\n" +
            "echo \"" + CGI_MARKER + "\"" + "\n" +
            "echo \"ARGC=[$#]\"" + "\n" +
            "echo \"ARG1=[$1]\"" + "\n" +
            "echo \"ARG2=[$2]\"" + "\n";

    /* The default cmdLineArgumentsDecoded pattern on Windows. */
    private static final String WINDOWS_DEFAULT_DECODED_PATTERN = "[a-zA-Z0-9\\Q-_.\\/:\\E]+";


    @Test
    public void testScriptFound() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        File appDir = createApp();
        File script = new File(appDir, "WEB-INF/cgi/test.cgi");
        writeScript(script);

        ByteChunk res = new ByteChunk();
        int rc = doRequest(appDir, "/cgi-bin/test.cgi", res);

        Assert.assertEquals(HttpServletResponse.SC_OK, rc);
        Assert.assertEquals("CGI-OK", res.toString());
    }


    /*
     * With a cgiPathPrefix, the script must be found when the request has
     * extra path info after the script name.
     */
    @Test
    public void testCgiPathPrefixScriptFound() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        File appDir = createApp();
        File script = new File(appDir, "WEB-INF/cgi/test.cgi");
        writeScript(script);

        ByteChunk res = new ByteChunk();
        int rc = doRequest(appDir, "/cgi-bin/test.cgi/extra/path/info", res);

        Assert.assertEquals(HttpServletResponse.SC_OK, rc);
        Assert.assertEquals("CGI-OK", res.toString());
    }


    /*
     * The CGI script must only be found if the case of the request matches the
     * case of the script. On case insensitive file systems, a case variant must
     * not be used to bypass security constraints configured for the script.
     */
    @Test
    public void testScriptCaseVariantNotFound() throws Exception {
        File appDir = createApp();
        File script = new File(appDir, "WEB-INF/cgi/test.cgi");
        writeScript(script);

        ByteChunk res = new ByteChunk();
        int rc = doRequest(appDir, "/cgi-bin/TEST.CGI", res);

        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);
    }


    /*
     * The CGI script must be located via the web application's resources so
     * the resource checks (case sensitivity, canonical path and linking
     * restrictions) are applied. Since allowLinking is false by default, a
     * script that is a symbolic link must not be found.
     */
    @Test
    public void testScriptSymlinkNotFound() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        File appDir = createApp();

        File outsideDir = new File(getTemporaryDirectory(), "cgi-outside");
        Assert.assertTrue(outsideDir.mkdirs() || outsideDir.isDirectory());
        addDeleteOnTearDown(outsideDir);
        File outsideScript = new File(outsideDir, "outside.cgi");
        writeScript(outsideScript);

        File link = new File(appDir, "WEB-INF/cgi/link.cgi");
        try {
            Files.createSymbolicLink(link.toPath(), outsideScript.toPath());
        } catch (IOException | UnsupportedOperationException e) {
            Assume.assumeNoException(e);
        }

        ByteChunk res = new ByteChunk();
        int rc = doRequest(appDir, "/cgi-bin/link.cgi", res);

        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);
    }


    /*
     * Simulates a case insensitive file system on a case sensitive one: the
     * upper case name is a link to the lower case script, so the file system
     * resolves the case variant to the real script just as a case insensitive
     * file system would. The script must not be executed via the case variant
     * since that would bypass security constraints configured for the script.
     */
    @Test
    public void testScriptCaseVariantViaLinkNotFound() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        File appDir = createApp();
        File script = new File(appDir, "WEB-INF/cgi/test.cgi");
        writeScript(script);

        File link = new File(appDir, "WEB-INF/cgi/TEST.CGI");
        try {
            Files.createSymbolicLink(link.toPath(), script.toPath());
        } catch (IOException | UnsupportedOperationException e) {
            Assume.assumeNoException(e);
        }

        ByteChunk res = new ByteChunk();
        int rc = doRequest(appDir, "/cgi-bin/TEST.CGI", res);

        Assert.assertEquals(HttpServletResponse.SC_NOT_FOUND, rc);
        Assert.assertFalse(res.toString().contains("CGI-OK"));
    }


    /*
     * Without a cgiPathPrefix, the search path starts at the web application
     * root and, for extension mappings, the servlet path is searched.
     */
    @Test
    public void testScriptFoundExtensionMappingNoPrefix() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        File appDir = createApp();
        File script = new File(appDir, "test.cgi");
        writeScript(script);

        ByteChunk res = new ByteChunk();
        int rc = doRequest(appDir, null, "*.cgi", "/test.cgi", res);

        Assert.assertEquals(HttpServletResponse.SC_OK, rc);
        Assert.assertEquals("CGI-OK", res.toString());
    }


    /*
     * CVE-2019-0232. Command line arguments generated from the query string
     * must not be passed to the CGI script unless explicitly enabled.
     */
    @Test
    public void testCmdLineArgumentsDisabledByDefault() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        ByteChunk res = new ByteChunk();
        int rc = doArgsRequest(null, "?foo+bar", res);

        String body = res.toString();
        Assert.assertEquals(body, HttpServletResponse.SC_OK, rc);
        Assert.assertTrue(body, body.contains(CGI_MARKER));
        Assert.assertTrue(body, body.contains("ARGC=[0]"));
    }


    /*
     * When enabled, valid command line arguments are passed to the CGI script.
     */
    @Test
    public void testCmdLineArgumentsEnabled() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        Map<String,String> initParameters = new HashMap<>();
        initParameters.put("enableCmdLineArguments", "true");

        ByteChunk res = new ByteChunk();
        int rc = doArgsRequest(initParameters, "?foo+bar", res);

        String body = res.toString();
        Assert.assertEquals(body, HttpServletResponse.SC_OK, rc);
        Assert.assertTrue(body, body.contains(CGI_MARKER));
        Assert.assertTrue(body, body.contains("ARGC=[2]"));
        Assert.assertTrue(body, body.contains("ARG1=[foo]"));
        Assert.assertTrue(body, body.contains("ARG2=[bar]"));
    }


    /*
     * CVE-2019-0232. A decoded command line argument that contains characters
     * that may be used to inject commands when Java passes the arguments to the
     * OS (Windows is the known problem case and the Windows default pattern is
     * used here) must cause the request to be rejected and the CGI script must
     * not be executed.
     */
    @Test
    public void testCmdLineArgumentDecodedInjectionRejected() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        // &dir and "&dir in encoded form
        doTestCmdLineArgumentDecodedRejected("%26dir");
        tearDown();
        setUp();
        doTestCmdLineArgumentDecodedRejected("foo+%22%26dir");
        tearDown();
        setUp();
        doTestCmdLineArgumentDecodedRejected("%7Cdir");
        tearDown();
        setUp();
        doTestCmdLineArgumentDecodedRejected("%3Cfoo");
    }


    private void doTestCmdLineArgumentDecodedRejected(String queryString) throws Exception {
        Map<String,String> initParameters = new HashMap<>();
        initParameters.put("enableCmdLineArguments", "true");
        initParameters.put("cmdLineArgumentsDecoded", WINDOWS_DEFAULT_DECODED_PATTERN);

        ByteChunk res = new ByteChunk();
        int rc = doArgsRequest(initParameters, "?" + queryString, res);

        String body = res.toString();
        Assert.assertEquals("Query string [" + queryString + "] Response body [" + body + "]",
                HttpServletResponse.SC_NOT_FOUND, rc);
        Assert.assertFalse(body, body.contains(CGI_MARKER));
    }


    /*
     * Arguments that match the restrictive decoded pattern are still passed.
     */
    @Test
    public void testCmdLineArgumentDecodedAllowed() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        Map<String,String> initParameters = new HashMap<>();
        initParameters.put("enableCmdLineArguments", "true");
        initParameters.put("cmdLineArgumentsDecoded", WINDOWS_DEFAULT_DECODED_PATTERN);

        ByteChunk res = new ByteChunk();
        int rc = doArgsRequest(initParameters, "?foo.txt+a%2Fb", res);

        String body = res.toString();
        Assert.assertEquals(body, HttpServletResponse.SC_OK, rc);
        Assert.assertTrue(body, body.contains(CGI_MARKER));
        Assert.assertTrue(body, body.contains("ARGC=[2]"));
        Assert.assertTrue(body, body.contains("ARG1=[foo.txt]"));
        Assert.assertTrue(body, body.contains("ARG2=[a/b]"));
    }


    /*
     * An encoded command line argument that does not match the configured
     * cmdLineArgumentsEncoded pattern must cause the request to be rejected.
     */
    @Test
    public void testCmdLineArgumentEncodedRejected() throws Exception {
        Assume.assumeFalse(IS_WINDOWS);

        Map<String,String> initParameters = new HashMap<>();
        initParameters.put("enableCmdLineArguments", "true");
        initParameters.put("cmdLineArgumentsEncoded", "[a-zA-Z0-9]+");

        ByteChunk res = new ByteChunk();
        int rc = doArgsRequest(initParameters, "?foo+%22bar", res);

        String body = res.toString();
        Assert.assertEquals(body, HttpServletResponse.SC_NOT_FOUND, rc);
        Assert.assertFalse(body, body.contains(CGI_MARKER));
    }


    private int doArgsRequest(Map<String,String> initParameters, String query,
            ByteChunk res) throws Exception {
        File appDir = createApp();
        File script = new File(appDir, "WEB-INF/cgi/" + ARGS_SCRIPT_FILE);
        Files.write(script.toPath(), ARGS_SCRIPT.getBytes(StandardCharsets.ISO_8859_1));
        Assert.assertTrue(script.isFile());

        return doRequest(appDir, "WEB-INF/cgi", "/cgi-bin/*", "/bin/sh", initParameters,
                "/cgi-bin/" + ARGS_SCRIPT_FILE + query, res);
    }


    private File createApp() {
        File appDir = new File(getTemporaryDirectory(), "cgi-app");
        File cgiDir = new File(appDir, "WEB-INF/cgi");
        Assert.assertTrue(cgiDir.mkdirs() || cgiDir.isDirectory());
        addDeleteOnTearDown(appDir);
        return appDir;
    }


    private void writeScript(File script) throws IOException {
        Files.write(script.toPath(), CGI_SCRIPT_CONTENT.getBytes(StandardCharsets.ISO_8859_1));
    }


    private int doRequest(File appDir, String uri, ByteChunk res) throws Exception {
        return doRequest(appDir, "WEB-INF/cgi", "/cgi-bin/*", uri, res);
    }


    private int doRequest(File appDir, String cgiPathPrefix, String mapping, String uri,
            ByteChunk res) throws Exception {
        return doRequest(appDir, cgiPathPrefix, mapping, "cat", null, uri, res);
    }


    private int doRequest(File appDir, String cgiPathPrefix, String mapping, String executable,
            Map<String,String> initParameters, String uri, ByteChunk res) throws Exception {
        Tomcat tomcat = getTomcatInstance();
        Context ctx = tomcat.addContext("", appDir.getAbsolutePath());

        Wrapper w = Tomcat.addServlet(ctx, "cgi", new CGIServlet());
        if (cgiPathPrefix != null) {
            w.addInitParameter("cgiPathPrefix", cgiPathPrefix);
        }
        w.addInitParameter("executable", executable);
        if (initParameters != null) {
            for (Map.Entry<String,String> entry : initParameters.entrySet()) {
                w.addInitParameter(entry.getKey(), entry.getValue());
            }
        }
        ctx.addServletMappingDecoded(mapping, "cgi");

        tomcat.start();

        return getUrl("http://localhost:" + getPort() + uri, res, null);
    }
}

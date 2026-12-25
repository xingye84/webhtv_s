package com.fongmi.android.tv.server.process;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.net.Uri;

import com.fongmi.android.tv.utils.UrlUtil;
import com.github.catvod.utils.Path;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;

import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoHTTPD.IHTTPSession;
import fi.iki.elonen.NanoHTTPD.Response;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
public class LocalFileServerStatusTest {
    private File workspace;
    private File root;
    private Local local;

    @Before public void setUp() throws Exception {
        workspace = Files.createTempDirectory("local-file-server").toFile();
        root = Files.createDirectory(new File(workspace, "shared").toPath()).toFile();
        Path.setRootOverride(root);
        local = new Local();
    }

    @After public void tearDown() {
        Path.setRootOverride(null);
        deleteRecursively(workspace);
    }

    @Test public void missingSourceReturnsNotFound() throws Exception {
        try (Response response = local.doResponse(session(), "/file/missing.m3u8", Map.of())) {
            assertEquals(Response.Status.NOT_FOUND, response.getStatus());
            assertEquals("File not found", new String(response.getData().readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    @Test public void privateSitePageIsServedOnlyToLoopback() throws Exception {
        File page = new File(workspace, "files/CustomCsp/site/index.html");
        Files.createDirectories(page.toPath().getParent());
        String html = "<h1>WebHome</h1>";
        Files.writeString(page.toPath(), html);
        String route = Uri.parse(UrlUtil.convert("file://" + page.getAbsolutePath())).getPath();

        try (Response response = local.doResponse(session(Map.of(), Map.of(), "127.0.0.1"), route, Map.of())) {
            assertEquals(Response.Status.OK, response.getStatus());
            assertEquals(html, new String(response.getData().readAllBytes(), StandardCharsets.UTF_8));
        }
        try (Response response = local.doResponse(session(Map.of(), Map.of(), "192.168.1.2"), route, Map.of())) {
            var status = response.getStatus();
            assertTrue("Remote request returned " + status,
                    status == Response.Status.NOT_FOUND || status == Response.Status.FORBIDDEN);
        }
    }

    @Test public void existingFileRetainsRangeBytesAndHeaders() throws Exception {
        File file = new File(root, "clip.mp4");
        Files.write(file.toPath(), new byte[]{1, 2, 3, 4});
        String etag;
        try (Response response = local.doResponse(session(Map.of("range", "bytes=1-2")), "/file/clip.mp4", Map.of())) {
            assertEquals(Response.Status.PARTIAL_CONTENT, response.getStatus());
            assertEquals("bytes 1-2/4", response.getHeader("Content-Range"));
            assertEquals("bytes", response.getHeader("Accept-Ranges"));
            assertEquals("2", response.getHeader("Content-Length"));
            etag = response.getHeader("ETag");
            assertArrayEquals(new byte[]{2, 3}, wireBody(response));
        }
        try (Response cached = local.doResponse(session(Map.of("if-none-match", etag)), "/file/clip.mp4", Map.of())) {
            assertEquals(Response.Status.NOT_MODIFIED, cached.getStatus());
        }
        try (Response download = local.doResponse(session(Map.of(), Map.of("download", "1")), "/file/clip.mp4", Map.of())) {
            assertEquals("attachment; filename=\"clip.mp4\"; filename*=UTF-8''clip.mp4", download.getHeader("Content-Disposition"));
        }
    }

    @Test public void directoryStillReturnsListing() throws Exception {
        new File(root, "folder").mkdirs();
        try (Response response = local.doResponse(session(), "/file/folder", Map.of())) {
            assertEquals(Response.Status.OK, response.getStatus());
            assertTrue(response.getMimeType().contains("text/plain"));
        }
    }

    private static byte[] wireBody(Response response) throws Exception {
        response.setRequestMethod(NanoHTTPD.Method.GET);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Method send = Response.class.getDeclaredMethod("send", OutputStream.class);
        send.setAccessible(true);
        send.invoke(response, output);
        int separator = output.toString(StandardCharsets.ISO_8859_1).indexOf("\r\n\r\n");
        assertTrue("Missing HTTP header terminator", separator >= 0);
        return Arrays.copyOfRange(output.toByteArray(), separator + 4, output.size());
    }

    private IHTTPSession session() { return session(Map.of(), Map.of()); }

    private IHTTPSession session(Map<String, String> headers) { return session(headers, Map.of()); }

    private IHTTPSession session(Map<String, String> headers, Map<String, String> params) {
        return session(headers, params, null);
    }

    private IHTTPSession session(Map<String, String> headers, Map<String, String> params, String remoteIp) {
        InvocationHandler handler = (proxy, method, args) -> switch (method.getName()) {
            case "getHeaders" -> headers;
            case "getParms" -> params;
            case "getRemoteIpAddress" -> remoteIp;
            default -> null;
        };
        return (IHTTPSession) java.lang.reflect.Proxy.newProxyInstance(IHTTPSession.class.getClassLoader(), new Class<?>[]{IHTTPSession.class}, handler);
    }

    private void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteRecursively(child);
        file.delete();
    }
}

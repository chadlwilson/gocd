/*
 * Copyright Thoughtworks, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.thoughtworks.go.server.web;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.servlet.ServletContext;
import javax.servlet.http.HttpServletResponse;
import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

import static com.thoughtworks.go.server.controller.actions.TextAction.CONTENT_TYPE;
import static com.thoughtworks.go.util.TempDirUtils.newFile;
import static java.nio.charset.StandardCharsets.UTF_16;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

public class FileViewTest {
    @TempDir
    Path tempDir;

    private MockHttpServletResponse mockResponse;

    private MockHttpServletRequest mockRequest;

    private FileView view;

    private ServletContext mockServletContext;
    private final ArtifactIsolation artifactIsolation = mock(ArtifactIsolation.class);
    private File file;

    @BeforeEach
    public void setUp() throws Exception {
        mockRequest = new MockHttpServletRequest();
        mockResponse = new MockHttpServletResponse();
        mockServletContext = mock(ServletContext.class);
        view = new FileView(artifactIsolation);
        view.setServletContext(mockServletContext);
        when(artifactIsolation.isolate(any(), any(), any(), any())).thenReturn(ArtifactIsolation.Result.SEND_UNCHANGED);
        file = newFile(tempDir.resolve("file.txt"));
        Files.writeString(file.toPath(), "hello", UTF_8);
    }

    @Test
    public void testShouldNotTruncateTheContentLengthHeaderIfTheLengthIsGreaterThan2G() {
        File fourGBfile = mock(File.class);
        long fourGB = 4658798592L;
        when(fourGBfile.length()).thenReturn(fourGB);

        HttpServletResponse responseMock = mock(HttpServletResponse.class);
        view.setContentLength(fourGBfile, responseMock);

        verify(responseMock).addHeader("Content-Length", "4658798592");
        verifyNoMoreInteractions(responseMock);
    }

    @Test
    public void testShouldOutputTxtFileContentAsTextPlain() throws Exception {
        Map<String, Object> model = new HashMap<>();
        model.put("targetFile", file);
        when(mockServletContext.getMimeType(any())).thenReturn(CONTENT_TYPE);
        view.render(model, mockRequest, mockResponse);
        assertEquals(CONTENT_TYPE, mockResponse.getContentType());
        assertEquals(5, getContentLength(mockResponse));
    }

    @Test
    public void testShouldNotZipIfZipIsNotRequired() throws Exception {
        Map<String, Object> model = new HashMap<>();
        model.put("targetFile", file);

        when(mockServletContext.getMimeType(any())).thenReturn(CONTENT_TYPE);

        view.render(model, mockRequest, mockResponse);

        // Read from the response.  The file should not be zipped
        assertEquals("hello", mockResponse.getContentAsString());
    }

    @Test
    public void testDefaultContentTypeShouldBeTextPlain() {
        assertEquals("application/octet-stream", view.getContentType());
    }

    @Test
    public void testCharacterEncodingSetToUtf8ForConsoleLogfile() throws Exception {
        file = newFile(tempDir.resolve("console.log"));
        Map<String, Object> model = new HashMap<>();
        model.put("targetFile", file);

        when(mockServletContext.getMimeType(any())).thenReturn("text/plain;charset=utf-8");

        view.render(model, mockRequest, mockResponse);
        assertEquals("text/plain;charset=utf-8", mockResponse.getContentType());
        assertEquals("UTF-8", mockResponse.getCharacterEncoding());
    }

    @ParameterizedTest
    @ValueSource(strings = {"<!DOCTYPE html>", "\uFEFF\n<!-- a > b -->\n<!doctype html PUBLIC 'x'>", "<?xml version='1.0'?><!DOCTYPE html>"})
    void shouldAddStorageScriptToIsolatedPagesAfterDoctype(String upToDoctype) throws Exception {
        assertEquals(upToDoctype + new String(IsolatedHtmlPage.STORAGE_SCRIPT, UTF_8) + "<p>héllo</p>", renderIsolated(upToDoctype + "<p>héllo</p>", UTF_8));
    }

    @Test
    void shouldNotChangeIsolatedPagesWithoutRecognisableDoctype() throws Exception {
        assertEquals("<p>héllo</p>", renderIsolated("<p>héllo</p>", UTF_8));
        assertEquals("<!DOCTYPE html><p>héllo</p>", renderIsolated("<!DOCTYPE html><p>héllo</p>", UTF_16));
    }

    private String renderIsolated(String content, Charset charset) throws Exception {
        mockResponse = new MockHttpServletResponse();
        when(mockServletContext.getMimeType(any())).thenReturn("text/html");
        when(artifactIsolation.isolate(any(), any(), any(), any())).thenReturn(ArtifactIsolation.Result.SEND_ISOLATED_PAGE);
        Files.writeString(file.toPath(), content, charset);

        view.render(Map.of("targetFile", file), mockRequest, mockResponse);

        assertEquals(mockResponse.getContentAsByteArray().length, getContentLength(mockResponse));
        return new String(mockResponse.getContentAsByteArray(), charset);
    }

    private long getContentLength(MockHttpServletResponse mockResponse) {
        return Long.parseLong(mockResponse.getHeader("Content-Length"));
    }
}

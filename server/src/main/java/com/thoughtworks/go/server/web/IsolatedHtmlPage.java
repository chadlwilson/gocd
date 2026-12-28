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

import org.springframework.core.io.ClassPathResource;

import javax.servlet.http.HttpServletResponse;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.Locale;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static java.nio.charset.StandardCharsets.US_ASCII;

/**
 * Adds a script to HTML artifacts, so that reports which use browser storage still work when isolated.
 */
class IsolatedHtmlPage {
    static final byte[] STORAGE_SCRIPT = loadScript("isolated-page-storage.js");
    private static final int MAX_DOCTYPE_POSITION = 4096;

    private IsolatedHtmlPage() {
    }

    static void send(File page, HttpServletResponse response) throws IOException {
        try (BufferedInputStream input = new BufferedInputStream(new FileInputStream(page))) {
            input.mark(MAX_DOCTYPE_POSITION);
            int endOfDoctype = endOfDoctype(new String(input.readNBytes(MAX_DOCTYPE_POSITION), ISO_8859_1));
            input.reset();

            OutputStream out = response.getOutputStream();
            if (endOfDoctype > 0) {
                response.setContentLengthLong(page.length() + STORAGE_SCRIPT.length);
                out.write(input.readNBytes(endOfDoctype));
                out.write(STORAGE_SCRIPT);
            } else {
                response.setContentLengthLong(page.length());
            }
            input.transferTo(out);
        }
    }

    private static int endOfDoctype(String startOfPage) {
        int doctype = startOfPage.toLowerCase(Locale.ROOT).indexOf("<!doctype");
        return doctype < 0 ? 0 : startOfPage.indexOf('>', doctype) + 1;
    }

    private static byte[] loadScript(String name) {
        try (InputStream input = new ClassPathResource(name, IsolatedHtmlPage.class).getInputStream()) {
            String script = new String(input.readAllBytes(), US_ASCII);
            return ("<script>" + script + "</script>").getBytes(US_ASCII);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}

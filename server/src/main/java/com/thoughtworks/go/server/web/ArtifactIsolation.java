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

import com.thoughtworks.go.domain.JobIdentifier;
import com.thoughtworks.go.server.newsecurity.filters.ArtifactAccessTokenFilter;
import com.thoughtworks.go.server.newsecurity.utils.SessionUtils;
import com.thoughtworks.go.server.security.ArtifactAccessTokens;
import com.thoughtworks.go.util.SystemEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import javax.servlet.RequestDispatcher;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;

/**
 * Artifacts are not trusted content, so browsers are told to treat them as if from a different site to GoCD. This allows
 * their scripts to run, but without access to GoCD on behalf of the user viewing them.
 */
@Component
public class ArtifactIsolation {
    private static final String SANDBOX = "sandbox allow-scripts allow-forms allow-modals allow-downloads allow-popups allow-popups-to-escape-sandbox allow-top-navigation-by-user-activation";

    private final ArtifactAccessTokens tokens;
    private final SystemEnvironment systemEnvironment;

    @Autowired
    public ArtifactIsolation(ArtifactAccessTokens tokens, SystemEnvironment systemEnvironment) {
        this.tokens = tokens;
        this.systemEnvironment = systemEnvironment;
    }

    public static boolean isBrowserNavigation(HttpServletRequest request) {
        String accept = request.getHeader(HttpHeaders.ACCEPT);
        return HttpMethod.GET.matches(request.getMethod())
            && request.getHeader(HttpHeaders.AUTHORIZATION) == null
            && accept != null && accept.contains(MediaType.TEXT_HTML_VALUE);
    }

    enum Result {
        SEND_UNCHANGED, SEND_ISOLATED_PAGE, REDIRECTED
    }

    Result isolate(HttpServletRequest request, HttpServletResponse response, JobIdentifier job, String mimeType) throws IOException {
        // Browsers refuse to show sandboxed PDFs, and already isolate them within their viewers
        if (SessionUtils.getCurrentUser().isAgent() || mimeType.equals(MediaType.APPLICATION_PDF_VALUE) || !systemEnvironment.get(SystemEnvironment.ARTIFACT_ISOLATION_ENABLED)) {
            return Result.SEND_UNCHANGED;
        }

        response.setHeader("Content-Security-Policy", SANDBOX);
        // Browsers refuse to navigate to sandboxed documents with any other policy
        response.setHeader("Cross-Origin-Opener-Policy", "unsafe-none");

        if (ArtifactAccessTokens.grantFor(request).isPresent()) {
            return mimeType.startsWith(MediaType.TEXT_HTML_VALUE) ? Result.SEND_ISOLATED_PAGE : Result.SEND_UNCHANGED;
        }

        if (canLoadOtherArtifacts(mimeType) && isBrowserNavigation(request)) {
            Optional<String> location = locationWithToken(request, job);
            if (location.isPresent()) {
                response.sendRedirect(location.get());
                return Result.REDIRECTED;
            }
        }
        return Result.SEND_UNCHANGED;
    }

    private Optional<String> locationWithToken(HttpServletRequest request, JobIdentifier job) {
        String uri = (String) request.getAttribute(RequestDispatcher.FORWARD_REQUEST_URI);
        String query = (String) request.getAttribute(RequestDispatcher.FORWARD_QUERY_STRING);
        String filesPath = request.getContextPath() + "/files/";
        if (uri == null || !uri.startsWith(filesPath)) {
            return Optional.empty();
        }

        String artifactPath = uri.substring(filesPath.length()).split("/", 6)[5];
        String token = tokens.issue(SessionUtils.getCurrentUser(), job);
        String path = ArtifactAccessTokenFilter.pathWithToken(request.getContextPath(), token, job, artifactPath);
        return Optional.of(query == null ? path : path + "?" + query);
    }

    private static boolean canLoadOtherArtifacts(String mimeType) {
        String type = mimeType.split(";")[0].trim();
        return type.endsWith("html") || type.endsWith("/xml") || type.endsWith("+xml");
    }
}

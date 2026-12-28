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
import com.thoughtworks.go.server.newsecurity.utils.SessionUtils;
import com.thoughtworks.go.server.security.ArtifactAccessTokens;
import com.thoughtworks.go.server.security.userdetail.GoUserPrincipal;
import com.thoughtworks.go.util.SystemEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.web.util.matcher.AndRequestMatcher;
import org.springframework.security.web.util.matcher.MediaTypeRequestMatcher;
import org.springframework.security.web.util.matcher.NegatedRequestMatcher;
import org.springframework.security.web.util.matcher.RequestHeaderRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.accept.HeaderContentNegotiationStrategy;
import org.springframework.web.util.UriComponentsBuilder;

import javax.servlet.RequestDispatcher;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Set;

/**
 * Artifacts are not trusted content, so browsers are told to treat them as if from a different site to GoCD. This allows
 * their scripts to run, but without access to GoCD on behalf of the user viewing them.
 */
@Component
public class ArtifactIsolation {
    private static final String ISOLATED_PATH = "/isolated/{token}/files/";
    public static final String ISOLATED_PATH_PATTERN = ISOLATED_PATH + "**";

    /**
     * Matches users opening links or frames, as opposed to API clients or scripts, stylesheets etc being loaded by a page.
     */
    public static final RequestMatcher OPENED_IN_BROWSER = new AndRequestMatcher(
        acceptsHtmlExplicitly(),
        new NegatedRequestMatcher(new RequestHeaderRequestMatcher(HttpHeaders.AUTHORIZATION))
    );

    // allow-same-origin must never be added, as it would allow artifacts to act as the user viewing them
    private static final String CONTENT_SECURITY_POLICY_SANDBOX = String.join(" ", List.of(
        "sandbox",
        "allow-scripts", // most reports need scripts to display or filter their content
        "allow-forms", // search and filter controls within reports
        "allow-modals", // alert(), confirm() and print()
        "allow-downloads", // links to other artifacts, and content exported by reports
        "allow-popups", // links which open in a new tab
        "allow-popups-to-escape-sandbox", // so that other sites opened in a new tab work normally
        "allow-top-navigation-by-user-activation" // links which replace the entire page when clicked, e.g. to escape frames
    ));

    private static final List<MediaType> TYPES_WHICH_CAN_LOAD_OTHER_ARTIFACTS = List.of(
        MediaType.TEXT_HTML,
        MediaType.TEXT_XML,
        MediaType.APPLICATION_XML,
        MediaType.valueOf("application/*+xml"),
        MediaType.valueOf("image/svg+xml")
    );

    private final ArtifactAccessTokens tokens;
    private final SystemEnvironment systemEnvironment;

    @Autowired
    public ArtifactIsolation(ArtifactAccessTokens tokens, SystemEnvironment systemEnvironment) {
        this.tokens = tokens;
        this.systemEnvironment = systemEnvironment;
    }

    enum Result {
        SEND_UNCHANGED, SEND_ISOLATED_PAGE, REDIRECTED
    }

    Result isolate(HttpServletRequest request, HttpServletResponse response, JobIdentifier job, MediaType type) throws IOException {
        GoUserPrincipal user = SessionUtils.getCurrentUser();
        if (user.isRestrictedToJobArtifacts()) {
            // Frames within isolated pages are never the same origin as their parent, and frame-ancestors cannot allow only those
            response.setHeader("X-Frame-Options", null);
        }

        // Browsers refuse to show sandboxed PDFs, and already isolate them within their viewers
        if (user.isAgent() || MediaType.APPLICATION_PDF.includes(type) || !systemEnvironment.get(SystemEnvironment.ARTIFACT_ISOLATION_ENABLED)) {
            return Result.SEND_UNCHANGED;
        }

        response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY_SANDBOX);
        // Browsers refuse to navigate to sandboxed documents with any other policy
        response.setHeader("Cross-Origin-Opener-Policy", "unsafe-none");

        if (user.isRestrictedToJobArtifacts()) {
            return MediaType.TEXT_HTML.includes(type) ? Result.SEND_ISOLATED_PAGE : Result.SEND_UNCHANGED;
        }

        if (OPENED_IN_BROWSER.matches(request) && TYPES_WHICH_CAN_LOAD_OTHER_ARTIFACTS.stream().anyMatch(t -> t.includes(type))) {
            response.sendRedirect(isolatedLocation(request, job, tokens.issue(user, job)));
            return Result.REDIRECTED;
        }
        return Result.SEND_UNCHANGED;
    }

    private static String isolatedLocation(HttpServletRequest request, JobIdentifier job, String token) {
        String isolatedPath = UriComponentsBuilder.fromPath(request.getContextPath() + ISOLATED_PATH).buildAndExpand(token).toUriString();
        String query = (String) request.getAttribute(RequestDispatcher.FORWARD_QUERY_STRING);
        return isolatedPath + job.artifactLocatorUrlSafe(request.getParameter("filePath")) + (query == null ? "" : "?" + query);
    }

    private static RequestMatcher acceptsHtmlExplicitly() {
        MediaTypeRequestMatcher matcher = new MediaTypeRequestMatcher(new HeaderContentNegotiationStrategy(), MediaType.TEXT_HTML);
        matcher.setIgnoredMediaTypes(Set.of(MediaType.ALL));
        return matcher;
    }
}

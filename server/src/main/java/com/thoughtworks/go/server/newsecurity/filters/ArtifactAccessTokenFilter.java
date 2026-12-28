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
package com.thoughtworks.go.server.newsecurity.filters;

import com.thoughtworks.go.domain.JobIdentifier;
import com.thoughtworks.go.server.newsecurity.utils.SessionUtils;
import com.thoughtworks.go.server.security.ArtifactAccessTokens;
import com.thoughtworks.go.server.security.ArtifactAccessTokens.Grant;
import com.thoughtworks.go.server.service.UserService;
import com.thoughtworks.go.server.web.ArtifactIsolation;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Authenticates requests for artifacts using a token within the path, so that it is retained by relative links.
 * Never creates or alters sessions, as that would allow a token to be exchanged for the user's full access.
 */
@Component
public class ArtifactAccessTokenFilter extends OncePerRequestFilter {
    public static final String PATH_PATTERN = "/isolated/**";
    private static final Pattern ARTIFACT_PATH = Pattern.compile("/isolated/(?<token>[^/]+)(?<path>/files/.+)");

    private final ArtifactAccessTokens tokens;
    private final UserService userService;

    @Autowired
    public ArtifactAccessTokenFilter(ArtifactAccessTokens tokens, UserService userService) {
        this.tokens = tokens;
        this.userService = userService;
    }

    public static String pathWithToken(String contextPath, String token, JobIdentifier job, String artifactPath) {
        return contextPath + "/isolated/" + token + "/files/" + job.buildLocatorUrlSafe() + "/" + artifactPath;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        // Sandboxed artifacts have an opaque origin, so are not the same origin as their own frames, scripts or data
        response.setHeader("Access-Control-Allow-Origin", "*");
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            response.setHeader("Access-Control-Allow-Headers", "*");
            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
            return;
        }

        if (!HttpMethod.GET.matches(request.getMethod())) {
            response.sendError(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
            return;
        }

        Matcher artifactPath = ARTIFACT_PATH.matcher(request.getRequestURI().substring(request.getContextPath().length()));
        if (!artifactPath.matches()) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND);
            return;
        }

        Optional<Grant> grant = tokens.find(artifactPath.group("token"))
            .filter(g -> userService.findUserByName(g.user().getUsername()).isEnabled());
        if (grant.isEmpty()) {
            handleInvalidToken(request, response, request.getContextPath() + artifactPath.group("path"));
            return;
        }

        response.setHeader("X-Frame-Options", null);

        ArtifactAccessTokens.setGrant(request, grant.get());
        try {
            SessionUtils.setCurrentUser(grant.get().user());
            chain.doFilter(request, response);
        } finally {
            SessionUtils.unsetCurrentUser();
        }
    }

    private static void handleInvalidToken(HttpServletRequest request, HttpServletResponse response, String pathWithoutToken) throws IOException {
        if (ArtifactIsolation.isBrowserNavigation(request)) {
            String query = request.getQueryString();
            response.sendRedirect(pathWithoutToken + (query == null ? "" : "?" + query));
        } else {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        }
    }
}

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

import com.thoughtworks.go.server.newsecurity.utils.SessionUtils;
import com.thoughtworks.go.server.security.ArtifactAccessTokens;
import com.thoughtworks.go.server.security.userdetail.GoUserPrincipal;
import com.thoughtworks.go.server.service.UserService;
import com.thoughtworks.go.server.web.ArtifactIsolation;
import com.thoughtworks.go.util.UriEncodingUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;

/**
 * Authenticates requests for artifacts using a token within the path, so that it is retained by relative links.
 * Never creates or alters sessions, as that would allow a token to be exchanged for the user's full access.
 */
@Component
public class ArtifactAccessTokenFilter extends OncePerRequestFilter {
    private static final AntPathRequestMatcher ISOLATED_ARTIFACTS = new AntPathRequestMatcher(ArtifactIsolation.ISOLATED_PATH_PATTERN);

    private final ArtifactAccessTokens tokens;
    private final UserService userService;

    @Autowired
    public ArtifactAccessTokenFilter(ArtifactAccessTokens tokens, UserService userService) {
        this.tokens = tokens;
        this.userService = userService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        String token = ISOLATED_ARTIFACTS.extractUriTemplateVariables(request).get("token");
        String artifactPath = new AntPathMatcher().extractPathWithinPattern(ArtifactIsolation.ISOLATED_PATH_PATTERN, UrlPathHelper.defaultInstance.getPathWithinApplication(request));

        Optional<GoUserPrincipal> user = tokens.findUser(token).filter(this::isEnabled);
        if (user.isEmpty()) {
            handleInvalidToken(request, response, artifactPath);
        } else if (!user.get().canViewArtifact(artifactPath)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        } else {
            try {
                SessionUtils.setCurrentUser(user.get());
                chain.doFilter(request, response);
            } finally {
                SessionUtils.unsetCurrentUser();
            }
        }
    }

    private boolean isEnabled(GoUserPrincipal user) {
        return userService.findUserByName(user.getUsername()).isEnabled();
    }

    private static void handleInvalidToken(HttpServletRequest request, HttpServletResponse response, String artifactPath) throws IOException {
        if (ArtifactIsolation.OPENED_IN_BROWSER.matches(request)) {
            String query = request.getQueryString();
            response.sendRedirect(request.getContextPath() + "/files/" + UriEncodingUtil.encodePathPartial(artifactPath) + (query == null ? "" : "?" + query));
        } else {
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
        }
    }
}

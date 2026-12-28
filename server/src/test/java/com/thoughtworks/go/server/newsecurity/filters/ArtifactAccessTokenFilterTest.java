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
import com.thoughtworks.go.domain.User;
import com.thoughtworks.go.server.newsecurity.utils.SessionUtils;
import com.thoughtworks.go.server.security.ArtifactAccessTokens;
import com.thoughtworks.go.server.security.SessionAuthority;
import com.thoughtworks.go.server.security.userdetail.GoUserPrincipal;
import com.thoughtworks.go.server.service.UserService;
import com.thoughtworks.go.util.SystemEnvironment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.servlet.FilterChain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ArtifactAccessTokenFilterTest {
    private final User bob = new User("bob");
    private final UserService userService = mock(UserService.class);
    private final ArtifactAccessTokens tokens = new ArtifactAccessTokens(new SystemEnvironment());
    private final ArtifactAccessTokenFilter filter = new ArtifactAccessTokenFilter(tokens, userService);
    private final MockHttpServletResponse response = new MockHttpServletResponse() {
        @Override
        public void setHeader(String name, String value) {
            if (value != null) { // null removes headers in Jetty
                super.setHeader(name, value);
            }
        }
    };
    private final FilterChain chain = mock(FilterChain.class);

    @BeforeEach
    void setUp() {
        when(userService.findUserByName("bob")).thenReturn(bob);
    }

    @Test
    void shouldActAsUserOnlyForTheRequestWithoutCreatingSession() throws Exception {
        MockHttpServletRequest request = request("GET", validToken());
        doAnswer(invocation -> {
            assertThat(SessionUtils.getCurrentUser().getUsername()).isEqualTo("bob");
            assertThat(ArtifactAccessTokens.grantFor(request)).isPresent();
            return null;
        }).when(chain).doFilter(any(), any());

        filter.doFilter(request, response, chain);

        verify(chain).doFilter(request, response);
        assertThat(SessionUtils.getCurrentUser().getUsername()).isEqualTo("anonymous");
        assertThat(request.getSession(false)).isNull();
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("*");
    }

    @Test
    void shouldAllowRequestsWithCustomHeadersFromSandboxedArtifacts() throws Exception {
        filter.doFilter(request("OPTIONS", validToken()), response, chain);

        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getHeader("Access-Control-Allow-Origin")).isEqualTo("*");
        assertThat(response.getHeader("Access-Control-Allow-Headers")).isEqualTo("*");
        verifyNoInteractions(chain);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "DELETE"})
    void shouldOnlyAllowReading(String method) throws Exception {
        filter.doFilter(request(method, validToken()), response, chain);

        assertThat(response.getStatus()).isEqualTo(405);
        verifyNoInteractions(chain);
    }

    @Test
    void shouldDenyInvalidTokens() throws Exception {
        filter.doFilter(request("GET", "invalid"), response, chain);

        assertThat(response.getStatus()).isEqualTo(403);
        verifyNoInteractions(chain);
    }

    @Test
    void shouldDenyTokensOfDisabledUsers() throws Exception {
        String token = validToken();
        bob.disable();

        filter.doFilter(request("GET", token), response, chain);

        assertThat(response.getStatus()).isEqualTo(403);
        verifyNoInteractions(chain);
    }

    @Test
    void shouldRedirectBrowsersWithInvalidTokensToAuthenticateAgain() throws Exception {
        MockHttpServletRequest request = request("GET", "invalid");
        request.addHeader("Accept", "text/html");
        request.setQueryString("x=y");

        filter.doFilter(request, response, chain);

        assertThat(response.getRedirectedUrl()).isEqualTo("/go/files/up42/1/stage/1/job/index.html?x=y");
        verifyNoInteractions(chain);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "/", "/files", "/files/", "/api/admin/config.xml", "/isolated/files/up42/1/stage/1/job/index.html"})
    void shouldOnlyAllowArtifacts(String path) throws Exception {
        filter.doFilter(request("GET", validToken(), path), response, chain);

        assertThat(response.getStatus()).isEqualTo(404);
        verifyNoInteractions(chain);
    }

    private String validToken() {
        return tokens.issue(new GoUserPrincipal("bob", "Bob", SessionAuthority.ROLE_USER), new JobIdentifier("up42", 1, "1", "stage", "1", "job"));
    }

    private static MockHttpServletRequest request(String method, String token) {
        return request(method, token, "/files/up42/1/stage/1/job/index.html");
    }

    private static MockHttpServletRequest request(String method, String token, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, "/go/isolated/" + token + path);
        request.setContextPath("/go");
        return request;
    }
}

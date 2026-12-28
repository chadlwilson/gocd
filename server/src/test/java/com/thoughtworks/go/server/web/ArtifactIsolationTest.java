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
import com.thoughtworks.go.server.security.SessionAuthority;
import com.thoughtworks.go.server.security.userdetail.GoUserPrincipal;
import com.thoughtworks.go.util.SystemEnvironment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import javax.servlet.RequestDispatcher;

import static com.thoughtworks.go.server.web.ArtifactIsolation.Result.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ArtifactIsolationTest {
    private final JobIdentifier job = new JobIdentifier("up42", 1, "1", "stage", "1", "job");
    private final ArtifactAccessTokens tokens = new ArtifactAccessTokens(new SystemEnvironment());
    private final SystemEnvironment systemEnvironment = mock(SystemEnvironment.class);
    private final ArtifactIsolation isolation = new ArtifactIsolation(tokens, systemEnvironment);
    private final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/go/spring-internal/artifact/GET/");
    private final MockHttpServletResponse response = new MockHttpServletResponse();

    @BeforeEach
    void setUp() {
        when(systemEnvironment.get(SystemEnvironment.ARTIFACT_ISOLATION_ENABLED)).thenReturn(true);
        SessionUtils.setCurrentUser(new GoUserPrincipal("bob", "Bob", SessionAuthority.ROLE_USER));

        request.setContextPath("/go");
        request.addHeader("Accept", "text/html,*/*;q=0.8");
        request.setParameter("pipelineName", "up42");
        request.setParameter("pipelineCounter", "1");
        request.setParameter("stageName", "stage");
        request.setParameter("stageCounter", "1");
        request.setParameter("buildName", "job");
        request.setAttribute(RequestDispatcher.FORWARD_REQUEST_URI, "/go/files/up42/1/stage/1/job/a%20b/index.html");
        request.setAttribute(RequestDispatcher.FORWARD_QUERY_STRING, "x=y");
    }

    @AfterEach
    void tearDown() {
        SessionUtils.unsetCurrentUser();
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/html", "text/html;charset=utf-8", "application/xhtml+xml", "image/svg+xml", "application/xml"})
    void shouldRedirectBrowsersToPathWithToken(String mimeType) throws Exception {
        assertThat(isolation.isolate(request, response, job, mimeType)).isEqualTo(REDIRECTED);
        assertThat(response.getRedirectedUrl()).matches("/go/isolated/[0-9a-f]{32}/files/up42/1/stage/1/job/a%20b/index\\.html\\?x=y");

        String token = response.getRedirectedUrl().split("/")[3];
        assertThat(tokens.find(token)).hasValueSatisfying(grant -> {
            assertThat(grant.user().getUsername()).isEqualTo("bob");
            assertThat(grant.allows(request)).isTrue();
            request.setParameter("buildName", "other");
            assertThat(grant.allows(request)).isFalse();
        });
    }

    @Test
    void shouldRedirectLatestToTheJobInstanceItCurrentlyRefersTo() throws Exception {
        request.setParameter("pipelineCounter", "latest");
        request.setParameter("stageCounter", "latest");
        request.setAttribute(RequestDispatcher.FORWARD_REQUEST_URI, "/go/files/up42/latest/stage/latest/job/index.html");

        assertThat(isolation.isolate(request, response, job, "text/html")).isEqualTo(REDIRECTED);
        assertThat(response.getRedirectedUrl()).matches("/go/isolated/[0-9a-f]{32}/files/up42/1/stage/1/job/index\\.html\\?x=y");

        String token = response.getRedirectedUrl().split("/")[3];
        assertThat(tokens.find(token)).hasValueSatisfying(grant -> assertThat(grant.allows(request)).isFalse());
    }

    @Test
    void shouldServeSandboxedContentOnceTokenIsUsed() throws Exception {
        ArtifactAccessTokens.setGrant(request, tokens.find(tokens.issue(SessionUtils.getCurrentUser(), job)).orElseThrow());

        assertThat(isolation.isolate(request, response, job, "text/html")).isEqualTo(SEND_ISOLATED_PAGE);
        assertThat(isolation.isolate(request, response, job, "image/svg+xml")).isEqualTo(SEND_UNCHANGED);
        assertSandboxed();
    }

    @Test
    void shouldServeSandboxedContentWithoutRedirectToApiClients() throws Exception {
        request.addHeader("Authorization", "Bearer some-token");

        assertThat(isolation.isolate(request, response, job, "text/html")).isEqualTo(SEND_UNCHANGED);
        assertSandboxed();
    }

    @Test
    void shouldServeSandboxedContentWithoutRedirectWhenItCannotLoadOtherArtifacts() throws Exception {
        assertThat(isolation.isolate(request, response, job, "text/plain")).isEqualTo(SEND_UNCHANGED);
        assertSandboxed();
    }

    @Test
    void shouldNotIsolatePdfs() throws Exception {
        assertThat(isolation.isolate(request, response, job, "application/pdf")).isEqualTo(SEND_UNCHANGED);
        assertThat(response.getHeader("Content-Security-Policy")).isNull();
    }

    @Test
    void shouldNotIsolateForAgents() throws Exception {
        SessionUtils.setCurrentUser(GoUserPrincipal.forAgent("uuid"));

        assertThat(isolation.isolate(request, response, job, "text/html")).isEqualTo(SEND_UNCHANGED);
        assertThat(response.getHeader("Content-Security-Policy")).isNull();
    }

    @Test
    void shouldNotIsolateWhenDisabled() throws Exception {
        when(systemEnvironment.get(SystemEnvironment.ARTIFACT_ISOLATION_ENABLED)).thenReturn(false);

        assertThat(isolation.isolate(request, response, job, "text/html")).isEqualTo(SEND_UNCHANGED);
        assertThat(response.getHeader("Content-Security-Policy")).isNull();
    }

    private void assertSandboxed() {
        assertThat(response.getHeader("Content-Security-Policy")).startsWith("sandbox allow-scripts").doesNotContain("allow-same-origin");
        assertThat(response.getHeader("Cross-Origin-Opener-Policy")).isEqualTo("unsafe-none");
    }
}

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

import com.thoughtworks.go.ClearSingleton;
import com.thoughtworks.go.domain.JobIdentifier;
import com.thoughtworks.go.server.security.IsolatedArtifactsAuthority;
import com.thoughtworks.go.server.security.SessionAuthority;
import com.thoughtworks.go.server.service.SecurityService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;

import static com.thoughtworks.go.server.domain.Username.ANONYMOUS;
import static com.thoughtworks.go.server.newsecurity.SessionUtilsHelper.loginAs;
import static com.thoughtworks.go.server.newsecurity.SessionUtilsHelper.loginAsAnonymous;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class SpringRoutePipelineAuthorizationInterceptorTest {

    private SpringRoutePipelineAuthorizationInterceptor permissionInterceptor;
    private SecurityService securityService;
    private MockHttpServletRequest request;
    private MockHttpServletResponse response;

    @BeforeEach
    public void setup() {
        securityService = mock(SecurityService.class);
        permissionInterceptor = new SpringRoutePipelineAuthorizationInterceptor(securityService);
        request = new MockHttpServletRequest();
        response = new MockHttpServletResponse();
        loginAsAnonymous(request);
    }

    @AfterEach
    public void tearDown() {
        ClearSingleton.clearSingletons();
    }

    @Test
    public void shouldCheckViewPermissionForGetRequestIfPipelineNamePresent() throws Exception {
        request.setParameter("pipelineName", "cruise");
        request.setMethod("get");
        assumeUserHasViewPermission();
        assertThat(permissionInterceptor.preHandle(request, response, null)).isEqualTo(true);
    }

    @Test
    public void shouldNotCheckViewPermissionIfPipelineNameNotPresent() throws Exception {
        assertThat(permissionInterceptor.preHandle(request, response, null)).isEqualTo(true);
    }

    @Test
    public void shouldCheckOperatePermissionForPostRequest() throws Exception {
        request.setParameter("pipelineName", "cruise");
        request.setMethod("post");
        assumeUserHasOperatePermissionForPipeline();
        assertThat(permissionInterceptor.preHandle(request, response, null)).isTrue();
    }

    @Test
    public void shouldCheckOperatePermissionForStageOperationRequest() throws Exception {
        request.setParameter("pipelineName", "cruise");
        request.setParameter("stageName", "dev");
        request.setMethod("post");
        assumeUserHasOperatePermissionForStage();
        assertThat(permissionInterceptor.preHandle(request, response, null)).isTrue();
    }

    @Test
    public void shouldCheckOperatePermissionForPutRequest() throws Exception {
        request.setParameter("pipelineName", "cruise");
        request.setMethod("put");
        assumeUserHasOperatePermissionForPipeline();
        assertThat(permissionInterceptor.preHandle(request, response, null)).isTrue();
    }

    @Test
    public void shouldNotCheckPermissionsForAgents() throws Exception {
        loginAs(request, "_go_agent_uuid", SessionAuthority.ROLE_AGENT);
        request.setParameter("pipelineName", "cruise");
        request.setMethod("post");
        assertThat(permissionInterceptor.preHandle(request, response, null)).isTrue();
        verifyNoInteractions(securityService);
    }

    @Test
    public void shouldCheckPermissionsForUsersNamedLikeAgents() throws Exception {
        loginAs(request, "_go_agent_uuid", SessionAuthority.ROLE_USER);
        request.setParameter("pipelineName", "cruise");
        request.setMethod("get");
        assertThat(permissionInterceptor.preHandle(request, response, null)).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
    }

    @ParameterizedTest
    @CsvSource({"cruise,1,true,200", "cruise,1,false,403", "cruise,2,true,403", "cruise,latest,true,403", "other,1,true,403"})
    public void shouldOnlyAllowIsolatedArtifactsToAccessTheirOwnJobIfUserCanViewPipeline(String pipelineName, String pipelineCounter, boolean canView, int expectedStatus) throws Exception {
        loginAs(request, "bob", new IsolatedArtifactsAuthority(new JobIdentifier("cruise", 1, "1", "dev stage", "2", "job")));
        request.setParameter("pipelineName", pipelineName);
        request.setParameter("pipelineCounter", pipelineCounter);
        request.setParameter("stageName", "dev stage");
        request.setParameter("stageCounter", "2");
        request.setParameter("buildName", "job");
        request.setMethod("get");
        when(securityService.hasViewPermissionForPipeline(any(), any())).thenReturn(canView);

        assertThat(permissionInterceptor.preHandle(request, response, null)).isEqualTo(expectedStatus == 200);
        assertThat(response.getStatus()).isEqualTo(expectedStatus);
    }

    @ParameterizedTest
    @ValueSource(strings = {"pipelineName", "pipelineCounter", "stageName", "stageCounter", "buildName"})
    public void shouldNotAllowIsolatedArtifactsIfAnyPartOfJobIsMissing(String missing) throws Exception {
        loginAs(request, "bob", new IsolatedArtifactsAuthority(new JobIdentifier("cruise", 1, "1", "dev", "2", "job")));
        request.setParameters(Map.of("pipelineName", "cruise", "pipelineCounter", "1", "stageName", "dev", "stageCounter", "2", "buildName", "job"));
        request.removeParameter(missing);
        request.setMethod("get");
        when(securityService.hasViewPermissionForPipeline(any(), any())).thenReturn(true);

        assertThat(permissionInterceptor.preHandle(request, response, null)).isFalse();
        assertThat(response.getStatus()).isEqualTo(403);
    }

    private void assumeUserHasViewPermission() {
        when(securityService.hasViewPermissionForPipeline(ANONYMOUS, "cruise")).thenReturn(true);
    }

    private void assumeUserHasOperatePermissionForPipeline() {
        when(securityService.hasOperatePermissionForPipeline(ANONYMOUS, "cruise")).thenReturn(true);
    }

    private void assumeUserHasOperatePermissionForStage() {
        when(securityService.hasOperatePermissionForStage(ANONYMOUS, "cruise", "dev")).thenReturn(true);
    }
}

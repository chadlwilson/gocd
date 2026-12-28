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
package com.thoughtworks.go.server.security;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.thoughtworks.go.domain.JobIdentifier;
import com.thoughtworks.go.server.security.userdetail.GoUserPrincipal;
import com.thoughtworks.go.util.CryptoUtils;
import com.thoughtworks.go.util.SystemEnvironment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Optional;

/**
 * Short-lived tokens allowing isolated (sandboxed) HTML artifacts, which browsers do not send session cookies for,
 * to load other artifacts of the same job on behalf of the user who opened them.
 */
@Component
public class ArtifactAccessTokens {
    private static final String GRANT_ATTRIBUTE = "GOCD_ARTIFACT_ACCESS_GRANT";

    private final Cache<String, Grant> grants;
    private final Cache<Grant, String> reusableTokens;

    @Autowired
    public ArtifactAccessTokens(SystemEnvironment systemEnvironment) {
        this(Duration.ofMillis(systemEnvironment.get(SystemEnvironment.ARTIFACT_ISOLATION_ACCESS_TOKEN_EXPIRY_IN_MILLIS)), Ticker.systemTicker());
    }

    ArtifactAccessTokens(Duration expiry, Ticker ticker) {
        grants = Caffeine.newBuilder().ticker(ticker).expireAfterWrite(expiry).maximumSize(10_000).build();
        reusableTokens = Caffeine.newBuilder().ticker(ticker).expireAfterWrite(expiry.dividedBy(2)).maximumSize(10_000).build();
    }

    public synchronized String issue(GoUserPrincipal user, JobIdentifier job) {
        Grant grant = new Grant(user, job.buildLocatorUrlSafe());
        String existingToken = reusableTokens.getIfPresent(grant);
        if (existingToken != null && find(existingToken).isPresent()) {
            return existingToken;
        }

        String token = CryptoUtils.secureRandomHex(16);
        grants.put(token, grant);
        reusableTokens.put(grant, token);
        return token;
    }

    public Optional<Grant> find(String token) {
        return Optional.ofNullable(grants.getIfPresent(token));
    }

    public static void setGrant(HttpServletRequest request, Grant grant) {
        request.setAttribute(GRANT_ATTRIBUTE, grant);
    }

    public static Optional<Grant> grantFor(HttpServletRequest request) {
        return Optional.ofNullable((Grant) request.getAttribute(GRANT_ATTRIBUTE));
    }

    private static String jobLocatorFrom(HttpServletRequest request) {
        return String.join("/",
            request.getParameter("pipelineName"),
            request.getParameter("pipelineCounter"),
            request.getParameter("stageName"),
            request.getParameter("stageCounter"),
            request.getParameter("buildName")
        );
    }

    public record Grant(GoUserPrincipal user, String jobLocator) {
        public boolean allows(HttpServletRequest request) {
            return jobLocator.equals(jobLocatorFrom(request));
        }
    }
}

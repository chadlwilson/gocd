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

import com.thoughtworks.go.domain.JobIdentifier;
import com.thoughtworks.go.server.security.userdetail.GoUserPrincipal;
import org.springframework.security.core.GrantedAuthority;

import java.util.Optional;

/**
 * Allows viewing the artifacts of a single job instance, and nothing else.
 */
public record JobArtifactsAuthority(String jobLocatorUrlSafe) implements GrantedAuthority {
    public JobArtifactsAuthority(JobIdentifier job) {
        this(job.buildLocatorUrlSafe());
    }

    @Override
    public String getAuthority() {
        return "ROLE_JOB_ARTIFACTS_VIEWER";
    }

    /**
     * @return the authority if this user is restricted to viewing the artifacts of a job, which normal users are not
     */
    public static Optional<JobArtifactsAuthority> of(GoUserPrincipal user) {
        return user.getAuthorities().stream()
            .filter(JobArtifactsAuthority.class::isInstance)
            .map(JobArtifactsAuthority.class::cast)
            .findFirst();
    }

    public boolean allows(JobIdentifier job) {
        return jobLocatorUrlSafe.equals(job.buildLocatorUrlSafe());
    }

    public boolean allows(String artifactPathUrlSafe) {
        return artifactPathUrlSafe.startsWith(jobLocatorUrlSafe + "/");
    }
}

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
import org.springframework.security.core.GrantedAuthority;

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

    public boolean allows(String encodedArtifactPath) {
        return encodedArtifactPath.startsWith(jobLocatorUrlSafe + "/");
    }
}

/*
 * Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/viveworks/Appbase).
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.viveworks.appbase.client.cloud.gcp.storage.objectstore;

import java.util.Objects;

/**
 * Non-secret GCS leaf configuration; credentials remain in Google Application Default
 * Credentials.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public final class GcsObjectStoreConfiguration {

    private final String projectId;
    private final String bucket;

    /**
     * Creates non-secret selection configuration for one project and bucket.
     *
     * @param projectId Google Cloud project identifier
     * @param bucket existing object-store bucket
     */
    public GcsObjectStoreConfiguration(final String projectId, final String bucket) {
        this.projectId = requireNonBlank(projectId, "projectId");
        this.bucket = requireNonBlank(bucket, "bucket");
    }

    /**
     * Returns the selected Google Cloud project.
     *
     * @return project identifier
     */
    public String getProjectId() {
        return projectId;
    }

    /**
     * Returns the selected object-store bucket.
     *
     * @return bucket name
     */
    public String getBucket() {
        return bucket;
    }

    private static String requireNonBlank(final String value, final String name) {
        final String checked = Objects.requireNonNull(value, name);
        if (checked.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return checked;
    }
}

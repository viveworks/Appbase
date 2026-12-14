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

/**
 * The Cloud-to-AI boundary (P01-E03 N01): tenant-scoped client acquisition
 * ({@link com.viveworks.appbase.ai.cloud.AiCloudClientScope}), per-call deadline/cancellation
 * ({@link com.viveworks.appbase.ai.cloud.AiCloudCallDeadline}), and typed Cloud-to-AI failure
 * translation ({@link com.viveworks.appbase.ai.cloud.CloudToAiFailureTranslator}) every provider
 * leaf (Bedrock/Vertex AI/Azure OpenAI, N02-N04) consumes instead of discovering credentials,
 * constructing a raw SDK/HTTP client, or owning retry policy itself.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
package com.viveworks.appbase.ai.cloud;

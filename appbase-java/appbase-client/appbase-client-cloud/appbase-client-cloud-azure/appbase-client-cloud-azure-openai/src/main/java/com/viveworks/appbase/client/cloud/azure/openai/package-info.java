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
 * Azure OpenAI provider leaf (EAP-FW/Appbase P01-E03 N04): {@code AzureOpenAiChatModel} maps the
 * provider-neutral {@code ChatModel} contract onto chat completions via the official
 * {@code com.openai:openai-java} SDK, pointed at an Azure OpenAI deployment's v1-compatible
 * endpoint. Composed entirely around the N01 Cloud-to-AI boundary ({@code appbase-ai-core-cloud})
 * and never discovers credentials or constructs a raw provider client itself.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */

package com.viveworks.appbase.client.cloud.azure.openai;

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
 * AWS Bedrock provider leaf (EAP-FW/Appbase P01-E03 N02): {@code BedrockChatModel} maps the
 * provider-neutral {@code ChatModel} contract onto Bedrock's Converse/ConverseStream API, and
 * {@code BedrockEmbeddingModel} maps the provider-neutral {@code EmbeddingModel} contract onto
 * Amazon Titan Text Embeddings' {@code InvokeModel} wire shape. Both are composed entirely around
 * the N01 Cloud-to-AI boundary ({@code appbase-ai-core-cloud}) and never discover credentials or
 * construct a raw Bedrock client themselves.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */

package com.viveworks.appbase.client.cloud.aws.bedrock;

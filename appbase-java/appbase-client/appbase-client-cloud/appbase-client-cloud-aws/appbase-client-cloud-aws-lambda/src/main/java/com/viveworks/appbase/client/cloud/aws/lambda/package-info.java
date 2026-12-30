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
 * The AWS Lambda leaf (N02) of the provider-neutral serverless function invocation client
 * (P02-E02): {@link com.viveworks.appbase.client.cloud.aws.lambda.LambdaFunctionInvoker} extends
 * the N01 shared contract kit's {@code AbstractSequencedFunctionInvoker} unchanged, adding only
 * Lambda-specific validation (qualifier kind, invocation-type payload bounds) and dispatch
 * mapping. See this module's README for its current scope and explicit limitations.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
package com.viveworks.appbase.client.cloud.aws.lambda;

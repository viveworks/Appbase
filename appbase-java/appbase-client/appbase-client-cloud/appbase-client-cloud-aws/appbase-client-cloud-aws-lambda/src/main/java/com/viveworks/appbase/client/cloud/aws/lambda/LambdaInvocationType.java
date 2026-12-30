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

package com.viveworks.appbase.client.cloud.aws.lambda;

/**
 * Lambda's own invocation mode, a leaf-level detail {@link
 * com.viveworks.appbase.client.cloud.serverless.invoke.InvocationKind}'s own javadoc explicitly
 * defers to N02 ("request-response or event mode is a leaf-level detail"). Drives both {@link
 * LambdaFunctionInvoker}'s payload-size bound and how a successful dispatch maps to a {@link
 * com.viveworks.appbase.client.cloud.serverless.invoke.DispatchState}: {@link #REQUEST_RESPONSE}
 * can resolve to {@code COMPLETED}, {@link #EVENT} can only ever resolve to {@code ACCEPTED} --
 * the provider acknowledges receipt and nothing more. {@code DryRun} is deliberately not modeled:
 * it validates permissions without invoking the function at all, a different operation from this
 * epic's "invoke" contract, not a third invocation mode of it.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum LambdaInvocationType {
    /** Synchronous: the caller waits for the function's own response. */
    REQUEST_RESPONSE,
    /** Asynchronous: the provider queues the request and acknowledges receipt only. */
    EVENT
}

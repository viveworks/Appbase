/*
 * Copyright 2019 The original author or authors of Appbase
 *
 * This project includes software developed by the author or authors of
 * Appbase (https://github.com/navaneeth-mysore/Appbase).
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

package com.viveworks.appbase.client.cloud.serverless.invoke;

/**
 * The explicit outcome state machine of one {@code invoke(FunctionRef, Payload)} call (merged
 * Plan, "The result state machine is explicit"). Every {@link InvokeResult} carries exactly one
 * of these, and the state machine is the mechanism that makes the no-automatic-retry rule honest:
 * a caller can always tell the difference between "definitely did not happen" ({@link
 * #NOT_DISPATCHED}, safe to retry) and "may have happened, cannot be proven either way" ({@link
 * #OUTCOME_UNKNOWN}, never silently retried).
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
public enum DispatchState {
    /** No provider accepted the request. A pre-dispatch transport failure or timeout/cancel before dispatch lands here. */
    NOT_DISPATCHED,
    /** The provider acknowledged an asynchronous invocation, but completion is not yet known. */
    ACCEPTED,
    /** A terminal response (success or a provider-reported function/transport error) is known. */
    COMPLETED,
    /** Dispatch may have occurred, but the client cannot prove the remote outcome either way. */
    OUTCOME_UNKNOWN
}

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

package com.viveworks.appbase.client.cloud.azure.openai;

import com.openai.core.http.AsyncStreamResponse;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

/**
 * Hand-written test double for the SDK's {@link AsyncStreamResponse} -- a plain interface (unlike
 * the GCP Vertex AI leaf's {@code com.google.genai.ResponseStream}, whose constructor is
 * undocumented and so could not be fixture-built), letting this leaf's test drive the full
 * streaming success path end to end rather than disclosing it as an untested gap.
 */
final class FakeAsyncStreamResponse<T> implements AsyncStreamResponse<T> {

    private Handler<? super T> handler;
    private boolean closed;
    private final CompletableFuture<Void> onCompleteFuture = new CompletableFuture<>();

    @Override
    public AsyncStreamResponse<T> subscribe(final Handler<? super T> handler) {
        if (this.handler != null) {
            throw new IllegalStateException("Cannot subscribe more than once");
        }
        this.handler = handler;
        return this;
    }

    @Override
    public AsyncStreamResponse<T> subscribe(final Handler<? super T> handler, final Executor executor) {
        return subscribe(handler);
    }

    @Override
    public CompletableFuture<Void> onCompleteFuture() {
        return onCompleteFuture;
    }

    @Override
    public void close() {
        closed = true;
        onCompleteFuture.complete(null);
    }

    boolean isClosed() {
        return closed;
    }

    /** Delivers one chunk to the subscribed handler, as the real transport would. */
    void emit(final T value) {
        handler.onNext(value);
    }

    /** Signals a clean end of stream, as the real transport would after its last chunk. */
    void complete() {
        handler.onComplete(Optional.empty());
    }

    /** Signals a transport/service failure, as the real transport would on a broken connection. */
    void completeExceptionally(final Throwable error) {
        handler.onComplete(Optional.of(error));
    }
}

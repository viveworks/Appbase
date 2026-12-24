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

package com.viveworks.appbase.client.cloud.aws.bedrock;

import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeAsyncClient;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseResponse;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseStreamRequest;
import software.amazon.awssdk.services.bedrockruntime.model.ConverseStreamResponseHandler;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;

import java.util.concurrent.CompletableFuture;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * Minimal test double for {@link BedrockRuntimeAsyncClient}. Every operation this fixture does
 * not wire up falls through to the SDK interface's own default (throws
 * {@code UnsupportedOperationException}) -- the documented reason AWS SDK v2 service clients are
 * interfaces rather than concrete classes.
 */
final class FakeBedrockRuntimeAsyncClient implements BedrockRuntimeAsyncClient {

    private final Function<ConverseRequest, CompletableFuture<ConverseResponse>> onConverse;
    private final BiFunction<ConverseStreamRequest, ConverseStreamResponseHandler,
            CompletableFuture<Void>> onConverseStream;
    private final Function<InvokeModelRequest, CompletableFuture<InvokeModelResponse>> onInvokeModel;

    private FakeBedrockRuntimeAsyncClient(
            final Function<ConverseRequest, CompletableFuture<ConverseResponse>> onConverse,
            final BiFunction<ConverseStreamRequest, ConverseStreamResponseHandler,
                    CompletableFuture<Void>> onConverseStream,
            final Function<InvokeModelRequest, CompletableFuture<InvokeModelResponse>> onInvokeModel)
    {
        this.onConverse = onConverse;
        this.onConverseStream = onConverseStream;
        this.onInvokeModel = onInvokeModel;
    }

    static FakeBedrockRuntimeAsyncClient forConverse(
            final Function<ConverseRequest, CompletableFuture<ConverseResponse>> onConverse)
    {
        return new FakeBedrockRuntimeAsyncClient(onConverse, unused2(), unused());
    }

    static FakeBedrockRuntimeAsyncClient forConverseStream(
            final BiFunction<ConverseStreamRequest, ConverseStreamResponseHandler,
                    CompletableFuture<Void>> onConverseStream)
    {
        return new FakeBedrockRuntimeAsyncClient(unused(), onConverseStream, unused());
    }

    /** Wires both operations at once, for a fixture one probe must drive through either call style. */
    static FakeBedrockRuntimeAsyncClient forConverseAndConverseStream(
            final Function<ConverseRequest, CompletableFuture<ConverseResponse>> onConverse,
            final BiFunction<ConverseStreamRequest, ConverseStreamResponseHandler,
                    CompletableFuture<Void>> onConverseStream)
    {
        return new FakeBedrockRuntimeAsyncClient(onConverse, onConverseStream, unused());
    }

    static FakeBedrockRuntimeAsyncClient forInvokeModel(
            final Function<InvokeModelRequest, CompletableFuture<InvokeModelResponse>> onInvokeModel)
    {
        return new FakeBedrockRuntimeAsyncClient(unused(), unused2(), onInvokeModel);
    }

    private static <T, R> Function<T, R> unused() {
        return ignored -> {
            throw new UnsupportedOperationException("not wired for this fixture");
        };
    }

    private static <T, U, R> BiFunction<T, U, R> unused2() {
        return (ignoredA, ignoredB) -> {
            throw new UnsupportedOperationException("not wired for this fixture");
        };
    }

    @Override
    public CompletableFuture<ConverseResponse> converse(final ConverseRequest request) {
        return onConverse.apply(request);
    }

    @Override
    public CompletableFuture<Void> converseStream(final ConverseStreamRequest request,
                                                   final ConverseStreamResponseHandler handler)
    {
        return onConverseStream.apply(request, handler);
    }

    @Override
    public CompletableFuture<InvokeModelResponse> invokeModel(final InvokeModelRequest request) {
        return onInvokeModel.apply(request);
    }

    @Override
    public String serviceName() {
        return "bedrockruntime";
    }

    @Override
    public void close() {
    }
}

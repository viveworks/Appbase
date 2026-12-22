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

package com.viveworks.appbase.ai.budget;

import com.viveworks.appbase.ai.ChatChunk;
import com.viveworks.appbase.ai.ChatErrorCode;
import com.viveworks.appbase.ai.ChatModelCapabilities;
import com.viveworks.appbase.ai.ChatProviderException;
import com.viveworks.appbase.ai.ChatRequest;
import com.viveworks.appbase.ai.ChatResponse;
import com.viveworks.appbase.ai.ChatValidationException;
import com.viveworks.appbase.ai.RetryDirective;
import com.viveworks.appbase.ai.blocking.BlockingChatModel;

import java.util.Iterator;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Native synchronous budget decorator with the same authorization and reconciliation semantics as
 * the reactive budgeting sibling, without adapting through Reactor or the reactive chat SPI.
 *
 * @author Navaneeth Mysore G
 * @since 2.0.0
 */
@SuppressWarnings("checkstyle:IllegalCatch")
public final class BlockingBudgetingChatModel implements BlockingChatModel {

    private static final String DECORATOR_PROVIDER_ID = "blocking-budgeting-chat-model";

    private final BlockingChatModel delegate;
    private final BudgetLedger ledger;
    private final BudgetScope scope;
    private final BudgetEstimator estimator;
    private final BudgetOutcomeClassifier classifier;

    /**
     * Creates a native blocking budget decorator.
     *
     * @param delegate native blocking provider leaf
     * @param ledger shared budget ledger
     * @param scope budget identity for this decorator
     * @param estimator pre-I/O estimate policy
     * @param classifier terminal failure policy
     */
    public BlockingBudgetingChatModel(
            final BlockingChatModel delegate,
            final BudgetLedger ledger,
            final BudgetScope scope,
            final BudgetEstimator estimator,
            final BudgetOutcomeClassifier classifier)
    {
        if (delegate == null || ledger == null || scope == null || estimator == null || classifier == null) {
            throw new ChatValidationException("blocking budget collaborators must not be null");
        }
        this.delegate = delegate;
        this.ledger = ledger;
        this.scope = scope;
        this.estimator = estimator;
        this.classifier = classifier;
    }

    @Override
    public ChatModelCapabilities capabilities() {
        return delegate.capabilities();
    }

    @Override
    public ChatResponse complete(final ChatRequest request) {
        requireRequest(request);
        final BudgetReservation reservation = authorize(request);
        final AtomicBoolean reconciled = new AtomicBoolean();
        try {
            final ChatResponse response = delegate.complete(request);
            if (response == null) {
                throw invalidDelegateResponseFailure();
            }
            reconcileOnce(reconciled, reservation, new BudgetOutcome.Actual(response.usage()));
            return response;
        } catch (final RuntimeException failure) {
            reconcileOnce(reconciled, reservation, classifier.classify(failure));
            throw failure;
        }
    }

    @Override
    public Stream<ChatChunk> stream(final ChatRequest request) {
        requireRequest(request);
        final BudgetReservation reservation = authorize(request);
        final AtomicBoolean reconciled = new AtomicBoolean();
        final AtomicReference<BudgetOutcome.Actual> terminalUsage = new AtomicReference<>();
        final Stream<ChatChunk> stream;
        try {
            stream = delegate.stream(request);
            if (stream == null) {
                throw invalidDelegateResponseFailure();
            }
        } catch (final RuntimeException failure) {
            reconcileOnce(reconciled, reservation, classifier.classify(failure));
            throw failure;
        }

        final Iterator<ChatChunk> iterator;
        try {
            iterator = stream.iterator();
        } catch (final RuntimeException failure) {
            try {
                stream.close();
            } catch (final RuntimeException ignored) {
                // Preserve the original stream-creation failure.
            }
            reconcileOnce(reconciled, reservation, classifier.classify(failure));
            throw failure;
        }

        final ReconciledSpliterator spliterator = new ReconciledSpliterator(
                iterator, reservation, reconciled, terminalUsage);
        return StreamSupport.stream(spliterator, false).onClose(() -> {
            try {
                stream.close();
            } finally {
                reconcileOnce(reconciled, reservation, cancellationOutcome(terminalUsage.get()));
            }
        });
    }

    private void requireRequest(final ChatRequest request) {
        if (request == null) {
            throw new ChatValidationException("request must not be null");
        }
    }

    private BudgetReservation authorize(final ChatRequest request) {
        final BudgetKey key = new BudgetKey(scope, request.requestId());
        if (!BudgetCallRegistry.begin(ledger, key)) {
            throw new ConcurrentDuplicateCallException(key);
        }
        try {
            return ledger.reserve(key, estimator.estimateUnits(request));
        } catch (final RuntimeException refusal) {
            BudgetCallRegistry.end(ledger, key);
            throw refusal;
        }
    }

    private void reconcileOnce(
            final AtomicBoolean reconciled,
            final BudgetReservation reservation,
            final BudgetOutcome outcome)
    {
        if (reconciled.compareAndSet(false, true)) {
            try {
                ledger.reconcile(reservation, outcome);
            } finally {
                BudgetCallRegistry.end(ledger, reservation.key());
            }
        }
    }

    private static BudgetOutcome cancellationOutcome(final BudgetOutcome.Actual usage) {
        return usage == null ? BudgetOutcome.AMBIGUOUS : usage;
    }

    private static ChatProviderException invalidDelegateResponseFailure() {
        return new ChatProviderException(DECORATOR_PROVIDER_ID, ChatErrorCode.INVALID_RESPONSE,
                RetryDirective.nonRetryable());
    }

    private final class ReconciledSpliterator extends Spliterators.AbstractSpliterator<ChatChunk> {

        private final Iterator<ChatChunk> iterator;
        private final BudgetReservation reservation;
        private final AtomicBoolean reconciled;
        private final AtomicReference<BudgetOutcome.Actual> terminalUsage;

        private ReconciledSpliterator(
                final Iterator<ChatChunk> iterator,
                final BudgetReservation reservation,
                final AtomicBoolean reconciled,
                final AtomicReference<BudgetOutcome.Actual> terminalUsage)
        {
            super(Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL);
            this.iterator = iterator;
            this.reservation = reservation;
            this.reconciled = reconciled;
            this.terminalUsage = terminalUsage;
        }

        @Override
        public boolean tryAdvance(final Consumer<? super ChatChunk> action) {
            try {
                if (!iterator.hasNext()) {
                    reconcileOnce(reconciled, reservation, cancellationOutcome(terminalUsage.get()));
                    return false;
                }
                final ChatChunk chunk = iterator.next();
                if (chunk == null) {
                    throw invalidDelegateResponseFailure();
                }
                chunk.usage().ifPresent(usage -> terminalUsage.set(new BudgetOutcome.Actual(usage)));
                action.accept(chunk);
                return true;
            } catch (final RuntimeException failure) {
                reconcileOnce(reconciled, reservation, classifier.classify(failure));
                throw failure;
            }
        }
    }
}

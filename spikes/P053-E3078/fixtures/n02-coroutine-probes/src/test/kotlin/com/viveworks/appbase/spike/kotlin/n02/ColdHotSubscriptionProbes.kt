package com.viveworks.appbase.spike.kotlin.n02

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import reactor.core.publisher.Flux
import reactor.core.publisher.Sinks
import java.util.concurrent.atomic.AtomicInteger

/**
 * P053-E3078 N02 -- cold-repeated-subscription versus hot-publisher subscription/value-loss
 * probes, one of the Plan's named N02 expected traces ("cold repeated subscriptions and hot
 * publishers record subscription/value loss behavior"). Uses only real Reactor sources
 * (`Flux.defer`, `reactor.core.publisher.Sinks`) bridged through the real `asFlow()` -- no
 * hand-rolled bridge, no custom hot/cold abstraction. None of the 4 named Appbase APIs are
 * themselves hot publishers (confirmed earlier this session: `AbstractReactiveAccessor.mono`/
 * `flux` build fresh `Mono.defer`/`Flux.defer` chains per call, i.e. cold by construction) -- this
 * probes the bridge's interaction with the cold/hot DISTINCTION itself using controlled sources,
 * per the Plan's "controlled publishers... without replacing the real APIs" license, not a claim
 * that any real named API is hot.
 */
class ColdHotSubscriptionProbes {

    @Test
    fun `a cold source re-runs its supplier once per independent subscription, each seeing every value`() = runTest {
        val invocations = AtomicInteger(0)
        val cold = Flux.defer {
            invocations.incrementAndGet()
            Flux.just("a", "b")
        }

        val first = cold.asFlow().collectToList()
        val second = cold.asFlow().collectToList()

        assertEquals(listOf("a", "b"), first)
        assertEquals(listOf("a", "b"), second)
        assertEquals(
            2,
            invocations.get(),
            "a cold source must re-execute its supplier once per subscription (saw ${invocations.get()}) " +
                "-- this is what makes it cold rather than hot, and is the baseline the hot-publisher " +
                "probe below contrasts against",
        )
    }

    @Test
    fun `a hot publisher's late subscriber misses values emitted before it subscribed`() = runTest {
        // directBestEffort() (corrected 2026-12-21, EA-EAP-Appbase domain ruling): the prior
        // onBackpressureBuffer() variant is explicitly warm-up capable and buffers emissions made
        // before the first subscriber attaches, so it could never demonstrate the value-loss this
        // probe is named for -- it was a probe-arrangement defect, not a real bridge finding.
        val hot = Sinks.many().multicast().directBestEffort<String>()

        // Emitted BEFORE anything subscribes. A non-buffering sink has nowhere to put this with
        // zero subscribers, so it must fail outright rather than silently hold it for later --
        // that failure is itself the proof this sink genuinely does not buffer.
        val preSubscribeResult = hot.tryEmitNext("emitted-before-subscribe")
        assertEquals(
            Sinks.EmitResult.FAIL_ZERO_SUBSCRIBER,
            preSubscribeResult,
            "a non-buffering hot sink must reject an emission made with zero subscribers " +
                "(got $preSubscribeResult) -- proving the value has genuinely nowhere to go, not " +
                "that it was silently buffered for a future subscriber",
        )

        val lateSubscriberValues = mutableListOf<String>()
        val job = launch {
            hot.asFlux().asFlow().collect { lateSubscriberValues.add(it) }
        }
        yield() // let the late subscription actually attach
        hot.tryEmitNext("emitted-after-subscribe")
        yield()
        hot.tryEmitComplete()
        job.join()

        assertEquals(
            listOf("emitted-after-subscribe"),
            lateSubscriberValues,
            "a hot publisher's late subscriber should see only values emitted after it subscribed " +
                "-- the opposite of the cold source above, where every subscriber sees every value " +
                "because the supplier reruns from scratch for each one",
        )
    }

    @Test
    fun `two subscribers to the same hot publisher each miss only what was emitted before THEY subscribed`() = runTest {
        val hot = Sinks.many().multicast().onBackpressureBuffer<String>()

        val firstSubscriberValues = mutableListOf<String>()
        val firstJob = launch { hot.asFlux().asFlow().collect { firstSubscriberValues.add(it) } }
        yield()

        hot.tryEmitNext("seen-by-both")

        val secondSubscriberValues = mutableListOf<String>()
        val secondJob = launch { hot.asFlux().asFlow().collect { secondSubscriberValues.add(it) } }
        yield()

        hot.tryEmitNext("seen-by-both-again")
        yield()
        hot.tryEmitComplete()
        firstJob.join()
        secondJob.join()

        assertEquals(listOf("seen-by-both", "seen-by-both-again"), firstSubscriberValues)
        assertEquals(
            listOf("seen-by-both-again"),
            secondSubscriberValues,
            "the second, later subscriber must not see 'seen-by-both', which was emitted before it " +
                "attached -- multicast with no replay buffer, confirmed by this asymmetry between " +
                "the two subscribers' collected lists",
        )
    }

    private suspend fun Flow<String>.collectToList(): List<String> {
        val out = mutableListOf<String>()
        this.collect { out.add(it) }
        return out
    }
}

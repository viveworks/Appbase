package com.viveworks.appbase.spike.kotlin.n02

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono
import reactor.test.publisher.TestPublisher

/**
 * P053-E3078 N02 -- real kotlinx-coroutines-reactor bridge probes, PROTOCOL.md section 6's frozen
 * Current row (Kotlin 2.5.0 / coroutines-reactor 1.11.0 / reactor-core 3.6.8). No hand-rolled
 * bridge anywhere (Plan's N02 deliverable requirement): every suspend call below is the library's
 * own `awaitSingle`/`awaitSingleOrNull`/`asFlow`, unmodified.
 *
 * Per the Plan's "controlled publishers around those public calls add bounded/unbounded and
 * hot/cold Flux, tenant/auth Reactor Context, cancel-before-subscribe, and terminal races without
 * replacing the real APIs" -- these probes use synthetic/controlled sources (`Mono.just/empty/
 * error`, `reactor.test.publisher.TestPublisher`) to exercise the BRIDGE's own semantics in
 * isolation from any live backend, exactly as that sentence licenses. They do not call any of the
 * 4 named Appbase accessor methods directly (that would need a live DB/Redis/ZooKeeper backend,
 * out of scope on this no-local-builds host) -- that live-backend layer is separate, pending
 * follow-on work, noted honestly in N02-PREP.md / FRICTION-LEDGER.md, not silently assumed done.
 *
 * NOT RUN ON THIS HOST (no-local-builds ruling, surefire skipTests=true in pom.xml) -- these are
 * real, compilable probes whose actual pass/fail is the one epic-level hosted CI dispatch, not a
 * claim of local verification.
 */
class CoroutineBridgeProbes {

    // --- Value/empty Mono: awaitSingle vs awaitSingleOrNull (Plan's first expected trace) ------

    @Test
    fun `awaitSingle returns the value on a one-value Mono`() = runTest {
        val value = Mono.just("spike-value").awaitSingle()
        assertEquals("spike-value", value)
    }

    @Test
    fun `awaitSingleOrNull returns the value on a one-value Mono`() = runTest {
        val value = Mono.just("spike-value").awaitSingleOrNull()
        assertEquals("spike-value", value)
    }

    @Test
    fun `awaitSingleOrNull returns null on an empty Mono`() = runTest {
        val value = Mono.empty<String>().awaitSingleOrNull()
        assertNull(value)
    }

    @Test
    fun `awaitSingle throws NoSuchElementException on an empty Mono -- the documented failure mode awaitSingleOrNull avoids`() = runTest {
        val mono = Mono.empty<String>()
        try {
            mono.awaitSingle()
            assertTrue(false, "expected NoSuchElementException, no exception was thrown")
        } catch (e: NoSuchElementException) {
            // This is the real, library-documented distinction the Plan's first expected trace
            // names: awaitSingle's empty-completion failure mode versus awaitSingleOrNull's
            // null-return success mode on the exact same empty Mono.
        }
    }

    // --- Upstream error type and message are preserved through awaitSingle (Plan's second
    // expected trace, corrected 2026-12-21, EA-EAP-Appbase domain ruling, final wording
    // 2026-12-21): awaitSingle's documented contract is to throw the corresponding publisher
    // error -- type and message, not identity or cause topology. Neither is asserted here:
    // object identity was never part of the public contract, and coroutine stack-trace
    // recovery's copied-exception cause chain (it may legitimately retain the original as the
    // copy's own cause) is an implementation detail, not a stable guarantee to test against.
    // The prior assertSame-identity check, and then the assertNull/assertSame-cause checks that
    // replaced it, each named a guarantee the library never made -- probe-contract defects, not
    // real bridge findings.

    @Test
    fun `awaitSingle rethrows the upstream exception with its documented type and message preserved`() = runTest {
        val original = IllegalStateException("spike-induced failure")
        val mono = Mono.error<String>(original)
        try {
            mono.awaitSingle()
            assertTrue(false, "expected the original exception to propagate")
        } catch (e: IllegalStateException) {
            // Type (enforced by the catch clause itself) and message are the whole documented
            // contract being probed here -- identity and cause topology are intentionally not
            // asserted (see above).
            assertEquals(original.message, e.message)
        }
    }

    // --- Cancellation: cancel-before-subscribe and mid-flight cancel propagate upstream --------

    @Test
    fun `cancelling the coroutine Job while suspended in awaitSingle cancels the upstream subscription`() = runTest {
        val publisher = TestPublisher.create<String>()
        lateinit var job: Job
        job = launch {
            // Suspends here; never completes on its own -- the only way out is the Job being
            // cancelled, which must propagate to Reactor's own Subscription#cancel().
            Mono.from(publisher).awaitSingle()
        }
        // Let `launch` actually start and subscribe before cancelling, so this is a genuine
        // mid-flight cancel, not a cancel-before-subscribe race (Plan names both as distinct
        // expected traces; this probe covers the mid-flight one).
        yield()
        job.cancel()
        job.join()
        assertTrue(
            publisher.wasCancelled(),
            "awaitSingle's coroutine cancellation did not propagate to the upstream Reactor subscription",
        )
    }

    @Test
    fun `cancelling the Job before the publisher is ever subscribed never calls onSubscribe`() = runTest {
        val publisher = TestPublisher.create<String>()
        val job = launch(start = CoroutineStart.LAZY) {
            Mono.from(publisher).awaitSingle()
        }
        // LAZY start: cancel before the coroutine body ever runs, so Reactor's subscribe() is
        // never reached at all -- the Plan's distinct "cancel-before-subscribe" trace, not the
        // mid-flight one above.
        job.cancel()
        job.join()
        assertTrue(
            !publisher.wasSubscribed(),
            "subscribe() ran despite the Job being cancelled before start",
        )
    }

    // --- asFlow: basic collection (buffer-size-specific request windows are a follow-up) -------

    @Test
    fun `asFlow collects every element of a bounded Flux in order`() = runTest {
        val collected = Flux.just("a", "b", "c").asFlow().toListProbe()
        assertEquals(listOf("a", "b", "c"), collected)
    }

    private suspend fun Flow<String>.toListProbe(): List<String> {
        val out = mutableListOf<String>()
        this.collect { out.add(it) }
        return out
    }
}

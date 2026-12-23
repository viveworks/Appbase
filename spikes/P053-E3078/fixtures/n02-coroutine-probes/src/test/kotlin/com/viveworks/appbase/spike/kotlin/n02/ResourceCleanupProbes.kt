package com.viveworks.appbase.spike.kotlin.n02

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import reactor.core.publisher.Mono
import reactor.test.publisher.TestPublisher
import java.util.concurrent.atomic.AtomicInteger

/**
 * P053-E3078 N02 -- resource-cleanup-exactly-once probes, mirroring the EXACT real
 * `Mono.usingWhen(resourceSupplier, resourceClosure, asyncCleanup)` 3-arg shape used by
 * `ReactiveRedisAccessor.command`/`commandMany` and `ReactiveZooKeeperAccessor.command` (confirmed
 * by direct source read, 2026-12-21: both call sites use the single-cleanup-function overload,
 * not the 5-arg complete/error/cancel-split overload) -- see `../../N02-PREP.md` point 2.
 *
 * A synthetic resource with an `AtomicInteger` cleanup counter stands in for the real pooled
 * integration service (`svc::finalizeOperation`), per the Plan's "controlled publishers...
 * without replacing the real APIs" license -- this probes the BRIDGE's (awaitSingle's)
 * interaction with `usingWhen`'s own cancel-safety, not whether `finalizeOperation` itself works
 * (it's real Appbase code, not this spike's concern).
 */
class ResourceCleanupProbes {

    private class SyntheticResource(val cleanupCount: AtomicInteger) {
        fun release() {
            cleanupCount.incrementAndGet()
        }
    }

    @Test
    fun `usingWhen cleanup runs exactly once on successful completion`() = runTest {
        val cleanupCount = AtomicInteger(0)
        val resource = Mono.usingWhen(
            Mono.fromSupplier { SyntheticResource(cleanupCount) },
            { res: SyntheticResource -> Mono.just("spike-work-done") },
            { res: SyntheticResource -> Mono.fromRunnable<Void> { res.release() } },
        )

        val value = resource.awaitSingle()

        assertEquals("spike-work-done", value)
        assertEquals(1, cleanupCount.get(), "cleanup ran ${cleanupCount.get()} times, expected exactly once")
    }

    @Test
    fun `usingWhen cleanup runs exactly once on upstream error`() = runTest {
        val cleanupCount = AtomicInteger(0)
        val resource = Mono.usingWhen(
            Mono.fromSupplier { SyntheticResource(cleanupCount) },
            { res: SyntheticResource -> Mono.error<String>(IllegalStateException("spike-induced failure")) },
            { res: SyntheticResource -> Mono.fromRunnable<Void> { res.release() } },
        )

        try {
            resource.awaitSingle()
            assertTrue(false, "expected the induced failure to propagate")
        } catch (e: IllegalStateException) {
            // Expected -- the point of this probe is the cleanup count below, not this catch.
        }

        assertEquals(1, cleanupCount.get(), "cleanup ran ${cleanupCount.get()} times, expected exactly once")
    }

    @Test
    fun `usingWhen cleanup runs exactly once when the coroutine is cancelled mid-flight`() = runTest {
        val cleanupCount = AtomicInteger(0)
        val publisher = TestPublisher.create<String>()
        val resource = Mono.usingWhen(
            Mono.fromSupplier { SyntheticResource(cleanupCount) },
            { res: SyntheticResource -> Mono.from(publisher) },
            { res: SyntheticResource -> Mono.fromRunnable<Void> { res.release() } },
        )

        val job = launch { resource.awaitSingle() }
        yield() // let the resourceSupplier run and the inner publisher actually subscribe
        job.cancel()
        job.join()

        assertTrue(publisher.wasCancelled(), "the inner publisher was never cancelled")
        assertEquals(
            1,
            cleanupCount.get(),
            "cleanup ran ${cleanupCount.get()} times on cancellation, expected exactly once -- " +
                "this is the real thing N02-PREP.md point 2 names as worth probing: that " +
                "awaitSingle's coroutine cancellation actually reaches usingWhen's asyncCancel " +
                "path, not just that the Java-level contract exists",
        )
    }

    @Test
    fun `usingWhen never borrows the resource at all when cancelled before subscribe`() = runTest {
        val cleanupCount = AtomicInteger(0)
        var resourceSupplierRan = false
        val publisher = TestPublisher.create<String>()
        val resource = Mono.usingWhen(
            Mono.fromSupplier {
                resourceSupplierRan = true
                SyntheticResource(cleanupCount)
            },
            { res: SyntheticResource -> Mono.from(publisher) },
            { res: SyntheticResource -> Mono.fromRunnable<Void> { res.release() } },
        )

        val job = launch(start = CoroutineStart.LAZY) { resource.awaitSingle() }
        job.cancel()
        job.join()

        assertTrue(!resourceSupplierRan, "the resource was borrowed despite cancellation before start")
        assertEquals(0, cleanupCount.get(), "cleanup ran despite the resource never having been borrowed")
    }
}

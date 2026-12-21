package com.viveworks.appbase.spike.kotlin.n02

import kotlinx.coroutines.reactor.ReactorContext
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.mono
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import reactor.core.publisher.Mono
import reactor.util.context.Context

/**
 * P053-E3078 N02 -- Reactor `Context` <-> coroutine `ReactorContext` bidirectional visibility,
 * one of the Plan's named N02 expected traces ("Reactor Context and coroutine ReactorContext are
 * visible in both directions"). Uses only the real `kotlinx.coroutines.reactor.mono` builder and
 * `kotlinx.coroutines.reactor.ReactorContext` element -- no hand-rolled bridge.
 *
 * Tenant/auth-style Reactor Context is exactly the shape the Plan names for N02's controlled-
 * publisher traces (a stand-in for a real per-request tenant id flowing through the reactive
 * chain); the key/value pair here is synthetic for the same reason the other probes' sources are
 * synthetic -- it is the propagation mechanism being probed, not a specific tenant-context value
 * from the real 4 named APIs (none of which read Reactor Context themselves, per direct source
 * read of `AbstractReactiveAccessor` -- see `N02-PREP.md`; this probe is bridge-level only).
 */
class ReactorContextProbes {

    @Test
    fun `a Context value written downstream via contextWrite is visible inside the coroutine body as ReactorContext`() = runTest {
        val seenInsideCoroutine = mono {
            // Direction 1: Reactor Context -> coroutine. The mono{} builder subscribes with
            // Mono.deferContextual internally, so whatever Context is present at subscribe time
            // (set by the downstream contextWrite below -- Reactor Context propagates upstream
            // from downstream writes) is what ReactorContext exposes here.
            coroutineContext[ReactorContext]?.context?.getOrDefault("tenant-id", "absent")
        }.contextWrite(Context.of("tenant-id", "spike-tenant-42"))
            .awaitSingle()

        assertEquals("spike-tenant-42", seenInsideCoroutine)
    }

    @Test
    fun `a ReactorContext element entered via withContext is visible downstream via Reactor's own Context`() = runTest {
        // Direction 2: coroutine context -> Reactor (corrected 2026-12-21, EA-EAP-Appbase domain
        // ruling). Reactor Context is subscriber-bound and flows from downstream toward upstream
        // -- supplying a ReactorContext element to the UPSTREAM mono(context) {} builder can
        // never make it visible to a LATER DOWNSTREAM operator's deferContextual; that arrangement
        // tested the wrong direction entirely, a probe-contract defect, not a real bridge finding.
        // The real bridge direction: entering ReactorContext via withContext around an await call
        // supplies that Context to the Mono being subscribed, which IS visible to deferContextual
        // inside that same Mono -- no special coroutine-side API on the reading side, the whole
        // point of using the real Context type as the carrier.
        val probe = Mono.deferContextual { ctx -> Mono.just(ctx.getOrDefault("tenant-id", "absent") as String) }

        val seenDownstreamInReactor = withContext(ReactorContext(Context.of("tenant-id", "spike-tenant-99"))) {
            probe.awaitSingle()
        }

        assertEquals("spike-tenant-99", seenDownstreamInReactor)
    }

    @Test
    fun `absence of any written Context is the documented default, not an exception`() = runTest {
        // No contextWrite anywhere in this chain -- confirms the "absent" fallback path itself
        // works (i.e. the two assertions above are testing real propagation, not a getOrDefault
        // that always silently returns the default regardless of what's actually in the Context).
        val seenInsideCoroutine = mono {
            coroutineContext[ReactorContext]?.context?.getOrDefault("tenant-id", "absent")
        }.awaitSingle()

        assertEquals("absent", seenInsideCoroutine)
    }
}

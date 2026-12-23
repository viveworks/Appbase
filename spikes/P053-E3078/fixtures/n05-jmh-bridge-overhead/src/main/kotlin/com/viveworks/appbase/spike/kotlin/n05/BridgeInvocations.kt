package com.viveworks.appbase.spike.kotlin.n05

import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactive.asFlow
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import kotlinx.coroutines.runBlocking
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/**
 * Blocking, Java-callable wrappers around the three named `kotlinx-coroutines-reactor`/
 * `kotlinx-coroutines-reactive` bridge entry points N05 measures the overhead of
 * (`awaitSingle`, `awaitSingleOrNull`, `asFlow`) -- per the merged Plan's N05 section. JMH's
 * bytecode generator targets `javac`, so the `@Benchmark` methods are written in Java
 * ([BridgeOverheadBenchmarks]); this is the one Kotlin file in this fixture, and every call it
 * makes goes through the real bridge functions, never a hand-rolled reimplementation --
 * `asFlow` is `kotlinx.coroutines.reactive.asFlow`, not `.reactor`, confirmed the same way N02's
 * probes confirmed it (direct `javap` inspection of the published jar).
 *
 * **Every direct-Reactor control below is also wrapped in its own `runBlocking { ... }`,
 * identical in shape to the bridge arms' own wrapper.** Per EA-EAP-Appbase's 2026-12-21T23:50:00Z
 * review: without this, a bare `Mono.block()`/`Flux.collectList().block()` control pays no
 * coroutine-builder/event-loop cost at all, so the measured delta would include that whole fixed
 * cost as if it were the bridge's own overhead -- not the Plan's *incremental* bridge overhead.
 * With this wrapper on both sides, the only difference between e.g. `viaRunBlockingMonoBlock`
 * and `viaAwaitSingle` is the one call each makes *inside* an otherwise-identical `runBlocking`
 * scope: `.block()` (classic blocking) versus `.awaitSingle()` (the suspending bridge call).
 */
object BridgeInvocations {
    @JvmStatic
    fun viaAwaitSingle(mono: Mono<String>): String = runBlocking { mono.awaitSingle() }

    @JvmStatic
    fun viaAwaitSingleOrNull(mono: Mono<String>): String? = runBlocking { mono.awaitSingleOrNull() }

    @JvmStatic
    fun viaAsFlow(flux: Flux<String>): List<String> = runBlocking { flux.asFlow().toList() }

    /** The common Mono control, run through the same `runBlocking` wrapper as the two
     * single-value bridge arms above -- isolates `.block()` versus `.awaitSingle()`/
     * `.awaitSingleOrNull()` as the only remaining difference. */
    @JvmStatic
    fun viaRunBlockingMonoBlock(mono: Mono<String>): String = runBlocking { mono.block()!! }

    /** The Flux control, run through the same `runBlocking` wrapper as `viaAsFlow` -- isolates
     * `.collectList().block()` versus `.asFlow().toList()` as the only remaining difference. */
    @JvmStatic
    fun viaRunBlockingFluxCollect(flux: Flux<String>): List<String> = runBlocking { flux.collectList().block()!! }
}

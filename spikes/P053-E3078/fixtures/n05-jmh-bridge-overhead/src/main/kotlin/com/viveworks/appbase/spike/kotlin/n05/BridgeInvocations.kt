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
 */
object BridgeInvocations {
    @JvmStatic
    fun viaAwaitSingle(mono: Mono<String>): String = runBlocking { mono.awaitSingle() }

    @JvmStatic
    fun viaAwaitSingleOrNull(mono: Mono<String>): String? = runBlocking { mono.awaitSingleOrNull() }

    @JvmStatic
    fun viaAsFlow(flux: Flux<String>): List<String> = runBlocking { flux.asFlow().toList() }
}

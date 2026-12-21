package com.viveworks.appbase.spike.kotlin.n05;

import java.util.List;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.infra.Blackhole;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * P053-E3078 N05 -- 6 benchmark arms per the merged Plan's N05 section: a no-op harness-overhead
 * baseline, two direct-Reactor fixed-payload controls, and the three named
 * kotlinx-coroutines-reactor/-reactive bridge entry points this epic investigates. Every arm
 * consumes an in-memory fixed payload only -- no network, no disk, no database anywhere in this
 * class, per the Plan's "separated from remote I/O" / "Remote calls are excluded from benchmark
 * arms."
 */
@BenchmarkMode({Mode.Throughput, Mode.SampleTime})
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
public class BridgeOverheadBenchmarks {

    private static final String PAYLOAD = "n05-jmh-fixed-payload";
    private static final List<String> PAYLOAD_LIST = List.of(
            "n05-0", "n05-1", "n05-2", "n05-3", "n05-4", "n05-5", "n05-6", "n05-7",
            "n05-8", "n05-9", "n05-10", "n05-11", "n05-12", "n05-13", "n05-14", "n05-15");

    /** Harness-overhead-only baseline: no Mono/Flux/coroutine involved at all. */
    @Benchmark
    public void noop(Blackhole blackhole) {
        blackhole.consume(PAYLOAD);
    }

    /** Direct-Reactor control for the single-value arms below. */
    @Benchmark
    public String reactorMonoBlock() {
        return Mono.just(PAYLOAD).block();
    }

    @Benchmark
    public String coroutineAwaitSingle() {
        return BridgeInvocations.viaAwaitSingle(Mono.just(PAYLOAD));
    }

    @Benchmark
    public String coroutineAwaitSingleOrNull() {
        return BridgeInvocations.viaAwaitSingleOrNull(Mono.just(PAYLOAD));
    }

    /** Direct-Reactor control for the many-value arm below. */
    @Benchmark
    public List<String> reactorFluxCollect() {
        return Flux.fromIterable(PAYLOAD_LIST).collectList().block();
    }

    @Benchmark
    public List<String> coroutineAsFlow() {
        return BridgeInvocations.viaAsFlow(Flux.fromIterable(PAYLOAD_LIST));
    }
}

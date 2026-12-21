package com.viveworks.appbase.spike.kotlin.n03

import com.viveworks.appbase.bootstrap.reactornetty.server.NettyWebExchange
import com.viveworks.appbase.client.service.redis.reactive.ReactiveRedisAccessor
import com.viveworks.appbase.client.service.zookeeper.accessor.reactive.ReactiveZooKeeperAccessor
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull

/**
 * P053-E3078 N03 -- identical source (byte-for-byte, same as the `maven-current` sibling) that
 * must compile unchanged under BOTH PROTOCOL.md section 6 frozen rows, per the Plan's N03
 * verification requirement ("Kotlin sources also recompile against the candidate for option
 * (c)"). Deliberately source-identical to its sibling: source-compatibility is verified by this
 * file compiling against both the Minimum (Kotlin 2.4.0) and Current (2.5.0) toolchains without
 * any edit, not by two different files that happen to both compile.
 *
 * Exercises the real named APIs AND the real `kotlinx-coroutines-reactor` bridge together
 * (unlike N01's BaselineConsumer, which is plain-Java-interop-only), since N03's own job is
 * confirming the frozen Kotlin/coroutines/Reactor/JDK combination as a whole, not either half
 * alone.
 *
 * Structural scaffold only: this proves SOURCE compiles identically at both rows once a real
 * Kotlin/Maven toolchain actually runs it (hosted CI, not this host). It does not itself
 * produce dependency-resolution/lock output, an ABI dump, or a binary-compatibility result --
 * those are separate N03 deliverables needing real execution, not fabricated here.
 */
class CompatConsumer {

    suspend fun zkGetDataViaBridge(accessor: ReactiveZooKeeperAccessor): ByteArray? =
        accessor.getData("n03-compat-get-data", "/spike/n03-node").awaitSingleOrNull()

    suspend fun redisCommandViaBridge(accessor: ReactiveRedisAccessor): String =
        accessor.command("n03-compat-get") { commands -> commands.get("n03-compat-key") }
            .awaitSingle()

    suspend fun exchangeReadBodyViaBridge(exchange: NettyWebExchange): ByteArray? =
        exchange.readBody().awaitSingleOrNull()
}

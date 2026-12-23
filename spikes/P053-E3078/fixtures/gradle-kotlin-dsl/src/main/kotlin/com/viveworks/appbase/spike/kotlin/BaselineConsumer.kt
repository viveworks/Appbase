package com.viveworks.appbase.spike.kotlin

import com.viveworks.appbase.bootstrap.reactornetty.server.NettyWebExchange
import com.viveworks.appbase.client.service.r2dbc.accessor.reactive.ReactiveR2dbcAccessor
import com.viveworks.appbase.client.service.redis.reactive.ReactiveRedisAccessor
import com.viveworks.appbase.client.service.zookeeper.accessor.reactive.ReactiveZooKeeperAccessor
import reactor.core.publisher.Flux
import reactor.core.publisher.Mono

/**
 * P053-E3078 N01 baseline consumer. Exercises the 12 real signatures frozen in
 * ../../PROTOCOL.md §2 with no coroutine adapter at all (plain Java interop, as N01 requires --
 * N02 adds the `kotlinx-coroutines-reactor` bridge). Every accessor/exchange instance is taken
 * as a constructor-injected parameter rather than built here: this file's only job is proving
 * *compile-time* Kotlin-call-site friction, never running a live DB/Redis/ZooKeeper/HTTP
 * round-trip -- that would be integration-test scope, not this spike's N01 baseline.
 */
class BaselineConsumer {

    // --- ReactiveR2dbcAccessor (PROTOCOL.md §2 rows 1-3) --------------------------------------

    /**
     * F001 (FRICTION-LEDGER.md): op/sql/mapper/binds are all positional -- no `-parameters` flag
     * on the real Appbase build means Kotlin cannot name any of them. Separately: `mapper` is a
     * JDK SAM (`BiFunction<Row, RowMetadata, T>`), but it sits BEFORE the trailing `Object...
     * binds` vararg, so Kotlin's trailing-lambda SAM-conversion sugar cannot be used here --
     * the mapper lambda has to be passed positionally, inline, like any other argument.
     */
    fun r2dbcQuery(accessor: ReactiveR2dbcAccessor): Flux<String> =
        accessor.query(
            "spike-select",
            "select id from t where id = ?",
            { row, _ -> row.get(0, String::class.java) },
            1,
        )

    fun r2dbcUpdate(accessor: ReactiveR2dbcAccessor): Mono<Long> =
        accessor.update("spike-update", "update t set v = ? where id = ?", "x", 1)

    /**
     * `work` is `java.util.function.Function<ReactiveSqlSession, Publisher<T>>` with no vararg
     * after it, so Kotlin's trailing-lambda SAM conversion DOES apply cleanly here -- a useful
     * contrast with `query` above: the same JDK-SAM friction class produces different ergonomics
     * depending on vararg placement, which is itself a recordable observation, not noise.
     */
    fun r2dbcInTransaction(accessor: ReactiveR2dbcAccessor): Mono<Long> =
        accessor.inTransaction("spike-tx") { session ->
            session.update("update t set v = 1 where id = ?", 1)
        }

    // --- ReactiveRedisAccessor (PROTOCOL.md §2 rows 4-5) --------------------------------------

    fun redisCommand(accessor: ReactiveRedisAccessor): Mono<String> =
        accessor.command("spike-get") { commands -> commands.get("spike-key") }

    fun redisCommandMany(accessor: ReactiveRedisAccessor): Flux<String> =
        accessor.commandMany("spike-keys") { commands -> commands.keys("spike-*") }

    // --- ReactiveZooKeeperAccessor (PROTOCOL.md §2 rows 6-8) ----------------------------------

    fun zkGetData(accessor: ReactiveZooKeeperAccessor): Mono<ByteArray> =
        accessor.getData("spike-get-data", "/spike/node")

    fun zkDelete(accessor: ReactiveZooKeeperAccessor): Mono<Void> =
        accessor.delete("spike-delete", "/spike/node")

    fun zkGetChildren(accessor: ReactiveZooKeeperAccessor): Mono<List<String>> =
        accessor.getChildren("spike-children", "/spike")

    // --- NettyWebExchange (PROTOCOL.md §2 rows 9-12) ------------------------------------------

    fun exchangeReadBody(exchange: NettyWebExchange): Mono<ByteArray> = exchange.readBody()

    fun exchangeWriteJson(exchange: NettyWebExchange, body: Any): Mono<Void> = exchange.writeJson(body)

    fun exchangeWriteStream(exchange: NettyWebExchange, body: Flux<String>): Mono<Void> =
        exchange.writeStream(body)

    /**
     * F002 (FRICTION-LEDGER.md): `queryParam` is `javax.annotation.Nullable`-annotated at the
     * method level, not a type-use/JSpecify annotation. With this fixture's pom
     * (`-Xjsr305=strict`), Kotlin treats the return as `String?` and the null-check below is
     * mandatory -- removing the pom flag (leaving JSR-305 at its Kotlin default of "warn") would
     * let the identical call compile as a raw platform type (`String!`) with NO forced
     * null-check, which is the real correctness hazard this fixture exists to surface rather
     * than hide.
     */
    fun exchangeQueryParamLength(exchange: NettyWebExchange, name: String): Int =
        exchange.queryParam(name)?.length ?: 0
}

package com.viveworks.appbase.example.reactornetty

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.viveworks.appbase.bootstrap.reactornetty.configuration.ReactorNettyAppbaseWebServerConfiguration
import com.viveworks.appbase.bootstrap.reactornetty.server.AppbaseRouteRegistry
import com.viveworks.appbase.bootstrap.reactornetty.server.ReactorNettyAppbaseWebServer
import jakarta.persistence.EntityManagerFactory
import jakarta.persistence.Persistence
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.reactor.ReactorContext
import kotlinx.coroutines.reactor.awaitSingle
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import reactor.core.publisher.Mono
import reactor.core.publisher.Sinks
import reactor.netty.ByteBufFlux
import reactor.netty.http.client.HttpClient
import reactor.util.context.Context
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * P09-E3078 N04 -- a `kotlinx-coroutines-reactor` coroutine showcase built on this module's own
 * real, already-shipped example (`TasksEndpoint`/`ReactorNettyAppbaseWebServer`, the published
 * `com.viveworks.appbase` 1.0.0 coordinates), not a synthetic probe in isolation.
 *
 * **This file is an example, not a supported adapter API.** It demonstrates how an application
 * author can drive the real Appbase Reactor Netty server with `kotlinx-coroutines-reactor`
 * (`awaitSingle`, `withContext(ReactorContext(...))`) -- it does not ship, is not a published
 * artifact, and is not a bridge Appbase guarantees or maintains. The three additional routes
 * below (`/tasks/slow`, `/tasks/with-resource`, `/tasks/echo-title`) are test-only scaffolding
 * registered via the real, public `AppbaseRouteRegistry` API precisely to give the coroutine
 * assertions something deterministic to exercise; no existing production Java file in this
 * module (`Task`, `TasksEndpoint`) is modified.
 *
 * Real network I/O throughout (an actual socket on a random port, an actual embedded H2 + JPA
 * persistence unit) -- same style as the existing `TasksQuickstartSmokeTest`, never a mock --
 * so this uses `runBlocking`, not `runTest`'s virtual time, and every route that must not race
 * on wall-clock timing is built so a human/coroutine action (not a sleep) is what resolves it.
 */
@Timeout(value = 10, unit = TimeUnit.SECONDS)
class CoroutineShowcaseTest {

    private lateinit var entityManagerFactory: EntityManagerFactory
    private lateinit var server: ReactorNettyAppbaseWebServer
    private val cleanupCount = AtomicInteger(0)
    private val slowSink: Sinks.One<String> = Sinks.one()

    @BeforeEach
    fun startServer() {
        entityManagerFactory = Persistence.createEntityManagerFactory("tasks-quickstart")

        val registry = AppbaseRouteRegistry()
        TasksEndpoint.register(registry, entityManagerFactory, ObjectMapper())

        // Never resolves on its own -- only `slowSink.tryEmitValue(...)` (never called in the
        // cancellation test below) or cancellation itself can end a subscription to this route.
        registry.route("GET", "/tasks/slow") { exchange ->
            slowSink.asMono().flatMap { payload -> exchange.writeJson(mapOf("payload" to payload)) }
        }

        // Mirrors N02's `ResourceCleanupProbes` pattern (`Mono.usingWhen`, a counted synthetic
        // resource) but now exercised through one real HTTP round trip to a real running server,
        // not an in-process Mono alone.
        registry.route("POST", "/tasks/with-resource") { exchange ->
            Mono.usingWhen(
                Mono.fromSupplier { Any() },
                { _: Any -> Mono.just("resource-work-done") },
                { _: Any -> Mono.fromRunnable<Void> { cleanupCount.incrementAndGet() } },
            ).flatMap { result -> exchange.writeJson(mapOf("result" to result)) }
        }

        // Plain echo: the point of the Context test below is that the *client's* coroutine-side
        // Context already resolved into real request bytes before they ever left the process --
        // Reactor `Context` itself never crosses the network, only the value it produced does.
        registry.route("POST", "/tasks/echo-title") { exchange ->
            exchange.readBody().flatMap { bytes -> exchange.writeJson(mapOf("echoedTitle" to String(bytes, Charsets.UTF_8))) }
        }

        server = ReactorNettyAppbaseWebServer(
            ReactorNettyAppbaseWebServerConfiguration.builder().host("127.0.0.1").port(0).build(),
            registry,
            listOf(),
            ObjectMapper(),
        )
        server.start()
    }

    @AfterEach
    fun stopServer() {
        if (server.isStarted) {
            server.stop()
        }
        entityManagerFactory.close()
    }

    @Test
    fun `cancelling the coroutine before the server responds cancels the real underlying HTTP subscription`() = runBlocking {
        val cancelled = AtomicBoolean(false)
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            client().get().uri("/tasks/slow")
                .responseSingle { response, bytes -> toResult(response, bytes) }
                .doOnCancel { cancelled.set(true) }
                .awaitSingle()
        }

        // UNDISPATCHED guarantees the coroutine already ran up to (and subscribed at) its first
        // suspension point before `launch` returns here -- the real subscription to the
        // never-resolving `/tasks/slow` route has already started, deterministically, before
        // this cancel is issued. No sleep, no timing race: the route can only end via this
        // cancel or `slowSink.tryEmitValue`, which this test never calls.
        job.cancel()
        job.join()

        assertTrue(job.isCancelled, "the coroutine job was not left in a cancelled state")
        assertTrue(cancelled.get(), "the real client-side HTTP subscription was never cancelled")
    }

    @Test
    fun `a real round trip through the server's own usingWhen releases the resource exactly once`() = runBlocking {
        val response = post("/tasks/with-resource", "{}")

        assertEquals(200, response.status)
        assertEquals("resource-work-done", readJson(response.body).get("result").asText())
        assertEquals(1, cleanupCount.get(), "cleanup ran ${cleanupCount.get()} times, expected exactly once")
    }

    @Test
    fun `a ReactorContext value entered via withContext reaches the real bytes sent to the real server`() = runBlocking {
        // Resolved by the real subscription inside `withContext` below, before anything is sent
        // over the wire -- this is the coroutine-to-Reactor direction already proven in N02's
        // ReactorContextProbes: `withContext(ReactorContext(...)) { ... }` makes the entered
        // Context visible to every Reactor operator subscribed within that scope, including one
        // nested inside the request body this builds.
        val requestBody: Mono<String> =
            Mono.deferContextual { ctx -> Mono.just(ctx.getOrDefault("x-tenant-id", "absent") as String) }

        val response = withContext(ReactorContext(Context.of("x-tenant-id", "spike-tenant-showcase"))) {
            client().post().uri("/tasks/echo-title")
                .send(ByteBufFlux.fromString(requestBody))
                .responseSingle { resp, bytes -> toResult(resp, bytes) }
                .awaitSingle()
        }

        assertEquals(200, response.status)
        assertEquals("spike-tenant-showcase", readJson(response.body).get("echoedTitle").asText())
    }

    @Test
    fun `a request for a nonexistent task surfaces the real 404 deterministically through the bridge`() = runBlocking {
        val response = get("/tasks/item?id=999999")

        assertEquals(404, response.status)
        assertEquals("not found", readJson(response.body).get("error").asText())
    }

    private data class Result(val status: Int, val body: String)

    private fun client(): HttpClient = HttpClient.create().host("127.0.0.1").port(server.port)

    private fun toResult(
        response: reactor.netty.http.client.HttpClientResponse,
        bytes: reactor.netty.ByteBufMono,
    ): Mono<Result> = bytes.asString().defaultIfEmpty("").map { text -> Result(response.status().code(), text) }

    private suspend fun get(uri: String): Result =
        client().get().uri(uri).responseSingle { response, bytes -> toResult(response, bytes) }.awaitSingle()

    private suspend fun post(uri: String, body: String): Result =
        client().post().uri(uri)
            .send(ByteBufFlux.fromString(Mono.just(body)))
            .responseSingle { response, bytes -> toResult(response, bytes) }
            .awaitSingle()

    private fun readJson(text: String): JsonNode =
        try {
            ObjectMapper().readTree(text)
        } catch (exception: IOException) {
            throw AssertionError("invalid JSON response: $text", exception)
        }
}

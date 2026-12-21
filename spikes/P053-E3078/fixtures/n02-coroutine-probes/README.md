# P053-E3078 N02 coroutine-bridge probes

Standalone Maven project, `p053-e3078-n02-coroutine-probes`, `0.0.0-spike`. Not a module of the
root reactor — see `../../ISOLATION.md`. Read `../../PROTOCOL.md` first (this fixture pins its
frozen Current toolchain row exactly) and `../../N02-PREP.md` (the `AbstractReactiveAccessor`
facts this probe set is designed around).

## What this is, and what it is not yet

Real, non-published probes using only `kotlinx-coroutines-reactor`'s own `awaitSingle`,
`awaitSingleOrNull`, and `kotlinx-coroutines-reactive`'s `asFlow` (the module
`kotlinx-coroutines-reactor` itself transitively depends on for its `Publisher`-level Flow
conversion — corrected 2026-12-21, see `../../ISOLATION.md`; `kotlinx.coroutines.reactor` itself
only provides the opposite direction, `Flow.asFlux()`) (Plan's N02 deliverable: "no hand-rolled
bridge") against
**synthetic/controlled sources** (`Mono.just/empty/error`, `reactor.test.publisher.TestPublisher`)
— per the Plan's "controlled publishers around those public calls... without replacing the real
APIs" license, these exercise the bridge's own semantics in isolation, not a live DB/Redis/
ZooKeeper backend (out of scope on this no-local-builds host).

**Currently covered:**

`CoroutineBridgeProbes.kt` — value/empty-`Mono` distinction between `awaitSingle` (throws
`NoSuchElementException` on empty) and `awaitSingleOrNull` (returns `null`); the upstream
error's documented type and message preserved through `awaitSingle` (corrected 2026-12-21,
final wording 2026-12-21: identity and cause topology are intentionally not asserted — object
identity is not part of `awaitSingle`'s documented contract, and the observed copied exception
from coroutine stack-trace recovery may retain the original as its cause, but that cause chain
is an implementation detail, not part of the probe contract; the prior assertSame-identity
check, and the assertNull/assertSame-cause checks that replaced it, each named a guarantee the
library never made, see `../../ISOLATION.md`);
mid-flight coroutine cancellation propagating to the upstream Reactor `Subscription#cancel()`
(via `TestPublisher.wasCancelled()`); cancel-before-subscribe never reaching `onSubscribe` at all
(via `CoroutineStart.LAZY` + `TestPublisher.wasSubscribed()`); basic ordered `asFlow` collection
over a bounded `Flux`.

`ResourceCleanupProbes.kt` — mirrors the EXACT real `Mono.usingWhen(resourceSupplier,
resourceClosure, asyncCleanup)` 3-arg shape used by `ReactiveRedisAccessor.command`/`commandMany`
and `ReactiveZooKeeperAccessor.command` (confirmed by direct source read, not guessed), with a
synthetic resource + `AtomicInteger` cleanup counter standing in for the real pooled service's
`finalizeOperation`. Asserts cleanup runs **exactly once** on success, on upstream error, and on
mid-flight coroutine cancellation (the real thing `N02-PREP.md` point 2 names as worth probing:
that `awaitSingle`'s cancellation actually reaches `usingWhen`'s cancel path through the bridge,
not just that the Java-level contract exists) — plus a fourth case confirming the resource is
never even borrowed when cancelled before subscribe.

`ReactorContextProbes.kt` — the Plan's "Reactor Context and coroutine ReactorContext are visible
in both directions" trace, using only the real `kotlinx.coroutines.reactor.mono`/`awaitSingle`
and `ReactorContext` element (no hand-rolled bridge). Direction 1: a `Context` value set via a
downstream `.contextWrite()` is visible inside the `mono {}` builder's body through
`coroutineContext[ReactorContext]`. Direction 2 (corrected 2026-12-21: Reactor Context is
subscriber-bound and flows from downstream toward upstream, so supplying it to the upstream
`mono(context) {}` builder could never reach a later downstream operator — see
`../../ISOLATION.md`): a `ReactorContext` element entered via `withContext(...)` around an
`awaitSingle()` call is visible to that same `Mono`'s `Mono.deferContextual` downstream. A third
case confirms the "absent" default path itself works, so the first two aren't just always
returning their fallback value regardless of propagation.

`ColdHotSubscriptionProbes.kt` — the Plan's "cold repeated subscriptions and hot publishers
record subscription/value loss behavior" trace, using only real Reactor sources (`Flux.defer`,
`reactor.core.publisher.Sinks`) through the real `asFlow()`. A cold `Flux.defer` source re-runs
its supplier once per independent subscription, each seeing every value; a non-buffering hot
`Sinks.many().multicast().directBestEffort()` publisher rejects an emission made with zero
subscribers (`FAIL_ZERO_SUBSCRIBER`, corrected 2026-12-21: the prior `onBackpressureBuffer()`
variant is explicitly warm-up capable and would have buffered the pre-subscription emission
instead of losing it — see `../../ISOLATION.md`) and its late subscriber then misses whatever
was emitted before it attached, confirmed with both a single-late-subscriber case and a
two-subscriber asymmetry case (each subscriber sees only what was emitted after IT attached).

**Not yet covered** (real, disclosed gaps, not silently assumed done — Plan's remaining expected
traces for N02): `asFlow`'s exact request windows at buffer sizes 0/rendezvous/1/16/64;
slow-collector in-flight discard; the resource-cleanup probes above use a synthetic resource, not
yet the real 4 named APIs themselves (would need a live backend). **F003 is retracted** (see
`FRICTION-LEDGER.md`) — `ReactiveZooKeeperAccessor.command` needs no special bridge at all; it
was an error in this session's own earlier analysis, not a real gap to cover here.

## Toolchain

Kotlin `2.5.0`, `kotlinx-coroutines-reactor 1.11.0`, `reactor-core 3.6.8`, JDK `25` —
`PROTOCOL.md` §6's frozen Current row, not independently re-chosen here. Not run on this host
(no-local-builds ruling). `maven-surefire-plugin` is pinned to `3.5.6` (the root reactor's own
version family — a standalone pom otherwise falls back to a default plugin binding too old for
JUnit Platform auto-detection) with no `skipTests` override, so the `n01-n02-real-hosted-evidence`
hosted CI job (`.github/workflows/ci-verify.yml`) actually executes these — the real surefire
report, not an assumption, is the evidence of record.

## See also

- `../../PROTOCOL.md` §6 — the frozen toolchain row this fixture pins.
- `../../N02-PREP.md` — the `AbstractReactiveAccessor` facts motivating several of these probes.
- `../../FRICTION-LEDGER.md` — F003's retraction note.

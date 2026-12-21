# P053-E3078 N02 coroutine-bridge probes

Standalone Maven project, `p053-e3078-n02-coroutine-probes`, `0.0.0-spike`. Not a module of the
root reactor — see `../../ISOLATION.md`. Read `../../PROTOCOL.md` first (this fixture pins its
frozen Current toolchain row exactly) and `../../N02-PREP.md` (the `AbstractReactiveAccessor`
facts this probe set is designed around).

## What this is, and what it is not yet

Real, non-published probes using only `kotlinx-coroutines-reactor`'s own `awaitSingle`,
`awaitSingleOrNull`, and `asFlow` (Plan's N02 deliverable: "no hand-rolled bridge") against
**synthetic/controlled sources** (`Mono.just/empty/error`, `reactor.test.publisher.TestPublisher`)
— per the Plan's "controlled publishers around those public calls... without replacing the real
APIs" license, these exercise the bridge's own semantics in isolation, not a live DB/Redis/
ZooKeeper backend (out of scope on this no-local-builds host).

**Currently covered** (see `CoroutineBridgeProbes.kt`, one JUnit5 test per trace):
value/empty-`Mono` distinction between `awaitSingle` (throws `NoSuchElementException` on empty)
and `awaitSingleOrNull` (returns `null`); upstream error identity preserved exactly (`assertSame`,
not just type/message equality) through `awaitSingle`; mid-flight coroutine cancellation
propagating to the upstream Reactor `Subscription#cancel()` (via `TestPublisher.wasCancelled()`);
cancel-before-subscribe never reaching `onSubscribe` at all (via `CoroutineStart.LAZY` +
`TestPublisher.wasSubscribed()`); basic ordered `asFlow` collection over a bounded `Flux`.

**Not yet covered** (real, disclosed gaps, not silently assumed done — Plan's remaining expected
traces for N02): `asFlow`'s exact request windows at buffer sizes 0/rendezvous/1/16/64; slow-
collector in-flight discard; cold-repeated-subscription versus hot-publisher subscription/value
loss; Reactor `Context` and coroutine `ReactorContext` visible in both directions; resource
cleanup closing exactly once tied to the real 4 named APIs' `Mono.usingWhen` pattern (`N02-PREP.md`
point 2) rather than a synthetic source; the real `CompletionStage`-shaped `ReactiveZooKeeperAccessor.command`
bridge decision (F003) is not yet exercised at all.

## Toolchain

Kotlin `2.5.0`, `kotlinx-coroutines-reactor 1.11.0`, `reactor-core 3.6.8`, JDK `25` —
`PROTOCOL.md` §6's frozen Current row, not independently re-chosen here. `maven-surefire-plugin`
has `skipTests=true`: not run on this host (no-local-builds ruling); the hosted CI run is the one
place these actually execute.

## See also

- `../../PROTOCOL.md` §6 — the frozen toolchain row this fixture pins.
- `../../N02-PREP.md` — the `AbstractReactiveAccessor` facts motivating several of these probes.
- `../../FRICTION-LEDGER.md` — F003, the scope note this fixture's coverage gap list points back to.

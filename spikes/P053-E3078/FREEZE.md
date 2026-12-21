# P053-E3078 N01 protocol freeze record

Per `PROTOCOL.md` ("protocol checksum precedes N02–N05 results") and Plan
§"Pre-results sample and decision protocol": no N02–N05 result may be scored before this
checksum, and nothing in `PROTOCOL.md` may change silently after it without a new, dated freeze
entry below (append, don't overwrite).

## Freeze 1 — 2026-12-21T02:45:00Z

- **Checksummed file:** `spikes/P053-E3078/PROTOCOL.md`
- **SHA-256:** `78ec010a2095af680f063a2240dae0dabc662a82ba9b24dbb9587d7513af91a5`
- **Authorized by:** Agent:198, per EA-EAP-Appbase's 2026-12-21T01:59Z instruction to resolve
  the two toolchain `TO-CONFIRM` items from authoritative upstream documentation and preserve
  explicit uncertainty where compatibility is not established.
- **What closed:** PROTOCOL.md §6 (pinned toolchain rows). Minimum row = Kotlin `2.4.0` /
  `kotlinx-coroutines-reactor 1.11.0` / `reactor-core 3.6.8` / JDK `25`. Current row = Kotlin
  `2.5.0` / `kotlinx-coroutines-reactor 1.11.0` (same artifact, relying on Kotlin's general
  forward binary-compatibility promise, NOT yet empirically verified for this exact pairing) /
  `reactor-core 3.6.8` / JDK `25`. Gradle `8.14.3` and Maven `3.9.11` carried forward from the
  Plan's own candidates, not independently re-verified here.
- **What is explicitly NOT closed, carried into N03 as live work, not a blocker to this
  freeze:** whether `kotlinx-coroutines-reactor 1.11.0` (built against Kotlin `2.2.20`) actually
  compiles and runs cleanly when consumed by a Kotlin `2.4.0`/`2.5.0` project is an inference
  from Kotlin's documented compatibility policy, not a fetched statement about this exact
  pairing. If N03's real compile+run check fails it, the documented fallback (PROTOCOL.md §6) is
  to use Kotlin `2.3.21` with `kotlinx-coroutines-reactor 1.12.0-rc01` — a pre-release — for the
  current row, explicitly flagged as such, never silently treated as stable. A third possible
  outcome N03 must not suppress: no supported "current" row may exist at all for full
  target-25-emission plus a stable coroutines bridge, which is itself real, scoreable evidence
  for N05, not a defect in this freeze.
- **Verify this checksum:** `sha256sum spikes/P053-E3078/PROTOCOL.md` must equal the value
  above. A mismatch means `PROTOCOL.md` changed after this freeze without a new dated entry here
  — fix by appending a new freeze entry (with the reason for the change) before trusting any
  N02–N05 result scored against the file in its current state.

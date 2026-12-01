# Vendored: comporta-core

This directory is a copy of the core module of the `comporta` repository (a Redis rate limiter), which is not
published to any package registry. The wallet uses it to limit sign-in attempts per client address. See
[ADR 0018](../../docs/adr/0018-per-address-sign-in-throttle.md).

- Source: `heitorschleder/comporta`, directory `core/src/main`
- Version: 0.1.0-SNAPSHOT, commit `773184c` (`main`, pull request #1 merged).
- Local changes: none. The build file is new (no publishing). Fix bugs upstream, then copy again.
- Only the core is vendored. The Spring starter's filter answers `about:blank` problems, while the wallet's
  clients read `https://vintem.dev/problems/too-many-attempts`; the wallet calls the limiter from code instead.

Update:

```bash
rm -rf libs/comporta/src/main
(cd ../comporta && git archive main core/src/main) | tar -x -C libs/comporta --strip-components=1
```

comporta's own tests (concurrency across instances, paused and stopped Redis, script cache flush) stay
upstream; this repository tests the integration through the wallet.

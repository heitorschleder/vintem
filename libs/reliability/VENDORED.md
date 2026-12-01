# Vendored: spring-outbox-idempotency-starter

This directory is a copy of the starter from the `spring-outbox-idempotency-starter` repository, which is
not published to any package registry. The payments service uses its transactional outbox: `Outbox.append`
queues a payment event in the payment's transaction, and its relay sends the event to Kafka with the trace of
the request that queued it. See [ADR 0015](../../docs/adr/0015-outbox-from-the-starter.md).

- Source: `heitorschleder/spring-outbox-idempotency-starter`, directory `starter/src/main`
- Version: 0.2.0-SNAPSHOT, commit `754125b` (branch `s1b-tracing-retention`, pull request #2, not merged
  when this copy was taken). Copy again from `main` once it is merged.
- Local changes: none. The build file is new (no publishing). Fix bugs upstream, then copy again.

Update:

```bash
rm -rf libs/reliability/src/main
cp -R ../spring-outbox-idempotency-starter/starter/src/main libs/reliability/src/main
```

The `outbox_message` table comes from the payments migrations (`V9__outbox_message.sql` turns the old
`outbox_event` table into it); the starter's schema script is not run (`reliability.jdbc.initialize-schema`
stays `never`). The starter's own tests stay upstream; this repository tests the integration through payments.

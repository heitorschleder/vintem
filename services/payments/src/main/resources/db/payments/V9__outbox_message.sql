-- The payments outbox moves to spring-outbox-idempotency-starter (ADR 0015), whose relay reads outbox_message.
-- The table is converted in place, so events queued before the upgrade and not yet published still go out,
-- in the same order, with the same event-id.
ALTER TABLE outbox_event RENAME TO outbox_message;
ALTER SEQUENCE outbox_event_id_seq RENAME TO outbox_message_id_seq;
ALTER INDEX outbox_event_pkey RENAME TO outbox_message_pkey;
ALTER INDEX outbox_event_event_id_key RENAME TO outbox_message_message_id_key;
ALTER INDEX outbox_event_unpublished RENAME TO outbox_message_unpublished;

ALTER TABLE outbox_message RENAME COLUMN event_id TO message_id;

-- The Kafka key, the payment id as text.
ALTER TABLE outbox_message RENAME COLUMN aggregate_id TO message_key;
ALTER TABLE outbox_message ALTER COLUMN message_key TYPE TEXT USING message_key::text;
ALTER TABLE outbox_message ALTER COLUMN message_key DROP NOT NULL;

-- TEXT keeps the JSON exactly as written. Existing rows keep jsonb's rendering, which consumers parse the same way.
ALTER TABLE outbox_message ALTER COLUMN payload TYPE TEXT USING payload::text;

-- The topic is now per row. Existing rows were all bound for the payments topic.
ALTER TABLE outbox_message ADD COLUMN topic TEXT;
UPDATE outbox_message SET topic = '${payments_topic}';
ALTER TABLE outbox_message ALTER COLUMN topic SET NOT NULL;

-- Extra Kafka headers. PaymentEvents sends event-id (the payload id) this way; existing rows get theirs here.
ALTER TABLE outbox_message ADD COLUMN headers JSONB NOT NULL DEFAULT '{}';
UPDATE outbox_message SET headers = jsonb_build_object('event-id', message_id::text);

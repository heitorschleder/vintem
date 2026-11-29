-- W3C traceparent of the request that queued the event, so the relay can continue its trace.
-- NULL for rows queued outside a traced request (and for rows older than this column).
ALTER TABLE outbox_event ADD COLUMN trace_parent TEXT;

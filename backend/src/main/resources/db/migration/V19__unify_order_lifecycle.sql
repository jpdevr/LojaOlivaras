ALTER TABLE store_order ADD COLUMN lifecycle_automatic BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE store_order DROP CONSTRAINT store_order_status_check;
ALTER TABLE store_order ADD CONSTRAINT store_order_status_check
    CHECK (status IN ('CONFIRMED', 'AWAITING_PAYMENT', 'PAID', 'PROCESSING', 'SHIPPED', 'DELIVERED'));

-- Preserve the deliberately staged records from the optional demonstration seed.
UPDATE store_order
SET lifecycle_automatic = FALSE
WHERE payment_reference LIKE 'SIM-DEMO-%';

UPDATE store_order
SET estimated_delivery_at = greatest(created_at + interval '5 minutes', paid_at)
WHERE lifecycle_automatic AND status <> 'DELIVERED';

DROP INDEX store_order_payment_due_idx;
DROP INDEX store_order_delivery_due_idx;
CREATE INDEX store_order_lifecycle_due_idx ON store_order (status, created_at)
    WHERE lifecycle_automatic AND status <> 'DELIVERED';

CREATE OR REPLACE FUNCTION record_store_order_status_change() RETURNS trigger
LANGUAGE plpgsql AS $$
DECLARE
    change_origin text := current_setting('olivaras.order_change_origin', true);
    change_time timestamptz;
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO store_order_status_history (order_id, status, payment_status, origin, occurred_at)
        VALUES (NEW.id, NEW.status, NEW.payment_status, 'CHECKOUT', NEW.created_at);
    ELSIF OLD.status IS DISTINCT FROM NEW.status
          OR OLD.payment_status IS DISTINCT FROM NEW.payment_status THEN
        change_time := CASE WHEN change_origin = 'TIMELINE'
                            THEN current_setting('olivaras.order_transition_minute')::int * interval '1 minute'
                                 + NEW.created_at
                       END;
        INSERT INTO store_order_status_history (
            order_id, previous_status, status, previous_payment_status, payment_status, origin, occurred_at
        ) VALUES (
            NEW.id, OLD.status, NEW.status, OLD.payment_status, NEW.payment_status,
            CASE WHEN change_origin = 'ADMIN' THEN 'ADMIN' ELSE 'AUTOMATIC' END,
            CASE WHEN change_time IS NULL THEN clock_timestamp() ELSE greatest(change_time, NEW.paid_at) END
        );
    END IF;
    RETURN NEW;
END;
$$;

SET LOCAL olivaras.order_change_origin = 'TIMELINE';
SET LOCAL olivaras.order_transition_minute = '2';

UPDATE store_order
SET status = 'PAID'
WHERE lifecycle_automatic AND status = 'CONFIRMED' AND payment_status = 'SIMULATED_APPROVED';

SET LOCAL olivaras.order_change_origin = 'AUTOMATIC';

CREATE FUNCTION advance_order_lifecycle(as_of timestamptz) RETURNS integer
LANGUAGE plpgsql AS $$
DECLARE
    phases text[] := ARRAY['CONFIRMED', 'AWAITING_PAYMENT', 'PAID', 'PROCESSING', 'SHIPPED', 'DELIVERED'];
    minute_elapsed integer;
    phase_delay interval;
    updated integer;
    changes integer := 0;
    previous_origin text;
    previous_minute text;
BEGIN
    IF NOT pg_try_advisory_xact_lock(hashtext('olivaras-order-lifecycle')) THEN
        RETURN 0;
    END IF;

    previous_origin := current_setting('olivaras.order_change_origin', true);
    previous_minute := current_setting('olivaras.order_transition_minute', true);
    PERFORM set_config('olivaras.order_change_origin', 'TIMELINE', true);
    FOR minute_elapsed IN 1..(cardinality(phases) - 1) LOOP
        phase_delay := minute_elapsed * interval '1 minute';
        PERFORM set_config('olivaras.order_transition_minute', minute_elapsed::text, true);
        UPDATE store_order
        SET status = phases[minute_elapsed + 1],
            payment_status = CASE WHEN minute_elapsed = 2 THEN 'SIMULATED_APPROVED' ELSE payment_status END,
            paid_at = CASE WHEN minute_elapsed = 2 THEN created_at + phase_delay ELSE paid_at END,
            delivered_at = CASE WHEN minute_elapsed = 5 THEN greatest(created_at + phase_delay, paid_at)
                                ELSE delivered_at END
        WHERE lifecycle_automatic AND status <> 'DELIVERED' AND status = phases[minute_elapsed]
          AND created_at <= as_of - phase_delay
          AND (paid_at IS NULL OR paid_at <= as_of);
        GET DIAGNOSTICS updated = ROW_COUNT;
        changes := changes + updated;
    END LOOP;
    PERFORM set_config('olivaras.order_change_origin', COALESCE(previous_origin, ''), true);
    PERFORM set_config('olivaras.order_transition_minute', COALESCE(previous_minute, ''), true);
    RETURN changes;
END;
$$;

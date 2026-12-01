ALTER TABLE store_order DROP CONSTRAINT store_order_status_check;
ALTER TABLE store_order ADD CONSTRAINT store_order_status_check
    CHECK (status IN ('CONFIRMED', 'PROCESSING', 'SHIPPED', 'DELIVERED'));

DROP INDEX store_order_delivery_due_idx;
CREATE INDEX store_order_delivery_due_idx ON store_order (estimated_delivery_at)
    WHERE status IN ('PROCESSING', 'SHIPPED');

DROP INDEX store_order_delivery_due_idx;
CREATE INDEX store_order_delivery_due_idx ON store_order (estimated_delivery_at)
    WHERE status IN ('PROCESSING', 'SHIPPED');

CREATE TABLE store_order_status_history (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES store_order(id) ON DELETE CASCADE,
    previous_status VARCHAR(30),
    status VARCHAR(30) NOT NULL,
    previous_payment_status VARCHAR(40),
    payment_status VARCHAR(40) NOT NULL,
    origin VARCHAR(16) NOT NULL CHECK (origin IN ('EXISTING', 'CHECKOUT', 'AUTOMATIC', 'ADMIN')),
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX store_order_status_history_order_idx ON store_order_status_history (order_id, id DESC);

INSERT INTO store_order_status_history (order_id, status, payment_status, origin, occurred_at)
SELECT id, status, payment_status, 'EXISTING', COALESCE(delivered_at, paid_at, created_at)
FROM store_order;

CREATE FUNCTION record_store_order_status_change() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        INSERT INTO store_order_status_history (order_id, status, payment_status, origin, occurred_at)
        VALUES (NEW.id, NEW.status, NEW.payment_status, 'CHECKOUT', NEW.created_at);
    ELSIF OLD.status IS DISTINCT FROM NEW.status
          OR OLD.payment_status IS DISTINCT FROM NEW.payment_status THEN
        INSERT INTO store_order_status_history (
            order_id, previous_status, status, previous_payment_status, payment_status, origin
        )
        VALUES (
            NEW.id, OLD.status, NEW.status, OLD.payment_status, NEW.payment_status,
            CASE WHEN current_setting('olivaras.order_change_origin', true) = 'ADMIN' THEN 'ADMIN'
                 ELSE 'AUTOMATIC' END
        );
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER store_order_status_history_trigger
AFTER INSERT OR UPDATE OF status, payment_status ON store_order
FOR EACH ROW EXECUTE FUNCTION record_store_order_status_change();

ALTER TABLE store_order
    ADD COLUMN shipping_brl NUMERIC(12, 2) NOT NULL DEFAULT 0,
    ADD CONSTRAINT store_order_shipping_amount CHECK (shipping_brl >= 0 AND shipping_brl <= total_galleons);

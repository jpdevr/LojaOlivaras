\set ON_ERROR_STOP on

BEGIN;
SET LOCAL TIME ZONE 'America/Sao_Paulo';
SELECT pg_advisory_xact_lock(hashtext('olivaras-demo-v1'));

CREATE TEMP TABLE demo_customers ON COMMIT DROP AS
SELECT fixtures.*,
       md5('olivaras-demo-v1/customer/' || slot)::uuid AS id,
       login || '@olivaras.example.invalid' AS email
FROM (VALUES
    (1, 'ana', 'Ana Duarte', 'Campinas', 'SP'),
    (2, 'bruno', 'Bruno Pires', 'Curitiba', 'PR'),
    (3, 'clara', 'Clara Lima', 'Recife', 'PE'),
    (4, 'diego', 'Diego Rocha', 'Manaus', 'AM'),
    (5, 'elisa', 'Elisa Prado', 'Santos', 'SP'),
    (6, 'felipe', 'Felipe Nunes', 'Salvador', 'BA'),
    (7, 'giovana', 'Giovana Costa', 'Fortaleza', 'CE'),
    (8, 'hugo', 'Hugo Ramos', 'Niteroi', 'RJ')
) AS fixtures(slot, login, profile_name, city, state);

-- Use existing public products. Prices and specifications are copied to each order line.
CREATE TEMP TABLE demo_products ON COMMIT DROP AS
SELECT
    row_number() OVER (ORDER BY slug, id) - 1 AS product_index,
    id, name, wood, core, length_inches, price_galleons, stock
FROM wand_product
WHERE active AND customer_owner_id IS NULL AND price_galleons <= 1000000;

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM demo_products) THEN
        RAISE EXCEPTION 'O seed precisa de pelo menos uma varinha ativa no catalogo.';
    END IF;
END $$;

INSERT INTO app_user (id, profile_name, email, password_hash, phone, birth_date, role, created_at)
SELECT id, profile_name, email,
       '$2a$10$hpx9OTy8emttWlYwREHV4OpH4iOQlb17CJD6eqQnljXURJhJ69K.e', -- Vitrine-demo-2026!
       '1190000000' || slot, DATE '1994-01-01' + slot * 37, 'CUSTOMER', now() - interval '14 months'
FROM demo_customers
ON CONFLICT (id) DO NOTHING;

INSERT INTO customer_address (id, user_id, label, recipient, zip_code, street, street_number,
                              district, city, state, default_address)
SELECT md5('olivaras-demo-v1/address/' || demo.slot)::uuid, demo.id, 'Casa de exemplo',
       demo.profile_name, '9999990' || demo.slot, 'Rua das Varinhas', (10 * demo.slot)::text,
       'Bairro de Exemplo', demo.city, demo.state, true
FROM demo_customers demo
JOIN app_user account ON account.id = demo.id AND account.active AND account.role = 'CUSTOMER'
ON CONFLICT DO NOTHING;

CREATE TEMP TABLE demo_orders ON COMMIT DROP AS
WITH slots AS (
    SELECT month_age, sale_slot, date_trunc('month', now()) AS month_start
    FROM generate_series(0, 12) AS ages(month_age)
    CROSS JOIN LATERAL generate_series(
        1, CASE WHEN month_age = 0 THEN 12 ELSE 5 + (7 * month_age % 9) END
    ) AS sales(sale_slot)
), placed AS (
    SELECT md5('olivaras-demo-v1/order/' || month_age || '/' || sale_slot)::uuid AS id,
           slots.*, demo.id AS customer_id, demo.profile_name AS recipient,
           '9999990' || demo.slot AS zip_code, (10 * demo.slot)::text AS street_number, demo.city, demo.state,
           (ARRAY['PIX', 'CREDIT_CARD', 'BOLETO'])[1 + (sale_slot + month_age) % 3] AS payment_method,
           CASE WHEN month_age > 0 OR sale_slot <= 6 THEN 'DELIVERED'
                WHEN sale_slot <= 8 THEN 'PROCESSING'
                WHEN sale_slot = 9 THEN 'PAID'
                WHEN sale_slot = 10 THEN 'SHIPPED'
                WHEN sale_slot = 11 THEN 'AWAITING_PAYMENT'
                ELSE 'CONFIRMED' END AS target_status,
           CASE WHEN month_age = 0 THEN month_start + (now() - month_start) * (sale_slot / 14.0)::double precision
                ELSE month_start - make_interval(months => month_age)
                     + make_interval(days => (sale_slot * 7 + month_age * 2) % 25,
                                     hours => 9 + sale_slot % 10, mins => (5 + sale_slot * 7) % 60)
           END AS created_at
    FROM slots
    JOIN demo_customers demo ON demo.slot = 1 + (slots.sale_slot + slots.month_age) % 8
    JOIN app_user account ON account.id = demo.id AND account.active AND account.role = 'CUSTOMER'
), payments AS (
    SELECT placed.*,
           CASE WHEN target_status NOT IN ('CONFIRMED', 'AWAITING_PAYMENT')
                THEN created_at + least(interval '8 minutes', (now() - created_at) * 0.2)
           END AS paid_at
    FROM placed
), deliveries AS (
    SELECT payments.*,
           CASE WHEN target_status = 'DELIVERED'
                THEN paid_at + least(interval '1 day', (now() - paid_at) * 0.6)
           END AS delivered_at
    FROM payments
)
SELECT deliveries.*,
       CASE WHEN target_status IN ('SHIPPED', 'DELIVERED')
            THEN paid_at + (COALESCE(delivered_at, now()) - paid_at) * 0.5
       END AS shipped_at,
       'SIM-DEMO-' || replace(id::text, '-', '') AS payment_reference
FROM deliveries;

CREATE TEMP TABLE demo_lines ON COMMIT DROP AS
WITH product_count AS (
    SELECT count(*) AS total FROM demo_products
)
SELECT orders.id AS order_id, product.id AS product_id, product.name, product.wood, product.core,
       product.length_inches, product.price_galleons,
       1 + (orders.sale_slot + line.number + orders.month_age) % 3 AS quantity
FROM demo_orders orders
CROSS JOIN product_count
CROSS JOIN LATERAL generate_series(
    1, least(1 + (orders.sale_slot + orders.month_age) % 3, product_count.total::int)
) AS line(number)
JOIN demo_products product ON product.product_index =
    (orders.sale_slot * 3 + orders.month_age * 5 + line.number - 1) % product_count.total;

-- Insert the initial state so the regular audit trigger records the checkout event.
CREATE TEMP TABLE new_demo_orders ON COMMIT DROP AS
WITH subtotals AS (
    SELECT order_id, sum(price_galleons * quantity) AS subtotal
    FROM demo_lines GROUP BY order_id
), totals AS (
    SELECT subtotals.*, CASE WHEN subtotal >= 150 THEN 0 ELSE 15 END AS shipping
    FROM subtotals
), inserted AS (
    INSERT INTO store_order (id, customer_id, status, payment_status, payment_method,
                             payment_reference, payment_instructions, lifecycle_automatic,
                             total_galleons, shipping_brl, recipient, zip_code,
                             street, street_number, district, city, state, created_at)
    SELECT orders.id, orders.customer_id, 'CONFIRMED', 'PENDING', orders.payment_method,
           orders.payment_reference,
           CASE orders.payment_method
               WHEN 'PIX' THEN 'OLIVARAS-PIX-SIMULADO|' || orders.payment_reference
                    || '|' || (totals.subtotal + totals.shipping)::numeric(12, 2)
               WHEN 'BOLETO' THEN 'OLIVARAS-BOLETO-SIMULADO|' || orders.payment_reference
               ELSE 'OLIVARAS-CARTAO-SIMULADO|' || orders.payment_reference
           END, FALSE,
           totals.subtotal + totals.shipping, totals.shipping, orders.recipient, orders.zip_code,
           'Rua das Varinhas', orders.street_number, 'Bairro de Exemplo', orders.city, orders.state, orders.created_at
    FROM demo_orders orders
    JOIN totals ON totals.order_id = orders.id
    ON CONFLICT (id) DO NOTHING
    RETURNING id
)
SELECT id FROM inserted;

INSERT INTO store_order_item (order_id, product_id, product_name, wood, core, length_inches,
                              unit_price_galleons, quantity, line_total_galleons)
SELECT lines.order_id, lines.product_id, lines.name, lines.wood, lines.core, lines.length_inches,
       lines.price_galleons, lines.quantity, lines.price_galleons * lines.quantity
FROM demo_lines lines
JOIN new_demo_orders orders ON orders.id = lines.order_id;

UPDATE store_order orders
SET status = 'AWAITING_PAYMENT'
FROM demo_orders plan JOIN new_demo_orders added ON added.id = plan.id
WHERE orders.id = plan.id AND plan.target_status <> 'CONFIRMED';

UPDATE store_order orders
SET status = 'PAID', payment_status = 'SIMULATED_APPROVED', paid_at = plan.paid_at
FROM demo_orders plan JOIN new_demo_orders added ON added.id = plan.id
WHERE orders.id = plan.id AND plan.paid_at IS NOT NULL;

UPDATE store_order orders
SET status = 'PROCESSING'
FROM demo_orders plan JOIN new_demo_orders added ON added.id = plan.id
WHERE orders.id = plan.id AND plan.target_status IN ('PROCESSING', 'SHIPPED', 'DELIVERED');

SET LOCAL olivaras.order_change_origin = 'ADMIN';

UPDATE store_order orders
SET status = 'SHIPPED'
FROM demo_orders plan JOIN new_demo_orders added ON added.id = plan.id
WHERE orders.id = plan.id AND plan.shipped_at IS NOT NULL;

SET LOCAL olivaras.order_change_origin = 'AUTOMATIC';

UPDATE store_order orders
SET status = 'DELIVERED', delivered_at = plan.delivered_at
FROM demo_orders plan JOIN new_demo_orders added ON added.id = plan.id
WHERE orders.id = plan.id AND plan.delivered_at IS NOT NULL;

UPDATE store_order_status_history history
SET occurred_at = CASE history.status
    WHEN 'AWAITING_PAYMENT' THEN plan.created_at + (COALESCE(plan.paid_at, now()) - plan.created_at) * 0.5
    WHEN 'PAID' THEN plan.paid_at
    WHEN 'PROCESSING' THEN plan.paid_at + least(interval '1 minute', (COALESCE(plan.shipped_at, now()) - plan.paid_at) * 0.5)
    WHEN 'SHIPPED' THEN plan.shipped_at
    ELSE plan.delivered_at
END
FROM demo_orders plan JOIN new_demo_orders added ON added.id = plan.id
WHERE history.order_id = plan.id AND history.status <> 'CONFIRMED';

-- Demonstrate product history with a simulated restock and the corresponding sale movements.
-- The final ledger balance matches the real product balance, which this seed never changes.
WITH movements AS (
    SELECT lines.product_id, product.name, product.stock, orders.created_at, lines.order_id, lines.quantity,
           sum(lines.quantity) OVER (PARTITION BY lines.product_id) AS lot,
           sum(lines.quantity) OVER (
               PARTITION BY lines.product_id ORDER BY orders.created_at, lines.order_id
           ) AS units_out
    FROM demo_lines lines
    JOIN new_demo_orders added ON added.id = lines.order_id
    JOIN demo_orders orders ON orders.id = lines.order_id
    JOIN demo_products product ON product.id = lines.product_id
    WHERE product.stock <= 2000000000
), history AS (
    SELECT product_id, name, 'ADJUSTMENT' AS event, stock AS before_stock, stock + lot AS after_stock,
           min(created_at) - interval '1 hour' AS occurred_at
    FROM movements
    GROUP BY product_id, name, stock, lot
    UNION ALL
    SELECT product_id, name, 'STOCK', stock + lot - units_out + quantity, stock + lot - units_out, created_at
    FROM movements
)
INSERT INTO inventory_event (product_id, product_name, event, stock_before, stock_after, occurred_at)
SELECT product_id, name, event, before_stock, after_stock, occurred_at
FROM history
ORDER BY occurred_at, product_id;

SELECT count(*) AS novos_pedidos, sum(orders.total_galleons) AS total_dos_novos_pedidos
FROM new_demo_orders added JOIN store_order orders ON orders.id = added.id;

COMMIT;

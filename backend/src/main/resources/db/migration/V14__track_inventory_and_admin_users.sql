ALTER TABLE app_user ADD COLUMN administrator_username VARCHAR(80);
ALTER TABLE app_user ADD CONSTRAINT administrator_username_format
    CHECK (administrator_username ~ '^[a-z0-9][a-z0-9._-]{0,79}$');
CREATE UNIQUE INDEX administrator_username_unique ON app_user (administrator_username)
    WHERE administrator_username IS NOT NULL;

WITH candidates AS (
    SELECT id, lower(split_part(email, '@', 1)) AS username,
           count(*) OVER (PARTITION BY lower(split_part(email, '@', 1))) AS copies
    FROM app_user
    WHERE role = 'ADMIN' AND active
)
UPDATE app_user AS u
SET administrator_username = c.username
FROM candidates AS c
WHERE u.id = c.id AND c.copies = 1 AND c.username ~ '^[a-z0-9][a-z0-9._-]{0,79}$';

UPDATE wand_product
SET image_url = replace(image_url, '/assets/wands/', '/lojaolivaras/api/catalogo/imagens/fixas/'),
    additional_image_urls = ARRAY(
        SELECT replace(photo.url, '/assets/wands/', '/lojaolivaras/api/catalogo/imagens/fixas/')
        FROM unnest(additional_image_urls) WITH ORDINALITY AS photo(url, position)
        ORDER BY photo.position
    )
WHERE image_url LIKE '/assets/wands/catalogo/%' OR image_url LIKE '/assets/wands/personalizadas/%';

CREATE TABLE inventory_event (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    product_id UUID NOT NULL REFERENCES wand_product (id),
    product_name VARCHAR(160) NOT NULL,
    event VARCHAR(20) NOT NULL,
    stock_before INT,
    stock_after INT,
    changed_fields TEXT,
    occurred_at TIMESTAMPTZ NOT NULL DEFAULT clock_timestamp()
);
CREATE INDEX inventory_event_product_idx ON inventory_event (product_id, id DESC);

CREATE FUNCTION record_inventory_event() RETURNS TRIGGER LANGUAGE plpgsql AS $$
DECLARE
    changed TEXT;
BEGIN
    IF NEW.customer_owner_id IS NOT NULL THEN
        RETURN NEW;
    END IF;

    IF TG_OP = 'INSERT' THEN
        INSERT INTO inventory_event (product_id, product_name, event, stock_after)
        VALUES (NEW.id, NEW.name, 'CREATED', NEW.stock);
        RETURN NEW;
    END IF;

    IF NEW.stock IS DISTINCT FROM OLD.stock THEN
        INSERT INTO inventory_event (product_id, product_name, event, stock_before, stock_after)
        VALUES (NEW.id, NEW.name,
                CASE current_setting('app.inventory_operation', true)
                    WHEN 'adjustment' THEN 'ADJUSTMENT'
                    ELSE 'STOCK'
                END, OLD.stock, NEW.stock);
    END IF;

    IF NEW.active IS DISTINCT FROM OLD.active THEN
        INSERT INTO inventory_event (product_id, product_name, event)
        VALUES (NEW.id, NEW.name, CASE WHEN NEW.active THEN 'PUBLISHED' ELSE 'HIDDEN' END);
    END IF;

    changed := concat_ws(', ',
        CASE WHEN NEW.name IS DISTINCT FROM OLD.name THEN 'nome' END,
        CASE WHEN NEW.description IS DISTINCT FROM OLD.description THEN 'descrição' END,
        CASE WHEN NEW.price_galleons IS DISTINCT FROM OLD.price_galleons THEN 'preço' END,
        CASE WHEN NEW.wood IS DISTINCT FROM OLD.wood THEN 'madeira' END,
        CASE WHEN NEW.core IS DISTINCT FROM OLD.core THEN 'núcleo' END,
        CASE WHEN NEW.length_inches IS DISTINCT FROM OLD.length_inches THEN 'comprimento' END,
        CASE WHEN NEW.flexibility IS DISTINCT FROM OLD.flexibility THEN 'flexibilidade' END,
        CASE WHEN NEW.maker IS DISTINCT FROM OLD.maker THEN 'fabricante' END,
        CASE WHEN NEW.image_url IS DISTINCT FROM OLD.image_url
               OR NEW.additional_image_urls IS DISTINCT FROM OLD.additional_image_urls THEN 'imagens' END
    );
    IF changed <> '' THEN
        INSERT INTO inventory_event (product_id, product_name, event, changed_fields)
        VALUES (NEW.id, NEW.name, 'EDITED', changed);
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER wand_product_inventory_event
AFTER INSERT OR UPDATE ON wand_product FOR EACH ROW
EXECUTE FUNCTION record_inventory_event();

CREATE INDEX wand_product_personal_collection_idx
    ON wand_product (customer_owner_id, updated_at DESC)
    WHERE customer_owner_id IS NOT NULL AND owner_name IS NOT NULL;

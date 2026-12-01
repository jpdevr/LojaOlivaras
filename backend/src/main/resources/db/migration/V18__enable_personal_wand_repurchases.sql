UPDATE wand_product
SET stock = 1,
    updated_at = now()
WHERE customer_owner_id IS NOT NULL
  AND owner_name IS NOT NULL
  AND stock = 0;

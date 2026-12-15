-- Product photos. Seeded demo products move from generated listings to a curated, photographed catalogue
-- (frontend/public/catalogue), so the old generated demo rows are replaced. Only the demo SKU prefixes are
-- touched; products a retailer created are kept.
ALTER TABLE products ADD COLUMN image_url VARCHAR(300);

DELETE FROM analytics_events WHERE type = 'PRODUCT_VIEWED' AND is_seeded;
DELETE FROM products WHERE sku LIKE 'AUR-%' OR sku LIKE 'SAF-%';

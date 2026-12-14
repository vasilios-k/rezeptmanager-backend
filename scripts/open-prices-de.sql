-- Open Prices / Open Food Facts (ODbL 1.0); source and refresh steps: README.md.
-- Run in DuckDB from the repository root with prices.parquet in that directory.
SET VARIABLE snapshot_date = DATE '2026-12-12';

COPY (
    SELECT id, type, price, currency, date, price_per, price_is_discounted,
           struct_pack(id := product_id, source := product_source,
                       product_name := product_product_name, brands := product_brands,
                       product_quantity := product_product_quantity,
                       product_quantity_unit := product_product_quantity_unit,
                       quantity := product_quantity) AS product,
           struct_pack(id := location_id, osm_name := location_osm_name,
                       osm_brand := location_osm_brand, osm_address_city := location_osm_address_city,
                       osm_address_country_code := location_osm_address_country_code) AS location
    FROM 'prices.parquet'
    WHERE date BETWEEN getvariable('snapshot_date') - 89 AND getvariable('snapshot_date')
      AND type = 'PRODUCT' AND product_source = 'off' AND product_product_name IS NOT NULL
      AND location_osm_address_country_code = 'DE' AND currency = 'EUR'
      AND price > 0 AND NOT price_is_discounted AND duplicate_of IS NULL
      AND coalesce(price_per, 'UNIT') = 'UNIT'
      AND (product_product_quantity > 0 OR product_quantity IS NOT NULL)
    QUALIFY row_number() OVER (PARTITION BY product_id, location_id ORDER BY date DESC, id DESC) = 1
    ORDER BY date DESC, id DESC
) TO 'src/main/resources/open-prices-de.json.gz' (FORMAT JSON, ARRAY true, COMPRESSION GZIP);

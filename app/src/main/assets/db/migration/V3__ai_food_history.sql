-- Foods estimated by AI now belong to the food history. This adds the ones logged so far, each name once with its
-- latest values. Without an amount there are no values per 100 g, so those entries are left out.
-- lower() only knows ASCII, hence the umlauts. MAX makes SQLite take the other columns from the latest entry.
INSERT INTO food (
    source, external_id, name, kcal_100g, protein_100g, carbs_100g, fat_100g, favorite, last_amount_g, last_used_at
)
SELECT
    'AI', replace(replace(replace(lower(trim(name)), 'Ä', 'ä'), 'Ö', 'ö'), 'Ü', 'ü') AS name_key, trim(name),
    kcal * 100 / amount_g, protein_g * 100 / amount_g, carbs_g * 100 / amount_g, fat_g * 100 / amount_g,
    0, amount_g, MAX(created_at)
FROM food_entry
WHERE source = 'AI' AND amount_g > 0
GROUP BY name_key;

UPDATE food_entry SET food_id = (
    SELECT id FROM food WHERE food.source = 'AI'
        AND food.external_id = replace(replace(replace(lower(trim(food_entry.name)), 'Ä', 'ä'), 'Ö', 'ö'), 'Ü', 'ü')
)
WHERE source = 'AI' AND amount_g > 0;

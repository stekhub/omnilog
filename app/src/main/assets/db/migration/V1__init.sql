-- Omnilog baseline schema.
-- Days are stored as ISO epoch days (days since 1970-01-01), timestamps as epoch milliseconds.

CREATE TABLE profile (
    id             INTEGER NOT NULL PRIMARY KEY,   -- always 1
    height_cm      REAL    NOT NULL,
    birth_year     INTEGER NOT NULL,
    sex            TEXT    NOT NULL,
    activity       TEXT    NOT NULL,
    goal           TEXT    NOT NULL,
    kcal_goal      INTEGER NOT NULL,
    protein_goal_g INTEGER NOT NULL,
    carbs_goal_g   INTEGER NOT NULL,
    fat_goal_g     INTEGER NOT NULL,
    step_goal      INTEGER NOT NULL
);

CREATE TABLE food (
    id            INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
    source        TEXT    NOT NULL,                -- OFF, USDA, CUSTOM
    external_id   TEXT    NOT NULL,
    name          TEXT    NOT NULL,
    brand         TEXT,
    kcal_100g     REAL    NOT NULL,
    protein_100g  REAL    NOT NULL,
    carbs_100g    REAL    NOT NULL,
    fat_100g      REAL    NOT NULL,
    serving_g     REAL,
    image_url     TEXT,
    favorite      INTEGER NOT NULL,
    last_amount_g REAL,
    last_used_at  INTEGER
);
CREATE UNIQUE INDEX index_food_source_external_id ON food (source, external_id);
CREATE INDEX index_food_last_used_at ON food (last_used_at);

-- Entries keep a snapshot of the nutrition values, so editing a food never rewrites history.
CREATE TABLE food_entry (
    id         INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
    day        INTEGER NOT NULL,
    meal       TEXT    NOT NULL,                   -- BREAKFAST, LUNCH, DINNER, SNACK
    food_id    INTEGER REFERENCES food (id) ON DELETE SET NULL,
    source     TEXT    NOT NULL,                   -- FOOD, MANUAL, AI
    name       TEXT    NOT NULL,
    amount_g   REAL,
    kcal       REAL    NOT NULL,
    protein_g  REAL    NOT NULL,
    carbs_g    REAL    NOT NULL,
    fat_g      REAL    NOT NULL,
    created_at INTEGER NOT NULL
);
CREATE INDEX index_food_entry_day ON food_entry (day);
CREATE INDEX index_food_entry_food_id ON food_entry (food_id);

CREATE TABLE steps_day (
    day   INTEGER NOT NULL PRIMARY KEY,
    steps INTEGER NOT NULL
);

-- Last raw reading of the hardware step counter, which counts from the last boot.
CREATE TABLE step_sensor_state (
    id         INTEGER NOT NULL PRIMARY KEY,       -- always 1
    counter    INTEGER NOT NULL,
    boot_count INTEGER NOT NULL,
    read_at    INTEGER NOT NULL
);

CREATE TABLE body_weight (
    day        INTEGER NOT NULL PRIMARY KEY,
    weight_kg  REAL    NOT NULL,
    created_at INTEGER NOT NULL
);

CREATE TABLE exercise (
    id   INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
    name TEXT    NOT NULL COLLATE NOCASE
);
CREATE UNIQUE INDEX index_exercise_name ON exercise (name);

CREATE TABLE training_plan (
    id         INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
    name       TEXT    NOT NULL,
    created_at INTEGER NOT NULL
);

CREATE TABLE plan_exercise (
    plan_id     INTEGER NOT NULL REFERENCES training_plan (id) ON DELETE CASCADE,
    exercise_id INTEGER NOT NULL REFERENCES exercise (id) ON DELETE CASCADE,
    position    INTEGER NOT NULL,
    PRIMARY KEY (plan_id, exercise_id)
);
CREATE INDEX index_plan_exercise_exercise_id ON plan_exercise (exercise_id);

-- plan_name is a snapshot, so logged trainings survive renaming or deleting the plan.
CREATE TABLE workout (
    id         INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
    day        INTEGER NOT NULL,
    plan_id    INTEGER REFERENCES training_plan (id) ON DELETE SET NULL,
    plan_name  TEXT    NOT NULL,
    created_at INTEGER NOT NULL
);
CREATE INDEX index_workout_day ON workout (day);
CREATE INDEX index_workout_plan_id ON workout (plan_id);

CREATE TABLE workout_set (
    id          INTEGER NOT NULL PRIMARY KEY AUTOINCREMENT,
    workout_id  INTEGER NOT NULL REFERENCES workout (id) ON DELETE CASCADE,
    exercise_id INTEGER NOT NULL REFERENCES exercise (id) ON DELETE CASCADE,
    position    INTEGER NOT NULL,
    reps        INTEGER NOT NULL,
    weight_kg   REAL    NOT NULL
);
CREATE INDEX index_workout_set_workout_id ON workout_set (workout_id);
CREATE INDEX index_workout_set_exercise_id ON workout_set (exercise_id);

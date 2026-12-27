-- kcal_goal now applies to days without training. Both goals start out equal, so nothing changes until one is edited.
ALTER TABLE profile ADD COLUMN training_kcal_goal INTEGER NOT NULL DEFAULT 0;
UPDATE profile SET training_kcal_goal = kcal_goal;

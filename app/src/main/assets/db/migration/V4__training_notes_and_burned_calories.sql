-- burned_kcal is the AI estimate of the extra energy a training took. NULL means there is none, and the day keeps the
-- training day goal. burned_note holds what the estimate assumed.
ALTER TABLE workout ADD COLUMN note TEXT NOT NULL DEFAULT '';
ALTER TABLE workout ADD COLUMN burned_kcal INTEGER;
ALTER TABLE workout ADD COLUMN burned_note TEXT NOT NULL DEFAULT '';

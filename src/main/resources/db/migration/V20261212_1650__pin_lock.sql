-- Wrong PIN tries in a row (FR-16). At 3 the PIN is locked until the customer sets a new one.
ALTER TABLE customer ADD COLUMN pin_failures INT NOT NULL DEFAULT 0;

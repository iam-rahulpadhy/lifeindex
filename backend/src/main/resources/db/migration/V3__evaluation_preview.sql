-- Store the validated AI result until the user confirms goal progress.
ALTER TABLE checkins ADD COLUMN evaluation_preview text;

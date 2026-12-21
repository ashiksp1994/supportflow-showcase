-- RP-3: the requester's 1-5 rating after resolution (the newest counts; fixed once the ticket is closed)
ALTER TABLE tickets ADD COLUMN rating         INTEGER  CHECK (rating BETWEEN 1 AND 5);
ALTER TABLE tickets ADD COLUMN rating_comment TEXT;
ALTER TABLE tickets ADD COLUMN rated_at       TIMESTAMPTZ;

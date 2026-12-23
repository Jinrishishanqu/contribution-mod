-- Embedded databases only. Preserve the keys of daily rows and event claims.
CREATE TABLE checkin_calendar (
    singleton_id INT NOT NULL PRIMARY KEY CHECK (singleton_id = 1),
    storage_shift_days INT CHECK (storage_shift_days IN (-1, 0))
);

INSERT INTO checkin_calendar (singleton_id, storage_shift_days)
SELECT 1, CASE WHEN EXISTS (SELECT 1 FROM checkin_daily)
                 OR EXISTS (SELECT 1 FROM checkin_player)
                 OR EXISTS (SELECT 1 FROM checkin_event)
                 OR EXISTS (SELECT 1 FROM checkin_event_claim)
               THEN NULL ELSE 0 END;

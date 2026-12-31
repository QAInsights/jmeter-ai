CREATE TABLE IF NOT EXISTS web_events (
  day TEXT NOT NULL,
  event TEXT NOT NULL,
  target TEXT NOT NULL DEFAULT '',
  location TEXT NOT NULL DEFAULT '',
  path TEXT NOT NULL DEFAULT '',
  count INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (day, event, target, location, path)
);

CREATE INDEX IF NOT EXISTS idx_web_events_day ON web_events(day);

ALTER TABLE starter_messages ADD COLUMN month TEXT NOT NULL DEFAULT '';
ALTER TABLE starter_messages ADD COLUMN kind TEXT NOT NULL DEFAULT 'chat';
CREATE INDEX IF NOT EXISTS starter_install_month_kind ON starter_messages(install_id, month, kind);
CREATE INDEX IF NOT EXISTS starter_ip_month ON starter_messages(ip_hash, month);

CREATE TABLE IF NOT EXISTS starter_rejections (
	id INTEGER PRIMARY KEY,
	month TEXT NOT NULL,
	day TEXT NOT NULL,
	install_id TEXT NOT NULL,
	reason TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS starter_rejections_month ON starter_rejections(month);
CREATE INDEX IF NOT EXISTS starter_rejections_day ON starter_rejections(day);

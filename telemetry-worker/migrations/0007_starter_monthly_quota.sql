ALTER TABLE starter_messages ADD COLUMN month TEXT NOT NULL DEFAULT '';
ALTER TABLE starter_messages ADD COLUMN kind TEXT NOT NULL DEFAULT 'chat';
CREATE INDEX IF NOT EXISTS starter_install_month_kind ON starter_messages(install_id, month, kind);
CREATE INDEX IF NOT EXISTS starter_ip_month ON starter_messages(ip_hash, month);

CREATE TABLE IF NOT EXISTS starter_rejections (
	month TEXT NOT NULL,
	reason TEXT NOT NULL,
	count INTEGER NOT NULL DEFAULT 0,
	PRIMARY KEY (month, reason)
);

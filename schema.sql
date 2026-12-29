CREATE TABLE IF NOT EXISTS users (phone TEXT PRIMARY KEY, name TEXT, token TEXT, last_seen INTEGER);
CREATE INDEX IF NOT EXISTS idx_users_token ON users(token);
CREATE TABLE IF NOT EXISTS contacts (owner TEXT, peer TEXT, name TEXT, created INTEGER, PRIMARY KEY(owner,peer));
CREATE TABLE IF NOT EXISTS messages (id INTEGER PRIMARY KEY AUTOINCREMENT, from_phone TEXT, from_name TEXT, to_phone TEXT, kind TEXT, body TEXT, audio_id TEXT, dur INTEGER, created INTEGER, acked INTEGER DEFAULT 0, done INTEGER DEFAULT 0, done_at INTEGER, done_by TEXT);
CREATE INDEX IF NOT EXISTS idx_msg_to ON messages(to_phone, id);
CREATE INDEX IF NOT EXISTS idx_msg_from ON messages(from_phone, id);
CREATE TABLE IF NOT EXISTS audio (id TEXT PRIMARY KEY, chunks INTEGER, created INTEGER, owner TEXT);
CREATE TABLE IF NOT EXISTS audio_chunks (audio_id TEXT, idx INTEGER, data BLOB, PRIMARY KEY(audio_id, idx));
CREATE TABLE IF NOT EXISTS calls (id TEXT PRIMARY KEY, from_phone TEXT, from_name TEXT, to_phone TEXT, state TEXT, created INTEGER);

-- 3.2 additions for existing databases (safe to re-run is not guaranteed; run once):
-- ALTER TABLE messages ADD COLUMN done INTEGER DEFAULT 0;
-- ALTER TABLE messages ADD COLUMN done_at INTEGER;
-- ALTER TABLE messages ADD COLUMN done_by TEXT;

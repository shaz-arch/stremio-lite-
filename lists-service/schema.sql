-- Stremonino shared lists. Only list names, title ids/names, display names and votes: never keys or emails.
CREATE TABLE IF NOT EXISTS lists (id TEXT PRIMARY KEY, name TEXT NOT NULL, code TEXT NOT NULL UNIQUE, owner TEXT NOT NULL, created INTEGER NOT NULL, used INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS members (id TEXT PRIMARY KEY, list TEXT NOT NULL, name TEXT NOT NULL, token TEXT NOT NULL UNIQUE, joined INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS members_list ON members(list);
CREATE TABLE IF NOT EXISTS items (list TEXT NOT NULL, title TEXT NOT NULL, type TEXT NOT NULL, name TEXT NOT NULL, year TEXT NOT NULL, by TEXT NOT NULL, added INTEGER NOT NULL, watched INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (list, title));
CREATE TABLE IF NOT EXISTS votes (list TEXT NOT NULL, title TEXT NOT NULL, member TEXT NOT NULL, PRIMARY KEY (list, title, member));

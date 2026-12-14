CREATE TABLE IF NOT EXISTS products (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    category INTEGER NOT NULL,
    description TEXT NOT NULL,
    display_order INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS offers (
    product_id INTEGER REFERENCES products(id) NOT NULL,
    store TEXT NOT NULL,
    price INTEGER NOT NULL CHECK(price > 0),
    PRIMARY KEY(product_id, store)
);
CREATE TABLE IF NOT EXISTS accounts (
    username TEXT PRIMARY KEY,
    password_hash TEXT NOT NULL,
    admin INTEGER NOT NULL DEFAULT 0 CHECK(admin IN (0,1))
);
CREATE TABLE IF NOT EXISTS categories(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT UNIQUE COLLATE NOCASE NOT NULL);
CREATE TABLE IF NOT EXISTS stores(name TEXT PRIMARY KEY COLLATE NOCASE, url TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS pictures(product_id INTEGER PRIMARY KEY REFERENCES products(id) ON DELETE CASCADE, image BLOB NOT NULL);
CREATE TABLE IF NOT EXISTS history(id INTEGER PRIMARY KEY AUTOINCREMENT, product_id INTEGER REFERENCES products(id) ON DELETE CASCADE, store TEXT, price INTEGER, recorded TEXT DEFAULT CURRENT_TIMESTAMP);
CREATE TABLE IF NOT EXISTS suspended(username TEXT PRIMARY KEY REFERENCES accounts(username));
CREATE TABLE IF NOT EXISTS catalog_state(next_id INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS profiles (
    username TEXT PRIMARY KEY REFERENCES accounts(username) ON DELETE CASCADE,
    full_name TEXT NOT NULL,
    phone TEXT NOT NULL,
    city TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS live_history (
    id INTEGER PRIMARY KEY,
    model TEXT NOT NULL COLLATE NOCASE,
    variant TEXT NOT NULL,
    batch TEXT NOT NULL,
    checked INTEGER NOT NULL,
    paise INTEGER NOT NULL CHECK(paise>0),
    store TEXT NOT NULL,
    UNIQUE(model,variant,batch)
);
CREATE INDEX IF NOT EXISTS history_by_variant ON live_history(model,variant,checked DESC,id DESC);
CREATE TABLE IF NOT EXISTS price_alerts (
    username TEXT NOT NULL REFERENCES accounts(username) ON DELETE CASCADE,
    model TEXT NOT NULL COLLATE NOCASE,
    variant TEXT NOT NULL,
    target INTEGER NOT NULL CHECK(target>0),
    PRIMARY KEY(username,model,variant)
);

CREATE TABLE IF NOT EXISTS wishlist (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL REFERENCES accounts(username) ON DELETE CASCADE,
    model TEXT NOT NULL COLLATE NOCASE,
    variant TEXT NOT NULL,
    query TEXT NOT NULL,
    UNIQUE(username,model,variant)
);

CREATE TABLE IF NOT EXISTS recent_searches (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL REFERENCES accounts(username) ON DELETE CASCADE,
    query TEXT NOT NULL,
    search_key TEXT NOT NULL,
    searched INTEGER NOT NULL,
    UNIQUE(username,search_key)
);
CREATE INDEX IF NOT EXISTS recent_by_user ON recent_searches(username,id DESC);

CREATE TABLE IF NOT EXISTS reset_versions (
    username TEXT PRIMARY KEY REFERENCES accounts(username) ON DELETE CASCADE,
    version INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS search_counts (
    day TEXT NOT NULL, term TEXT NOT NULL, searches INTEGER NOT NULL,
    PRIMARY KEY(day,term)
);
CREATE TABLE IF NOT EXISTS compared_stores (
    observation INTEGER NOT NULL REFERENCES live_history(id) ON DELETE CASCADE,
    store TEXT NOT NULL, paise INTEGER NOT NULL CHECK(paise>0),
    PRIMARY KEY(observation,store)
);
CREATE TABLE IF NOT EXISTS reviews (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    username TEXT NOT NULL REFERENCES accounts(username) ON DELETE CASCADE,
    model TEXT COLLATE NOCASE NOT NULL, variant TEXT NOT NULL,
    stars INTEGER NOT NULL CHECK(stars BETWEEN 1 AND 5),
    comment TEXT NOT NULL, updated INTEGER NOT NULL,
    UNIQUE(username,model,variant)
);
CREATE INDEX IF NOT EXISTS review_list ON reviews(model,variant,updated DESC);

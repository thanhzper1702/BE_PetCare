-- PetCare O2O - Newsletter subscribers persistence

CREATE TABLE IF NOT EXISTS newsletter_subscribers (
    id UUID PRIMARY KEY,
    email VARCHAR(200) NOT NULL UNIQUE,
    source VARCHAR(60) NOT NULL DEFAULT 'footer',
    subscribed_at TIMESTAMP NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_newsletter_subscribed_at ON newsletter_subscribers (subscribed_at DESC);

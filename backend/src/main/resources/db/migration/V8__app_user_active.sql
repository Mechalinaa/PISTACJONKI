-- Status konta: false = konto zablokowane (nie może się zalogować, a jego wydane tokeny przestają działać).
-- Istniejące konta dostają DEFAULT true - migracja nie zmienia możliwości logowania nikogo z obecnych użytkowników.
-- Blokada/odblokowanie (na razie ręcznie, SQL):  UPDATE app_user SET active = false WHERE id = '...';
--
-- IF NOT EXISTS: ta migracja przez chwilę istniała jako V7 na branchu feature/backend-authentication,
-- więc część baz deweloperskich ma już tę kolumnę - wtedy V8 nic nie zmienia.
ALTER TABLE app_user
    ADD COLUMN IF NOT EXISTS active boolean NOT NULL DEFAULT true;

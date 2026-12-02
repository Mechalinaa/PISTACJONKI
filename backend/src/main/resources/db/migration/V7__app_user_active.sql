-- Status konta: false = konto zablokowane (nie może się zalogować, a jego wydane tokeny przestają działać).
-- Istniejące konta dostają DEFAULT true - migracja nie zmienia możliwości logowania nikogo z obecnych użytkowników.
-- Blokada/odblokowanie (na razie ręcznie, SQL):  UPDATE app_user SET active = false WHERE id = '...';
ALTER TABLE app_user
    ADD COLUMN active boolean NOT NULL DEFAULT true;

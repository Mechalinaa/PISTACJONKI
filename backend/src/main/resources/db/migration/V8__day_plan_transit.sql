-- Komunikacja miejska w planie dnia: odcinek dojazdu jako punkt planu (type TRANSIT) z trasą z OpenTripPlannera.
--  * route = trasa w formacie TransitRoute (odcinki, linie, przesiadki, geometria do mapy); NULL dla innych punktów.
--  * Godziny TRANSIT to odjazd i przyjazd (Europe/Warsaw), więc walidacja nakładania się działa jak dla innych punktów.
ALTER TABLE day_plan_items DROP CONSTRAINT day_plan_items_type_check;
ALTER TABLE day_plan_items ADD CONSTRAINT day_plan_items_type_check
    CHECK (type IN ('EVENT', 'MEAL', 'BREAK', 'FREE_TIME', 'OTHER', 'TRANSIT'));
ALTER TABLE day_plan_items ADD COLUMN route jsonb;

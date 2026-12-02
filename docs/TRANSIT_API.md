# Komunikacja miejska – API (`/api/transit`)

Źródło: **OpenTripPlanner 2.10** (kontener `smartapp-otp`, `transit/compose.yaml`) z grafem zbudowanym z
**GTFS ZTM w Gdańsku** (otwarte dane, ckan.multimediagdansk.pl) i **OSM** (Geofabrik, przycięte do Trójmiasta).
Opóźnienia na żywo: GTFS-RT ZTM (tripUpdates, vehiclePositions) – OTP odpytuje co 30 s.
Strefa czasowa: Europe/Warsaw (godziny ISO z offsetem, w planie dnia `HH:mm`).

## Endpointy

| Metoda i adres | Dostęp | Opis |
|---|---|---|
| `GET /api/transit/status` | publiczny | `available`, zakres dat rozkładu `serviceStart`–`serviceEnd`; 503 gdy OTP nie działa |
| `POST /api/transit/routes` | publiczny | trasa A → B z wariantami (`count` 1–6), `arriveBy` |
| `POST /api/transit/chain` | publiczny | dojazdy do kolejnych wydarzeń + ostrzeżenia (plan gościa) |
| `POST /api/day-plans/{id}/transit` | 🔒 / token rozmowy | „Jadę komunikacją”: dopisuje punkty `TRANSIT` do planu |
| `DELETE /api/day-plans/{id}/transit` | 🔒 | usuwa punkty `TRANSIT` |
| `POST /api/agent/transit/route` | publiczny (webhook) | `get_transit_route`, odpowiedź `{ok, message, route}` |
| `POST /api/agent/day-plans/transit` | `X-Agent-Session` | `add_transit_to_my_plan` |

Punkt (`from`, `to`, `origin`): jedno z `{lat, lon, label?}` (geolokalizacja), `{eventId}` (miejsce wydarzenia),
`{address}` (najpierw nazwy dzielnic z katalogu, potem Nominatim ograniczony do Trójmiasta).

```json
POST /api/transit/routes
{ "from": {"address": "Wrzeszcz"}, "to": {"eventId": "trojmiasto-595676-2026-12-03-1200"}, "arriveBy": true }
```
Bez `time` przy `arriveBy` do wydarzenia: przyjazd = start − 5 min.

```json
POST /api/transit/chain
{ "origin": {"lat": 54.38, "lon": 18.60}, "date": "2026-12-05", "bufferMinutes": 5,
  "eventIds": ["mock-014"],
  "stops": [{"eventId": "mock-016", "start": "16:00", "end": "18:00", "availableFrom": "13:00"}] }
```
Każdy odcinek łańcucha ma `status`: `OK` (zdążysz; `slackMin` = zapas od końca poprzedniego punktu),
`LATE` (`lateMin`, trasa najszybsza po końcu poprzedniego punktu), `NO_ROUTE`, `SAME_PLACE`, `UNKNOWN_TIME`;
`warnings` – zdania po polsku, `allOnTime`.

## Algorytm łańcucha
1. arrive-by na `start − bufor`; spośród wariantów odjeżdżających po `availableFrom` (koniec poprzedniego punktu planu)
   wybierany jest ten z najpóźniejszym odjazdem (najmniej czekania), reszta → `alternatives`;
2. gdy żaden nie pasuje – najwcześniejszy odjazd po końcu poprzedniego punktu: przyjazd przed startem = „na styk”, po starcie = `LATE`;
3. wariant „cała droga pieszo” > 25 min jest pomijany, gdy istnieje komunikacja.

## Przechowywanie
- **Zalogowany:** punkty planu `type = TRANSIT` (`day_plan_items`, migracja V8) – godziny odjazd–przyjazd, opis kroków,
  `route` (jsonb: `{from, to, itinerary}` z odcinkami i geometrią). Zapis przez `DayPlanService.update` – ta sama walidacja
  (brak nakładania) co edycja z UI. Dojazdy `LATE`/`NO_ROUTE` nie trafiają do planu, zostają ostrzeżeniem.
- **Gość:** `localStorage["smartapp.guestPlan.transit"]` = `{ "RRRR-MM-DD": {origin, bufferMinutes, items, warnings, eventIds} }`
  obok `smartapp.guestPlan`; zmiana listy wydarzeń dnia unieważnia trasy (panel prosi o ponowne wyznaczenie).

## Błędy
`503 TRANSIT_UNAVAILABLE` (OTP wyłączony/nie odpowiada), `422 PLACE_NOT_FOUND`, `422 OUTSIDE_AREA`,
`400 STOPS_REQUIRED` / `DATE_REQUIRED`, `404` (cudzy/nieistniejący plan, wydarzenie).

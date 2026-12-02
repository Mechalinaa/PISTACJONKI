# Plany dnia i „Wybieram się” – API

Wszystkie endpointy wymagają zalogowania (`Authorization: Bearer <JWT>`) albo – dla narzędzi agenta – nagłówka `X-Agent-Session` (patrz [ELEVENLABS_AGENT.md §11](ELEVENLABS_AGENT.md)). Użytkownik zawsze pochodzi z tokenu. Godziny `HH:mm`, strefa Europe/Warsaw.

## „Wybieram się” / „Mój dzień”
- `POST /api/events/{eventId}/participation` – dodaje (idempotentnie). `DELETE` – usuwa. Odpowiedź: `{eventId, going, changed, title, when, message}`. Nieznane wydarzenie → 404.
- `GET /api/events/my-day` – wydarzenia użytkownika (nadchodzące i trwające), posortowane po starcie. Tabela `user_event_participations`, unikalna para (user, event).

## Plan dnia
Plan ma status `DRAFT` (propozycja agenta) albo `ACCEPTED` (zapisany przez użytkownika). Na dzień jest najwyżej jeden zaakceptowany plan; nowy szkic zastępuje stare szkice tego dnia.

- `GET /api/day-plans?date=RRRR-MM-DD` – zaakceptowany plan, a gdy go nie ma – najnowszy szkic; 404 `DAY_PLAN_NOT_FOUND`.
- `GET /api/day-plans/{id}`, `DELETE /api/day-plans/{id}` (204). Cudzy plan = 404.
- `PUT /api/day-plans/{id}` – `{items: [...], status?: "ACCEPTED"}`; kolejność listy = kolejność planu. Backend sprawdza: początek < koniec, brak nakładania, godziny w obrębie prawdziwych godzin wydarzenia, budżet. Błąd → 400 `DAY_PLAN_INVALID` z listą `errors`. Koszt liczy serwer.

`DayPlan`: `id, date, status, startTime, endTime, activityCount, totalEstimatedCost (null = brak cen), costIncomplete, budget, summary, items[], createdAt, updatedAt`.
`DayPlanItem`: `id, orderIndex, type (EVENT|MEAL|BREAK|FREE_TIME|OTHER), title, description, startTime, endTime, location, address, estimatedCost, travelTimeMinutes, eventId, url`.

## Endpointy agenta
- `GET /api/agent/me/preferences` – zainteresowania, języki, budżet (bez danych zdrowotnych).
- `POST /api/agent/day-plans/generate` – parametry jak `make_plan` + `planId`, `notes`; zapisuje szkic, zwraca `{planId, spoken, items, totalCost, note}`.
- `POST /api/agent/day-plans` `{planId}` – akceptuje szkic.
- `GET /api/agent/day-plans?date=` – `{found, spoken, plan}`.

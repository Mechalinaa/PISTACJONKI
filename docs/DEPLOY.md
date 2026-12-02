# Wystawienie backendu publicznie

Dlaczego to w ogóle potrzebne: narzędzia agenta ElevenLabs (`search_events`, `get_event_details`) wołają backend **ze swoich serwerów**, a `localhost` jest dla nich niewidoczny. Do developmentu wystarczy tunel, na demo – stały hosting.

Pliki: `backend/Dockerfile` (kontekst = katalog główny repo), `compose.demo.yaml`, `scripts/tunnel.sh`, `.dockerignore`.

## (a) Tunel na czas developmentu

```bash
# 1. backend lokalnie (dowolny wariant)
cd backend && docker compose up -d && ./mvnw spring-boot:run              # profil dev, dane mock
# albo: docker compose -f compose.demo.yaml --env-file backend/.env up -d --build   # profil demo, dane z ./data

# 2. tunel (z katalogu głównego repo)
scripts/tunnel.sh                  # cloudflared albo ngrok - co jest zainstalowane
PORT=9090 scripts/tunnel.sh        # inny port backendu
TUNNEL=ngrok scripts/tunnel.sh     # wymuszenie narzędzia
```
Skrypt sprawdza `/actuator/health`, uruchamia tunel i wypisuje publiczny adres oraz gotowe komendy `curl`. Niczego nie instaluje: jeśli brakuje narzędzia, wypisze instrukcję (`brew install cloudflared`).

**Uwaga – zmienny adres.** Darmowy *quick tunnel* cloudflared (`*.trycloudflare.com`) i darmowy ngrok bez domeny dostają **nowy adres po każdym uruchomieniu**. Wtedy trzeba zaktualizować URL w obu narzędziach w panelu ElevenLabs (`{BACKEND_URL}`). Stały adres można dostać na trzy sposoby:
- **ngrok:** darmowe konto ma jedną statyczną domenę (`ngrok http 8080 --url=<twoja>.ngrok-free.app`; domenę rezerwuje się w panelu ngrok);
- **cloudflared z kontem:** *named tunnel* na własnej domenie w Cloudflare (`cloudflared tunnel create smartapp` + rekord DNS);
- **hosting z punktu (b)** – adres stały od razu.

Tunel jest publiczny. Wystawia to samo co backend: publiczne endpointy, a signed URL tylko z limitem. **Nie zostawiaj go włączonego, gdy z niego nie korzystasz.**

## (b) Wdrożenie na demo: Railway

**Wybór: [Railway](https://railway.com)** – obraz z naszego `backend/Dockerfile` plus zarządzany PostgreSQL w tym samym projekcie, dodawany jednym kliknięciem. Usługa nie usypia się po bezczynności (w przeciwieństwie do darmowego planu Render), więc webhooki ElevenLabs z timeoutem kilkunastu sekund nie trafią na „zimny start”. Koszt na hackathon: kredyt próbny albo plan Hobby (kilka USD miesięcznie). Sprawdźcie aktualny cennik przed założeniem konta. Alternatywa bez nowego konta: dowolny VPS z Dockerem i `compose.demo.yaml` (te same komendy co lokalnie).

Kroki (robi człowiek, ~15 min):
1. Railway → *New Project* → *Deploy from GitHub repo* → wybierz repo i gałąź.
2. W ustawieniach usługi backendu:
   - **Root directory:** katalog główny repo (nie `backend/`, bo obraz kopiuje też `data/`);
   - zmienna **`RAILWAY_DOCKERFILE_PATH=backend/Dockerfile`**;
   - *Healthcheck path:* `/actuator/health`.
3. *New* → *Database* → *PostgreSQL*. W zmiennych backendu ustaw (referencje do bazy w składni Railway):
   ```
   DB_HOST=${{Postgres.PGHOST}}
   DB_PORT=${{Postgres.PGPORT}}
   POSTGRES_DB=${{Postgres.PGDATABASE}}
   POSTGRES_USER=${{Postgres.PGUSER}}
   POSTGRES_PASSWORD=${{Postgres.PGPASSWORD}}
   SPRING_PROFILES_ACTIVE=demo
   SEED_LOCATIONS=file:/data/events_*.json
   JWT_SECRET=<openssl rand -base64 48>
   ELEVENLABS_API_KEY=<klucz>
   ELEVENLABS_AGENT_ID=<agent_...>
   GOOGLE_CLIENT_ID=<jeśli logowanie Google>
   CORS_ALLOWED_ORIGINS=https://<adres-frontendu>
   ```
   `PORT` ustawia Railway sam (`server.port=${PORT:8080}`).
4. *Settings → Networking → Generate domain*. Dostajesz stały adres `https://<nazwa>.up.railway.app`, który wpisujesz jako `{BACKEND_URL}` w narzędziach ElevenLabs.
5. Sprawdzenie: `curl https://<nazwa>.up.railway.app/actuator/health`.

Dane: obraz zawiera kopię `data/` z chwili budowania. Profil `demo` wczytuje ją tylko do **pustej** bazy. Odświeżenie danych na demo to import (`/api/admin/**`, etap 2) albo wyczyszczenie bazy i redeploy.
Jedno polecenie scrapuje wszystkie źródła i (z `--push`) importuje je do działającego backendu: `scripts/refresh_data.sh --push` (opis: [`scrapers/README.md`](../scrapers/README.md#odświeżanie-danych-scriptsrefresh_datash)).

## (c) Checklista przed demo

**Dane**
- [ ] `data/events_*.json` są świeże (scrapery uruchomione w dniu demo, `fetchedAt` = dziś) i nie ma w nich `mock-*`.
- [ ] Baza demo wczytała dane: `curl $BACKEND_URL/api/events | jq length` > 0, a `curl "$BACKEND_URL/api/agent/events/search?date=today"` zwraca wydarzenia.
- [ ] Aktywny jest profil `demo`, nie `dev` (w logach startu: `The following profiles are active: "demo"`).

**Sekrety**
- [ ] `JWT_SECRET` ustawiony (inaczej tokeny tracą ważność po restarcie).
- [ ] `ELEVENLABS_API_KEY` i `ELEVENLABS_AGENT_ID` ustawione: `curl $BACKEND_URL/api/elevenlabs/signed-url` zwraca `200` (a nie `503 VOICE_NOT_CONFIGURED`).
- [ ] Żaden `.env` nie jest w repo (`git status`, `git log -p | grep -i elevenlabs_api_key` jest puste).

**CORS i limity**
- [ ] `CORS_ALLOWED_ORIGINS` = dokładny adres frontendu (schemat + host + port), **bez `*`**.
- [ ] Limity signed URL są sensowne na demo (domyślnie 10 na godzinę na IP). Na sali wszyscy mogą mieć to samo IP (wspólne Wi-Fi/NAT), więc na czas prezentacji rozważ `SIGNED_URL_LIMIT_PER_IP=50`.

**Agent**
- [ ] W obu narzędziach w panelu ElevenLabs jest **aktualny** `{BACKEND_URL}` (po tunelu adres się zmienia).
- [ ] Test narzędzi w panelu: rozmowa „Jestem na Zaspie, co dziś za darmo?”. W *Conversations → Tool calls* widać `search_events` z `district=Zaspa`, `free=true`, a odpowiedź ma status 200.
- [ ] Test „00:00”: pytanie o wydarzenie z `timeKnown: false` – agent mówi „brak danych o godzinie”.
- [ ] Test z frontendu: przycisk mikrofonu → rozmowa startuje (signed URL), `showEventsOnMap` podświetla wydarzenia.

## (d) Kontrola przed demo

Jedna komenda, kilkanaście sekund: czy backend żyje i ma świeże dane. Skrypt tylko czyta (plany są bezstanowe, nic nie zapisuje). Wymaga `curl` i `jq` (`brew install jq` / `sudo apt install jq`). Działa na macOS i Linuksie.

```bash
scripts/smoke_test.sh                                   # http://localhost:8080
scripts/smoke_test.sh https://<nazwa>.up.railway.app    # wdrożony backend (albo BASE_URL=...)
FRONTEND_ORIGIN=https://<adres-frontendu> scripts/smoke_test.sh <url>   # + test CORS
scripts/smoke_test.sh -v <url>                          # przy błędzie pokaż body odpowiedzi
```

Sprawdza po kolei: health, źródła danych (`gak`, `trojmiasto`, `wbp`: liczba wydarzeń, dziś/jutro, do kiedy sięgają, kiedy pobrane), wydarzenia na dziś bez `fallback`, dzielnice person, plany dla 4 person (Krystyna, Kuba, Nowakowie, Olena), `adjust` „bliżej”, webhooki agenta (`search_events`, `make_plan`), signed URL (**dokładnie jedno** wywołanie, bo jest limit na IP) i opcjonalnie CORS.

| Znak | Znaczenie | Co zrobić |
|---|---|---|
| ✅ | działa | – |
| ⚠️ | demo przejdzie, ale coś jest nie tak: dane źródła kończą się przed pojutrzem albo scraper nie chodził > 2 dni, pusty plan dla persony (powód z `stats` jest wypisany), 503 z signed URL (brak klucza ElevenLabs), 429 (wyczerpany limit), w bazie są inne źródła niż trzy prawdziwe (np. `mock`) | uruchomić scrapery i przeładować dane, uzupełnić sekrety, zmienić personę/okno w scenariuszu demo |
| ❌ | krytyczne: backend nie odpowiada, źródło nie ma wydarzeń na dziś i jutro, `GET /api/events` na dziś jest puste lub jest zastępstwem (`fallback: true`), błąd HTTP w planie/agencie, CORS nie przepuszcza frontendu | nie zaczynać demo, naprawić |

Kod wyjścia: `0` = brak ❌ (ostrzeżenia dozwolone), `1` = jest ❌, `2` = brak `curl`/`jq` albo zły argument. Można więc użyć go w CI lub przed `scripts/tunnel.sh`: `scripts/smoke_test.sh && scripts/tunnel.sh`.

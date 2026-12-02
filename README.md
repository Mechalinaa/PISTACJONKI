# PISTACJONKI – GdańskSięDzieje

Aplikacja z wydarzeniami w Gdańsku: odkrywanie i wyszukiwanie wydarzeń, plan dnia, „Mój dzień” i agent głosowy (ElevenLabs).

- `backend/` – Spring Boot (Java 21) + PostgreSQL, port **8080**
- `frontend/` – React + Vite, port **5173**
- `data/` – wydarzenia ze scraperów (`events_*.json`), wczytywane do pustej bazy przy starcie backendu
- `scrapers/` – skrypty pobierające wydarzenia (opcjonalne, dane są już w `data/`)
- `docs/` – dokumentacja API i konfiguracji agenta

## Uruchomienie krok po kroku

### 1. Wymagania (jednorazowo)

- **Java 21** (JDK) – `java -version`
- **Node.js 20+** z npm – `node -v`
- **Docker Desktop** (uruchomiony) – `docker version`

Mavena nie trzeba instalować – backend ma wrapper `mvnw`.

### 2. Konfiguracja backendu (jednorazowo)

```powershell
cd backend
Copy-Item .env.example .env
```

Uzupełnij w `backend/.env`:

| Zmienna | Co wpisać |
|---|---|
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | np. `smartapp` / `smartapp` / `smartapp` |
| `DB_HOST`, `DB_PORT` | `localhost` i port bazy (np. `5432`; jeśli jest zajęty – inny, np. `5434`) |
| `JWT_SECRET` | losowy tekst, min. 32 znaki (logowanie) |
| `ELEVENLABS_API_KEY`, `ELEVENLABS_AGENT_ID` | tylko jeśli chcesz agenta głosowego |
| `GOOGLE_CLIENT_ID` | tylko dla „Zaloguj przez Google” |

`IMPORT_TOKEN` jest potrzebny tylko do importu ze scraperów. Plik `.env` nie trafia do repozytorium.

### 3. Baza danych

Z katalogu `backend/`:

```powershell
docker compose up -d
```

Uruchamia PostgreSQL w kontenerze `smartapp-postgres`. Dane zostają w wolumenie między uruchomieniami.

### 4. Backend

Z katalogu `backend/`:

```powershell
.\mvnw.cmd spring-boot:run
```

(macOS/Linux: `./mvnw spring-boot:run`). Domyślny profil to `dev`. Przy pierwszym starcie:

- Flyway zakłada tabele (migracje w `backend/src/main/resources/db/migration`),
- pusta tabela wydarzeń jest wypełniana plikami `data/events_*.json`.

Backend działa, gdy `http://localhost:8080/api/events` zwraca listę wydarzeń w JSON.

### 5. Frontend

W nowym oknie, z katalogu `frontend/`:

```powershell
Copy-Item .env.example .env.local
npm install
npm run dev
```

W `frontend/.env.local` ustaw `VITE_API_URL=http://localhost:8080` (puste = frontend pokazuje tylko dane demo bez backendu). `VITE_GOOGLE_CLIENT_ID` – opcjonalnie, ten sam co `GOOGLE_CLIENT_ID` w backendzie.

Otwórz **http://localhost:5173**. Załóż konto przyciskiem „Załóż konto”, żeby zobaczyć Preferencje, Zaplanuj, Mój dzień i Grupy.

### 6. Komunikacja miejska (opcjonalnie)

Trasy liczy **OpenTripPlanner 2** w Dockerze z rozkładu **GTFS ZTM w Gdańsku** (+ opóźnienia GTFS-RT) i mapy **OpenStreetMap**. Bez tego kroku aplikacja działa, tylko przełącznik „Jadę komunikacją miejską” pokaże, że planer jest niedostępny.

Z katalogu głównego repo (Git Bash; pierwsze uruchomienie pobiera ~140 MB i buduje graf ok. 3 min, potrzeba ~4 GB RAM dla Dockera):

```powershell
bash transit/update-data.sh
docker compose -f transit/compose.yaml up -d
```

Sprawdzenie: `http://localhost:8080/api/transit/status` zwraca `"available": true` i zakres dat rozkładu. Adres OTP w backendzie: `OTP_URL` (domyślnie `http://localhost:8888`).

**Aktualizacja danych:** ZTM publikuje rozkład tylko na kilkanaście dni naprzód, więc `bash transit/update-data.sh` uruchamiaj codziennie (cron / Harmonogram zadań Windows). Skrypt buduje nowy graf obok starego, podmienia go dopiero po sukcesie i restartuje `smartapp-otp`; OSM odświeża co 7 dni (`FORCE_OSM=1` wymusza). Opóźnienia na żywo OTP pobiera sam co 30 s.

W „Zaplanuj” (zalogowany) i w panelu planu gościa przy rozmowie z agentem jest przełącznik **„Jadę komunikacją miejską – podaj mi trasę”**: adres startowy albo „Moja lokalizacja” (przeglądarka pyta o zgodę), zapas przed startem, trasy z przesiadkami i odcinkami pieszymi, ostrzeżenia „nie zdążysz” i mapa. API: [`docs/TRANSIT_API.md`](docs/TRANSIT_API.md).

### 7. Agent głosowy (opcjonalnie)

Bez tego kroku aplikacja działa, tylko rozmowa z agentem nie wyszuka wydarzeń. Agent działa na serwerach ElevenLabs, więc backend musi być dostępny publicznie – patrz [Tunel Cloudflare](#tunel-cloudflare-dla-agenta-elevenlabs-development) poniżej.

### Testy

```powershell
cd backend; .\mvnw.cmd test       # testy backendu (wymagają działającego Dockera – Testcontainers)
# test na żywym OTP (opcjonalny):  $env:OTP_LIVE_URL='http://localhost:8888'; .\mvnw.cmd test -Dtest=TransitLiveOtpTest
cd frontend; npm test             # testy frontendu (Vitest)
cd frontend; npm run build        # sprawdzenie typów i build produkcyjny
```

### Najczęstsze problemy

- **Port bazy zajęty** – zmień `DB_PORT` w `backend/.env`, zatrzymaj kontener (`docker compose down`) i uruchom ponownie.
- **Backend nie łączy się z bazą** – sprawdź, czy Docker Desktop działa i `docker ps` pokazuje `smartapp-postgres`.
- **Frontend pokazuje „wymaga serwera” / brak logowania** – brak `VITE_API_URL` w `frontend/.env.local`; po zmianie zrestartuj `npm run dev`.

## Tunel Cloudflare dla agenta ElevenLabs (development)

Agent głosowy działa na serwerach ElevenLabs i woła backend przez narzędzia typu **Webhook**. Serwery ElevenLabs nie widzą `localhost`, dlatego podczas developmentu wystawiamy lokalny backend przez darmowy tunel Cloudflare (bez konta).

### Instalacja (jednorazowo)

```powershell
winget install --id Cloudflare.cloudflared
```

Po instalacji otwórz nowe okno PowerShella. W starym oknie polecenie `cloudflared` nie będzie widoczne; możesz wtedy podać pełną ścieżkę:
`& "C:\Program Files (x86)\cloudflared\cloudflared.exe" ...`

### Uruchomienie

1. Uruchom bazę i backend (kroki 3–4 powyżej).
2. W osobnym oknie uruchom tunel i zostaw je otwarte:

   ```powershell
   cloudflared tunnel --url http://localhost:8080
   ```

3. Odczytaj adres tunelu z ramki `Your quick Tunnel has been created!` (`https://<losowe-slowa>.trycloudflare.com`).
   Jeśli ramka zniknęła z ekranu, adres poda sam cloudflared (port metryk jest w logu: `Starting metrics server on 127.0.0.1:<port>`):

   ```powershell
   Invoke-RestMethod http://127.0.0.1:20241/quicktunnel
   ```

4. Sprawdź w przeglądarce `https://<adres>/api/events` – powinna pojawić się lista wydarzeń w JSON.
5. Ustaw adres w narzędziach agenta – dwoma skryptami z katalogu głównego repo (klucz i id agenta czytają z `backend/.env`, istniejące narzędzia są aktualizowane, a nie dublowane):

   ```powershell
   node docs/elevenlabs/create-day-plan-tools.mjs https://<adres> --attach
   node docs/elevenlabs/update-agent-prompt.mjs https://<adres>
   ```

   Pierwszy tworzy/aktualizuje narzędzia planu dnia, „Mój dzień” i planu gościa; drugi przestawia `search_events` na nowy adres i uzupełnia prompt oraz zmienne dynamiczne. Szczegóły: [`docs/ELEVENLABS_AGENT.md`](docs/ELEVENLABS_AGENT.md) (§11) i [`docs/EVENTS_API.md`](docs/EVENTS_API.md).

### Ważne

- **Adres zmienia się przy każdym uruchomieniu tunelu** – po restarcie uruchom ponownie oba skrypty z kroku 5.
- Tunel działa tylko, dopóki okno jest otwarte (zatrzymanie: `Ctrl+C`).
- Tunel wystawia lokalny backend publicznie. Nie zostawiaj go włączonego, gdy go nie używasz.
- Rozmowa bierze nowy prompt i narzędzia dopiero przy starcie – po zmianach zacznij nową rozmowę.
- Błąd agenta `Client tool with name search_events is not defined on client` oznacza, że narzędzie ma typ **Client** – usuń je i dodaj ponownie jako **Webhook**.
- Agent korzysta z tej samej bazy co lokalny backend (kontener `smartapp-postgres`).

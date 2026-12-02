# GdańskSięDzieje

**Wydarzenia w Gdańsku w jednym miejscu – z planem dnia i agentem głosowym.**

GdańskSięDzieje zbiera prawdziwe wydarzenia z gdańskich instytucji i portali, pozwala je przeglądać, filtrować
i oglądać na mapie, a zalogowanym użytkownikom układa plan dnia dopasowany do ich zainteresowań, budżetu,
towarzystwa i pogody. Z aplikacją można też po prostu porozmawiać – agent głosowy (ElevenLabs) wyszukuje
wydarzenia i planuje dzień na podstawie tych samych danych.

> Repozytorium: `PISTACJONKI` · backend Spring Boot + PostgreSQL · frontend React + Vite · scrapery w Pythonie

---

## Spis treści

- [Funkcje](#funkcje)
- [Architektura](#architektura)
- [Technologie](#technologie)
- [Struktura repozytorium](#struktura-repozytorium)
- [Szybki start (development)](#szybki-start-development)
- [Konfiguracja – zmienne środowiskowe](#konfiguracja--zmienne-środowiskowe)
- [Wariant demo w Dockerze](#wariant-demo-w-dockerze)
- [Dane o wydarzeniach i scrapery](#dane-o-wydarzeniach-i-scrapery)
- [API](#api)
- [Konta i bezpieczeństwo](#konta-i-bezpieczeństwo)
- [Agent głosowy i tunel Cloudflare](#agent-głosowy-i-tunel-cloudflare)
- [Testy i jakość](#testy-i-jakość)
- [Baza danych i migracje Flyway](#baza-danych-i-migracje-flyway)
- [Rozwiązywanie problemów](#rozwiązywanie-problemów)
- [Dokumentacja](#dokumentacja)
- [Praca z repozytorium](#praca-z-repozytorium)

---

## Funkcje

**Bez konta (gość)**
- **Odkrywaj** – wydarzenia z podziałem na kategorie (muzyka, teatr, film, wystawa, warsztaty, sport, spacer…).
- **Szukaj** – po dacie i godzinach, kategorii, cenie (także „za darmo”), odległości od dzielnicy lub miejsca,
  wydarzeniach pod dachem, grupie odbiorców i języku.
- **Mapa** – wydarzenia na mapie Gdańska (Leaflet / OpenStreetMap).
- **Agent głosowy** – rozmowa po polsku, angielsku lub ukraińsku; agent wyszukuje wydarzenia i układa plan.
- **Dostępność** – większy tekst (razem z większymi znacznikami na mapie), wysoki kontrast, większe odstępy liter
  i wierszy, ograniczenie animacji, podkreślone linki, wyraźniejszy fokus.

**Po zalogowaniu**
- **Zaplanuj** – plan dnia z agentem albo samodzielne wyszukiwanie; planer uwzględnia czas dojazdu, posiłki
  i przerwy, a przy ryzyku deszczu proponuje wariant pod dachem.
- **Mój dzień** – lista wydarzeń oznaczonych „Wybieram się”, pogrupowana po dniach.
- **Plan B** – alternatywny plan pod dachem na wypadek deszczu (prognoza Open-Meteo).
- **Preferencje** – zainteresowania, budżet, języki i potrzeby (np. dostępność), używane przez planer i agenta.
- **Grupy** – wspólne wyjścia z bliskimi: zaproszenia kodem, profile podopiecznych (dzieci, seniorzy),
  „profil połączony” całej grupy.
- **Konto** – logowanie e-mailem i hasłem albo przez Google, zgoda na przetwarzanie danych o zdrowiu (RODO art. 9),
  usunięcie konta.

---

## Architektura

```mermaid
flowchart LR
    subgraph Źródła
        GAK[Gdański Archipelag Kultury]
        TRJ[Trojmiasto.pl]
        WBP[WiMBP w Gdańsku]
    end

    subgraph Repozytorium
        SCR["scrapers/ (Python)"]
        DATA["data/events_*.json"]
    end

    FE["frontend/ (React + Vite) :5173"]
    BE["backend/ (Spring Boot) :8080"]
    DB[(PostgreSQL 17)]
    EL[Agent ElevenLabs]
    OM[Open-Meteo]

    GAK & TRJ & WBP --> SCR --> DATA
    DATA -- "seed przy pustej bazie" --> BE
    SCR -- "POST /api/admin/events/import" --> BE
    BE <--> DB
    FE -- "REST + JWT" --> BE
    FE -- "rozmowa (signed URL)" --> EL
    EL -- "webhooki /api/agent/**" --> BE
    BE -- "prognoza pogody" --> OM
```

- **Backend** jest jedynym źródłem prawdy: wydarzenia, konta, profile, grupy, plany dnia. Logowanie i autoryzacja
  odbywają się wyłącznie po stronie backendu (JWT).
- **Frontend** to interfejs – nie przechowuje danych poza tokenem logowania i ustawieniami dostępności.
- **Scrapery** pobierają wydarzenia ze stron źródłowych i zapisują je w formacie
  [`data/EVENT_SCHEMA.md`](data/EVENT_SCHEMA.md); do backendu trafiają przez seed albo endpoint importu.
- **Agent głosowy** działa na serwerach ElevenLabs i woła publiczne narzędzia backendu (`/api/agent/**`),
  dlatego w developmencie backend wystawia się przez tunel.

---

## Technologie

| Warstwa | Technologie |
|---|---|
| Backend | Java 21, Spring Boot 4.2 (Web MVC, Data JPA, Validation, Security, OAuth2 Resource Server, Actuator), Flyway, Lombok |
| Baza danych | PostgreSQL 17 (Docker) |
| Uwierzytelnianie | JWT HS256 (Nimbus), BCrypt, Google Identity Services (opcjonalnie) |
| Frontend | React 19, TypeScript 7, Vite 8, Leaflet + react-leaflet, lucide-react, `@elevenlabs/react` |
| Scrapery | Python 3.11+, requests, BeautifulSoup + lxml |
| Testy | JUnit 5 + Testcontainers (backend), Vitest (frontend), pytest (scrapery) |
| Jakość kodu | Oxlint (frontend), `tsc -b` w buildzie |
| Usługi zewnętrzne | ElevenLabs (agent głosowy), Open-Meteo (pogoda, bez klucza), Nominatim (geokodowanie miejsc w scraperach) |

---

## Struktura repozytorium

```
.
├── backend/                 Spring Boot – API, logika, migracje bazy
│   ├── src/main/java/pl/smartapp/backend/
│   │   ├── events/          wydarzenia: wyszukiwanie, import, seed, deduplikacja
│   │   ├── participation/   „Wybieram się” i Mój dzień
│   │   ├── dayplans/        zapisane plany dnia
│   │   ├── planner/         planer dnia (dojazdy, posiłki, Plan B na deszcz)
│   │   ├── weather/         prognoza Open-Meteo
│   │   ├── auth/            rejestracja, logowanie, JWT, Google
│   │   ├── profiles/        konto, profil własny, podopieczni, profil połączony
│   │   ├── groups/          grupy i zaproszenia
│   │   ├── labels/          słownik etykiet (zainteresowania, potrzeby)
│   │   ├── districts/       dzielnice Gdańska
│   │   ├── agent/           narzędzia dla agenta głosowego
│   │   ├── ai/elevenlabs/   signed URL do rozmowy z agentem
│   │   └── common/          bezpieczeństwo, obsługa błędów, limity
│   ├── src/main/resources/db/migration/   migracje Flyway (V1, V2, …)
│   ├── compose.yaml         lokalny PostgreSQL do developmentu
│   └── .env.example         wzór konfiguracji backendu
├── frontend/                React + Vite
│   ├── src/pages/           strony (Odkrywaj, Szukaj, Zaplanuj, Mój dzień, Plan B, Grupy…)
│   ├── src/features/        moduły: auth, discover, dayplans, myday, profiles, groups, voice, accessibility
│   ├── src/services/        klient API, konfiguracja adresu backendu, komunikaty błędów
│   └── .env.example         wzór konfiguracji frontendu
├── scrapers/                adaptery źródeł (gak, trojmiasto, wbp) + słownik miejsc (venues)
├── data/                    wydarzenia ze scraperów (events_*.json), schemat, słownik miejsc
├── scripts/                 refresh_data.sh, smoke_test.sh, tunnel.sh
├── docs/                    kontrakty API, konfiguracja agenta, wdrożenie, jakość danych
└── compose.demo.yaml        PostgreSQL + backend w kontenerach (wariant demo)
```

---

## Szybki start (development)

### 1. Wymagania

| Narzędzie | Wersja | Sprawdzenie |
|---|---|---|
| Java (JDK) | 21 | `java -version` |
| Node.js z npm | 20+ | `node -v` |
| Docker Desktop (uruchomiony) | – | `docker version` |
| Python (tylko scrapery) | 3.11+ | `python --version` |

Mavena nie trzeba instalować – backend ma wrapper `mvnw`.

### 2. Konfiguracja backendu (jednorazowo)

```powershell
cd backend
Copy-Item .env.example .env
```

Uzupełnij `backend/.env` – minimum to baza danych i `JWT_SECRET` (opis wszystkich zmiennych:
[Konfiguracja](#konfiguracja--zmienne-środowiskowe)). Plik `.env` nie trafia do repozytorium.

### 3. Baza danych

Z katalogu `backend/`:

```powershell
docker compose up -d
```

Uruchamia PostgreSQL 17 w kontenerze `smartapp-postgres` na porcie `DB_PORT` (domyślnie 5432).
Dane zostają w wolumenie między uruchomieniami.

### 4. Backend

Z katalogu `backend/`:

```powershell
.\mvnw.cmd spring-boot:run
```

(macOS/Linux: `./mvnw spring-boot:run`). Domyślny profil to `dev`. Przy pierwszym starcie:

- Flyway zakłada tabele (migracje w `backend/src/main/resources/db/migration`),
- **pusta** tabela wydarzeń jest wypełniana plikami `data/events_*.json`.

Backend działa, gdy http://localhost:8080/actuator/health zwraca `{"status":"UP"}`, a
http://localhost:8080/api/events – listę wydarzeń.

### 5. Frontend

W nowym oknie, z katalogu `frontend/`:

```powershell
Copy-Item .env.example .env.local
npm install
npm run dev
```

W `frontend/.env.local` ustaw `VITE_API_URL=http://localhost:8080`.
Otwórz **http://localhost:5173** i załóż konto przyciskiem „Załóż konto”, żeby zobaczyć Zaplanuj, Mój dzień,
Plan B, Preferencje i Grupy.

> Bez `VITE_API_URL` frontend działa w **trybie demo**: Odkrywaj pokazuje wydarzenia z lokalnego pliku,
> a konta, profile i grupy są niedostępne.

---

## Konfiguracja – zmienne środowiskowe

### Backend – `backend/.env`

Spring importuje ten plik automatycznie (`spring.config.import`), a `docker compose` czyta go dla bazy.

| Zmienna | Wymagana | Opis |
|---|---|---|
| `POSTGRES_DB`, `POSTGRES_USER`, `POSTGRES_PASSWORD` | tak | nazwa bazy i dane logowania (np. `smartapp` / `smartapp` / silne hasło) |
| `DB_HOST`, `DB_PORT` | tak | adres bazy, lokalnie `localhost` i port z `compose.yaml` (np. `5432`; zajęty → inny, np. `5433`) |
| `JWT_SECRET` | tak | sekret podpisu tokenów, **min. 32 znaki losowe** (`openssl rand -base64 48`). Pusty = losowy klucz przy każdym starcie, więc tokeny tracą ważność po restarcie |
| `GOOGLE_CLIENT_ID` | nie | logowanie przez Google; pusty = `POST /api/auth/google` zwraca 503 |
| `ELEVENLABS_API_KEY`, `ELEVENLABS_AGENT_ID` | nie | agent głosowy; puste = rozmowa z agentem niedostępna (503) |
| `IMPORT_TOKEN` | nie | sekret nagłówka `X-Import-Token` dla importu ze scraperów; pusty = import wyłączony |
| `CORS_ALLOWED_ORIGINS` | nie | adresy frontendu, po przecinku (domyślnie `http://localhost:5173`). Nigdy `*` |
| `SEED_LOCATIONS` | nie | pliki wczytywane do pustej bazy (domyślnie `data/events_*.json`) |
| `SIGNED_URL_LIMIT_PER_IP`, `SIGNED_URL_LIMIT_WINDOW`, `SIGNED_URL_LIMIT_PER_DAY` | nie | limity rozmów z agentem (domyślnie 10 na IP na godzinę, 300 dziennie) |
| `WEATHER_ENABLED` | nie | `false` = planer bez prognozy pogody |
| `ANTHROPIC_API_KEY` | nie | tłumaczenie opisów wydarzeń i tekstów planu w wersji EN (Claude API); pusty = opisy zostają po polsku |
| `TRANSLATION_MODEL`, `TRANSLATION_WARMUP` | nie | model tłumacza (domyślnie `claude-opus-5-5`) i tłumaczenie w tle przy starcie (domyślnie `true`) |

### Frontend – `frontend/.env.local`

| Zmienna | Opis |
|---|---|
| `VITE_API_URL` | adres backendu, np. `http://localhost:8080`; puste = tryb demo bez backendu |
| `VITE_GOOGLE_CLIENT_ID` | ten sam Client ID co `GOOGLE_CLIENT_ID` w backendzie; puste = brak przycisku Google |
| `VITE_ELEVENLABS_LANGUAGE_OVERRIDE` | `true` = override języka rozmowy z agentem (PL/EN); tylko po włączeniu overrides w agencie |

Po zmianie `.env.local` zrestartuj `npm run dev`.

### Scrapery – `.env` w katalogu głównym

| Zmienna | Opis |
|---|---|
| `BACKEND_URL` | adres backendu bez końcowego `/`, np. `http://localhost:8080` |
| `IMPORT_TOKEN` | ten sam sekret co w `backend/.env` |

> Sekretów (`.env`, klucze API, hasła) nie commitujemy. W repozytorium są tylko pliki `*.env.example`.

---

## Wariant demo w Dockerze

`compose.demo.yaml` uruchamia PostgreSQL i backend w kontenerach, z danymi z `./data` (profil `demo`).
Baza demo jest osobna (wolumen `smartapp-demo_demo-pgdata`) i nie koliduje z bazą deweloperską.

Z katalogu głównego repo:

```powershell
docker compose -f compose.demo.yaml --env-file backend/.env up -d --build
```

Backend jest pod http://localhost:8080 (zmiana portu: `BACKEND_PORT`), frontend uruchamiasz jak w kroku 5.

- **Obraz backendu buduje się z aktualnego stanu folderu.** Po `git pull` albo zmianie gałęzi przebuduj go tym samym
  poleceniem – inaczej frontend będzie wołał endpointy, których stary backend nie zna (np. 404 / 403 w Mój dzień).
- Zawsze podawaj `--env-file backend/.env` – bez niego compose użyje domyślnego hasła bazy i backend się nie połączy.
- `docker compose -f compose.demo.yaml down` zatrzymuje demo; **`down -v` usuwa też bazę demo** (konta, plany).
- Seed działa tylko przy pustej bazie – świeże pliki z `data/` wczytasz importem (patrz niżej) albo od pustej bazy.

Wdrożenie publiczne (Railway, VPS) opisuje [`docs/DEPLOY.md`](docs/DEPLOY.md).

## Wersja językowa PL / EN

- Przełącznik **PL | EN** w prawym górnym rogu (też w Ustawieniach). Domyślnie PL, wybór zapisany w `localStorage` (`gsd.language`).
- Teksty interfejsu: `frontend/src/i18n/locales/pl.json` i `en.json` (react-i18next). Nowe napisy dodawaj do OBU plików.
- Każde żądanie do backendu ma nagłówek `Accept-Language: pl|en`. Backend tłumaczy treści ze źródeł (opisy, uwagi o cenie i dostępności) przez Claude API z cache w tabeli `content_translations` (wymaga `ANTHROPIC_API_KEY`); tytuły wydarzeń, miejsca, ulice, dzielnice i „GdańskSięDzieje” zostają w oryginale. Dane w bazie się nie zmieniają.
- Agent głosowy dostaje język jako zmienną `ui_language` (prompt: `docs/ELEVENLABS_AGENT.md` §11.4–11.5).

---

## Dane o wydarzeniach i scrapery

| Źródło | Adapter | Plik |
|---|---|---|
| Gdański Archipelag Kultury | `scrapers/gak` | `data/events_gak.json` |
| Trojmiasto.pl (kalendarz imprez w Gdańsku) | `scrapers/trojmiasto` | `data/events_trojmiasto.json` |
| Wojewódzka i Miejska Biblioteka Publiczna w Gdańsku | `scrapers/wbp` | `data/events_wbp.json` |

Zasady danych: tylko informacje ze stron źródłowych (czego nie ma – `null`, bez zgadywania), każde wydarzenie
ma link do źródła, godzina nigdy nie jest zgadywana (`timeKnown: false`). Pełny format:
[`data/EVENT_SCHEMA.md`](data/EVENT_SCHEMA.md), audyt jakości: [`docs/DATA_QUALITY.md`](docs/DATA_QUALITY.md).

**Odświeżenie danych** (bash; na Windowsie np. Git Bash):

```bash
python -m venv .venv && source .venv/bin/activate     # Windows: .venv\Scripts\activate
pip install -r scrapers/requirements.txt
scripts/refresh_data.sh                 # wszystkie źródła, od dziś przez 8 dni
scripts/refresh_data.sh --push          # + import do działającego backendu (BACKEND_URL, IMPORT_TOKEN)
```

Import (`POST /api/admin/events/import`) aktualizuje wydarzenia źródła w danym zakresie dat i usuwa te,
których źródło już nie podaje. Duplikaty tego samego wydarzenia z kilku źródeł są oznaczane automatycznie –
wygrywa źródło pierwotne (instytucja) przed agregatorem. Szczegóły: [`scrapers/README.md`](scrapers/README.md).

---

## API

Pełne kontrakty są w [`docs/`](#dokumentacja). Najważniejsze endpointy (🔒 = wymaga `Authorization: Bearer <token>`):

| Obszar | Endpointy |
|---|---|
| Wydarzenia | `GET /api/events` (filtry m.in. `from`, `to`, `category`, `maxPrice`, `free`, `lat`/`lng`/`radiusKm`, `indoor`, `audience`, `lang`), `GET /api/events/{id}`, `GET /api/events/sources` |
| Mój dzień 🔒 | `POST`/`DELETE /api/events/{id}/participation`, `GET /api/events/my-day` |
| Plan dnia | `POST /api/plans`, `POST /api/plans/adjust`, `POST /api/plans/text` (bezstanowe, publiczne) |
| Zapisane plany 🔒 | `GET /api/day-plans?date=`, `GET`/`PUT`/`DELETE /api/day-plans/{id}` |
| Logowanie | `POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/google` |
| Konto i profil 🔒 | `GET`/`DELETE /api/me`, `GET`/`PUT /api/me/profile`, `/api/me/dependents/**`, `/api/me/consents/health-data` |
| Grupy 🔒 | `/api/groups/**` (tworzenie, zaproszenia, członkowie, opuszczanie), `POST /api/profiles/combined` |
| Słowniki | `GET /api/labels`, `GET /api/districts` |
| Agent głosowy | `GET /api/elevenlabs/signed-url`, narzędzia `/api/agent/**` |
| Administracja | `POST /api/admin/events/import` (nagłówek `X-Import-Token`) |
| Stan | `GET /actuator/health` |

Błędy mają jeden format – ProblemDetail (RFC 9457) z polem `code`, np.
`{"status":401,"code":"BAD_CREDENTIALS","detail":"Nieprawidłowy email lub hasło"}`.

---

## Konta i bezpieczeństwo

- **Logowanie** odbywa się w backendzie: użytkownik jest wyszukiwany w PostgreSQL (`app_user`), hasło sprawdzane
  BCryptem. Hasła nigdy nie są przechowywane ani zwracane jawnie.
- Po zalogowaniu backend wydaje **JWT (HS256, ważny 24 h)** z samym identyfikatorem konta – bez e-maila i danych
  profilu. Frontend wysyła go w nagłówku `Authorization: Bearer …`; po wygaśnięciu albo 401 pokazuje logowanie.
- Wylogowanie = usunięcie tokenu po stronie przeglądarki (backend jest bezstanowy, bez sesji i ciasteczek).
- Zły e-mail i złe hasło dają **identyczną odpowiedź** (`401 BAD_CREDENTIALS`) – nie da się sprawdzić, czy konto istnieje.
- Publiczne są tylko: wydarzenia, słowniki, plan bezstanowy, logowanie, narzędzia agenta (tylko odczyt) i signed URL
  (z limitem). Konto, profile, grupy, Mój dzień i zapisane plany wymagają logowania; wszystko inne jest zablokowane.
- Dane o zdrowiu (potrzeby) zapisują się tylko po wyrażeniu zgody; jej wycofanie usuwa te dane.

Szczegóły: [`docs/PROFILES_API.md`](docs/PROFILES_API.md).

---

## Agent głosowy i tunel Cloudflare

Aplikacja działa bez agenta – wtedy tylko rozmowa jest niedostępna. Agent działa na serwerach ElevenLabs i woła
backend przez narzędzia typu **Webhook**; serwery ElevenLabs nie widzą `localhost`, dlatego podczas developmentu
lokalny backend wystawia się przez darmowy tunel Cloudflare (bez konta).

**Instalacja (jednorazowo):**

```powershell
winget install --id Cloudflare.cloudflared
```

Po instalacji otwórz nowe okno PowerShella (albo podaj pełną ścieżkę:
`& "C:\Program Files (x86)\cloudflared\cloudflared.exe" ...`).

**Uruchomienie:**

1. Uruchom bazę i backend (kroki 3–4 albo wariant demo).
2. W osobnym oknie uruchom tunel i zostaw je otwarte:

   ```powershell
   cloudflared tunnel --url http://localhost:8080
   ```

3. Odczytaj adres z ramki `Your quick Tunnel has been created!` (`https://<losowe-slowa>.trycloudflare.com`).
   Jeśli ramka zniknęła, adres poda sam cloudflared (port metryk jest w logu: `Starting metrics server on 127.0.0.1:<port>`):

   ```powershell
   Invoke-RestMethod http://127.0.0.1:20241/quicktunnel
   ```

4. Sprawdź w przeglądarce `https://<adres>/api/events` – powinna pojawić się lista wydarzeń.
5. Ustaw adres w narzędziach agenta (klucz i id agenta skrypty czytają z `backend/.env`; istniejące narzędzia są
   aktualizowane, a nie dublowane):

   ```powershell
   node docs/elevenlabs/create-day-plan-tools.mjs https://<adres> --attach
   node docs/elevenlabs/update-agent-prompt.mjs https://<adres>
   ```

**Ważne:**
- Adres zmienia się przy każdym uruchomieniu tunelu – po restarcie uruchom ponownie oba skrypty z kroku 5.
- Tunel wystawia lokalny backend publicznie. **Nie zostawiaj go włączonego, gdy z niego nie korzystasz.**
- Agent bierze nowy prompt i narzędzia dopiero przy starcie rozmowy – po zmianach zacznij nową rozmowę.
- Błąd `Client tool with name search_events is not defined on client` oznacza, że narzędzie ma typ **Client** –
  usuń je i dodaj ponownie jako **Webhook**.

Na systemach z bashem to samo robi `scripts/tunnel.sh` (cloudflared albo ngrok). Konfiguracja agenta w panelu
ElevenLabs krok po kroku: [`docs/ELEVENLABS_AGENT.md`](docs/ELEVENLABS_AGENT.md).

---

## Testy i jakość

```powershell
cd backend;  .\mvnw.cmd clean test      # testy backendu – wymagają działającego Dockera (Testcontainers)
cd frontend; npm test                   # testy frontendu (Vitest)
cd frontend; npm run lint               # Oxlint
cd frontend; npm run build              # sprawdzenie typów (tsc) i build produkcyjny
pytest scrapers                         # testy scraperów (bez sieci)
scripts/smoke_test.sh [BASE_URL]        # szybki test działającego backendu przed demo (tylko odczyt)
```

- Testy integracyjne backendu startują **prawdziwy PostgreSQL 17 w kontenerze** i wykonują wszystkie migracje Flyway,
  więc sprawdzają ten sam schemat co produkcja. Nie łączą się z Google ani z Open-Meteo (podmienione atrapy).
- Używaj `clean test`: po zmianie nazwy lub usunięciu migracji stara kopia w `target/` potrafi zablokować start
  testów („Found more than one migration with version …”).

---

## Baza danych i migracje Flyway

Schematem zarządza wyłącznie **Flyway** (`spring.jpa.hibernate.ddl-auto=validate` – Hibernate tylko sprawdza
zgodność encji z tabelami). Migracje: `backend/src/main/resources/db/migration/V<numer>__<opis>.sql`.

Zasady:
- **Nigdy nie edytuj migracji, która trafiła na `main`** – zmiany zawsze w nowym pliku z kolejnym numerem.
- Przed utworzeniem migracji zrób `git fetch` i sprawdź najwyższy numer na `origin/main`. Dwie migracje o tym samym
  numerze blokują start backendu u wszystkich.
- Gdy gałąź z migracją czeka długo na merge, a na `main` pojawi się migracja o tym samym numerze – przenumeruj swoją
  (najlepiej z `IF NOT EXISTS`, jeśli ktoś już ją uruchomił lokalnie).
- Migracje nie mogą usuwać danych użytkowników bez wyraźnej decyzji zespołu.

---

## Rozwiązywanie problemów

| Objaw | Przyczyna i rozwiązanie |
|---|---|
| Backend nie łączy się z bazą | Docker Desktop nie działa albo zły `DB_PORT`. Sprawdź `docker ps` (kontener `smartapp-postgres`) i port w `backend/.env`. |
| Port bazy zajęty | Zmień `DB_PORT` w `backend/.env`, potem `docker compose down` i `docker compose up -d`. |
| Port 8080 zajęty | Działa już inny backend (np. kontener demo `smartapp-demo-backend-1`). Zatrzymaj go albo uruchom backend z `PORT=8081` i zmień `VITE_API_URL`. |
| `Migration … mismatch for migration version N` / `Detected applied migration not resolved locally` | Baza ma w historii Flyway migrację, której nie ma w kodzie (np. z innej gałęzi). **Najpierw kopia zapasowa** (`pg_dump`), potem usuń z `flyway_schema_history` tylko ten jeden wpis i uruchom backend ponownie. W razie wątpliwości – zapytaj zespół. |
| `Found more than one migration with version N` | Dwie migracje o tym samym numerze. Jeśli w kodzie jest tylko jedna – `mvnw clean`. Jeśli dwie – przenumeruj nowszą. |
| W aplikacji widać tylko przykładowe wydarzenia (`mock-*`) | Baza była kiedyś wypełniona danymi testowymi, a seed działa tylko przy pustej tabeli. Zaimportuj prawdziwe dane: `scripts/refresh_data.sh --push`. |
| Mój dzień / Zaplanuj: „Coś poszło nie tak”, w sieci 404 lub 403 | Backend jest starszy niż frontend (najczęściej nieprzebudowany kontener demo). Przebuduj go – patrz [Wariant demo](#wariant-demo-w-dockerze). |
| Frontend: „Logowanie wymaga połączenia z serwerem” | Brak `VITE_API_URL` w `frontend/.env.local`; po zmianie zrestartuj `npm run dev`. |
| Frontend pokazuje dane demo i ostrzeżenie o CORS | Adres strony nie jest na liście `CORS_ALLOWED_ORIGINS` w backendzie. |
| Po restarcie backendu wszyscy są wylogowani | Brak `JWT_SECRET` – backend generuje losowy klucz przy każdym starcie. |
| Testy backendu nie startują | Docker Desktop musi działać (Testcontainers). |

---

## Dokumentacja

| Dokument | Zawartość |
|---|---|
| [`docs/EVENTS_API.md`](docs/EVENTS_API.md) | API wydarzeń – filtry, format odpowiedzi |
| [`docs/BACKEND_EVENTS_SPEC.md`](docs/BACKEND_EVENTS_SPEC.md) | moduł wydarzeń: import, seed, deduplikacja |
| [`docs/PLANS_API.md`](docs/PLANS_API.md) | planer dnia (bezstanowy), mapa planu, Plan B |
| [`docs/DAY_PLANS_API.md`](docs/DAY_PLANS_API.md) | zapisane plany dnia i „Wybieram się” |
| [`docs/PROFILES_API.md`](docs/PROFILES_API.md) | konta, logowanie, profile, podopieczni, grupy, kody błędów |
| [`docs/ELEVENLABS_AGENT.md`](docs/ELEVENLABS_AGENT.md) | konfiguracja agenta głosowego i jego narzędzi |
| [`docs/DEPLOY.md`](docs/DEPLOY.md) | tunel i wdrożenie publiczne (Railway, VPS) |
| [`docs/DATA_QUALITY.md`](docs/DATA_QUALITY.md) | audyt jakości danych ze źródeł |
| [`data/EVENT_SCHEMA.md`](data/EVENT_SCHEMA.md) | wspólny format wydarzenia |
| [`scrapers/README.md`](scrapers/README.md) | scrapery, odświeżanie danych, import |

---

## Praca z repozytorium

- Każda zmiana na **osobnej gałęzi** od aktualnego `main` (`feature/…`, `fix/…`, `docs/…`), scalana przez Pull Request.
- Przed PR: testy backendu, `npm run build` i `npm run lint` we frontendzie.
- Komunikaty commitów w stylu `typ(obszar): opis`, np. `feat(planner): …`, `fix(frontend): …`, `docs: …`.
- Nie commitujemy plików `.env`, kluczy API, katalogów `node_modules/` ani plików IDE (`.idea/`).
- Nie używamy `git push --force` na wspólnych gałęziach.

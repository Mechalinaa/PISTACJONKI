# API kont, profili i grup – kontrakt

Dla: **Ani** (frontend), **Neona** (agent głosowy), **silnika rekomendacji**.
Kod: `backend/src/main/java/pl/smartapp/backend/{auth,profiles,groups,labels}`. Migracje: `V2__create_accounts_profiles_groups.sql`, `V3__seed_labels.sql`.

**Aplikacja działa bez logowania.** Publiczne są: `GET /api/events/**`, `GET /api/labels`, `GET /api/districts`, narzędzia agenta `GET /api/agent/**` i `GET /api/elevenlabs/signed-url` (z limitem). Konto to dodatek: zapisany profil, podopieczni, grupy, profil połączony. Pełna tabela dostępu: [sekcja 10](#10-agent-głosowy--signed-url-i-dostęp-bez-logowania).

## Spis treści
1. [Zasady ogólne](#1-zasady-ogólne)
2. [Logowanie](#2-logowanie) – rejestracja, email+hasło, Google (flow krok po kroku)
3. [Konto i profil własny](#3-konto-i-profil-własny) – `/api/me`, zgoda zdrowotna
4. [Podopieczni](#4-podopieczni)
5. [Słownik etykiet](#5-słownik-etykiet) – `/api/labels`, format `eventMapping`
6. [Grupy](#6-grupy) – zaproszenia, członkowie, wychodzenie
7. [Zasady widoczności](#7-zasady-widoczności)
8. [Profil połączony](#8-profil-połączony) – wejście silnika rekomendacji
9. [Kody błędów](#9-kody-błędów)
10. [Agent głosowy – signed URL i dostęp bez logowania](#10-agent-głosowy--signed-url-i-dostęp-bez-logowania)

---

## 1. Zasady ogólne

- **Token:** każdy endpoint oznaczony 🔒 wymaga nagłówka `Authorization: Bearer <token>`. Token jest ważny **24 h**. Nie ma refresh tokenów ani sesji. **Wylogowanie** polega na usunięciu tokenu po stronie klienta.
- **401 pojawia się tylko na endpointach 🔒** (konto, profile, podopieczni, grupy, profil połączony). Wtedy frontend usuwa token i pokazuje logowanie. Na endpointach publicznych nieprawidłowy lub wygasły token jest **ignorowany**: żądanie idzie jako anonimowe i nie dostaje 401. Stary token w przeglądarce nie psuje więc przeglądania.
- **Błędy:** zawsze `ProblemDetail` (RFC 9457) z dodatkowym polem `code`. Na `code` można opierać logikę, bo jest stabilny. Pole `detail` jest dla człowieka, po polsku, i może się zmieniać:
  ```json
  {"type":"about:blank","title":"Conflict","status":409,
   "detail":"Zapisanie ograniczeń zdrowotnych wymaga zgody ...","code":"HEALTH_DATA_CONSENT_REQUIRED"}
  ```
  Błędy walidacji (`400`) mają dodatkowo `errors: ["pole: komunikat", ...]`.
- **Cudze zasoby zwracają `404`, nie `403`.** Cudza grupa i cudzy podopieczny wyglądają tak, jakby nie istniały. `403` pojawia się tylko wtedy, gdy użytkownik widzi zasób, ale nie może wykonać operacji (np. członek grupy zmienia jej nazwę).
- **Daty** są w formacie ISO 8601 UTC (`2026-12-01T12:00:00Z`).
- **Id** to UUID.
- **`PUT` oznacza pełną zamianę:** pominięte pole zostaje wyczyszczone (lista → `[]`, pole → `null`, `needsVisibleToGroups` → `false`). Frontend wysyła więc cały formularz.

## 2. Logowanie

| Metoda i ścieżka | Dostęp | Body | Odpowiedź |
|---|---|---|---|
| `POST /api/auth/register` | publiczny | `{email, password, displayName}` | `201` `AuthResponse` |
| `POST /api/auth/login` | publiczny | `{email, password}` | `200` `AuthResponse` |
| `POST /api/auth/google` | publiczny | `{idToken}` | `200` `AuthResponse` |

### Rejestracja
Rejestracja tworzy konto i pusty profil własny.
```http
POST /api/auth/register
{"email": "krystyna@example.com", "password": "co-najmniej-8", "displayName": "Krystyna"}
```
`AuthResponse` (taki sam po każdym sposobie logowania):
```json
{
  "token": "eyJhbGciOiJIUzI1NiJ9...",
  "tokenType": "Bearer",
  "expiresAt": "2026-12-02T12:00:00Z",
  "me": { "...": "jak GET /api/me" }
}
```
- Email jest normalizowany (trim + małe litery) i musi być unikalny.
- Hasło ma od 8 do 72 znaków. Jest hashowane BCryptem i nigdy nie trafia do logów.

Błędy:
- `400` walidacja (`errors`);
- `400 PASSWORD_TOO_LONG` – hasło ma ponad 72 bajty;
- `409 EMAIL_TAKEN`.

### Logowanie email + hasło
```http
POST /api/auth/login
{"email": "krystyna@example.com", "password": "co-najmniej-8"}
```
Błędy: `401 BAD_CREDENTIALS` **zawsze z tym samym komunikatem** – dla złego hasła, nieistniejącego emaila i konta założonego przez Google (bez hasła). Odpowiedź nie zdradza, czy konto istnieje.
`403 ACCOUNT_DISABLED` – hasło poprawne, ale konto zablokowane (`app_user.active = false`). Zwracany dopiero po sprawdzeniu hasła, więc nie pozwala sondować, jakie emaile mają konto. Token zablokowanego konta przestaje działać od razu (`401` na endpointach 🔒).

### Logowanie Google – flow od strony frontendu
1. W Google Cloud Console utwórz OAuth Client ID typu „Web application”. Dodaj origin frontendu (`http://localhost:5173` i adres demo). Ten sam Client ID trafia do backendu jako `GOOGLE_CLIENT_ID` w `backend/.env`.
2. We frontendzie załaduj Google Identity Services: `<script src="https://accounts.google.com/gsi/client" async></script>`.
3. Zainicjalizuj bibliotekę i pokaż przycisk:
   ```js
   google.accounts.id.initialize({
     client_id: GOOGLE_CLIENT_ID,
     callback: async ({ credential }) => {          // credential = ID token (JWT od Google)
       const res = await fetch("/api/auth/google", {
         method: "POST",
         headers: { "Content-Type": "application/json" },
         body: JSON.stringify({ idToken: credential }),
       });
       if (res.ok) { const { token, me } = await res.json(); saveToken(token); }
       else { const problem = await res.json(); showError(problem.code); }
     },
   });
   google.accounts.id.renderButton(document.getElementById("google-btn"), { theme: "outline", size: "large" });
   ```
4. Backend weryfikuje podpis tokenu (JWKS Google), `iss`, `aud == GOOGLE_CLIENT_ID`, `exp` oraz `email_verified`. Następnie:
   - jeśli istnieje konto z tym kontem Google (`sub`), loguje do niego;
   - jeśli istnieje konto z tym samym emailem, **łączy je** z kontem Google. Uwaga: jeśli to konto miało hasło, hasło zostaje **unieważnione** (`hasPassword: false`). Backend nie weryfikuje emaili, więc hasło mógł ustawić ktoś, kto zarejestrował cudzy adres. Od tej chwili logowanie działa przez Google;
   - w pozostałych przypadkach tworzy nowe konto bez hasła i profil własny z imieniem z Google.
5. Dalej frontend postępuje tak jak po zwykłym logowaniu: zapisuje `token` i wysyła go w `Authorization: Bearer`.

Błędy:
- `401 INVALID_GOOGLE_TOKEN` – zły podpis, wygasły token albo inny `aud`;
- `401 GOOGLE_EMAIL_NOT_VERIFIED`;
- `409 GOOGLE_ACCOUNT_MISMATCH` – email jest już połączony z innym kontem Google;
- `503 GOOGLE_LOGIN_DISABLED` – backend nie ma `GOOGLE_CLIENT_ID`.

## 3. Konto i profil własny

| Metoda i ścieżka | Dostęp | Opis |
|---|---|---|
| `GET /api/me` | 🔒 | konto + profil własny + stan zgody |
| `DELETE /api/me` | 🔒 | usunięcie konta → `204` |
| `POST /api/me/consents/health-data` | 🔒 | wyrażenie zgody na dane o zdrowiu |
| `DELETE /api/me/consents/health-data` | 🔒 | wycofanie zgody (usuwa etykiety `NEED`) |
| `GET /api/me/profile` | 🔒 | profil własny |
| `PUT /api/me/profile` | 🔒 | zapis profilu własnego |

### `GET /api/me`
```json
{
  "id": "6f1c...",
  "email": "krystyna@example.com",
  "hasPassword": true,
  "googleLinked": false,
  "healthDataConsent": false,
  "healthDataConsentAt": null,
  "profile": {
    "id": "a0b1...",
    "kind": "SELF",
    "displayName": "Krystyna",
    "relation": null,
    "birthYear": 1950,
    "age": 76,
    "maxBudget": 30.00,
    "languages": ["pl"],
    "labels": ["interest.muzyka", "interest.spacer", "pref.afternoon"],
    "note": "Lubię chóry",
    "needsVisibleToGroups": false,
    "createdAt": "2026-12-01T10:00:00Z",
    "updatedAt": "2026-12-01T10:05:00Z"
  }
}
```
Pola profilu:
- `age` jest wyliczany jako rok bieżący minus `birthYear`, albo `null`;
- `labels` to kody etykiet wszystkich typów, w kolejności słownika; nazwy i typy podaje `GET /api/labels`;
- `needsVisibleToGroups` ma wartość tylko w profilu własnym (u podopiecznego jest `null`).

### `PUT /api/me/profile`
```json
{
  "displayName": "Pani Krystyna",
  "birthYear": 1950,
  "maxBudget": 30,
  "languages": ["pl", "en"],
  "labels": ["interest.muzyka", "need.wheelchair", "pref.afternoon"],
  "note": "Lubię chóry",
  "needsVisibleToGroups": false
}
```
Walidacja pól:
- `displayName` jest wymagany, maks. 100 znaków;
- `birthYear` mieści się w przedziale 1900 – bieżący rok;
- `maxBudget` to zł na osobę, ≥ 0, `null` = nie podano (nie oznacza 0);
- `languages` to maks. 10 kodów ISO 639-1; backend zamienia je na małe litery i usuwa duplikaty;
- `labels` to maks. 80 kodów;
- `note` ma maks. 500 znaków i **nie bierze udziału w dopasowaniu**.

Błędy:
- `400` walidacja;
- `400 UNKNOWN_LABELS` + `invalidLabels: ["interest.opera", ...]` (pełna lista błędnych kodów);
- `409 HEALTH_DATA_CONSENT_REQUIRED` – profil zawiera etykietę `NEED`, a konto nie ma zgody. Frontend pokazuje wtedy checkbox zgody, wysyła `POST /api/me/consents/health-data` i ponawia zapis.

### Zgoda na przetwarzanie danych o zdrowiu (RODO art. 9)
Wymagana **przed pierwszym zapisem** etykiety typu `NEED`, zarówno u siebie, jak i u podopiecznego.
- `POST /api/me/consents/health-data` → `{"healthDataConsent": true, "healthDataConsentAt": "2026-12-01T10:00:00Z"}`. Ponowne wywołanie nie zmienia daty.
- `DELETE /api/me/consents/health-data` → `{"healthDataConsent": false, "healthDataConsentAt": null}`. **Usuwa wszystkie etykiety `NEED`** z profilu własnego i ze wszystkich podopiecznych. Pozostałe etykiety zostają.

### `DELETE /api/me`
W jednej transakcji:
- usuwa konto, profil własny, wszystkich podopiecznych i wszystkie członkostwa;
- grupy, których użytkownik był właścicielem, przechodzą na **najdłużej obecnego innego użytkownika** (nie podopiecznego). Jeśli takiego nie ma, grupa jest usuwana.

Odpowiedź: `204`. Stary token od razu przestaje działać (`401 ACCOUNT_NOT_FOUND`).

## 4. Podopieczni

Podopieczny to profil osoby bez konta, np. dziecka albo starszego rodzica. Nigdy się nie loguje. Edytuje go **tylko opiekun**, czyli konto, które go utworzyło.

| Metoda i ścieżka | Dostęp | Opis |
|---|---|---|
| `GET /api/me/dependents` | 🔒 | lista moich podopiecznych |
| `POST /api/me/dependents` | 🔒 | nowy podopieczny → `201` |
| `GET /api/me/dependents/{id}` | 🔒 opiekun | podopieczny |
| `PUT /api/me/dependents/{id}` | 🔒 opiekun | zapis (pełna zamiana) |
| `DELETE /api/me/dependents/{id}` | 🔒 opiekun | usunięcie → `204` (znika też ze wszystkich grup) |

```json
POST /api/me/dependents
{
  "displayName": "Zosia",
  "relation": "CHILD",
  "birthYear": 2022,
  "maxBudget": null,
  "languages": [],
  "labels": ["interest.muzyka", "need.gluten_free", "pref.family"],
  "note": "Boi się ciemności"
}
```
- `relation` jest wymagane i przyjmuje wartości `CHILD | SENIOR | PARTNER | OTHER`.
- `birthYear` jest opcjonalny, ale **zalecany**, bo wydarzenia mają `audience.ageMin`.
- Pozostałe pola i błędy są takie jak w profilu własnym.

Odpowiedź ma format profilu z `kind: "DEPENDENT"` i `needsVisibleToGroups: null`.

Błędy:
- `404` – cudzy lub nieistniejący podopieczny;
- `409 DEPENDENT_LIMIT` – najwyżej 10 podopiecznych na konto.

## 5. Słownik etykiet

`GET /api/labels?lang=pl|en|uk` jest **publiczny**. Domyślny język to `pl`. Inny język zwraca `400 UNSUPPORTED_LANGUAGE`.
```json
[
  {"code": "interest.muzyka", "type": "INTEREST", "name": "Muzyka", "matchable": true,
   "eventMapping": {"category": ["muzyka"]}, "mappingNote": null},
  {"code": "need.wheelchair", "type": "NEED", "name": "Poruszam się na wózku", "matchable": true,
   "eventMapping": {"accessibility.wheelchair": true}, "mappingNote": null},
  {"code": "need.gluten_free", "type": "NEED", "name": "Bez glutenu", "matchable": false,
   "eventMapping": {}, "mappingNote": "Dane wydarzeń nie zawierają informacji o jedzeniu."}
]
```
- `type` przyjmuje wartości:
  - `INTEREST` – zainteresowanie;
  - `NEED` – twarde ograniczenie, dane o zdrowiu;
  - `PREFERENCE` – miękka preferencja.
- Kolejność odpowiedzi jest stała: według `sort_order`, czyli po kolei zainteresowania, ograniczenia, preferencje. Frontend może grupować etykiety po `type`.
- Słownik jest zamknięty. Zmienia go tylko migracja Flyway. Kody są stabilne, ASCII, w formacie `typ.nazwa`.

### Format `eventMapping` (dla silnika rekomendacji)
`eventMapping` to maszynowy opis, jak etykieta przekłada się na pola wydarzenia z [`data/EVENT_SCHEMA.md`](../data/EVENT_SCHEMA.md). Odwołuje się **tylko** do pól z tego schematu.

| Forma | Znaczenie | Przykład |
|---|---|---|
| `{"pole": true}` | pole wydarzenia musi mieć wartość `true` | `{"accessibility.wheelchair": true}` |
| `{"pole": false}` | pole musi mieć wartość `false` | `{"indoor": false}` |
| `{"pole": ["a","b"]}` | wartość pola należy do listy; dla pola-tablicy (`tags`, `audience.groups`) wystarczy wspólny element | `{"category": ["muzyka"]}`, `{"tags": ["rękodzieło","ceramika"]}` |
| `{"start.hour": {"min": 6, "max": 12}}` | godzina lokalna (Europe/Warsaw) z `start`, przedział `[min, max)`; **tylko dla `timeKnown: true`** | `pref.morning` |
| kilka kluczy w jednym obiekcie | wszystkie warunki naraz (AND) | – |
| `{"anyOf": [{...}, {...}]}` | wystarczy jeden z warunków (OR) | `pref.family` |
| `{}` | brak odpowiednika w danych | `need.gluten_free` |

Pola zapisane z kropką (`accessibility.wheelchair`) to ścieżki w JSON-ie wydarzenia.

**Wartość `null` w wydarzeniu oznacza „nie wiadomo”, a nie `false`.** Zalecane traktowanie przez silnik:
- **`NEED` z `matchable: true`:**
  - wydarzenie z `true` spełnia ograniczenie;
  - wydarzenie z `false` odpada;
  - wydarzenie z `null` zostaje, ale z ostrzeżeniem „brak danych o dostępności – sprawdź u organizatora”. Silnik nie może go przedstawiać jako dostępnego.
- **`NEED` z `matchable: false`:** silnik nie filtruje. Pokazuje komunikat „sprawdź u organizatora” (lista jest w `unmatchableNeeds` profilu połączonego). Niepuste `eventMapping` przy `matchable: false` jest tylko wskazówką. Przykład: `need.stroller` → `stepFree`, opisane w `mappingNote`.
- **`INTEREST` / `PREFERENCE`:** wpływają na ranking, a nie na filtrowanie. Dopasowania po `tags` są przybliżone, bo tagi to wolny tekst ze źródeł.
- `mappingNote` zawiera wyjaśnienie dla silnika (po polsku) i bywa `null`.

## 6. Grupy

Członkami grupy są **profile osób**: profile własne użytkowników i podopieczni, a nie konta. Użytkownik może należeć do wielu grup. Role to `OWNER` (twórca) i `MEMBER`.

| Metoda i ścieżka | Dostęp | Opis | Odpowiedź |
|---|---|---|---|
| `GET /api/groups` | 🔒 | moje grupy | `200` `[GroupSummary]` |
| `POST /api/groups` | 🔒 | `{name}`; twórca zostaje `OWNER` | `201` `GroupDetails` |
| `GET /api/groups/{id}` | 🔒 członek | szczegóły z członkami | `200` `GroupDetails` |
| `PATCH /api/groups/{id}` | 🔒 właściciel | `{name}` | `200` `GroupDetails` |
| `DELETE /api/groups/{id}` | 🔒 właściciel | usunięcie grupy | `204` |
| `POST /api/groups/{id}/invite-code` | 🔒 właściciel | nowy kod; stary przestaje działać | `200` `{code, expiresAt}` |
| `POST /api/groups/join` | 🔒 | `{code}`; dołączenie profilem własnym | `200` `GroupDetails` |
| `POST /api/groups/{id}/members` | 🔒 członek-opiekun | `{profileId}` – dodanie **swojego** podopiecznego | `200` `GroupDetails` |
| `DELETE /api/groups/{id}/members/{profileId}` | 🔒 właściciel albo opiekun podopiecznego | usunięcie członka | `204` |
| `POST /api/groups/{id}/leave` | 🔒 członek | wyjście razem z moimi podopiecznymi | `204` |

`GroupSummary`:
```json
{"id": "c3d4...", "name": "Nowakowie", "myRole": "OWNER", "memberCount": 3, "createdAt": "2026-12-01T10:00:00Z"}
```
`GroupDetails` (pola członków opisuje [sekcja 7](#7-zasady-widoczności)):
```json
{
  "id": "c3d4...", "name": "Nowakowie", "myRole": "MEMBER", "createdAt": "2026-12-01T10:00:00Z",
  "invite": null,
  "members": [
    {"profileId": "a0b1...", "displayName": "Ania", "kind": "SELF", "relation": null, "age": 41,
     "role": "OWNER", "joinedAt": "2026-12-01T10:00:00Z", "guardianProfileId": null, "mine": false,
     "visibility": "LIMITED", "interests": ["interest.muzyka", "interest.teatr"], "preferences": ["pref.indoor"],
     "needs": null, "needsHidden": true, "languages": ["pl", "en"], "maxBudget": null, "note": null},
    {"profileId": "d5e6...", "displayName": "Zosia", "kind": "DEPENDENT", "relation": "CHILD", "age": 4,
     "role": "MEMBER", "joinedAt": "2026-12-01T10:03:00Z", "guardianProfileId": "a0b1...", "mine": false,
     "visibility": "FULL", "interests": ["interest.muzyka"], "preferences": ["pref.indoor", "pref.family"],
     "needs": ["need.gluten_free"], "needsHidden": false, "languages": [], "maxBudget": null, "note": "Boi się ciemności"},
    {"profileId": "f7a8...", "displayName": "Tomek", "kind": "SELF", "relation": null, "age": 43,
     "role": "MEMBER", "joinedAt": "2026-12-01T10:05:00Z", "guardianProfileId": null, "mine": true,
     "visibility": "FULL", "interests": ["interest.muzyka", "interest.sport"], "preferences": [],
     "needs": ["need.induction_loop"], "needsHidden": false, "languages": ["pl", "uk"], "maxBudget": 30.00, "note": null}
  ]
}
```
Opis pól:
- `invite` (`{code, expiresAt}`) widzi tylko właściciel, i tylko gdy kod jest aktywny. Dla pozostałych ma wartość `null`.
- Kolejność członków: najpierw właściciel, potem pozostali według daty dołączenia.
- `guardianProfileId` u podopiecznego wskazuje profil własny opiekuna, który jest w tej samej grupie.
- `mine: true` oznacza, że mogę edytować ten profil (mój profil albo mój podopieczny).

### Zaproszenia
- Kod ma 8 znaków z alfabetu bez mylących znaków `0/O/1/I/L`: `ABCDEFGHJKMNPQRSTUVWXYZ23456789`. Jest ważny **7 dni**.
- Przy dołączaniu wielkość liter, spacje i myślniki nie mają znaczenia, więc `abcd-efgh` zadziała.
- Link to kod w adresie frontendu, np. `/join/ABCDEFGH`. Frontend wysyła wtedy `POST /api/groups/join {"code": "ABCDEFGH"}`. Niezalogowanego użytkownika najpierw prowadzi przez logowanie, a potem wraca do linku.
- Ponowne wygenerowanie kodu unieważnia poprzedni.
- Ponowne dołączenie do grupy, w której już się jest, zwraca `200` i niczego nie zmienia.
- Nie ma wyszukiwania użytkowników po emailu ani listy użytkowników.

Błędy:
- `404 INVITE_CODE_INVALID` – kod nieznany albo unieważniony;
- `410 INVITE_CODE_EXPIRED`;
- `409 GROUP_FULL` – najwyżej 20 członków w grupie.

### Członkostwa
- Podopiecznego może dodać do grupy (i z niej usunąć) tylko jego opiekun, i tylko do grupy, w której sam jest. Jeden podopieczny może być w kilku grupach. Cudzy podopieczny zwraca `404`.
- Właściciel może usunąć każdego członka. Usunięcie użytkownika usuwa z grupy także jego podopiecznych. Samego siebie usuwa się przez `/leave` (próba przez `DELETE` zwraca `400 USE_LEAVE`).
- Wyjście (`/leave`) zawsze zabiera z grupy także moich podopiecznych.
- Gdy wychodzi właściciel, **właścicielem zostaje najdłużej obecny użytkownik**. Jeśli w grupie nie został żaden użytkownik, grupa jest usuwana.

Uprawnienia:
- osoba spoza grupy dostaje `404` na każdy endpoint grupy;
- członek bez uprawnień (np. zmiana nazwy, generowanie kodu, usunięcie grupy, usunięcie cudzego członka) dostaje `403 FORBIDDEN`.

## 7. Zasady widoczności

Ograniczenia zdrowotne to dane szczególnie chronione (RODO art. 9).

| Co | Właściciel / opiekun | Inni członkowie wspólnych grup |
|---|---|---|
| **Profil własny innego użytkownika** (`visibility: LIMITED`) | wszystko | `displayName`, `age`, `interests`, `preferences`, `languages`; `needs` **tylko** gdy właściciel włączył `needsVisibleToGroups` (domyślnie `false`). Ukryte: `needs: null`, `needsHidden: true`. `maxBudget` i `note` zawsze `null` |
| **Podopieczny** (`visibility: FULL`) | wszystko + edycja | cały profil (w tym `needs` i `note`), bez edycji |
| **Email** | tylko w `GET /api/me` | nigdy |

- **Ukryte ograniczenia nadal działają w planowaniu.** Profil połączony zawiera je w sumie `needs`, ale bez wskazania, czyje są.
- Każdy profil edytuje wyłącznie konto, które nim zarządza.
- Notatki, dane zdrowotne, emaile, hasła i tokeny nie trafiają do logów. Do logów trafiają tylko id kont.

## 8. Profil połączony

`POST /api/profiles/combined?lang=pl|en|uk` 🔒 – **główne wejście silnika rekomendacji i Neona.** Parametr `lang` ustala język pól `name`. Domyślny język to `pl`.

Warianty body:
| Body | Kto wchodzi |
|---|---|
| `{"profileIds": [...]}` | dowolne profile, które widzę: mój, moi podopieczni, członkowie wspólnych grup |
| `{"groupId": "..."}` | wszyscy członkowie grupy (muszę być jej członkiem) |
| `{"groupId": "...", "profileIds": [...]}` | podzbiór członków tej grupy, np. „tylko ja i dziecko” |

Błędy:
- `404` – profil niewidoczny, spoza wskazanej grupy albo grupa, w której nie jestem;
- `400 NO_PROFILES` – brak zarówno `profileIds`, jak i `groupId`;
- `400` – więcej niż 50 id.

Odpowiedź dla rodziny Nowaków (Ania z ukrytym `need.wheelchair`, 4-letnia Zosia, Tomek):
```json
{
  "members": [
    {"profileId": "a0b1...", "displayName": "Ania",  "kind": "SELF",      "relation": null,    "age": 41},
    {"profileId": "f7a8...", "displayName": "Tomek", "kind": "SELF",      "relation": null,    "age": 43},
    {"profileId": "d5e6...", "displayName": "Zosia", "kind": "DEPENDENT", "relation": "CHILD", "age": 4}
  ],
  "interests": {
    "common": ["interest.muzyka"],
    "all": [
      {"code": "interest.muzyka", "name": "Muzyka", "count": 3, "matchable": true, "eventMapping": {"category": ["muzyka"]}},
      {"code": "interest.teatr",  "name": "Teatr",  "count": 1, "matchable": true, "eventMapping": {"category": ["teatr"]}},
      {"code": "interest.sport",  "name": "Sport i ruch", "count": 1, "matchable": true, "eventMapping": {"category": ["sport"]}}
    ]
  },
  "needs": [
    {"code": "need.wheelchair",      "name": "Poruszam się na wózku", "matchable": true,  "eventMapping": {"accessibility.wheelchair": true}},
    {"code": "need.induction_loop",  "name": "Pętla indukcyjna",      "matchable": true,  "eventMapping": {"accessibility.inductionLoop": true}},
    {"code": "need.gluten_free",     "name": "Bez glutenu",           "matchable": false, "eventMapping": {}}
  ],
  "preferences": [
    {"code": "pref.indoor", "name": "Pod dachem", "count": 2, "matchable": true, "eventMapping": {"indoor": true}},
    {"code": "pref.family", "name": "Wydarzenia dla rodzin", "count": 1, "matchable": true,
     "eventMapping": {"anyOf": [{"audience.familyFriendly": true}, {"audience.groups": ["rodziny"]}]}}
  ],
  "maxBudgetPerPerson": 30.00,
  "languages": ["pl"],
  "ages": {"min": 4, "max": 43, "unknownCount": 0, "hasChildUnder": {"6": true, "12": true}},
  "unmatchableNeeds": ["need.gluten_free"]
}
```

### Semantyka pól (stabilna – nie zmieniamy bez uzgodnienia)
| Pole | Znaczenie |
|---|---|
| `members` | Osoby w kolejności z żądania; przy samym `groupId` – według dołączenia. `age` = rok bieżący − `birthYear`, albo `null`. |
| `interests.common` | Kody zainteresowań, które ma **każda** osoba (kolejność słownika). Może być `[]`. |
| `interests.all` | Suma zainteresowań z liczbą osób (`count`). Sortowane malejąco po `count`, remis → kolejność słownika. |
| `needs` | **Suma** ograniczeń wszystkich osób, także ukrytych przed grupą. **Bez przypisania do osób i bez liczby osób** (to celowe, bo dane są wrażliwe). Kolejność słownika. Każde ograniczenie to twardy warunek dla całej grupy. |
| `preferences` | Suma preferencji z `count`, sortowana jak `interests.all`. To miękkie wskazówki rankingu. |
| `maxBudgetPerPerson` | Najniższy podany budżet w zł na osobę. `null` = nikt nie podał (brak limitu, a nie 0 zł). |
| `languages` | Języki ISO 639-1 rozumiane przez **wszystkich, którzy podali języki**. Osoby bez języków są pomijane. `null` = nikt nie podał (brak ograniczenia), `[]` = brak wspólnego języka. Uwaga: `languages: []` w wydarzeniu znaczy „źródło nie podaje” (GAK). |
| `ages.min` / `ages.max` | Wiek najmłodszej i najstarszej osoby z podanym `birthYear`; `null`, gdy nikt nie podał. |
| `ages.unknownCount` | Liczba osób bez `birthYear`. |
| `ages.hasChildUnder` | `{"6": bool, "12": bool}` – czy wśród osób ze znanym wiekiem jest ktoś młodszy niż 6 / 12 lat. Do porównania z `audience.ageMin` i `audience.familyFriendly`. |
| `unmatchableNeeds` | Kody z `needs` z `matchable: false`. Silnik nie filtruje po nich, tylko pokazuje komunikat „sprawdź u organizatora: bez glutenu”. |

Notatki (`note`) **nie** trafiają do profilu połączonego.

## 9. Kody błędów

| HTTP | `code` | Kiedy |
|---|---|---|
| 400 | – (`errors: [...]`) | walidacja body (`@Valid`) |
| 400 | `UNKNOWN_LABELS` (+ `invalidLabels`) | nieznane kody etykiet |
| 400 | `UNSUPPORTED_LANGUAGE` | `?lang=` spoza `pl/en/uk` |
| 400 | `PASSWORD_TOO_LONG` | hasło ponad 72 bajty |
| 400 | `INVALID_BIRTH_YEAR` | rok urodzenia z przyszłości |
| 400 | `USE_LEAVE` | próba usunięcia siebie przez `DELETE .../members/{mójProfil}` |
| 400 | `NO_PROFILES` | profil połączony bez `profileIds` i `groupId` |
| 401 | `UNAUTHORIZED` | brak, nieprawidłowy albo wygasły token |
| 401 | `ACCOUNT_NOT_FOUND` | token ważny, ale konto usunięte |
| 401 | `BAD_CREDENTIALS` | złe dane logowania (zawsze ten sam komunikat) |
| 401 | `INVALID_GOOGLE_TOKEN`, `GOOGLE_EMAIL_NOT_VERIFIED` | logowanie Google |
| 403 | `FORBIDDEN` | widzę zasób, ale nie mam uprawnień; także `/api/admin/**` |
| 403 | `ACCOUNT_DISABLED` | logowanie (hasło / Google) do zablokowanego konta |
| 404 | `NOT_FOUND`, `INVITE_CODE_INVALID` | brak zasobu **albo zasób cudzy** |
| 409 | `EMAIL_TAKEN`, `GOOGLE_ACCOUNT_MISMATCH` | konflikt konta |
| 409 | `HEALTH_DATA_CONSENT_REQUIRED` | etykieta `NEED` bez zgody → pokaż checkbox zgody |
| 409 | `DEPENDENT_LIMIT`, `GROUP_FULL` | limity: 10 podopiecznych, 20 członków grupy |
| 409 | `CONFLICT` | wyścig dwóch żądań (naruszenie unikalności w bazie) – odśwież i ponów |
| 410 | `INVITE_CODE_EXPIRED` | kod starszy niż 7 dni |
| 503 | `GOOGLE_LOGIN_DISABLED` | brak `GOOGLE_CLIENT_ID` w backendzie |
| 503 | `DATABASE_UNAVAILABLE` | baza danych niedostępna – chwilowy problem serwera, ponów później |
| 400 | `INVALID_PARAMETER` | zły parametr narzędzia agenta (`/api/agent/**`) – `detail` mówi, co poprawić |
| 429 | `RATE_LIMITED`, `DAILY_LIMIT_REACHED` (+ `retryAfterSeconds`, nagłówek `Retry-After`) | limit signed URL: na IP / dzienny globalny |
| 502 / 503 / 504 | `VOICE_PROVIDER_ERROR`, `VOICE_NOT_CONFIGURED`, `VOICE_PROVIDER_BUSY`, `VOICE_PROVIDER_TIMEOUT` | signed URL: problem po stronie ElevenLabs albo konfiguracji |

## 10. Agent głosowy – signed URL i dostęp bez logowania

`GET /api/elevenlabs/signed-url` zwraca `{"signedUrl": "wss://..."}` (z nagłówkiem `Cache-Control: no-store`). To jednorazowy, krótko ważny adres do rozmowy z agentem ElevenLabs. Klucz API zostaje w backendzie. Szczegóły dla frontendu, definicje narzędzi agenta i prompt: [`docs/ELEVENLABS_AGENT.md`](ELEVENLABS_AGENT.md).

- Endpoint jest **publiczny**. Kredyty ElevenLabs chroni limiter, nie logowanie: domyślnie **10 / godz. na IP** i **300 / dobę łącznie** (`SIGNED_URL_LIMIT_*` w `.env`). Po przekroczeniu backend zwraca `429` z nagłówkiem `Retry-After` (sekundy, wystawiony w CORS) i polem `retryAfterSeconds`.
- Token jest opcjonalny. Gdy jest poprawny, backend loguje id użytkownika; anonimowe wywołanie jest logowane jako „anonim”. IP, tokenu ani adresu nie logujemy.

| Endpoint | Dostęp | Limit |
|---|---|---|
| `GET /api/events/**`, `GET /api/labels`, `GET /api/districts` | publiczny | – |
| `GET /api/agent/events/search`, `GET /api/agent/events/{id}` | publiczny (narzędzia agenta, tylko odczyt) | – |
| `GET /api/elevenlabs/signed-url` | publiczny, token opcjonalny | 10 / godz. / IP, 300 / dobę → `429` |
| `POST /api/auth/register`, `/login`, `/google` | publiczny | – |
| `/api/me/**`, `/api/profiles/**`, `/api/groups/**` 🔒 | wymaga tokenu | – |

Co robi frontend:
- **`401`** (tylko 🔒): usuń token i pokaż logowanie, **wyłącznie gdy użytkownik chciał wejść w profile lub grupy**. Wyszukiwanie i rozmowa głosowa działają bez konta.
- **`429`** (signed-url): pokaż „spróbuj za X minut” (z `Retry-After`), nie ponawiaj automatycznie, a wyszukiwanie zostaw dostępne bez głosu.
- **`502` / `503` / `504`** (signed-url): „asystent głosowy chwilowo niedostępny”, wyszukiwanie bez głosu działa dalej.

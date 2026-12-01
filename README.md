# PISTACJONKI

## Tunel Cloudflare dla agenta ElevenLabs (development)

Agent głosowy działa na serwerach ElevenLabs i pobiera wydarzenia narzędziem typu **Webhook** (`search_events` → `GET /api/events`).
Serwery ElevenLabs nie widzą `localhost`, dlatego podczas developmentu wystawiamy lokalny backend przez darmowy tunel Cloudflare (bez konta).

### Instalacja (jednorazowo)

```powershell
winget install --id Cloudflare.cloudflared
```

Po instalacji otwórz nowe okno PowerShella. W starym oknie polecenie `cloudflared` nie będzie widoczne; możesz wtedy podać pełną ścieżkę:
`& "C:\Program Files (x86)\cloudflared\cloudflared.exe" ...`

### Uruchomienie

1. Uruchom bazę i backend (`backend/`: `docker compose up -d`, potem aplikacja na porcie 8080).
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
5. W panelu ElevenLabs: agent → *Tools* → narzędzie `search_events` (typ **Webhook**, nie Client), metoda GET, URL `https://<adres>/api/events`. Zapisz agenta.
   Parametry zapytania i opis narzędzia: [`docs/EVENTS_API.md`](docs/EVENTS_API.md), §2 i §7.

### Ważne

- **Adres zmienia się przy każdym uruchomieniu tunelu** – po restarcie trzeba go podmienić w narzędziu agenta.
- Tunel działa tylko, dopóki okno jest otwarte (zatrzymanie: `Ctrl+C`).
- Tunel wystawia lokalny backend publicznie. Nie zostawiaj go włączonego, gdy go nie używasz.
- Błąd agenta `Client tool with name search_events is not defined on client` oznacza, że narzędzie ma typ **Client** – usuń je i dodaj ponownie jako **Webhook**.
- Agent korzysta z tej samej bazy co lokalny backend (kontener `smartapp-postgres`). Na profilu `dev` są tam dane testowe `mock-*`.

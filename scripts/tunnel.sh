#!/usr/bin/env bash
# Wystawia lokalny backend pod publicznym adresem HTTPS - na czas developmentu agenta głosowego.
# Używa cloudflared (quick tunnel, bez konta) albo ngrok, zależnie od tego, co jest zainstalowane.
# Niczego nie instaluje. Działa na pierwszym planie; Ctrl+C zamyka tunel.
#
# Użycie:   scripts/tunnel.sh            # backend na http://localhost:8080
#           PORT=9090 scripts/tunnel.sh
#           TUNNEL=ngrok scripts/tunnel.sh   # wymuś narzędzie
#
# UWAGA: darmowy quick tunnel dostaje NOWY adres po każdym uruchomieniu - trzeba wtedy
# podmienić {BACKEND_URL} w narzędziach agenta w panelu ElevenLabs (docs/DEPLOY.md).
set -euo pipefail

PORT="${PORT:-8080}"
LOCAL_URL="http://localhost:${PORT}"
TUNNEL="${TUNNEL:-auto}"

have() { command -v "$1" >/dev/null 2>&1; }

print_url() {
  local url="$1"
  cat <<EOF

================================================================
 Publiczny adres backendu:  ${url}

 Sprawdzenie:
   curl "${url}/actuator/health"
   curl "${url}/api/agent/events/search?date=today&district=Zaspa"

 W panelu ElevenLabs podmień {BACKEND_URL} na: ${url}
 (Ctrl+C zamyka tunel; po ponownym uruchomieniu adres się zmieni)
================================================================

EOF
}

install_help() {
  cat >&2 <<'EOF'
Nie znaleziono ani cloudflared, ani ngrok. Zainstaluj jedno z nich:

  cloudflared (zalecany - quick tunnel nie wymaga konta):
    macOS:   brew install cloudflared
    Linux:   https://developers.cloudflare.com/cloudflare-one/connections/connect-networks/downloads/
    Windows: winget install --id Cloudflare.cloudflared

  ngrok (wymaga darmowego konta i tokenu):
    macOS:   brew install ngrok
    inne:    https://ngrok.com/download
    potem:   ngrok config add-authtoken <TOKEN>

Następnie uruchom ponownie: scripts/tunnel.sh
EOF
  exit 1
}

check_backend() {
  if have curl && ! curl -fsS --max-time 3 "${LOCAL_URL}/actuator/health" >/dev/null 2>&1; then
    echo "Uwaga: backend nie odpowiada na ${LOCAL_URL}/actuator/health." >&2
    echo "Uruchom go najpierw (cd backend && ./mvnw spring-boot:run) albo compose.demo.yaml - tunel i tak wystartuje." >&2
  fi
}

run_cloudflared() {
  echo "Start: cloudflared quick tunnel -> ${LOCAL_URL}"
  # log i pid są globalne (bez "local"): pułapka EXIT odpala się już po wyjściu z funkcji,
  # a przy "set -u" zmienna lokalna byłaby wtedy niezdefiniowana.
  log="$(mktemp -t smartapp-tunnel.XXXXXX)"
  trap 'kill "${pid:-}" 2>/dev/null || true; rm -f "${log:-}"' EXIT
  trap 'exit 130' INT TERM
  cloudflared tunnel --no-autoupdate --url "${LOCAL_URL}" >"$log" 2>&1 &
  pid=$!
  local url=""
  for _ in $(seq 1 60); do
    url="$(grep -Eo 'https://[a-z0-9-]+\.trycloudflare\.com' "$log" | head -n1 || true)"
    [[ -n "$url" ]] && break
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "cloudflared zakończył się błędem:" >&2
      cat "$log" >&2
      exit 1
    fi
    sleep 1
  done
  if [[ -z "$url" ]]; then
    echo "Nie udało się odczytać adresu tunelu w 60 s. Log:" >&2
    cat "$log" >&2
    exit 1
  fi
  print_url "$url"
  wait "$pid"
}

run_ngrok() {
  echo "Start: ngrok -> ${LOCAL_URL}"
  trap 'kill "${pid:-}" 2>/dev/null || true' EXIT INT TERM
  ngrok http "${PORT}" --log=stdout >/dev/null 2>&1 &
  pid=$!
  local url=""
  for _ in $(seq 1 30); do
    # Lokalne API ngroka (domyślnie :4040) zwraca listę tuneli z public_url.
    url="$(curl -fsS --max-time 2 http://127.0.0.1:4040/api/tunnels 2>/dev/null \
      | grep -Eo '"public_url":"https://[^"]+"' | head -n1 | cut -d'"' -f4 || true)"
    [[ -n "$url" ]] && break
    if ! kill -0 "$pid" 2>/dev/null; then
      echo "ngrok zakończył się błędem (brak tokenu? uruchom: ngrok config add-authtoken <TOKEN>)." >&2
      exit 1
    fi
    sleep 1
  done
  if [[ -z "$url" ]]; then
    echo "Nie udało się odczytać adresu z http://127.0.0.1:4040/api/tunnels." >&2
    exit 1
  fi
  print_url "$url"
  wait "$pid"
}

check_backend
case "$TUNNEL" in
  cloudflared) have cloudflared || install_help; run_cloudflared ;;
  ngrok)       have ngrok || install_help; run_ngrok ;;
  auto)
    if have cloudflared; then run_cloudflared
    elif have ngrok; then run_ngrok
    else install_help
    fi ;;
  *) echo "Nieznana wartość TUNNEL=${TUNNEL} (cloudflared | ngrok | auto)" >&2; exit 2 ;;
esac

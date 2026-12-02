#!/usr/bin/env bash
# Smoke test backendu przed demo: w kilkanaście sekund mówi, czy backend działa i ma świeże dane.
# Tylko czyta - żadnych zapisów (/api/admin, rejestracja itp.). POST /api/plans i /api/agent/plans
# niczego nie zapisują (planer jest bezstanowy).
#
# Użycie:   scripts/smoke_test.sh [-v] [BASE_URL]        # domyślnie http://localhost:8080
#           BASE_URL=https://x.up.railway.app scripts/smoke_test.sh
#           FRONTEND_ORIGIN=https://front.example scripts/smoke_test.sh   # + test CORS
#   -v      przy błędzie wypisz body odpowiedzi
#
# Wynik: ✅ działa, ⚠️ do sprawdzenia (demo przejdzie, ale coś jest nie tak), ❌ krytyczne.
# Kod wyjścia: 0 = brak ❌, 1 = co najmniej jeden ❌, 2 = brak narzędzi / zły argument.
# Zależności: bash (też 3.2 z macOS), curl, jq.
set -u

VERBOSE=0
ARG_URL=""
for arg in "$@"; do
  case "$arg" in
    -v|--verbose) VERBOSE=1 ;;
    -h|--help) sed -n '2,13p' "$0" | sed 's/^# \{0,1\}//'; exit 0 ;;
    -*) echo "Nieznana opcja: $arg (użyj -h)" >&2; exit 2 ;;
    *) ARG_URL="$arg" ;;
  esac
done
BASE_URL="${ARG_URL:-${BASE_URL:-http://localhost:8080}}"
BASE_URL="${BASE_URL%/}"
FRONTEND_ORIGIN="${FRONTEND_ORIGIN:-}"

# ---------- zależności ----------
missing=0
for tool in curl jq; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    echo "❌ Brak programu: $tool" >&2
    missing=1
  fi
done
if [ "$missing" -eq 1 ]; then
  cat >&2 <<'EOF'
   Zainstaluj (skrypt niczego nie instaluje sam):
     macOS:          brew install jq curl
     Debian/Ubuntu:  sudo apt install jq curl
     Fedora:         sudo dnf install jq curl
EOF
  exit 2
fi

# ---------- daty (strefa Polski; GNU date na Linuksie, BSD date na macOS) ----------
export TZ=Europe/Warsaw
if date -d '2000-01-01' +%Y >/dev/null 2>&1; then DATE_GNU=1; else DATE_GNU=0; fi

# day_plus N [FORMAT] -> dzień dziś+N (domyślnie RRRR-MM-DD)
day_plus() {
  local n="$1"
  case "$n" in -*) ;; *) n="+$n" ;; esac
  if [ "$DATE_GNU" -eq 1 ]; then date -d "$n day" "+${2:-%Y-%m-%d}"
  else date -v"$n"d "+${2:-%Y-%m-%d}"; fi
}
# iso_at RRRR-MM-DD HH:MM -> 2026-12-01T13:00:00+01:00 (offset właściwy dla tego dnia)
iso_at() {
  local s
  if [ "$DATE_GNU" -eq 1 ]; then s=$(date -d "$1 $2" +%Y-%m-%dT%H:%M:%S%z)
  else s=$(date -j -f "%Y-%m-%d %H:%M" "$1 $2" +%Y-%m-%dT%H:%M:%S%z); fi
  printf '%s\n' "$s" | sed 's/\([+-][0-9][0-9]\)\([0-9][0-9]\)$/\1:\2/'
}
urlenc_plus() { printf '%s' "${1//+/%2B}"; }

TODAY=$(day_plus 0)
TOMORROW=$(day_plus 1)
DAY2=$(day_plus 2)
NOW_HOUR=$((10#$(date +%H)))

# ---------- wyniki ----------
PASS=0; WARN=0; FAIL=0
FAIL_LIST=""; WARN_LIST=""
ok()   { PASS=$((PASS + 1)); printf '✅ %s %s\n' "$1" "${2:-}"; }
warn() { WARN=$((WARN + 1)); WARN_LIST="${WARN_LIST}   ⚠️  $1"$'\n'; printf '⚠️  %s %s\n' "$1" "${2:-}"; }
fail() { FAIL=$((FAIL + 1)); FAIL_LIST="${FAIL_LIST}   ❌ $1"$'\n'; printf '❌ %s %s\n' "$1" "${2:-}"; show_body; }
info() { printf '      %s\n' "$1"; }
section() { printf '\n── %s\n' "$1"; }

# ---------- HTTP ----------
TMP=$(mktemp -d 2>/dev/null || mktemp -d -t smoke)
trap 'rm -rf "$TMP"' EXIT
BODY="$TMP/body"; HDRS="$TMP/headers"
CODE=""; MS=""

# req METHOD PATH [JSON_BODY] -> ustawia CODE, MS; body w $BODY
req() {
  local method="$1" path="$2" data="${3:-}" out
  : > "$BODY"; : > "$HDRS"
  if [ -n "$data" ]; then
    out=$(curl -sS --max-time 15 -o "$BODY" -D "$HDRS" -w '%{http_code} %{time_total}' \
      -X "$method" -H 'Content-Type: application/json' -H 'Accept: application/json' \
      --data-binary "$data" "$BASE_URL$path" 2>"$TMP/err")
  else
    out=$(curl -sS --max-time 15 -o "$BODY" -D "$HDRS" -w '%{http_code} %{time_total}' \
      -X "$method" -H 'Accept: application/json' "$BASE_URL$path" 2>"$TMP/err")
  fi
  CODE="${out%% *}"
  MS=$(printf '%s' "${out##* }" | LC_ALL=C awk '{printf "%d ms", $1 * 1000}')
  if [ "$CODE" = "000" ]; then
    MS="$MS, $(head -c 200 "$TMP/err" | tr '\n' ' ')"
  fi
}
t() { printf '(%s)' "$MS"; }
show_body() {
  [ "$VERBOSE" -eq 1 ] || return 0
  [ -s "$BODY" ] || return 0
  echo "      ── body (HTTP $CODE, pierwsze 1500 znaków):"
  head -c 1500 "$BODY" | sed 's/^/      /'
  echo
}
is_json() { jq -e . "$BODY" >/dev/null 2>&1; }

echo "Smoke test: $BASE_URL   (dziś: $TODAY, $(date +%H:%M) czasu polskiego)"

# ---------- 1. health ----------
section "1. Health"
req GET /actuator/health
if [ "$CODE" = "200" ] && [ "$(jq -r '.status // empty' "$BODY" 2>/dev/null)" = "UP" ]; then
  ok "GET /actuator/health → UP" "$(t)"
else
  fail "GET /actuator/health → HTTP $CODE, status: $(jq -r '.status // "?"' "$BODY" 2>/dev/null)" "$(t)"
  if [ "$CODE" = "000" ]; then
    echo
    echo "Backend nie odpowiada pod $BASE_URL - dalsze kroki nie mają sensu."
    echo "Podsumowanie: ❌ 1 (brak połączenia)"
    exit 1
  fi
fi

# ---------- 2. źródła ----------
section "2. Źródła danych (GET /api/events/sources)"
req GET /api/events/sources
SOURCES_OK=0
if [ "$CODE" = "200" ] && is_json; then
  ok "GET /api/events/sources → $(jq length "$BODY") źródeł" "$(t)"
  cp "$BODY" "$TMP/sources.json"
  SOURCES_OK=1
else
  fail "GET /api/events/sources → HTTP $CODE" "$(t)"
fi

if [ "$SOURCES_OK" -eq 1 ]; then
  # Wydarzenia na dziś+jutro i od pojutrza - z wyszukiwania (pokazuje każde wydarzenie raz,
  # więc kopie trojmiasto.pl ukryte pod oryginałem GAK się nie liczą).
  W_FROM=$(urlenc_plus "$(iso_at "$TODAY" 00:00)")
  W_TO=$(urlenc_plus "$(iso_at "$DAY2" 00:00)")
  req GET "/api/events?from=$W_FROM&to=$W_TO&limit=500"
  if [ "$CODE" = "200" ] && is_json; then
    if [ "$(jq -r '.[0].fallback // false' "$BODY")" = "true" ]; then echo '[]' > "$TMP/near.json"
    else cp "$BODY" "$TMP/near.json"; fi
  else
    fail "GET /api/events (dziś+jutro) → HTTP $CODE" "$(t)"
    echo '[]' > "$TMP/near.json"
  fi
  # Od pojutrza bez końca okna (bez fallbacku); start >= pojutrze = dane sięgają co najmniej 2 dni.
  req GET "/api/events?from=$W_TO&limit=500"
  if [ "$CODE" = "200" ] && is_json; then cp "$BODY" "$TMP/far.json"
  else
    fail "GET /api/events (od pojutrza) → HTTP $CODE" "$(t)"
    echo '[]' > "$TMP/far.json"
  fi
  FAR_TRUNC=$(jq 'length >= 500' "$TMP/far.json")

  for src in gak trojmiasto wbp; do
    row=$(jq -c --arg s "$src" '[.[] | select(.source == $s)][0] // empty' "$TMP/sources.json")
    if [ -z "$row" ]; then
      fail "źródło $src: brak w /api/events/sources"
      continue
    fi
    count=$(printf '%s' "$row" | jq -r '.count')
    upcoming=$(printf '%s' "$row" | jq -r '.upcomingCount')
    fetched=$(printf '%s' "$row" | jq -r '.lastFetchedAt // "brak"')
    near=$(jq --arg p "$src-" '[.[] | select(.id | startswith($p))] | length' "$TMP/near.json")
    near_today=$(jq --arg p "$src-" --arg d "$TODAY" \
      '[.[] | select((.id | startswith($p)) and (.start[0:10] <= $d))] | length' "$TMP/near.json")
    last=$(jq -r --arg p "$src-" --arg d "$DAY2" \
      '[.[] | select((.id | startswith($p)) and (.start[0:10] >= $d)) | .start[0:10]] | max // "brak"' "$TMP/far.json")
    reach="$last"
    [ "$FAR_TRUNC" = "true" ] && [ "$last" != "brak" ] && reach="co najmniej $last (limit 500)"
    desc="$src: $count w bazie, $upcoming nadchodzących, dziś $near_today / dziś+jutro $near, ostatni start: $reach, pobrane: ${fetched:0:16}"
    if [ "$near" -eq 0 ]; then
      fail "$desc" "- brak wydarzeń na dziś i jutro"
    elif [ "$last" = "brak" ]; then
      warn "$desc" "- dane kończą się przed $DAY2 (uruchom scraper)"
    elif [ "$fetched" != "brak" ] && [ "${fetched:0:10}" \< "$(day_plus -2)" ]; then
      warn "$desc" "- scraper nie był uruchamiany od ponad 2 dni"
    else
      ok "$desc"
    fi
  done
  others=$(jq -r '[.[] | .source | select(. != "gak" and . != "trojmiasto" and . != "wbp")] | join(", ")' "$TMP/sources.json")
  [ -n "$others" ] && warn "inne źródła w bazie: $others" "(mock-* na demo? profil dev / stara baza)"
fi

# ---------- 3. wydarzenia na dziś ----------
section "3. Wydarzenia na dziś (GET /api/events)"
req GET "/api/events?limit=500"
if [ "$CODE" = "200" ] && is_json; then
  n=$(jq length "$BODY")
  fb=$(jq -r '.[0].fallback // false' "$BODY")
  if [ "$n" -eq 0 ]; then
    fail "GET /api/events → 0 wydarzeń na dziś" "$(t)"
  elif [ "$fb" = "true" ]; then
    fail "GET /api/events → $n wydarzeń, ale fallback=true (dziś nic, najbliższe: $(jq -r '.[0].start[0:10]' "$BODY"))" "$(t)"
  else
    ok "GET /api/events → $n wydarzeń na dziś, fallback=false" "$(t)"
  fi
else
  fail "GET /api/events → HTTP $CODE" "$(t)"
fi

# ---------- 4. dzielnice ----------
section "4. Dzielnice (GET /api/districts)"
req GET /api/districts
if [ "$CODE" = "200" ] && is_json; then
  miss=$(jq -r '. as $root | [ "orunia", "wrzeszcz", "morena", "przymorze" ] as $want
    | [ $want[] as $w | select([ $root[] | ((.name | ascii_downcase | contains($w))
        or any((.aliases // [])[]; ascii_downcase == $w)) ] | any | not) | $w ] | join(", ")' "$BODY")
  if [ -z "$miss" ]; then
    ok "GET /api/districts → $(jq length "$BODY") dzielnic, są Orunia, Wrzeszcz, Morena, Przymorze" "$(t)"
  else
    fail "GET /api/districts → brak: $miss" "$(t)"
  fi
else
  fail "GET /api/districts → HTTP $CODE" "$(t)"
fi

# ---------- 5. plany dla person ----------
section "5. Plany dnia dla person (POST /api/plans)"
# Pani Krystyna: popołudnie 13-19 dziś (po 16:00 - jutro, żeby okno nie było w przeszłości).
if [ "$NOW_HOUR" -lt 16 ]; then K_DAY="$TODAY"; else K_DAY="$TOMORROW"; fi
# Nowakowie: najbliższa sobota (deszczowa sobota z persony), 10-18.
SAT=""; i=0
while [ $i -le 6 ]; do
  if [ "$(day_plus $i %u)" = "6" ]; then SAT=$(day_plus $i); break; fi
  i=$((i + 1))
done

KRYSTYNA=$(jq -nc --arg f "$(iso_at "$K_DAY" 13:00)" --arg t "$(iso_at "$K_DAY" 19:00)" \
  '{start:{district:"Orunia"}, from:$f, to:$t, needs:["slowWalk","stepFree"], audience:"seniorzy"}')
KUBA='{"start":{"district":"Wrzeszcz"},"budget":0,"audience":"mlodziez"}'
NOWAK=$(jq -nc --arg f "$(iso_at "$SAT" 10:00)" --arg t "$(iso_at "$SAT" 18:00)" \
  '{start:{district:"Morena"}, from:$f, to:$t, needs:["stroller","family"], audience:"rodziny"}')
OLENA='{"start":{"district":"Przymorze"},"lang":["uk","en"]}'

KUBA_REQ=""; KUBA_EVENTS=0
plan_check() { # NAZWA BODY
  local name="$1" body="$2" ev planb weather msg rej
  req POST /api/plans "$body"
  if [ "$CODE" != "200" ] || ! is_json; then
    fail "$name → HTTP $CODE $(jq -r '[.code, .detail] | map(select(. != null)) | join(": ")' "$BODY" 2>/dev/null)" "$(t)"
    return
  fi
  ev=$(jq '[.items[]? | select(.type == "event")] | length' "$BODY")
  planb=$(jq -r 'if .planB.rainVariant != null then "rainVariant"
                 elif ((.planB.replacements // []) | length) > 0 then "zamienniki"
                 else "brak" end' "$BODY")
  weather=$(jq -r 'if .weather == null then "brak" else "rainRisk=\(.weather.rainRisk // "null")" end' "$BODY")
  if [ "$ev" -gt 0 ]; then
    ok "$name → $ev wydarzeń, planB: $planb, pogoda: $weather" "$(t)"
  else
    msg=$(jq -r '.message // ""' "$BODY")
    rej=$(jq -c '.stats | {candidates, eligible, rejected}' "$BODY")
    warn "$name → pusty plan" "$(t)"
    info "message: $msg"
    info "stats: $rej"
  fi
  if [ "$name" = "Kuba" ]; then KUBA_REQ=$(jq -c '.request' "$BODY"); KUBA_EVENTS="$ev"; fi
}
plan_check "Krystyna (Orunia, laska, $K_DAY 13-19)" "$KRYSTYNA"
plan_check "Kuba" "$KUBA"
plan_check "Nowakowie (Morena, wózek, sobota $SAT 10-18)" "$NOWAK"
plan_check "Olena (Przymorze, uk/en)" "$OLENA"

# ---------- 6. adjust ----------
section "6. Zmiana planu (POST /api/plans/adjust 'bliżej')"
if [ -z "$KUBA_REQ" ]; then
  fail "adjust pominięty - brak request z planu Kuby"
else
  req POST /api/plans/adjust "$(jq -nc --argjson r "$KUBA_REQ" '{request:$r, command:"bliżej"}')"
  if [ "$CODE" = "200" ] && is_json; then
    ok "adjust 'bliżej' → maxDistanceKm $(printf '%s' "$KUBA_REQ" | jq -r '.maxDistanceKm') → $(jq -r '.request.maxDistanceKm' "$BODY"), $(jq '[.items[]? | select(.type == "event")] | length' "$BODY") wydarzeń" "$(t)"
  elif [ "$KUBA_EVENTS" -eq 0 ]; then
    warn "adjust 'bliżej' → HTTP $CODE (plan Kuby był pusty)" "$(t)"
  else
    fail "adjust 'bliżej' → HTTP $CODE $(jq -r '.detail // ""' "$BODY" 2>/dev/null)" "$(t)"
  fi
fi

# ---------- 7. webhooki agenta ----------
section "7. Webhooki agenta ElevenLabs"
req GET "/api/agent/events/search?date=today&district=Wrzeszcz"
if [ "$CODE" = "200" ] && is_json; then
  c=$(jq -r '.count // 0' "$BODY")
  if [ "$c" -gt 0 ]; then
    ok "search_events (dziś, Wrzeszcz) → $c z $(jq -r '.totalFound' "$BODY")" "$(t)"
  else
    warn "search_events (dziś, Wrzeszcz) → 0 wyników" "$(t)"
    info "note: $(jq -r '.note // ""' "$BODY")"
  fi
else
  fail "search_events → HTTP $CODE" "$(t)"
fi
# Przykładowe body z docs/ELEVENLABS_AGENT.md §2.4 (pani Krystyna).
AGENT_PLAN='{"district":"Orunia","fromHour":"13","toHour":"19","budget":20,"interests":"spacer","needs":"slowWalk","audience":"seniorzy"}'
req POST /api/agent/plans "$AGENT_PLAN"
if [ "$CODE" = "200" ] && is_json && [ -n "$(jq -r '.spoken // empty' "$BODY")" ]; then
  ok "make_plan → spoken: \"$(jq -r '.spoken' "$BODY" | cut -c1-90)…\"" "$(t)"
elif [ "$CODE" = "200" ]; then
  fail "make_plan → 200, ale puste spoken" "$(t)"
else
  fail "make_plan → HTTP $CODE $(jq -r '.detail // ""' "$BODY" 2>/dev/null)" "$(t)"
fi

# ---------- 8. signed URL ----------
section "8. Signed URL ElevenLabs (jedno wywołanie - limit na IP)"
req GET /api/elevenlabs/signed-url
case "$CODE" in
  200) ok "GET /api/elevenlabs/signed-url → 200" "$(t)" ;;
  503) warn "GET /api/elevenlabs/signed-url → 503 (brak ELEVENLABS_API_KEY/AGENT_ID - konfiguracja)" "$(t)" ;;
  429) warn "GET /api/elevenlabs/signed-url → 429 (wyczerpany limit na IP - SIGNED_URL_LIMIT_PER_IP)" "$(t)" ;;
  *)   fail "GET /api/elevenlabs/signed-url → HTTP $CODE" "$(t)" ;;
esac

# ---------- 9. CORS ----------
section "9. CORS"
if [ -z "$FRONTEND_ORIGIN" ]; then
  info "pominięte (ustaw FRONTEND_ORIGIN=https://adres-frontendu)"
else
  : > "$BODY"; : > "$HDRS"
  out=$(curl -sS --max-time 15 -o "$BODY" -D "$HDRS" -w '%{http_code} %{time_total}' -X OPTIONS \
    -H "Origin: $FRONTEND_ORIGIN" -H 'Access-Control-Request-Method: GET' \
    "$BASE_URL/api/events" 2>"$TMP/err")
  CODE="${out%% *}"; MS=$(printf '%s' "${out##* }" | LC_ALL=C awk '{printf "%d ms", $1 * 1000}')
  acao=$(grep -i '^access-control-allow-origin:' "$HDRS" | head -n 1 | cut -d: -f2- | tr -d ' \r')
  if [ "$acao" = "$FRONTEND_ORIGIN" ] || [ "$acao" = "*" ]; then
    ok "preflight z $FRONTEND_ORIGIN → Access-Control-Allow-Origin: $acao" "$(t)"
  else
    fail "preflight z $FRONTEND_ORIGIN → HTTP $CODE, brak Access-Control-Allow-Origin (CORS_ALLOWED_ORIGINS?)" "$(t)"
  fi
fi

# ---------- podsumowanie ----------
echo
echo "════════ Podsumowanie: ✅ $PASS   ⚠️  $WARN   ❌ $FAIL"
[ -n "$FAIL_LIST" ] && printf 'Krytyczne:\n%s' "$FAIL_LIST"
[ -n "$WARN_LIST" ] && printf 'Do sprawdzenia:\n%s' "$WARN_LIST"
if [ "$FAIL" -gt 0 ]; then
  echo "WYNIK: NIE GOTOWE do demo"; exit 1
fi
echo "WYNIK: gotowe do demo"; exit 0

#!/usr/bin/env bash
# Odświeża data/events_<źródło>.json dla wszystkich źródeł (GAK, Trojmiasto.pl, WBP) jednym poleceniem.
#
# Użycie:   scripts/refresh_data.sh                         # od dziś przez 8 dni
#           scripts/refresh_data.sh --days 14
#           scripts/refresh_data.sh --from 2026-12-10 --to 2026-12-17
#           scripts/refresh_data.sh --rebuild-venues        # + przebuduj data/venues.json (Nominatim, wolne)
#           scripts/refresh_data.sh --push                  # + wyślij każdy plik do backendu (BACKEND_URL, IMPORT_TOKEN)
#           scripts/refresh_data.sh --source wbp            # tylko wybrane źródło (można powtarzać)
#           PYTHON=python3 scripts/refresh_data.sh          # inny interpreter (domyślnie .venv/bin/python)
#
# Przebieg (szczegóły: scrapers/README.md, „Odświeżanie danych”):
#   1. każde źródło po kolei: python -m scrapers.<źródło> → plik tymczasowy; podmiana data/events_<źródło>.json
#      dopiero gdy scraper skończył się sukcesem, wynik jest kompletny (meta.complete) i ma > 0 wydarzeń.
#      Słownik miejsc (data/venues.json) stosuje sam scraper (krok po geokodowaniu w scrapers/core/cli.py).
#   2. --rebuild-venues: python -m scrapers.venues build ze wszystkich data/events_*.json, potem ponowny
#      przebieg scraperów z cache HTTP (bez ponownego pobierania stron), żeby wydarzenia dostały nowy słownik.
#   3. --push: python -m scrapers.<źródło> --push-file data/events_<źródło>.json (bez ponownego scrapowania).
# Gdy jedno źródło padnie, pozostałe idą dalej, a stary plik zostaje. Kod wyjścia 1, gdy cokolwiek padło.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
PY="${PYTHON:-$ROOT/.venv/bin/python}"
ALL_SOURCES="gak trojmiasto wbp"

usage() { sed -n '2,19p' "$0" | sed 's/^# \{0,1\}//'; }

RANGE_ARGS=()
SOURCES=""
REBUILD=0
PUSH=0
while [[ $# -gt 0 ]]; do
  case "$1" in
    --days)            RANGE_ARGS=(--days "${2:?--days wymaga liczby}"); shift 2 ;;
    --from)            RANGE_ARGS+=(--from "${2:?--from wymaga daty RRRR-MM-DD}"); shift 2 ;;
    --to)              RANGE_ARGS+=(--to "${2:?--to wymaga daty RRRR-MM-DD}"); shift 2 ;;
    --source)          SOURCES="$SOURCES ${2:?--source wymaga nazwy}"; shift 2 ;;
    --rebuild-venues)  REBUILD=1; shift ;;
    --push)            PUSH=1; shift ;;
    -h|--help)         usage; exit 0 ;;
    *) echo "Nieznana opcja: $1 (pomoc: $0 --help)" >&2; exit 2 ;;
  esac
done
[[ ${#RANGE_ARGS[@]} -eq 0 ]] && RANGE_ARGS=(--days 8)
SOURCES="${SOURCES# }"; SOURCES="${SOURCES:-$ALL_SOURCES}"
for s in $SOURCES; do
  case " $ALL_SOURCES " in *" $s "*) ;; *) echo "Nieznane źródło: $s (dostępne: $ALL_SOURCES)" >&2; exit 2 ;; esac
done

if [[ ! -x "$PY" ]] && ! command -v "$PY" >/dev/null 2>&1; then
  echo "Brak interpretera Pythona: $PY" >&2
  echo "Utwórz środowisko: python3.11 -m venv .venv && .venv/bin/pip install -r scrapers/requirements.txt" >&2
  echo "albo wskaż inny: PYTHON=/ścieżka/do/python $0" >&2
  exit 2
fi

# --push: konfigurację sprawdzamy przed scrapowaniem, żeby nie czekać kilka minut na czytelny błąd
if [[ $PUSH -eq 1 ]]; then
  if ! err="$("$PY" -c 'from scrapers.core.push import load_config; load_config()' 2>&1)"; then
    echo "BŁĄD --push: ${err##*PushError: }" >&2
    echo "Ustaw BACKEND_URL i IMPORT_TOKEN w środowisku albo w $ROOT/.env (wzór: .env.example)." >&2
    exit 2
  fi
fi

LOG_DIR="$ROOT/.cache/refresh/$(date +%Y%m%d-%H%M%S)"
mkdir -p "$LOG_DIR" data
TMP_FILES=()
cleanup() { [[ ${#TMP_FILES[@]} -gt 0 ]] && rm -f "${TMP_FILES[@]}"; return 0; }
trap cleanup EXIT
trap 'exit 130' INT TERM

# status per źródło: zmienne STATUS_<źródło> (bash 3.2 nie ma tablic asocjacyjnych)
set_status() { eval "STATUS_$1=\"\$2\""; }
get_status() { eval "printf '%s' \"\${STATUS_$1:-}\""; }
FAILED=0

# "<liczba> <od> <do> <complete>" z pliku wydarzeń; pusty wynik, gdy plik nie jest poprawnym JSON-em
file_info() {
  "$PY" - "$1" <<'EOF' 2>/dev/null || true
import json, sys
d = json.load(open(sys.argv[1], encoding="utf-8"))
r = d.get("range") or {}
print(len(d.get("events") or []), r.get("from", "?"), r.get("to", "?"),
      "true" if (d.get("meta") or {}).get("complete", True) else "false")
EOF
}

# scrape <źródło> <etykieta przebiegu> [dodatkowe opcje scrapera...]
# Zapis do pliku tymczasowego; podmiana tylko przy sukcesie. Zwraca 1 przy błędzie (stary plik zostaje).
scrape() {
  local src="$1" pass="$2"; shift 2
  local out="data/events_${src}.json" tmp="data/.events_${src}.json.tmp" log="$LOG_DIR/${src}_${pass}.log"
  local diff_args=() info n
  TMP_FILES+=("$tmp")
  rm -f "$tmp"
  [[ -f "$out" ]] && diff_args=(--diff "$out")
  echo "→ [$src] $pass: python -m scrapers.$src ${RANGE_ARGS[*]} $* (log: ${log#$ROOT/})"
  if ! "$PY" -m "scrapers.$src" "${RANGE_ARGS[@]}" --out "$tmp" --report ${diff_args[@]+"${diff_args[@]}"} "$@" \
      >"$log" 2>&1; then
    echo "  ✗ scraper zakończył się błędem – zostaje stary $out. Koniec logu:" >&2
    tail -n 5 "$log" | sed 's/^/    /' >&2
    return 1
  fi
  info="$(file_info "$tmp")"
  if [[ -z "$info" ]]; then
    echo "  ✗ brak poprawnego pliku wynikowego – zostaje stary $out" >&2
    return 1
  fi
  set -- $info
  n="$1"
  if [[ "$4" != "true" ]]; then
    echo "  ✗ wynik niekompletny (meta.complete = false, $n wydarzeń) – zostaje stary $out; powody w logu" >&2
    return 1
  fi
  if [[ "$n" -eq 0 ]]; then
    echo "  ✗ 0 wydarzeń – zostaje stary $out (zmiana HTML? sprawdź log)" >&2
    return 1
  fi
  mv -f "$tmp" "$out"
  echo "  ✓ $n wydarzeń ($2..$3) → $out"
  grep -m1 -E '^dodane: ' "$log" | sed 's/^/    diff ze starym plikiem: /' || true
  grep -m1 -E '^słownik miejsc' "$log" | sed 's/^/    /' || true
}

echo "=== Odświeżanie danych: źródła [$SOURCES], zakres ${RANGE_ARGS[*]}, logi: ${LOG_DIR#$ROOT/}"

# 1. scrapowanie (z istniejącym słownikiem miejsc)
for s in $SOURCES; do
  if scrape "$s" scrape; then set_status "$s" ok; else set_status "$s" "BŁĄD scrapowania"; FAILED=1; fi
done

# 2. przebudowa słownika miejsc + ponowne wzbogacenie z cache HTTP
VENUES_STATUS="bez zmian (użyto istniejącego data/venues.json)"
if [[ $REBUILD -eq 1 ]]; then
  vtmp="data/.venues.json.tmp"; vlog="$LOG_DIR/venues_build.log"
  TMP_FILES+=("$vtmp")
  echo "→ słownik miejsc: python -m scrapers.venues build (Nominatim ≤ 1 zapytanie/s, cache .cache/osm_venues.json; log: ${vlog#$ROOT/})"
  if "$PY" -m scrapers.venues build -v --out "$vtmp" >"$vlog" 2>&1; then
    summary="$(grep -m1 -E '^zapisano .* miejsc' "$vlog" || true)"
    errors="$(printf '%s' "$summary" | sed -nE 's/.*, ([0-9]+) błędów\).*/\1/p')"
    if [[ -z "$summary" || "${errors:-1}" -ne 0 ]]; then
      echo "  ✗ błędy zapytań Nominatim (${errors:-?}) – zostaje stary data/venues.json, żeby nie zgubić wpisów" >&2
      VENUES_STATUS="BŁĄD (Nominatim) – stary słownik"; FAILED=1
    else
      mv -f "$vtmp" data/venues.json
      summary="${summary#zapisano }"
      VENUES_STATUS="przebudowany: ${summary%% →*}${summary##*.tmp}"
      echo "  ✓ $VENUES_STATUS"
      # ponowny przebieg tylko dla źródeł odświeżonych w kroku 1; strony z cache HTTP (ważność 48 h)
      for s in $SOURCES; do
        [[ "$(get_status "$s")" == ok ]] || continue
        if ! scrape "$s" reenrich --cache-max-age 48; then
          set_status "$s" "BŁĄD ponownego wzbogacenia (plik z kroku 1, stary słownik)"; FAILED=1
        fi
      done
    fi
  else
    echo "  ✗ budowa słownika nie powiodła się – zostaje stary data/venues.json. Koniec logu:" >&2
    tail -n 5 "$vlog" | sed 's/^/    /' >&2
    VENUES_STATUS="BŁĄD – stary słownik"; FAILED=1
  fi
fi

# 3. wysyłka do backendu (tylko pliki odświeżone w tym przebiegu)
if [[ $PUSH -eq 1 ]]; then
  for s in $SOURCES; do
    [[ "$(get_status "$s")" == BŁĄD\ scrapowania ]] && continue
    plog="$LOG_DIR/${s}_push.log"
    echo "→ [$s] push: python -m scrapers.$s --push-file data/events_${s}.json"
    if "$PY" -m "scrapers.$s" --push-file "data/events_${s}.json" >"$plog" 2>&1; then
      grep -m1 -E '^backend: ' "$plog" | sed 's/^/  ✓ /' || true
      set_status "$s" "$(get_status "$s"), wysłano"
    else
      echo "  ✗ wysyłka nieudana:" >&2
      tail -n 5 "$plog" | sed 's/^/    /' >&2
      set_status "$s" "$(get_status "$s"), BŁĄD wysyłki"; FAILED=1
    fi
  done
fi

# podsumowanie
echo
echo "=== Podsumowanie"
printf '%-11s %8s  %-24s  %s\n' "źródło" "wydarzeń" "zakres" "status"
for s in $SOURCES; do
  info="$(file_info "data/events_${s}.json")"
  if [[ -n "$info" ]]; then set -- $info; n="$1"; range="$2..$3"; else n="-"; range="(brak pliku)"; fi
  st="$(get_status "$s")"
  [[ "$st" == "BŁĄD scrapowania"* ]] && st="$st – w pliku STARE dane"
  printf '%-11s %8s  %-24s  %s\n' "$s" "$n" "$range" "$st"
done
echo "słownik miejsc: $VENUES_STATUS"
echo "logi: ${LOG_DIR#$ROOT/}"
exit $FAILED

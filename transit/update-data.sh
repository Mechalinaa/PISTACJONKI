#!/usr/bin/env bash
# Aktualizacja danych komunikacji: GTFS ZTM Gdańsk + OSM (Geofabrik, przycięty do Trójmiasta) -> graf OTP.
# Bezpieczne do uruchamiania cyklicznie: graf buduje się w katalogu roboczym i podmienia dopiero po sukcesie,
# a działający OTP jest restartowany tylko wtedy. Przy błędzie zostaje poprzedni graf.
#
#   bash transit/update-data.sh              # pobierz, zbuduj, podmień, zrestartuj smartapp-otp
#   FORCE_OSM=1 bash transit/update-data.sh  # wymuś ponowne pobranie OSM (domyślnie co 7 dni)
#
# Wymaga: Docker, curl. Dane w transit/data/ (poza repozytorium).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
DATA="$HERE/data"
WORK="$DATA/work"
GRAPH="$DATA/graph"
OTP_IMAGE="opentripplanner/opentripplanner:${OTP_VERSION:-2.10.0}"
OSMIUM_IMAGE="iboates/osmium:1.19.0"
GTFS_URL="${GTFS_URL:-https://ckan.multimediagdansk.pl/dataset/c24aa637-3619-4dc2-a171-a23eec8f2172/resource/30e783e4-2bec-4a7d-bb22-ee3e3b26ca96/download/gtfsgoogle.zip}"
OSM_URL="${OSM_URL:-https://download.geofabrik.de/europe/poland/pomorskie-latest.osm.pbf}"
# Trójmiasto z okolicą (Gdańsk, Sopot, Gdynia, Pruszcz Gd.): minLon,minLat,maxLon,maxLat
BBOX="${OSM_BBOX:-18.30,54.25,18.95,54.62}"

# Git Bash na Windows: docker dostaje ścieżki bez konwersji MSYS (curl potrzebuje konwersji, więc tylko dla dockera)

to_docker_path() { if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else echo "$1"; fi; }

mkdir -p "$DATA/src" "$WORK" "$GRAPH"
log() { echo "[$(date '+%F %T')] $*"; }

log "Pobieranie GTFS ZTM Gdańsk"
curl -fsSL --retry 3 -o "$DATA/src/ztm-gtfs.zip.part" "$GTFS_URL"
mv "$DATA/src/ztm-gtfs.zip.part" "$DATA/src/ztm-gtfs.zip"

PBF="$DATA/src/trojmiasto.osm.pbf"
if [[ ! -f "$PBF" || -n "${FORCE_OSM:-}" || -n "$(find "$PBF" -mtime +7 2>/dev/null)" ]]; then
  log "Pobieranie OSM (pomorskie) i przycinanie do $BBOX"
  curl -fsSL --retry 3 -o "$DATA/src/pomorskie.osm.pbf" "$OSM_URL"
  MSYS_NO_PATHCONV=1 docker run --rm -v "$(to_docker_path "$DATA/src"):/data" "$OSMIUM_IMAGE" \
    extract --bbox "$BBOX" --overwrite -o /data/trojmiasto.osm.pbf /data/pomorskie.osm.pbf
  rm -f "$DATA/src/pomorskie.osm.pbf"
else
  log "OSM aktualny (młodszy niż 7 dni)"
fi

log "Budowanie grafu OTP"
rm -rf "$WORK" && mkdir -p "$WORK"
cp "$HERE"/otp-config/*.json "$WORK/"
cp "$DATA/src/ztm-gtfs.zip" "$PBF" "$WORK/"
MSYS_NO_PATHCONV=1 docker run --rm -e JAVA_TOOL_OPTIONS="-Xmx${OTP_BUILD_HEAP:-3g}" \
  -v "$(to_docker_path "$WORK"):/var/opentripplanner" "$OTP_IMAGE" --build --save

[[ -s "$WORK/graph.obj" ]] || { log "BŁĄD: brak graph.obj - zostaje poprzedni graf"; exit 1; }

log "Podmiana grafu"
rm -f "$WORK"/*.zip "$WORK"/*.pbf
rm -rf "$GRAPH.old" && mv "$GRAPH" "$GRAPH.old" && mv "$WORK" "$GRAPH" && rm -rf "$GRAPH.old"
date -u '+%FT%TZ' > "$GRAPH/BUILT_AT"

if docker ps -a --format '{{.Names}}' | grep -qx smartapp-otp; then
  log "Restart smartapp-otp"
  docker restart smartapp-otp >/dev/null
else
  log "Kontener smartapp-otp nie istnieje - uruchom: docker compose -f transit/compose.yaml up -d"
fi
log "Gotowe"

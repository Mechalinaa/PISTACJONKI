package pl.smartapp.backend.districts;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;

/**
 * GET /api/districts - publiczna lista dzielnic Gdańska do wyboru punktu startu ("wystarczy dzielnica").
 * Senior nie musi włączać geolokalizacji: wybiera dzielnicę, a frontend bierze jej lat/lng.
 * Słownik jest statyczny (plik w jarze), więc pozwalamy przeglądarce go buforować.
 */
@RestController
@RequestMapping("/api/districts")
class DistrictController {

    private final DistrictCatalog catalog;

    DistrictController(DistrictCatalog catalog) {
        this.catalog = catalog;
    }

    record DistrictDto(String id, String name, List<String> aliases, double lat, double lng) {
    }

    @GetMapping
    ResponseEntity<List<DistrictDto>> list() {
        List<DistrictDto> body = catalog.districts().stream()
                .map(d -> new DistrictDto(d.id(), d.name(), d.aliases(), d.lat(), d.lng()))
                .toList();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePublic())
                .body(body);
    }
}

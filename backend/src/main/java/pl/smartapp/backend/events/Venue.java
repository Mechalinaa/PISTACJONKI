package pl.smartapp.backend.events;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Miejsce wydarzenia - zapisywane jako kolumny venue_* w tabeli events (bez osobnej tabeli). */
@Embeddable
public record Venue(
        @Column(name = "venue_name") String name,
        @Column(name = "venue_address") String address,
        @Column(name = "venue_district") String district,
        @Column(name = "venue_lat") Double lat,
        @Column(name = "venue_lng") Double lng
) {
}

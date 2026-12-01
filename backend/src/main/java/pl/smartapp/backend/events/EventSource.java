package pl.smartapp.backend.events;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

/** Instytucja i strona źródła - kolumny source_*. */
@Embeddable
public record EventSource(
        @Column(name = "source_name") String name,
        @Column(name = "source_url") String url
) {
}

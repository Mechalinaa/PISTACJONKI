package pl.smartapp.backend.events;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

import java.math.BigDecimal;

/**
 * Cena - kolumny price_*.
 * Wszystkie pola są wrapperami: null = źródło nie podaje (NIE oznacza "za darmo").
 */
@Embeddable
public record Price(
        @Column(name = "price_min") BigDecimal min,
        @Column(name = "price_max") BigDecimal max,
        @Column(name = "price_currency") String currency,
        @Column(name = "price_is_free") Boolean isFree,
        @Column(name = "price_raw") String raw
) {
}

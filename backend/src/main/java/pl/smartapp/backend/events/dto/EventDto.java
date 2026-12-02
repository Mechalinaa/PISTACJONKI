package pl.smartapp.backend.events.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Wydarzenie dokładnie w formacie z data/EVENT_SCHEMA.md.
 *
 * Ten sam record służy:
 *  - na wejściu: dane z plików JSON i (w etapie 2) z importu - wtedy działają adnotacje walidacji,
 *  - na wyjściu: odpowiedź GET /api/events.
 * Jeden typ = jedno miejsce, w którym kontrakt może się zmienić.
 *
 * Pola nullowalne są wrapperami. Jackson zapisuje null jako "pole": null (nie pomija klucza),
 * więc frontend zawsze dostaje komplet kluczy i dla null pokazuje "brak danych".
 *
 * Pola z v2/v3 są na końcu, w kolejności z tabeli w EVENT_SCHEMA.md. Wszystkie są opcjonalne na wejściu,
 * żeby dane v1 (mock_events.json) dalej przechodziły walidację:
 *  - brak timeKnown = dane v1 z prawdziwymi godzinami -> mapper zapisuje true,
 *  - brak audience.groups -> [] (w schemacie [] znaczy "źródło nie podaje").
 * Na wyjściu (GET) te pola zawsze mają wartość: timeKnown true/false, groups tablica.
 */
public record EventDto(
        @NotBlank String id,
        @NotBlank String title,
        String description,
        @NotBlank String category,
        @NotNull List<@NotBlank String> tags,
        @NotNull OffsetDateTime start,
        OffsetDateTime end,
        @NotNull @Valid VenueDto venue,
        @NotNull @Valid PriceDto price,
        Boolean indoor,
        @Valid AudienceDto audience,
        @NotNull List<@Pattern(regexp = "[a-z]{2}", message = "musi być kodem ISO 639-1, np. pl") String> languages,
        AccessibilityDto accessibility,
        Boolean registrationRequired,
        @NotNull @Valid SourceDto source,
        @NotBlank String url,
        @NotNull OffsetDateTime fetchedAt,
        // ---- v2/v3 ----
        Boolean timeKnown,
        String seriesId,
        RawDto raw,
        String sourceCategory,
        String organizer,
        String imageUrl,
        Boolean isOnline,
        String bookingUrl
) {

    public record VenueDto(
            @NotBlank String name,
            String address,
            String district,
            @DecimalMin("-90") @DecimalMax("90") Double lat,
            @DecimalMin("-180") @DecimalMax("180") Double lng
    ) {
    }

    public record PriceDto(
            @PositiveOrZero BigDecimal min,
            @PositiveOrZero BigDecimal max,
            @NotBlank String currency,
            Boolean isFree,
            String raw
    ) {
    }

    public record AudienceDto(
            @PositiveOrZero Integer ageMin,
            Boolean familyFriendly,
            Boolean seniorFriendly,
            List<@NotBlank String> groups
    ) {
    }

    public record AccessibilityDto(
            Boolean wheelchair,
            Boolean elevator,
            Boolean accessibleToilet,
            Boolean inductionLoop,
            Boolean stepFree,
            Boolean signLanguage,
            String raw
    ) {
    }

    /** Oryginalny tekst daty i godziny ze źródła. */
    public record RawDto(
            String dateText,
            String timeText
    ) {
    }

    public record SourceDto(
            @NotBlank String name,
            @NotBlank String url
    ) {
    }
}

package pl.smartapp.backend.events.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * Jeden element odpowiedzi GET /api/events: wydarzenie w formacie EVENT_SCHEMA.md
 * plus dwa pola, które zależą od ZAPYTANIA, a nie od samego wydarzenia.
 *
 * {@code @JsonUnwrapped} wypłaszcza pola EventDto na ten sam poziom, więc klient dostaje
 * { "id": ..., "title": ..., ..., "distanceKm": 1.23, "fallback": false } - zwykły Event z dwoma dodatkowymi kluczami.
 * Dzięki temu EventDto zostaje dokładnie kontraktem EVENT_SCHEMA.md (wejście importu i GET /api/events/{id}),
 * a pola zapytania nie mogą przypadkiem przyjść w imporcie.
 *
 * @param distanceKm odległość od punktu lat/lng z zapytania; null = nie podano punktu albo wydarzenie nie ma współrzędnych
 * @param fallback   true = w podanym oknie nic nie było, to wydarzenia z najbliższego dnia z pasującymi wydarzeniami
 */
public record EventSearchResultDto(
        @JsonUnwrapped EventDto event,
        Double distanceKm,
        boolean fallback
) {
}

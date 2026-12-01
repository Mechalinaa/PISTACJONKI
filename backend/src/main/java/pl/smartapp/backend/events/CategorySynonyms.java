package pl.smartapp.backend.events;

import pl.smartapp.backend.districts.SearchText;

import java.util.Map;
import java.util.Optional;

/**
 * Słowa z rozmowy ("koncert", "kino", "joga") -> kategorie z kontraktu EVENT_SCHEMA.md.
 * Wspólne dla narzędzia agenta (search_events) i plannera dnia (interests), żeby oba rozumiały te same słowa.
 *
 * Tylko oczywiste synonimy. Klucze są po {@link SearchText#normalize} (małe litery, bez polskich znaków).
 * Wartości kontraktu (muzyka, teatr, ...) są rozpoznawane zawsze w {@link #find}, więc tu ich nie powtarzamy.
 */
public final class CategorySynonyms {

    public static final Map<String, EventCategory> SYNONYMS = Map.ofEntries(
            Map.entry("koncert", EventCategory.MUZYKA), Map.entry("koncerty", EventCategory.MUZYKA),
            Map.entry("muzyczne", EventCategory.MUZYKA), Map.entry("music", EventCategory.MUZYKA),
            Map.entry("concert", EventCategory.MUZYKA),
            Map.entry("spektakl", EventCategory.TEATR), Map.entry("przedstawienie", EventCategory.TEATR),
            Map.entry("theatre", EventCategory.TEATR), Map.entry("theater", EventCategory.TEATR),
            Map.entry("kino", EventCategory.FILM), Map.entry("seans", EventCategory.FILM),
            Map.entry("movie", EventCategory.FILM), Map.entry("cinema", EventCategory.FILM),
            Map.entry("wystawy", EventCategory.WYSTAWA), Map.entry("muzeum", EventCategory.WYSTAWA),
            Map.entry("galeria", EventCategory.WYSTAWA), Map.entry("exhibition", EventCategory.WYSTAWA),
            Map.entry("warsztat", EventCategory.WARSZTATY), Map.entry("zajecia", EventCategory.WARSZTATY),
            Map.entry("workshop", EventCategory.WARSZTATY),
            Map.entry("ruch", EventCategory.SPORT), Map.entry("gimnastyka", EventCategory.SPORT),
            Map.entry("joga", EventCategory.SPORT), Map.entry("yoga", EventCategory.SPORT),
            Map.entry("fitness", EventCategory.SPORT), Map.entry("sports", EventCategory.SPORT),
            Map.entry("spacery", EventCategory.SPACER), Map.entry("wycieczka", EventCategory.SPACER),
            Map.entry("zwiedzanie", EventCategory.SPACER), Map.entry("walk", EventCategory.SPACER),
            Map.entry("spotkania", EventCategory.SPOTKANIE), Map.entry("meeting", EventCategory.SPOTKANIE),
            Map.entry("wyklad", EventCategory.NAUKA), Map.entry("edukacja", EventCategory.NAUKA),
            Map.entry("lecture", EventCategory.NAUKA), Map.entry("science", EventCategory.NAUKA),
            Map.entry("potancowka", EventCategory.TANIEC), Map.entry("dance", EventCategory.TANIEC),
            Map.entry("ksiazka", EventCategory.LITERATURA), Map.entry("ksiazki", EventCategory.LITERATURA),
            Map.entry("czytanie", EventCategory.LITERATURA), Map.entry("books", EventCategory.LITERATURA));

    private CategorySynonyms() {
    }

    /** Kategoria dla słowa już znormalizowanego (SearchText.normalize): wartość kontraktu albo synonim. */
    public static Optional<EventCategory> find(String normalizedKey) {
        return EventCategory.find(normalizedKey).or(() -> Optional.ofNullable(SYNONYMS.get(normalizedKey)));
    }
}

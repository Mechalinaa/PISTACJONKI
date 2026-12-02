package pl.smartapp.backend.events;

import org.springframework.stereotype.Component;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AccessibilityDto;
import pl.smartapp.backend.events.dto.EventDto.PriceDto;
import pl.smartapp.backend.events.dto.EventDto.RawDto;
import pl.smartapp.backend.events.dto.EventSearchResultDto;
import pl.smartapp.backend.i18n.ContentLanguage;
import pl.smartapp.backend.i18n.TranslationService;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Wydarzenie w języku interfejsu (Accept-Language). Tłumaczymy WYŁĄCZNIE treść opisową ze źródła:
 * description, price.raw, accessibility.raw, raw.dateText / raw.timeText, sourceCategory.
 *
 * Bez zmian zostają: id, title (nazwa własna wydarzenia), venue (miejsce, adres, dzielnica), organizer,
 * category / tags / audience / languages (kody kontraktu – frontend pokazuje ich nazwy ze słownika),
 * daty, ceny, adresy URL. Kontrakt odpowiedzi (EVENT_SCHEMA.md) się nie zmienia – te same pola, inne teksty.
 */
@Component
public class EventLocalizer {

    private final TranslationService translations;

    EventLocalizer(TranslationService translations) {
        this.translations = translations;
    }

    /** Pojedyncze wydarzenia / krótkie listy: tłumaczymy od razu (czekamy na model, jeśli trzeba). */
    public List<EventDto> localize(List<EventDto> events) {
        ContentLanguage language = ContentLanguage.current();
        if (language == ContentLanguage.PL || events.isEmpty()) {
            return events;
        }
        Map<String, String> found = translations.translate(texts(events), language);
        return events.stream().map(event -> apply(event, found)).toList();
    }

    public EventDto localize(EventDto event) {
        return localize(List.of(event)).getFirst();
    }

    /**
     * Wyniki wyszukiwania (do kilkuset): gotowe tłumaczenia z cache od razu, brakujące – w tle.
     * Lista nie czeka na model; kolejne pobranie (np. zmiana filtrów) ma już tłumaczenia.
     */
    public List<EventSearchResultDto> localizeResults(List<EventSearchResultDto> results) {
        ContentLanguage language = ContentLanguage.current();
        if (language == ContentLanguage.PL || results.isEmpty()) {
            return results;
        }
        List<EventDto> events = results.stream().map(EventSearchResultDto::event).toList();
        Map<String, String> found = translations.cachedOrSchedule(texts(events), language);
        return results.stream()
                .map(result -> new EventSearchResultDto(apply(result.event(), found), result.distanceKm(), result.fallback()))
                .toList();
    }

    /** Teksty do przetłumaczenia (bez tytułów i nazw własnych). */
    static List<String> texts(List<EventDto> events) {
        List<String> texts = new ArrayList<>();
        for (EventDto event : events) {
            texts.add(event.description());
            texts.add(event.sourceCategory());
            if (event.price() != null) texts.add(event.price().raw());
            if (event.accessibility() != null) texts.add(event.accessibility().raw());
            if (event.raw() != null) {
                texts.add(event.raw().dateText());
                texts.add(event.raw().timeText());
            }
        }
        return texts;
    }

    static EventDto apply(EventDto e, Map<String, String> found) {
        if (found.isEmpty()) {
            return e;
        }
        Function<String, String> tr = text -> text == null ? null : found.getOrDefault(text, text);
        PriceDto price = e.price() == null ? null
                : new PriceDto(e.price().min(), e.price().max(), e.price().currency(), e.price().isFree(), tr.apply(e.price().raw()));
        AccessibilityDto accessibility = e.accessibility() == null ? null : new AccessibilityDto(
                e.accessibility().wheelchair(), e.accessibility().elevator(), e.accessibility().accessibleToilet(),
                e.accessibility().inductionLoop(), e.accessibility().stepFree(), e.accessibility().signLanguage(),
                tr.apply(e.accessibility().raw()));
        RawDto raw = e.raw() == null ? null : new RawDto(tr.apply(e.raw().dateText()), tr.apply(e.raw().timeText()));
        return new EventDto(e.id(), e.title(), tr.apply(e.description()), e.category(), e.tags(), e.start(), e.end(),
                e.venue(), price, e.indoor(), e.audience(), e.languages(), accessibility, e.registrationRequired(),
                e.source(), e.url(), e.fetchedAt(), e.timeKnown(), e.seriesId(), raw, tr.apply(e.sourceCategory()),
                e.organizer(), e.imageUrl(), e.isOnline(), e.bookingUrl());
    }
}

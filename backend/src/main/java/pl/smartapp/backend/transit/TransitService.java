package pl.smartapp.backend.transit;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.events.EventQueryService;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.transit.PlaceResolver.PlaceInput;
import pl.smartapp.backend.transit.TransitModels.ChainResult;
import pl.smartapp.backend.transit.TransitModels.RouteResult;
import pl.smartapp.backend.transit.TransitModels.TransitPlace;
import pl.smartapp.backend.transit.TransitModels.TransitStatus;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Trasy komunikacją miejską (OTP) dla aplikacji i agenta: A -> B (adres / wydarzenie / lokalizacja),
 * arrive-by na start wydarzenia oraz planowanie łańcuchowe wielu wydarzeń. Strefa: Europe/Warsaw.
 */
@Service
public class TransitService {

    public static final int DEFAULT_BUFFER = 5;

    /**
     * Punkt łańcucha z API. Miejsce: lat+lon albo eventId (miejsce wydarzenia) albo address.
     * start/end/availableFrom = HH:mm w dniu planu; brak start przy eventId = godziny wydarzenia z bazy.
     */
    public record StopInput(String eventId, String title, String address, Double lat, Double lon,
                            LocalTime start, LocalTime end, LocalTime availableFrom) {
    }

    private final OtpClient otp;
    private final PlaceResolver places;
    private final EventQueryService events;
    private final Clock clock;

    TransitService(OtpClient otp, PlaceResolver places, EventQueryService events, Clock clock) {
        this.otp = otp;
        this.places = places;
        this.events = events;
        this.clock = clock;
    }

    public TransitStatus status() {
        return otp.status();
    }

    /**
     * Trasa A -> B. Bez godziny: arriveBy do wydarzenia = jego start minus bufor, inaczej odjazd teraz.
     *
     * @param date null = dziś (Europe/Warsaw)
     */
    public RouteResult route(PlaceInput fromInput, PlaceInput toInput, LocalDate date, LocalTime time, boolean arriveBy,
                             int count) {
        TransitPlace from = places.resolve(fromInput, "punkt startowy");
        TransitPlace to = places.resolve(toInput, "cel");
        OffsetDateTime when;
        if (time != null) {
            when = at(date != null ? date : today(), time);
        } else if (arriveBy && toInput.eventId() != null && !toInput.eventId().isBlank()) {
            when = events.getById(toInput.eventId().strip()).start().atZoneSameInstant(OtpClient.ZONE).toOffsetDateTime()
                    .minusMinutes(DEFAULT_BUFFER);
        } else {
            when = OffsetDateTime.now(clock).atZoneSameInstant(OtpClient.ZONE).toOffsetDateTime();
            arriveBy = false;
        }
        OtpClient.Outcome outcome = search(from, to, when, arriveBy, count);
        return new RouteResult(from, to, when, arriveBy, outcome.itineraries());
    }

    /**
     * Łańcuch: start -> punkty w kolejności godzin. eventIds i stops można łączyć (eventIds = godziny z bazy).
     *
     * @param departAfter najwcześniejszy wyjazd ze startu (null = bez ograniczenia; dziś - nie wcześniej niż teraz)
     */
    public ChainResult chain(PlaceInput originInput, LocalDate date, List<String> eventIds, List<StopInput> stopInputs,
                             Integer bufferMinutes, LocalTime departAfter) {
        if (date == null) {
            throw ApiException.badRequest("DATE_REQUIRED", "Podaj dzień planu (date, RRRR-MM-DD).");
        }
        int buffer = bufferMinutes == null ? DEFAULT_BUFFER : Math.max(0, Math.min(60, bufferMinutes));
        TransitPlace origin = places.resolve(originInput, "punkt startowy");
        List<ChainPlanner.Stop> stops = new ArrayList<>();
        Map<String, EventDto> loaded = new HashMap<>();
        List<String> ids = eventIds == null ? List.of() : eventIds.stream().filter(id -> id != null && !id.isBlank()).toList();
        events.getByIds(ids).forEach(e -> loaded.put(e.id(), e));
        for (String id : ids) {
            EventDto event = loaded.get(id);
            if (event == null) {
                throw ApiException.notFound("Nie ma wydarzenia " + id + ".");
            }
            stops.add(eventStop(event, date, null, null, null));
        }
        for (StopInput in : stopInputs == null ? List.<StopInput>of() : stopInputs) {
            stops.add(stop(in, date));
        }
        if (stops.isEmpty()) {
            throw ApiException.badRequest("STOPS_REQUIRED", "Plan nie ma wydarzeń, do których można dojechać.");
        }
        if (stops.size() > 12) {
            throw ApiException.badRequest("TOO_MANY_STOPS", "Najwyżej 12 punktów w jednym planie dojazdów.");
        }
        stops.sort(Comparator.comparing(ChainPlanner.Stop::start, Comparator.nullsLast(Comparator.naturalOrder())));
        OffsetDateTime notBefore = departAfter == null ? null : at(date, departAfter);
        OffsetDateTime now = OffsetDateTime.now(clock).atZoneSameInstant(OtpClient.ZONE).toOffsetDateTime();
        if (date.equals(today()) && (notBefore == null || notBefore.isBefore(now))) {
            notBefore = now;
        }
        return ChainPlanner.plan(origin, date.toString(), stops, buffer, notBefore, this::search);
    }

    // ---------------------------------------------------------------- pomocnicze

    private ChainPlanner.Stop stop(StopInput in, LocalDate date) {
        LocalTime availableFrom = in.availableFrom();
        if (in.eventId() != null && !in.eventId().isBlank() && in.lat() == null) {
            EventDto event = events.getById(in.eventId().strip());
            return eventStop(event, date, in.start(), in.end(), availableFrom == null ? null : at(date, availableFrom));
        }
        String title = in.title() == null || in.title().isBlank() ? "Punkt planu" : in.title().strip();
        TransitPlace place = places.resolve(new PlaceInput(null, in.address(), in.lat(), in.lon(), title), "„" + title + "”");
        return new ChainPlanner.Stop(blankToNull(in.eventId()), title, place,
                in.start() == null ? null : at(date, in.start()), in.end() == null ? null : at(date, in.end()),
                availableFrom == null ? null : at(date, availableFrom));
    }

    /** Wydarzenie jako punkt: godziny z planu (start/end) albo z bazy; miejsce z bazy (albo geokodowany adres). */
    private ChainPlanner.Stop eventStop(EventDto event, LocalDate date, LocalTime start, LocalTime end,
                                        OffsetDateTime availableFrom) {
        TransitPlace place = places.forEvent(event).orElseThrow(() -> ApiException.of(HttpStatus.UNPROCESSABLE_CONTENT,
                "PLACE_NOT_FOUND", "Wydarzenie „" + event.title() + "” nie ma znanej lokalizacji – nie da się wyznaczyć trasy."));
        OffsetDateTime eventStart = Boolean.FALSE.equals(event.timeKnown()) ? null
                : event.start().atZoneSameInstant(OtpClient.ZONE).toOffsetDateTime();
        OffsetDateTime eventEnd = event.end() == null ? null : event.end().atZoneSameInstant(OtpClient.ZONE).toOffsetDateTime();
        if (start != null) {
            eventStart = at(date, start);
        } else if (eventStart != null && !eventStart.toLocalDate().equals(date)) {
            eventStart = null; // wydarzenie wielodniowe bez godziny w planie - nie wiemy, na kiedy dojechać
        }
        if (end != null) {
            eventEnd = at(date, end);
        } else if (eventEnd != null && !eventEnd.toLocalDate().equals(date)) {
            eventEnd = null;
        }
        return new ChainPlanner.Stop(event.id(), event.title(), place, eventStart, eventEnd, availableFrom);
    }

    private OtpClient.Outcome search(TransitPlace from, TransitPlace to, OffsetDateTime time, boolean arriveBy, int count) {
        try {
            return otp.plan(from, to, time, arriveBy, count);
        } catch (TransitUnavailableException e) {
            throw ApiException.of(HttpStatus.SERVICE_UNAVAILABLE, "TRANSIT_UNAVAILABLE",
                    "Planer tras komunikacji jest chwilowo niedostępny. Spróbuj za chwilę.");
        }
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(OtpClient.ZONE));
    }

    static OffsetDateTime at(LocalDate date, LocalTime time) {
        return ZonedDateTime.of(date, time, OtpClient.ZONE).toOffsetDateTime();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}

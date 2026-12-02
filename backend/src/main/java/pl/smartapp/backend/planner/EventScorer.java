package pl.smartapp.backend.planner;

import pl.smartapp.backend.districts.SearchText;
import pl.smartapp.backend.events.EventCategory;
import pl.smartapp.backend.events.GeoDistance;
import pl.smartapp.backend.events.dto.EventDto;
import pl.smartapp.backend.events.dto.EventDto.AudienceDto;
import pl.smartapp.backend.planner.PlanParams.Interest;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ocena jednego wydarzenia dla planu: odrzucenie z powodem (do stats) albo kandydat z punktami, uzasadnieniem i ostrzeżeniami.
 *
 * Zasada: wydarzenie odpada TYLKO wtedy, gdy dane wprost kłócą się z wymaganiem (false w dostępności, cena ponad budżet,
 * brak godziny, brak współrzędnych do policzenia dojazdu). Brak danych (null) obniża ocenę i dodaje ostrzeżenie.
 * Uzasadnienie (why) i ostrzeżenia powstają wyłącznie z pól wydarzenia - niczego nie dopisujemy.
 */
final class EventScorer {

    /** Jak traktować pole indoor: ANY - bez znaczenia; STRICT - tylko indoor=true; NOT_FALSE - wszystko poza indoor=false. */
    enum IndoorMode { ANY, STRICT, NOT_FALSE }

    /** Powody odrzucenia - klucze w stats.rejected (kolejność = kolejność sprawdzania). */
    static final List<String> REASONS = List.of("excluded", "unknownTime", "online", "noCoordinates", "outsideWindow",
            "tooFar", "overBudget", "unknownPrice", "needsNotMet", "notIndoor");

    /** Domyślna długość wydarzenia bez "end", wg kategorii (minuty). Wynik zawsze oznaczony endEstimated=true. */
    static final Map<EventCategory, Integer> DEFAULT_DURATION = Map.ofEntries(
            Map.entry(EventCategory.FILM, 120), Map.entry(EventCategory.MUZYKA, 120),
            Map.entry(EventCategory.TEATR, 120), Map.entry(EventCategory.TANIEC, 120),
            Map.entry(EventCategory.SPOTKANIE, 90), Map.entry(EventCategory.WARSZTATY, 90),
            Map.entry(EventCategory.NAUKA, 90), Map.entry(EventCategory.LITERATURA, 90),
            Map.entry(EventCategory.SPACER, 90), Map.entry(EventCategory.SPORT, 60),
            Map.entry(EventCategory.WYSTAWA, 60), Map.entry(EventCategory.INNE, 90));
    static final int FALLBACK_DURATION = 90;

    /** Wydarzenie trwające >= 4 h (np. wystawa 10-18) to elastyczny slot: wizyta 60-75 min w dowolnej luce. */
    static final Duration FLEXIBLE_FROM = Duration.ofHours(4);
    static final int FLEXIBLE_VISIT_MIN = 60;
    static final int FLEXIBLE_VISIT_EXHIBITION_MIN = 75;
    static final int MIN_FLEXIBLE_VISIT_MIN = 30;

    // Punkty. Liczby dobrane tak, żeby dopasowanie do zainteresowań ważyło najwięcej, a odległość i braki danych korygowały.
    static final double BASE = 10;
    static final double INTEREST_CATEGORY = 6;
    static final double INTEREST_KEYWORD = 3;
    /** Słowo w tytule przy wydarzeniu, które już pasuje kategorią - mała premia: słowa typu "spotkanie" są bardzo pospolite. */
    static final double INTEREST_KEYWORD_EXTRA = 1;
    static final double NO_INTEREST_MATCH = -2;
    static final double FREE = 3;
    static final double CHEAP_MAX = 2;
    static final double UNKNOWN_PRICE = -1;
    static final double PER_KM = -0.5;
    static final double PER_KM_SLOW = -0.8;
    static final double NEED_CONFIRMED = 2;
    static final double NEED_UNKNOWN = -1;
    /** Grupa, o którą prosi osoba (audience), wymieniona w źródle - ma wyraźnie wygrywać z wydarzeniami "dla każdego". */
    static final double AUDIENCE_MATCH = 5;
    /** Język, który osoba rozumie, waży więcej niż słowo z tytułu (INTEREST_KEYWORD) - bez niego udział nie ma sensu. */
    static final double LANGUAGE_MATCH = 6;
    static final double LANGUAGE_MISMATCH = -3;
    /** Język nieznany przy podanym lang - jak inne braki danych (cena, dostępność): lekko w dół, bez wykluczenia. */
    static final double LANGUAGE_UNKNOWN = -1;
    /**
     * Wydarzenie wg źródła skierowane do dzieci/młodzieży/rodzin (childrenOnly), a plan nie jest dla rodziny - kara,
     * ale bez wykluczenia. Samo "odpowiednie także dla dzieci" (szeroka etykieta portalu) kary nie dostaje.
     */
    static final double CHILDREN_ONLY = -6;
    /**
     * Wydarzenie wg źródła tylko dla osób g/Głuchych (np. oprowadzanie w PJM), a osoba nie zgłosiła potrzeby PJM
     * ani pętli indukcyjnej - kara jak przy CHILDREN_ONLY, bez wykluczenia.
     */
    static final double DEAF_ONLY = -6;
    /** Odwrotność CHILDREN_ONLY: plan z dziećmi, a wydarzenie wg źródła tylko dla dorosłych/seniorów - kara, bez wykluczenia. */
    static final double ADULTS_ONLY = -6;
    /**
     * Plan dla seniorów (audience seniorzy), a wydarzenie wg danych pasuje do innej grupy: minimalny wiek 16-49 lat
     * ("18+", bez grupy seniorzy), zaczyna się po 21:00 albo kończy po 23:00, albo to impreza taneczna od 19:00.
     * Kara (jedna, niezależnie od liczby powodów), bez wykluczenia - gdy nie ma nic innego, takie wydarzenie zostaje.
     */
    static final double SENIOR_MISMATCH = -6;
    static final int SENIOR_AGE_MIN_FROM = 16;
    static final int SENIOR_AGE_MIN_TO = 50;
    static final LocalTime LATE_START = LocalTime.of(21, 0);
    static final LocalTime LATE_END = LocalTime.of(23, 0);
    static final LocalTime CLUB_FROM = LocalTime.of(19, 0);
    static final double RAIN_INDOOR = 3;
    static final double RAIN_UNKNOWN = -1;
    static final double RAIN_OUTDOOR = -5;
    static final double END_ESTIMATED = -0.5;
    static final double FLEXIBLE = -1;
    static final double MIN_SCORE = 1;

    sealed interface Evaluation permits Rejected, Candidate {
    }

    record Rejected(EventDto event, String reason) implements Evaluation {
    }

    /**
     * Wydarzenie, które może trafić do planu.
     *
     * @param availableFrom/availableTo  kiedy można w nim być (dla zwykłego = start..koniec; dla elastycznego = część okna)
     * @param durationMin                długość pobytu (dla zwykłego = całe wydarzenie)
     * @param cost                       ile liczymy do budżetu: 0 dla darmowego, price.min; null = nieznana
     * @param seriesKey                  seriesId albo id - w planie najwyżej jedno wystąpienie serii
     * @param matched                    pasuje do czegoś, o co osoba prosiła (zainteresowania, audience, język, dzieci
     *                                   przy family) - albo osoba o nic nie prosiła; DayPlanner daje wtedy pełną premię
     * @param keyMatch                   trafia w wyraźną preferencję osoby: język z lang albo grupę z audience -
     *                                   DayPlanner woli plan, który ma choć jedno takie wydarzenie
     * @param opening                    godziny otwarcia wystawy w dniu planu (openingHours) albo null - zwykłe wydarzenie
     * @param mismatch                   wg źródła skierowane do innej grupy (dzieci w planie dorosłego, dorośli w planie
     *                                   z dziećmi, g/Głusi bez potrzeby PJM, 18+/noc/klub w planie seniora) - DayPlanner
     *                                   bierze je tylko wtedy, gdy bez nich plan byłby pusty
     */
    record Candidate(
            EventDto event,
            double score,
            ZonedDateTime availableFrom,
            ZonedDateTime availableTo,
            int durationMin,
            boolean flexible,
            boolean endEstimated,
            double lat,
            double lng,
            Double distanceKm,
            BigDecimal cost,
            String seriesKey,
            boolean matched,
            boolean keyMatch,
            boolean mismatch,
            List<String> why,
            List<String> warnings,
            Set<String> titleWords,
            OpeningWindow opening
    ) implements Evaluation {

        String id() {
            return event.id();
        }

        /** To samo wydarzenie z punktu widzenia planu: ten sam id, ta sama seria albo ten sam tytuł (SameEvent). */
        boolean sameAs(Candidate other) {
            return id().equals(other.id()) || seriesKey.equals(other.seriesKey)
                    || SameEvent.similarTitles(titleWords, other.titleWords);
        }
    }

    private final PlanParams params;
    private final IndoorMode indoorMode;
    private final boolean rainLikely;

    EventScorer(PlanParams params, IndoorMode indoorMode, boolean rainLikely) {
        this.params = params;
        this.indoorMode = indoorMode;
        this.rainLikely = rainLikely;
    }

    Evaluation evaluate(EventDto event) {
        if (params.excludedIds().contains(event.id())) {
            return new Rejected(event, "excluded");
        }
        // Godzina 00:00 przy timeKnown=false jest sztuczna - nigdy do harmonogramu. Wyjątek: wystawa z godzinami
        // otwarcia ze źródła (openingHours) - wizyta o elastycznej porze w tych godzinach.
        boolean dateOnly = Boolean.FALSE.equals(event.timeKnown());
        if (dateOnly && OpeningWindow.hours(event) == null) {
            return new Rejected(event, "unknownTime");
        }
        if (Boolean.TRUE.equals(event.isOnline())) {
            return new Rejected(event, "online");
        }
        if (event.venue() == null || event.venue().lat() == null || event.venue().lng() == null) {
            return new Rejected(event, "noCoordinates"); // nie policzymy dojazdu
        }
        double lat = event.venue().lat();
        double lng = event.venue().lng();

        // ---- czas ----
        OpeningWindow opening = null;
        if (dateOnly) {
            opening = OpeningWindow.find(event, params);
            if (opening == null) {
                return new Rejected(event, "outsideWindow"); // nieczynne w dniu planu albo w godzinach okna
            }
        }
        ZonedDateTime start = opening != null ? opening.open() : event.start().atZoneSameInstant(params.zone());
        // Koniec nie po starcie (błąd w źródle) traktujemy jak brak końca - nie układamy slotów o ujemnej długości.
        boolean endEstimated = opening == null && (event.end() == null || !event.end().isAfter(event.start()));
        ZonedDateTime end = opening != null ? opening.close()
                : endEstimated ? start.plusMinutes(defaultDuration(event)) : event.end().atZoneSameInstant(params.zone());
        boolean flexible = opening != null || (!endEstimated && (Duration.between(start, end).compareTo(FLEXIBLE_FROM) >= 0
                || (!start.isAfter(params.from()) && !end.isBefore(params.to()))));
        ZonedDateTime availableFrom = start;
        ZonedDateTime availableTo = end;
        int duration = (int) Duration.between(start, end).toMinutes();
        if (flexible) {
            availableFrom = max(start, params.from());
            availableTo = min(end, params.to());
            int available = (int) Duration.between(availableFrom, availableTo).toMinutes();
            int visit = isCategory(event, EventCategory.WYSTAWA) ? FLEXIBLE_VISIT_EXHIBITION_MIN : FLEXIBLE_VISIT_MIN;
            duration = Math.min(visit, available);
            if (duration < MIN_FLEXIBLE_VISIT_MIN) {
                return new Rejected(event, "outsideWindow");
            }
        } else if (start.isBefore(params.from()) || end.isAfter(params.to())) {
            return new Rejected(event, "outsideWindow");
        }

        // ---- odległość ----
        Double distanceKm = null;
        if (params.start() != null) {
            distanceKm = GeoDistance.km(params.start().lat(), params.start().lng(), lat, lng);
            if (params.maxDistanceKm() != null && distanceKm > params.maxDistanceKm()) {
                return new Rejected(event, "tooFar");
            }
        }

        // ---- cena ----
        boolean free = event.price() != null && Boolean.TRUE.equals(event.price().isFree());
        BigDecimal min = event.price() == null ? null : event.price().min();
        BigDecimal cost = free ? BigDecimal.ZERO : min;
        BigDecimal budget = params.budget();
        if (budget != null && !free) {
            boolean knownPaid = (event.price() != null && Boolean.FALSE.equals(event.price().isFree()))
                    || (min != null && min.signum() > 0);
            if (budget.signum() == 0) {
                // budżet 0 = tylko potwierdzone darmowe (isFree == true)
                return new Rejected(event, knownPaid ? "overBudget" : "unknownPrice");
            }
            if (min == null) {
                return new Rejected(event, "unknownPrice");
            }
            if (min.compareTo(budget) > 0) {
                return new Rejected(event, "overBudget");
            }
        }

        // ---- potrzeby: false = wykluczenie ----
        for (Need need : params.needs()) {
            if (need.hasAccessibilityField() && Boolean.FALSE.equals(needValue(need, event))) {
                return new Rejected(event, "needsNotMet");
            }
        }
        if (params.needs().contains(Need.FAMILY) && notForChildren(event.audience())) {
            return new Rejected(event, "needsNotMet");
        }

        // ---- pod dachem ----
        if (indoorMode == IndoorMode.STRICT && !Boolean.TRUE.equals(event.indoor())) {
            return new Rejected(event, "notIndoor");
        }
        if (indoorMode == IndoorMode.NOT_FALSE && Boolean.FALSE.equals(event.indoor())) {
            return new Rejected(event, "notIndoor");
        }

        // ---- punkty, uzasadnienie, ostrzeżenia ----
        double score = BASE;
        List<String> why = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        double interestScore = interests(event, why);
        score += interestScore;
        boolean audienceMatch = !params.audienceGroups().isEmpty() && matchesAudience(event.audience());
        boolean languageMatch = languageMatch(event).isPresent();
        boolean matched = !params.hasPreferences() || interestScore > 0 || audienceMatch || languageMatch
                || (params.needs().contains(Need.FAMILY) && forChildren(event.audience()));

        if (free) {
            score += FREE;
            why.add("bezpłatne");
        } else if (cost != null) {
            if (budget != null && budget.signum() > 0) {
                score += CHEAP_MAX * Math.max(0, 1 - cost.doubleValue() / budget.doubleValue());
            }
            why.add(PlanTexts.price(event.price()));
        } else {
            score += UNKNOWN_PRICE;
            warnings.add("cena: brak danych w źródle – sprawdź na stronie wydarzenia");
        }

        if (distanceKm != null) {
            score += (params.slowWalking() ? PER_KM_SLOW : PER_KM) * distanceKm;
            why.add(PlanTexts.km(distanceKm) + " km od startu (w linii prostej)");
        }

        for (Need need : params.needs()) {
            if (!need.hasAccessibilityField()) {
                continue;
            }
            Boolean value = needValue(need, event);
            if (Boolean.TRUE.equals(value)) {
                score += NEED_CONFIRMED;
                why.add(need.label() + ": tak (wg źródła)");
            } else {
                score += NEED_UNKNOWN;
                warnings.add(need.label() + ": brak danych w źródle, warto zadzwonić do organizatora");
            }
        }
        if (params.needs().contains(Need.FAMILY)) {
            if (forChildren(event.audience())) {
                score += NEED_CONFIRMED;
                why.add("dla dzieci/rodzin (wg źródła)");
            } else {
                score += NEED_UNKNOWN;
                warnings.add("czy dla dzieci: brak danych w źródle");
            }
        }

        if (audienceMatch) {
            score += AUDIENCE_MATCH;
            boolean alreadySaid = params.needs().contains(Need.FAMILY) && forChildren(event.audience());
            if (!alreadySaid) {
                why.add("dla: " + String.join(", ", params.audienceGroups()));
            }
        }

        boolean mismatch = false;
        if (childrenOnly(event) && !planForYoung()) {
            score += CHILDREN_ONLY;
            warnings.add(WARN_CHILDREN_ONLY);
            mismatch = true;
        }
        if (params.audienceGroups().contains("seniorzy")) {
            List<String> seniorReasons = seniorMismatch(event, start, end, flexible);
            if (!seniorReasons.isEmpty()) {
                score += SENIOR_MISMATCH;
                warnings.addAll(seniorReasons);
                mismatch = true;
            }
        }
        if (adultsOnly(event) && planForYoung()) {
            score += ADULTS_ONLY;
            warnings.add(WARN_ADULTS_ONLY);
            mismatch = true;
        }
        if (deafOnly(event) && !planForDeaf()) {
            score += DEAF_ONLY;
            warnings.add(WARN_DEAF_ONLY);
            mismatch = true;
        }

        if (!params.lang().isEmpty()) {
            List<String> languages = event.languages() == null ? List.of() : event.languages();
            Optional<String> match = languageMatch(event);
            if (match.isPresent()) {
                score += LANGUAGE_MATCH;
                why.add("język: " + PlanTexts.language(match.get()));
            } else if (languages.isEmpty()) {
                score += LANGUAGE_UNKNOWN;
                warnings.add("język wydarzenia: brak danych w źródle");
            } else {
                score += LANGUAGE_MISMATCH;
                warnings.add("język wydarzenia: " + String.join(", ", languages.stream().map(PlanTexts::language).toList()));
            }
        }

        if (rainLikely || indoorMode != IndoorMode.ANY) {
            if (Boolean.TRUE.equals(event.indoor())) {
                score += RAIN_INDOOR;
                why.add("pod dachem (wg źródła)");
            } else if (event.indoor() == null) {
                score += RAIN_UNKNOWN;
                warnings.add("brak danych, czy pod dachem");
            } else {
                score += RAIN_OUTDOOR;
                warnings.add("na zewnątrz (wg źródła), a prognoza zapowiada opady");
            }
        }

        if (Boolean.TRUE.equals(event.registrationRequired())) {
            warnings.add(event.bookingUrl() != null ? "wymagane zapisy – link w bookingUrl"
                    : "wymagane zapisy – szczegóły na stronie wydarzenia");
        }
        if (endEstimated) {
            score += END_ESTIMATED;
            warnings.add("źródło nie podaje godziny zakończenia – przyjęto ok. " + duration + " min (szacunek)");
        }
        if (opening != null) {
            score += FLEXIBLE;
            warnings.add("godziny otwarcia wg źródła: " + opening.hoursText() + "; czas wizyty przyjęto ok. "
                    + duration + " min (szacunek)");
            if (!opening.daysKnown()) {
                warnings.add(WARN_OPENING_DAYS_UNKNOWN);
            }
        } else if (flexible) {
            score += FLEXIBLE;
            warnings.add("trwa " + PlanTexts.hour(start) + "–" + PlanTexts.hour(end)
                    + (start.toLocalDate().equals(end.toLocalDate()) ? "" : " (kilka dni)")
                    + "; czas wizyty przyjęto ok. " + duration + " min (szacunek)");
        }

        String seriesKey = event.seriesId() == null || event.seriesId().isBlank() ? "id:" + event.id() : "series:" + event.seriesId();
        return new Candidate(event, Math.max(MIN_SCORE, score), availableFrom, availableTo, duration, flexible,
                endEstimated, lat, lng, distanceKm, cost, seriesKey, matched && !mismatch, audienceMatch || languageMatch, mismatch,
                List.copyOf(why), List.copyOf(warnings), SameEvent.titleWords(event.title()), opening);
    }

    // ---------------------------------------------------------------- pomocnicze

    private double interests(EventDto event, List<String> why) {
        if (params.interests().isEmpty()) {
            return 0;
        }
        String category = event.category();
        Optional<Interest> byCategory = params.interests().stream()
                .filter(i -> i.category() != null && i.category().value().equals(category))
                .findFirst();
        if (byCategory.isPresent()) {
            why.add("pasuje do: " + byCategory.get().label());
            return INTEREST_CATEGORY + (keywordMatch(event).isPresent() ? INTEREST_KEYWORD_EXTRA : 0);
        }
        Optional<Interest> byKeyword = keywordMatch(event);
        if (byKeyword.isPresent()) {
            why.add("pasuje do: " + byKeyword.get().label());
            return INTEREST_KEYWORD;
        }
        // Wydarzenie w preferowanym języku trafia w to, o co osoba prosiła - nie karzemy go jak "nie na temat".
        return languageMatch(event).isPresent() ? 0 : NO_INTEREST_MATCH;
    }

    /** Pierwszy język wydarzenia, który jest w lang (pusty, gdy lang nie podano albo źródło nie podaje języka). */
    private Optional<String> languageMatch(EventDto event) {
        List<String> languages = event.languages() == null ? List.of() : event.languages();
        return languages.stream().filter(params.lang()::contains).findFirst();
    }

    /** Słowo z zainteresowań w tytule albo tagach (prosty rdzeń: "ceramika" łapie "ceramiki"). */
    private Optional<Interest> keywordMatch(EventDto event) {
        String haystack = " " + SearchText.normalize(event.title() + " " + String.join(" ", event.tags() == null ? List.of() : event.tags())) + " ";
        return params.interests().stream()
                .filter(i -> !i.keyword().isEmpty())
                .filter(i -> haystack.contains(" " + stem(i.keyword())))
                .findFirst();
    }

    static String stem(String keyword) {
        return keyword.length() >= 6 ? keyword.substring(0, keyword.length() - 2) : keyword;
    }

    private boolean matchesAudience(AudienceDto audience) {
        if (audience == null) {
            return false;
        }
        List<String> groups = audience.groups() == null ? List.of() : audience.groups();
        if (groups.stream().anyMatch(params.audienceGroups()::contains)) {
            return true;
        }
        return (params.audienceGroups().contains("rodziny") && Boolean.TRUE.equals(audience.familyFriendly()))
                || (params.audienceGroups().contains("seniorzy") && Boolean.TRUE.equals(audience.seniorFriendly()));
    }

    private static final List<String> YOUNG_GROUPS = List.of("dzieci", "mlodziez", "rodziny");
    static final String WARN_CHILDREN_ONLY = "wg źródła dla dzieci/młodzieży – mniej pasuje do planu bez dzieci";
    static final String WARN_DEAF_ONLY = "wg źródła dla osób g/Głuchych (PJM) – mniej pasuje, gdy nie zgłoszono potrzeby PJM";
    private static final Pattern AGE_RANGE_TAG = Pattern.compile("wiek:(\\d+)-(\\d+)");
    private static final Pattern YOUNG_SOURCE_CATEGORY = Pattern.compile("dla (dzieci|mlodziezy)");

    /**
     * Wydarzenie wg źródła SKIEROWANE do dzieci, młodzieży lub rodzin (a nie tylko "można przyjść z dziećmi").
     *
     * Warunek konieczny: audience.groups niepuste i wyłącznie z {dzieci, mlodziez, rodziny} (bez dorosłych, seniorów, g/Głuchych).
     * To nie wystarcza: Trojmiasto.pl daje ikonę "dla dzieci" także wystawom muzealnym, treningom "dla każdego"
     * czy warsztatom "w każdym wieku" (docs/DATA_QUALITY.md) - samo "dzieci" bez innych śladów znaczy tylko
     * "odpowiednie dla dzieci". Dlatego potrzebny jest jeszcze co najmniej jeden ślad, że to wydarzenie DLA młodych:
     *  - grupa mlodziez albo rodziny (szeroka ikona daje wyłącznie "dzieci"; "rodziny" bez dorosłych = wydarzenie familijne),
     *  - tag pochodzenia audience:dzieci|mlodziez|rodziny:text (fraza "dla dzieci" w tytule/opisie),
     *  - tag wiek:X-Y z górną granicą < 18 (zakres wieku kończy się przed dorosłością),
     *  - audience.ageMin podany przez źródło (np. "od 4 lat") przy grupach tylko dla młodych,
     *  - kategoria źródła wprost dla dzieci/młodzieży (np. WBP "Wydarzenia dla dzieci").
     */
    static boolean childrenOnly(EventDto event) {
        AudienceDto audience = event.audience();
        if (audience == null || audience.groups() == null || audience.groups().isEmpty()
                || !YOUNG_GROUPS.containsAll(audience.groups())) {
            return false;
        }
        List<String> groups = audience.groups();
        if (groups.contains("mlodziez") || groups.contains("rodziny") || audience.ageMin() != null) {
            return true;
        }
        List<String> tags = event.tags() == null ? List.of() : event.tags();
        for (String tag : tags) {
            if (YOUNG_GROUPS.stream().anyMatch(g -> tag.equals("audience:" + g + ":text"))) {
                return true;
            }
            Matcher range = AGE_RANGE_TAG.matcher(tag);
            if (range.matches() && Integer.parseInt(range.group(2)) < ADULT_AGE) {
                return true;
            }
        }
        return event.sourceCategory() != null
                && YOUNG_SOURCE_CATEGORY.matcher(SearchText.normalize(event.sourceCategory())).find();
    }

    static final int ADULT_AGE = 18;
    static final String WARN_OPENING_DAYS_UNKNOWN = "godziny wg źródła – sprawdź, czy tego dnia otwarte";
    static final String WARN_ADULTS_ONLY = "wg źródła dla dorosłych – mniej pasuje do planu z dziećmi";

    /**
     * Wg źródła tylko dla dorosłych lub seniorów: audience.groups niepuste i bez dzieci, młodzieży i rodzin
     * (np. "Warsztaty dla dorosłych", oprowadzanie kuratorskie z grupą dorosli). g/Głusi nie są tu grupą wiekową.
     */
    static boolean adultsOnly(EventDto event) {
        AudienceDto audience = event.audience();
        if (audience == null || audience.groups() == null) {
            return false;
        }
        List<String> ageGroups = audience.groups().stream().filter(g -> !"gluchi".equals(g)).toList();
        return !ageGroups.isEmpty() && ageGroups.stream().noneMatch(YOUNG_GROUPS::contains)
                && !Boolean.TRUE.equals(audience.familyFriendly());
    }

    /**
     * Wydarzenie wg źródła tylko dla osób g/Głuchych: audience.groups = [gluchi] (bez innych grup). Scrapery dają
     * "gluchi" przy "w Polskim Języku Migowym" i "tłumaczenie na PJM"; gdy źródło wymienia też innych odbiorców
     * (np. dorosli), to wydarzenie dostępne, a nie skierowane wyłącznie do g/Głuchych - bez kary.
     */
    static boolean deafOnly(EventDto event) {
        AudienceDto audience = event.audience();
        return audience != null && audience.groups() != null && !audience.groups().isEmpty()
                && audience.groups().stream().allMatch("gluchi"::equals);
    }

    static final String WARN_SENIOR_AGE = "wg źródła od %d lat – mniej pasuje do planu dla seniorów";
    static final String WARN_SENIOR_LATE = "późnym wieczorem (wg godzin ze źródła) – mniej pasuje do planu dla seniorów";
    static final String WARN_SENIOR_CLUB = "wieczorna impreza taneczna (wg źródła) – mniej pasuje do planu dla seniorów";

    /**
     * Powody, dla których wydarzenie wg danych nie pasuje do planu seniora (pusta lista = pasuje). Tylko pola z bazy:
     * audience.ageMin i grupy, godziny (end także szacowany wg kategorii), kategoria. Wydarzenia dla młodzieży
     * łapie CHILDREN_ONLY, a wydarzenia z grupą seniorzy nigdy nie są "niepasujące".
     *
     * @param start/end godziny wydarzenia w strefie planu (end szacowany, gdy źródło go nie podaje)
     * @param flexible  wydarzenie trwające wiele godzin/dni (wizyta w dowolnej luce) - liczy się tylko późne otwarcie,
     *                  bo koniec kilkudniowego wydarzenia nie mówi nic o wieczorze
     */
    static List<String> seniorMismatch(EventDto event, ZonedDateTime start, ZonedDateTime end, boolean flexible) {
        AudienceDto audience = event.audience();
        if (audience != null && (Boolean.TRUE.equals(audience.seniorFriendly())
                || (audience.groups() != null && audience.groups().contains("seniorzy")))) {
            return List.of();
        }
        List<String> reasons = new ArrayList<>();
        Integer ageMin = audience == null ? null : audience.ageMin();
        if (ageMin != null && ageMin >= SENIOR_AGE_MIN_FROM && ageMin < SENIOR_AGE_MIN_TO) {
            reasons.add(WARN_SENIOR_AGE.formatted(ageMin));
        }
        boolean lateStart = !start.toLocalTime().isBefore(LATE_START);
        boolean lateEnd = !flexible
                && (end.toLocalDate().isAfter(start.toLocalDate()) || end.toLocalTime().isAfter(LATE_END));
        if (isCategory(event, EventCategory.TANIEC) && !start.toLocalTime().isBefore(CLUB_FROM)) {
            reasons.add(WARN_SENIOR_CLUB);
        } else if (lateStart || lateEnd) {
            reasons.add(WARN_SENIOR_LATE);
        }
        return reasons;
    }

    /** Osoba zgłosiła PJM, pętlę indukcyjną albo audience gluchi - wydarzenia dla g/Głuchych bez kary. */
    private boolean planForDeaf() {
        return params.needs().contains(Need.SIGN_LANGUAGE) || params.needs().contains(Need.INDUCTION_LOOP)
                || params.audienceGroups().contains("gluchi");
    }

    /**
     * Wartość potrzeby w danych wydarzenia. PJM: accessibility.signLanguage, a gdy źródło go nie podaje -
     * grupa "gluchi" (tak samo jak eventMapping etykiety need.sign_language). Jawne false zostaje false.
     */
    static Boolean needValue(Need need, EventDto event) {
        Boolean value = need.valueIn(event.accessibility());
        if (need == Need.SIGN_LANGUAGE && value == null && event.audience() != null && event.audience().groups() != null
                && event.audience().groups().contains("gluchi")) {
            return true;
        }
        return value;
    }

    /** Plan dla rodziny/dzieci/młodzieży: potrzeba family lub stroller albo audience dzieci/rodziny/mlodziez. */
    private boolean planForYoung() {
        return params.needs().contains(Need.FAMILY) || params.needs().contains(Need.STROLLER)
                || params.audienceGroups().stream().anyMatch(YOUNG_GROUPS::contains);
    }

    /** Potwierdzone w źródle: grupa dzieci/rodziny albo familyFriendly = true. */
    static boolean forChildren(AudienceDto audience) {
        if (audience == null) {
            return false;
        }
        List<String> groups = audience.groups() == null ? List.of() : audience.groups();
        return groups.contains("dzieci") || groups.contains("rodziny") || Boolean.TRUE.equals(audience.familyFriendly());
    }

    /** Potwierdzone, że NIE dla małych dzieci: familyFriendly = false albo wiek minimalny >= 13. */
    static boolean notForChildren(AudienceDto audience) {
        if (audience == null) {
            return false;
        }
        return Boolean.FALSE.equals(audience.familyFriendly()) || (audience.ageMin() != null && audience.ageMin() >= 13);
    }

    static int defaultDuration(EventDto event) {
        return EventCategory.find(event.category()).map(DEFAULT_DURATION::get).orElse(FALLBACK_DURATION);
    }

    private static boolean isCategory(EventDto event, EventCategory category) {
        return category.value().equals(event.category());
    }

    private static ZonedDateTime max(ZonedDateTime a, ZonedDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static ZonedDateTime min(ZonedDateTime a, ZonedDateTime b) {
        return a.isBefore(b) ? a : b;
    }
}

package pl.smartapp.backend.agent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Słownik tekstów agenta: komplet tłumaczeń, zgodne parametry, rozpoznawanie polskich zdań plannera. */
class AgentTextTest {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\d+)}");
    private static final Pattern CYRILLIC = Pattern.compile("\\p{IsCyrillic}");

    @ParameterizedTest
    @EnumSource(AgentText.class)
    void everyKeyHasAllThreeLanguagesWithTheSamePlaceholders(AgentText key) {
        for (ReplyLang lang : ReplyLang.values()) {
            assertThat(key.get(lang)).as(key + " " + lang).isNotBlank();
            assertThat(placeholders(key.get(lang))).as(key + " " + lang).isEqualTo(placeholders(key.pl()));
        }
        // Rozpoznawanie polskiego zdania (matchPl) zakłada {0}, {1}... po kolei.
        List<Integer> order = new ArrayList<>();
        Matcher m = PLACEHOLDER.matcher(key.pl());
        while (m.find()) {
            order.add(Integer.parseInt(m.group(1)));
        }
        assertThat(order).as(key.name()).isSorted().doesNotHaveDuplicates();
    }

    @ParameterizedTest
    @EnumSource(AgentText.class)
    void ukrainianTextsAreInCyrillicUnlessTheyAreOnlySymbolsOrNames(AgentText key) {
        String uk = key.get(ReplyLang.UK);
        boolean onlySymbols = uk.replaceAll("\\{\\d+}", "").replaceAll("[\\p{Punct}\\s–„”“«»]", "").isEmpty();
        if (!onlySymbols && !uk.equals(key.get(ReplyLang.EN))) {
            assertThat(CYRILLIC.matcher(uk).find()).as(key + ": " + uk).isTrue();
        }
    }

    @Test
    void calendarHasSevenDaysAndTwelveMonthsInEveryLanguage() {
        for (ReplyLang lang : ReplyLang.values()) {
            for (int day = 1; day <= 7; day++) {
                assertThat(AgentText.weekday(lang, day, false)).isNotBlank();
                assertThat(AgentText.weekday(lang, day, true)).isNotBlank();
            }
            for (int month = 1; month <= 12; month++) {
                assertThat(AgentText.month(lang, month)).isNotBlank();
            }
        }
        assertThat(AgentText.weekday(ReplyLang.UK, 3, true)).isEqualTo("середу");
    }

    @Test
    void pluralsFollowPolishAndUkrainianRules() {
        assertThat(AgentText.minutes(ReplyLang.UK, 1)).isEqualTo("1 хвилина");
        assertThat(AgentText.minutes(ReplyLang.UK, 3)).isEqualTo("3 хвилини");
        assertThat(AgentText.minutes(ReplyLang.UK, 12)).isEqualTo("12 хвилин");
        assertThat(AgentText.minutes(ReplyLang.UK, 21)).isEqualTo("21 хвилина");
        assertThat(AgentText.events(ReplyLang.PL, 22)).isEqualTo("22 wydarzenia");
        assertThat(AgentText.events(ReplyLang.PL, 21)).isEqualTo("21 wydarzeń");
        assertThat(AgentText.events(ReplyLang.EN, 1)).isEqualTo("1 event");
        assertThat(AgentText.events(ReplyLang.EN, 2)).isEqualTo("2 events");
    }

    /** Polskie zdania plannera (EventScorer, DayPlanner) skopiowane dosłownie - jeśli ktoś je zmieni, ten test to pokaże. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "cena: brak danych w źródle – sprawdź na stronie wydarzenia|price: no data in the source – check the event page",
            "dostęp dla wózków: brak danych w źródle, warto zadzwonić do organizatora|wheelchair access: no data in the source, worth calling the organiser",
            "język wydarzenia: brak danych w źródle|event language: no data in the source",
            "język wydarzenia: polski, angielski|event language: Polish, English",
            "brak danych, czy pod dachem|no data on whether it is indoors",
            "źródło nie podaje godziny zakończenia – przyjęto ok. 90 min (szacunek)|the source gives no end time – assumed about 90 min (estimate)",
            "trwa 10:00–18:00 (kilka dni); czas wizyty przyjęto ok. 60 min (szacunek)|runs 10:00–18:00 (several days); visit time assumed about 60 min (estimate)",
            "trwa 10:00–18:00; czas wizyty przyjęto ok. 60 min (szacunek)|runs 10:00–18:00; visit time assumed about 60 min (estimate)",
            "wymagane zapisy – link w bookingUrl|registration required – link in bookingUrl",
            "wg źródła dla dzieci/młodzieży – mniej pasuje do planu bez dzieci|for children/teenagers according to the source – less suitable for a plan without children",
            "wg źródła dla osób g/Głuchych (PJM) – mniej pasuje, gdy nie zgłoszono potrzeby PJM|for Deaf people according to the source (Polish Sign Language) – less suitable when sign language was not requested",
            "wg źródła od 18 lat – mniej pasuje do planu dla seniorów|18+ according to the source – less suitable for a plan for seniors",
            "późnym wieczorem (wg godzin ze źródła) – mniej pasuje do planu dla seniorów|late in the evening (by the times given in the source) – less suitable for a plan for seniors",
            "wieczorna impreza taneczna (wg źródła) – mniej pasuje do planu dla seniorów|evening dance party (according to the source) – less suitable for a plan for seniors",
            "wg źródła dla dorosłych – mniej pasuje do planu z dziećmi|for adults according to the source – less suitable for a plan with children",
            "godziny otwarcia wg źródła: 10:00–17:00; czas wizyty przyjęto ok. 75 min (szacunek)|opening hours according to the source: 10:00–17:00; visit time assumed about 75 min (estimate)",
            "godziny wg źródła – sprawdź, czy tego dnia otwarte|hours according to the source – check whether it is open that day",
            "tłumaczenie PJM: brak danych w źródle, warto zadzwonić do organizatora|Polish Sign Language interpreting: no data in the source, worth calling the organiser"})
    void plannerWarningsAreTranslated(String pl, String en) {
        List<AgentText> warnings = java.util.Arrays.stream(AgentText.values()).filter(k -> k.name().startsWith("WARN_")).toList();
        assertThat(AgentText.translate(pl, ReplyLang.EN, warnings)).isEqualTo(en);
        assertThat(AgentText.translate(pl, ReplyLang.PL, warnings)).isEqualTo(pl);
        assertThat(CYRILLIC.matcher(AgentText.translate(pl, ReplyLang.UK, warnings)).find()).isTrue();
    }

    @Test
    void unknownSentenceStaysUnchangedInsteadOfBeingGuessed() {
        List<AgentText> warnings = java.util.Arrays.stream(AgentText.values()).filter(k -> k.name().startsWith("WARN_")).toList();
        assertThat(AgentText.translate("Coś zupełnie nowego.", ReplyLang.UK, warnings))
                .isEqualTo("Coś zupełnie nowego.");
    }

    @Test
    void categoriesAndCommands() {
        assertThat(AgentText.category("muzyka", ReplyLang.UK)).isEqualTo("музика");
        assertThat(AgentText.category("muzyka", ReplyLang.PL)).isEqualTo("muzyka");
        assertThat(AgentText.category("nieznana", ReplyLang.EN)).isEqualTo("nieznana");
        assertThat(AgentText.command("bez wieczoru", ReplyLang.EN)).isEqualTo("no evening");
        assertThat(AgentText.command("za darmo", ReplyLang.UK)).isEqualTo("безкоштовно");
    }

    private static Set<String> placeholders(String text) {
        Set<String> result = new TreeSet<>();
        Matcher m = PLACEHOLDER.matcher(text);
        while (m.find()) {
            result.add(m.group());
        }
        return result;
    }
}

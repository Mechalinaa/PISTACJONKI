package pl.smartapp.backend.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * WSZYSTKIE nasze teksty w odpowiedziach agenta głosowego, w trzech językach (pl / en / uk). Jeden mechanizm:
 * klucz -> {pl, en, uk}, parametry jako {0}, {1}... (bez MessageFormat - apostrofy i nawiasy klamrowe nie są tu specjalne).
 *
 * Tłumaczymy WYŁĄCZNIE nasze szablony (etykiety, zdania-ramki, "brak danych", dni tygodnia, pogoda).
 * Tytuły, opisy, nazwy miejsc i dzielnic ze źródeł wstawiamy jako parametry - zawsze w oryginale.
 * Żadnego zewnętrznego tłumacza ani modelu językowego: tylko te słowniki.
 *
 * Polskie wersje są co do znaku takie, jak były przed dodaniem replyLang (testy agenta to pilnują).
 * Część kluczy (np. WARN_*, BREAK_*, ERR_*) ma polski tekst IDENTYCZNY z tekstem plannera / parsera - po nim
 * rozpoznajemy gotowe polskie zdanie ({@link #translate}) i podmieniamy je na wersję w języku rozmówcy.
 */
enum AgentText {

    // ---------------------------------------------------------------- ogólne
    NO_DATA("brak danych", "no data", "немає даних"),
    YES("tak", "yes", "так"),
    NO("nie", "no", "ні"),
    QUOTED("„{0}”", "“{0}”", "«{0}»"),

    // ---------------------------------------------------------------- daty (dni tygodnia i miesiące: WEEKDAYS/MONTHS niżej)
    DAY_AND_DATE("{0} {1}", "{0}, {1}", "{0}, {1}"),
    /** {0} = dzień miesiąca, {1} = miesiąc (w PL/UK w dopełniaczu). */
    DATE("{0} {1}", "{1} {0}", "{0} {1}"),
    DATE_WITH_YEAR("{0} {1}", "{0}, {1}", "{0} {1} року"),
    WHEN_PERIOD("w okresie od {0} do {1} (źródło nie podaje, w które dni)",
            "between {0} and {1} (the source does not say on which days)",
            "у період з {0} по {1} (джерело не вказує, у які дні)"),
    WHEN_TIME_UNKNOWN(", godzina: brak danych", ", time: no data", ", година: немає даних"),
    WHEN_SOURCE_SAYS(" (źródło podaje: {0})", " (the source says: {0})", " (джерело вказує: {0})"),

    // ---------------------------------------------------------------- cena
    PRICE_NONE("brak danych o cenie", "no price data", "немає даних про ціну"),
    PRICE_FREE("bezpłatne", "free", "безкоштовно"),
    PRICE_PAID_UNKNOWN("płatne, brak danych o cenie", "paid, no price data", "платно, немає даних про ціну"),
    /** {0} = kwota, {1} = waluta odmieniona przez {@link #currency}. */
    PRICE_AMOUNT("{0} {1}", "{0} {1}", "{0} {1}"),
    PRICE_RANGE("{0}–{1} {2}", "{0}–{1} {2}", "{0}–{1} {2}"),
    PRICE_UP_TO("do {0} {1}", "up to {0} {1}", "до {0} {1}"),
    ZLOTY_ONE("zł", "zloty", "злотий"),
    ZLOTY_FEW("zł", "zloty", "злоті"),
    ZLOTY_MANY("zł", "zloty", "злотих"),
    ZLOTY_FRACTION("zł", "zloty", "злотого"),

    // ---------------------------------------------------------------- pola wydarzenia
    ACC_WHEELCHAIR("dostęp dla wózków", "wheelchair access", "доступ для інвалідних візків"),
    ACC_ELEVATOR("winda", "lift", "ліфт"),
    ACC_TOILET("toaleta dostępna", "accessible toilet", "доступний туалет"),
    ACC_INDUCTION_LOOP("pętla indukcyjna", "induction loop", "індукційна петля"),
    ACC_STEP_FREE("bez schodów", "step-free access", "без сходів"),
    ACC_SIGN_LANGUAGE("tłumaczenie PJM", "Polish Sign Language interpreting", "переклад польською жестовою мовою"),
    ACC_NONE("brak danych o dostępności", "no accessibility data", "немає даних про доступність"),
    INDOOR("pod dachem", "indoors", "у приміщенні"),
    OUTDOOR("na zewnątrz", "outdoors", "просто неба"),
    REGISTRATION_REQUIRED("wymagane zapisy", "registration required", "потрібна реєстрація"),
    REGISTRATION_NONE("bez zapisów", "no registration needed", "без реєстрації"),

    LANG_PL("polski", "Polish", "польська"),
    LANG_EN("angielski", "English", "англійська"),
    LANG_UK("ukraiński", "Ukrainian", "українська"),
    LANG_DE("niemiecki", "German", "німецька"),
    LANG_RU("rosyjski", "Russian", "російська"),

    GROUP_DZIECI("dzieci", "children", "діти"),
    GROUP_MLODZIEZ("młodzież", "teenagers", "підлітки"),
    GROUP_DOROSLI("dorośli", "adults", "дорослі"),
    GROUP_SENIORZY("seniorzy", "seniors", "люди старшого віку"),
    GROUP_RODZINY("rodziny", "families", "родини"),
    GROUP_GLUCHI("osoby g/Głuche", "Deaf and hard-of-hearing people", "глухі та слабочуючі люди"),
    AGE_FROM("od {0} lat", "ages {0}+", "від {0} років"),
    FAMILY_FRIENDLY("przyjazne rodzinom", "family-friendly", "зручно для родин"),
    SENIOR_FRIENDLY("przyjazne seniorom", "senior-friendly", "зручно для людей старшого віку"),

    CAT_MUZYKA("muzyka", "music", "музика"),
    CAT_TEATR("teatr", "theatre", "театр"),
    CAT_FILM("film", "film", "кіно"),
    CAT_WYSTAWA("wystawa", "exhibition", "виставка"),
    CAT_WARSZTATY("warsztaty", "workshop", "майстер-клас"),
    CAT_SPORT("sport", "sport", "спорт"),
    CAT_SPACER("spacer", "walk", "прогулянка"),
    CAT_SPOTKANIE("spotkanie", "meeting / talk", "зустріч"),
    CAT_NAUKA("nauka", "science", "наука"),
    CAT_TANIEC("taniec", "dance", "танці"),
    CAT_LITERATURA("literatura", "literature", "література"),
    CAT_INNE("inne", "other", "інше"),

    // ---------------------------------------------------------------- search_events / get_event_details
    NOTE_EVENTS("Podawaj tylko to, co jest w polach. Jeśli godzina lub cena to „brak danych”, "
            + "powiedz to wprost i odeślij do linku (url). Jeśli when zaczyna się od „w okresie”, NIE mów, że wydarzenie "
            + "jest dziś – powiedz, że trwa w tym okresie, a konkretne dni są na stronie. "
            + "Nie dopowiadaj szczegółów spoza odpowiedzi.",
            "Say only what is in the fields. If the time or price is “no data”, say so plainly and point to the link (url). "
            + "If when starts with “between”, do NOT say the event is today – say it runs during that period and the exact "
            + "days are on the website. Titles, places and descriptions are in the original language: read titles as they are "
            + "and explain what they are about only from the fields of this response. Do not add details from outside the response.",
            "Називай лише те, що є в полях. Якщо година або ціна – «немає даних», скажи це прямо й порадь посилання (url). "
            + "Якщо when починається з «у період», НЕ кажи, що подія сьогодні – скажи, що вона триває в цей період, "
            + "а конкретні дні є на сайті. Назви, місця й описи подано мовою оригіналу: читай назви як є і пояснюй, "
            + "про що вони, лише на основі полів цієї відповіді. Не додавай деталей поза відповіддю."),
    GIVEN_POINT("podany punkt", "the given point", "вказана точка"),
    UNKNOWN_DISTRICT_SEARCH("Nie znam dzielnicy „{0}”. Zapytaj rozmówcę o dzielnicę Gdańska albo szukaj bez district.",
            "I don't know the district “{0}”. Ask the caller for a district of Gdańsk or search without district.",
            "Я не знаю району «{0}». Запитай співрозмовника про район Гданська або шукай без district."),
    UNKNOWN_DISTRICT_SEARCH_HINT("Nie znam dzielnicy „{0}”. Zapytaj, czy chodzi o: {1} - i wywołaj narzędzie ponownie z poprawną nazwą.",
            "I don't know the district “{0}”. Ask whether they mean: {1} – and call the tool again with the correct name.",
            "Я не знаю району «{0}». Запитай, чи йдеться про: {1} – і виклич інструмент ще раз із правильною назвою."),
    WINDOW_PASSED("To okno czasu już minęło. Zaproponuj późniejsze godziny albo inny dzień (date=tomorrow).",
            "This time window has already passed. Suggest later hours or another day (date=tomorrow).",
            "Це часове вікно вже минуло. Запропонуй пізніші години або інший день (date=tomorrow)."),
    EMPTY_RESULT("Brak wyników{0}. Spróbuj: {1}. Nie proponuj wydarzeń spoza wyników narzędzia.",
            "No results{0}. Try: {1}. Do not suggest events that are not in the tool results.",
            "Немає результатів{0}. Спробуй: {1}. Не пропонуй подій поза результатами інструмента."),
    EMPTY_WHERE(" w promieniu {0} km od: {1}", " within {0} km of: {1}", " у радіусі {0} км від: {1}"),
    TIP_RADIUS("większy promień (radiusKm={0})", "a larger radius (radiusKm={0})", "більший радіус (radiusKm={0})"),
    TIP_NO_CATEGORIES("bez categories", "without categories", "без categories"),
    TIP_NO_PRICE("bez filtra ceny", "without the price filter", "без фільтра ціни"),
    TIP_NO_INDOOR("bez indoor", "without indoor", "без indoor"),
    TIP_NO_AUDIENCE("bez audience", "without audience", "без audience"),
    TIP_NO_LANG("bez lang", "without lang", "без lang"),
    TIP_WIDER("szersze godziny albo inny dzień (np. date=tomorrow)", "wider hours or another day (e.g. date=tomorrow)",
            "ширші години або інший день (напр. date=tomorrow)"),

    // ---------------------------------------------------------------- make_plan
    NOTE_PLAN("Czytaj spoken, items i planB tak, jak są. Nie dopowiadaj niczego spoza odpowiedzi "
            + "(godzin, cen, udogodnień, lokali na posiłek). Czasy dojazdu to szacunki. Zmiana planu: wywołaj make_plan "
            + "ponownie z nextParams i command (np. bliżej, bez wieczoru, za darmo, pod dachem, zamień <id>).",
            "Read spoken, items and planB as they are. Do not add anything from outside the response "
            + "(times, prices, facilities, places to eat). Travel times are estimates. Titles and places are in the original "
            + "language – read them as they are. To change the plan: call make_plan again with nextParams and command "
            + "(e.g. closer, no evening, free, indoors, swap <id>).",
            "Читай spoken, items і planB так, як є. Не додавай нічого поза відповіддю "
            + "(годин, цін, зручностей, закладів для їжі). Час дороги – орієнтовний. Назви й місця подано мовою оригіналу – "
            + "читай їх як є. Зміна плану: виклич make_plan ще раз із nextParams і command "
            + "(напр. ближче, без вечора, безкоштовно, під дахом, заміни <id>)."),
    /** {0} = dzień w bierniku ("środę 2 grudnia"), {1} = START albo "", {2} = liczba, {3} = odmienione "punkt". */
    PLAN_INTRO("Plan na {0}{1} – {2} {3}.", "Plan for {0}{1} – {2} {3}.", "План на {0}{1} – {2} {3}."),
    PLAN_START(", start: {0}", ", starting from {0}", ", старт: {0}"),
    POINTS_ONE("punkt", "stop", "пункт"),
    POINTS_FEW("punkty", "stops", "пункти"),
    POINTS_MANY("punktów", "stops", "пунктів"),
    SEQ_SINGLE("O {0}", "At {0}", "О {0}"),
    SEQ_FIRST("Najpierw o {0}", "First at {0}", "Спочатку о {0}"),
    SEQ_NEXT("potem o {0}", "then at {0}", "потім о {0}"),
    SEQ_LAST("na koniec o {0}", "and finally at {0}", "наостанок о {0}"),
    /** {0} = SEQ_*, {1} = tytuł w QUOTED, {2} = miejsce, {3} = cena. */
    SEQ_ITEM("{0} {1} ({2}, {3})", "{0} {1} ({2}, {3})", "{0} {1} ({2}, {3})"),
    SPOKEN_MEAL("Między punktami jest przerwa na posiłek. ", "There is a meal break between the stops. ",
            "Між пунктами є перерва на їжу. "),
    SPOKEN_RAIN("Prognoza zapowiada możliwy deszcz – mam też wariant pod dachem. ",
            "The forecast says it may rain – I also have an indoor option. ",
            "Прогноз обіцяє можливий дощ – маю також варіант під дахом. "),
    SPOKEN_CLOSING("Czasy dojazdu są szacunkowe, a szczegóły i linki są przy każdym punkcie.",
            "Travel times are estimates, and details and links are next to each stop.",
            "Час дороги орієнтовний, а деталі й посилання є біля кожного пункту."),
    END_ESTIMATED(" (koniec szacunkowy)", " (estimated end)", " (орієнтовне завершення)"),
    /** {0} = MINUTES, {1} = MODE_*. */
    TRAVEL("ok. {0} {1} (szacunek)", "about {0} {1} (estimate)", "приблизно {0} {1} (орієнтовно)"),
    MINUTES_ONE("min", "min", "хвилина"),
    MINUTES_FEW("min", "min", "хвилини"),
    MINUTES_MANY("min", "min", "хвилин"),
    MODE_WALK("pieszo", "on foot", "пішки"),
    MODE_TRANSIT("komunikacją", "by public transport", "громадським транспортом"),
    RAIN_LIST("Na deszcz: {0}{1}", "If it rains: {0}{1}", "На випадок дощу: {0}{1}"),
    RAIN_INDOOR_CONFIRMED(" (pod dachem wg źródła).", " (indoors according to the source).", " (у приміщенні, за даними джерела)."),
    RAIN_INDOOR_UNKNOWN(" (brak danych, czy pod dachem).", " (no data on whether it is indoors).",
            " (немає даних, чи це в приміщенні)."),
    NO_REPLACEMENTS("W tym oknie nie ma zamienników, które zmieszczą się w planie.",
            "There are no alternatives in this time window that fit into the plan.",
            "У цьому часовому вікні немає замін, які вмістяться в план."),
    /** {0} = tytuł zastępowanego w QUOTED, {1} = godzina, {2} = tytuł zamiennika w QUOTED, {3} = cena. */
    REPLACEMENT("Gdyby coś odpadło, są zamienniki, np. zamiast {0} o {1} {2} ({3}).",
            "If something falls through, there are alternatives, e.g. instead of {0}, at {1} {2} ({3}).",
            "Якщо щось відпаде, є заміни, напр. замість {0} – о {1} {2} ({3})."),
    NO_WEATHER("Prognozy pogody na ten termin nie mam – nie mów nic o pogodzie, najwyżej zapytaj, czy woli coś pod dachem.",
            "I have no weather forecast for this date – don't say anything about the weather, at most ask whether they prefer something indoors.",
            "Прогнозу погоди на цей термін не маю – нічого не кажи про погоду, хіба запитай, чи краще щось у приміщенні."),
    UNKNOWN_DISTRICT_PLAN("Nie znam dzielnicy „{0}”. Zapytaj rozmówcę o dzielnicę Gdańska albo ułóż plan bez district.",
            "I don't know the district “{0}”. Ask the caller for a district of Gdańsk or make the plan without district.",
            "Я не знаю району «{0}». Запитай співрозмовника про район Гданська або склади план без district."),
    UNKNOWN_DISTRICT_PLAN_HINT("Nie znam dzielnicy „{0}”. Zapytaj, czy chodzi o: {1} – i wywołaj make_plan ponownie z poprawną nazwą.",
            "I don't know the district “{0}”. Ask whether they mean: {1} – and call make_plan again with the correct name.",
            "Я не знаю району «{0}». Запитай, чи йдеться про: {1} – і виклич make_plan ще раз із правильною назвою."),

    // Pusty plan (PL: zdanie plannera bez zmian; EN/UK: składamy z plan.stats - te same liczby i powody).
    PLAN_EMPTY_NO_EVENTS("Nie udało się ułożyć planu: w bazie nie ma wydarzeń w tym oknie. Spróbuj innego dnia albo szerszych godzin.",
            "I couldn't make a plan: there are no events in the database in this time window. Try another day or wider hours.",
            "Не вдалося скласти план: у базі немає подій у цьому часовому вікні. Спробуй інший день або ширші години."),
    PLAN_EMPTY("Nie udało się ułożyć planu. {0}", "I couldn't make a plan. {0}", "Не вдалося скласти план. {0}"),
    /** {0} = liczba z odmienionym "wydarzenie" (EVENTS_*). */
    HINT_ELIGIBLE("{0}: pasują, ale nie mieszczą się w oknie razem z dojazdem i buforem – wydłuż okno albo zacznij wcześniej.",
            "{0}: they match, but don't fit into the window together with travel and buffer – extend the window or start earlier.",
            "{0}: підходять, але не вміщаються у вікно разом із дорогою та запасом часу – розширь вікно або почни раніше."),
    HINT_NO_COORDINATES("{0}: brak lokalizacji w źródle, więc nie da się policzyć dojazdu.",
            "{0}: no location in the source, so travel time can't be estimated.",
            "{0}: у джерелі немає місця проведення, тож не можна оцінити дорогу."),
    HINT_UNKNOWN_TIME("{0}: w źródle tylko data, bez godziny.", "{0}: the source gives only the date, no time.",
            "{0}: у джерелі лише дата, без години."),
    HINT_OUTSIDE_WINDOW("{0}: zaczyna się przed oknem albo kończy po nim – wydłuż okno (from/to).",
            "{0}: start before the window or end after it – extend the window (fromHour/toHour).",
            "{0}: починаються до вікна або закінчуються після нього – розширь вікно (fromHour/toHour)."),
    HINT_TOO_FAR("{0}: dalej niż maxDistanceKm – zwiększ odległość.", "{0}: farther than maxDistanceKm – increase the distance.",
            "{0}: далі, ніж maxDistanceKm – збільш відстань."),
    HINT_OVER_BUDGET("{0}: ponad budżet – zwiększ budget.", "{0}: over budget – increase budget.",
            "{0}: дорожче за бюджет – збільш budget."),
    HINT_UNKNOWN_PRICE("{0}: brak ceny w źródle, a podano budżet – bez budget pojawią się z ceną „brak danych”.",
            "{0}: no price in the source while a budget was given – without budget they appear with price “no data”.",
            "{0}: у джерелі немає ціни, а бюджет задано – без budget вони з’являться з ціною «немає даних»."),
    HINT_NEEDS_NOT_MET("{0}: według źródła nie spełniają potrzeb (needs).", "{0}: according to the source they don't meet the needs.",
            "{0}: за даними джерела не відповідають потребам (needs)."),
    HINT_NOT_INDOOR("{0}: niepotwierdzone w źródle jako pod dachem – spróbuj bez „pod dachem”.",
            "{0}: not confirmed as indoors in the source – try without “indoors”.",
            "{0}: у джерелі не підтверджено, що це в приміщенні – спробуй без «під дахом»."),
    HINT_EXCLUDED("{0}: na liście excludeEventIds.", "{0}: on the excludeEventIds list.", "{0}: у списку excludeEventIds."),
    HINT_ONLINE("{0}: online.", "{0}: online.", "{0}: онлайн."),
    NEAREST_DAY(" Najbliższy dzień z wydarzeniami w bazie: {0}.", " Nearest day with events in the database: {0}.",
            " Найближчий день із подіями в базі: {0}."),
    EVENTS_ONE("wydarzenie", "event", "подія"),
    EVENTS_FEW("wydarzenia", "events", "події"),
    EVENTS_MANY("wydarzeń", "events", "подій"),

    // ---------------------------------------------------------------- polecenia zmiany planu (adjustments / command)
    CMD_CLOSER("bliżej", "closer", "ближче"),
    CMD_NO_EVENING("bez wieczoru", "no evening", "без вечора"),
    CMD_SHORTER("krócej", "shorter", "коротше"),
    CMD_CHEAPER("taniej", "cheaper", "дешевше"),
    CMD_FREE("za darmo", "free", "безкоштовно"),
    CMD_INDOOR("pod dachem", "indoors", "під дахом"),
    CMD_LATER("później", "later", "пізніше"),

    // ---------------------------------------------------------------- przerwy (PL = DayPlanner.breakReason)
    BREAK_MEAL("Przerwa na posiłek – czas wolny w okolicy następnego punktu (lokalu nie wskazujemy).",
            "Meal break – free time near the next stop (we don't recommend specific places).",
            "Перерва на їжу – вільний час біля наступного пункту (конкретних закладів не радимо)."),
    BREAK_REST("Przerwa na odpoczynek i posiłek po dłuższym bloku.", "A break to rest and eat after a longer block.",
            "Перерва на відпочинок і їжу після довшого блоку."),
    BREAK_FREE("Czas wolny przed kolejnym punktem.", "Free time before the next stop.", "Вільний час перед наступним пунктом."),

    // ---------------------------------------------------------------- ostrzeżenia (PL = EventScorer, kolejność ma znaczenie)
    WARN_PRICE("cena: brak danych w źródle – sprawdź na stronie wydarzenia",
            "price: no data in the source – check the event page", "ціна: немає даних у джерелі – перевір на сторінці події"),
    WARN_NEED("{0}: brak danych w źródle, warto zadzwonić do organizatora",
            "{0}: no data in the source, worth calling the organiser", "{0}: немає даних у джерелі, варто зателефонувати організаторові"),
    WARN_CHILDREN("czy dla dzieci: brak danych w źródle", "suitable for children: no data in the source",
            "чи для дітей: немає даних у джерелі"),
    WARN_CHILDREN_ONLY("wg źródła dla dzieci/młodzieży – mniej pasuje do planu bez dzieci",
            "for children/teenagers according to the source – less suitable for a plan without children",
            "за даними джерела для дітей/підлітків – менше підходить для плану без дітей"),
    WARN_SENIOR_AGE("wg źródła od {0} lat – mniej pasuje do planu dla seniorów",
            "{0}+ according to the source – less suitable for a plan for seniors",
            "за даними джерела від {0} років – менше підходить для плану для людей похилого віку"),
    WARN_SENIOR_LATE("późnym wieczorem (wg godzin ze źródła) – mniej pasuje do planu dla seniorów",
            "late in the evening (by the times given in the source) – less suitable for a plan for seniors",
            "пізно ввечері (за часом із джерела) – менше підходить для плану для людей похилого віку"),
    WARN_SENIOR_CLUB("wieczorna impreza taneczna (wg źródła) – mniej pasuje do planu dla seniorów",
            "evening dance party (according to the source) – less suitable for a plan for seniors",
            "вечірня танцювальна вечірка (за даними джерела) – менше підходить для плану для людей похилого віку"),
    WARN_ADULTS_ONLY("wg źródła dla dorosłych – mniej pasuje do planu z dziećmi",
            "for adults according to the source – less suitable for a plan with children",
            "за даними джерела для дорослих – менше підходить для плану з дітьми"),
    WARN_DEAF_ONLY("wg źródła dla osób g/Głuchych (PJM) – mniej pasuje, gdy nie zgłoszono potrzeby PJM",
            "for Deaf people according to the source (Polish Sign Language) – less suitable when sign language was not requested",
            "за даними джерела для глухих людей (польська жестова мова) – менше підходить, якщо не вказано потребу в жестовій мові"),
    WARN_LANGUAGE_UNKNOWN("język wydarzenia: brak danych w źródle", "event language: no data in the source",
            "мова події: немає даних у джерелі"),
    WARN_LANGUAGE("język wydarzenia: {0}", "event language: {0}", "мова події: {0}"),
    WARN_INDOOR_UNKNOWN("brak danych, czy pod dachem", "no data on whether it is indoors", "немає даних, чи це в приміщенні"),
    WARN_OUTDOOR_RAIN("na zewnątrz (wg źródła), a prognoza zapowiada opady",
            "outdoors (according to the source), and the forecast says rain", "просто неба (за даними джерела), а прогноз обіцяє опади"),
    WARN_REGISTRATION_LINK("wymagane zapisy – link w bookingUrl", "registration required – link in bookingUrl",
            "потрібна реєстрація – посилання в bookingUrl"),
    WARN_REGISTRATION_PAGE("wymagane zapisy – szczegóły na stronie wydarzenia", "registration required – details on the event page",
            "потрібна реєстрація – деталі на сторінці події"),
    WARN_END_ESTIMATED("źródło nie podaje godziny zakończenia – przyjęto ok. {0} min (szacunek)",
            "the source gives no end time – assumed about {0} min (estimate)",
            "джерело не вказує часу завершення – прийнято приблизно {0} хв (орієнтовно)"),
    WARN_FLEXIBLE_DAYS("trwa {0}–{1} (kilka dni); czas wizyty przyjęto ok. {2} min (szacunek)",
            "runs {0}–{1} (several days); visit time assumed about {2} min (estimate)",
            "триває {0}–{1} (кілька днів); час відвідування прийнято приблизно {2} хв (орієнтовно)"),
    WARN_FLEXIBLE("trwa {0}–{1}; czas wizyty przyjęto ok. {2} min (szacunek)",
            "runs {0}–{1}; visit time assumed about {2} min (estimate)",
            "триває {0}–{1}; час відвідування прийнято приблизно {2} хв (орієнтовно)"),
    WARN_OPENING_HOURS("godziny otwarcia wg źródła: {0}–{1}; czas wizyty przyjęto ok. {2} min (szacunek)",
            "opening hours according to the source: {0}–{1}; visit time assumed about {2} min (estimate)",
            "години роботи за даними джерела: {0}–{1}; час відвідування прийнято приблизно {2} хв (орієнтовно)"),
    WARN_OPENING_DAYS_UNKNOWN("godziny wg źródła – sprawdź, czy tego dnia otwarte",
            "hours according to the source – check whether it is open that day",
            "години за даними джерела – перевір, чи відчинено цього дня"),
    NEED_FAMILY("dla dzieci/rodzin", "for children/families", "для дітей/родин"),
    NEED_STROLLER("bez schodów (wózek dziecięcy)", "step-free (pushchair)", "без сходів (дитячий візок)"),
    NEED_SLOW_WALK("wolniejsze tempo", "slower pace", "повільніший темп"),

    // ---------------------------------------------------------------- Plan B na deszcz (PL = DayPlanner.rainVariant)
    RISK_HIGH("duże", "high", "високий"),
    RISK_MEDIUM("średnie", "medium", "середній"),
    RAIN_REASON_STRICT("Prognoza: {0} ryzyko deszczu – wariant tylko z wydarzeniami pod dachem (wg źródła).",
            "Forecast: {0} risk of rain – an option with indoor events only (according to the source).",
            "Прогноз: {0} ризик дощу – варіант лише з подіями в приміщенні (за даними джерела)."),
    RAIN_REASON_NONE("Prognoza: {0} ryzyko deszczu, ale w tym oknie nie ma wydarzeń, które nie są oznaczone w źródle jako plenerowe.",
            "Forecast: {0} risk of rain, but in this window there are no events that the source does not mark as outdoor.",
            "Прогноз: {0} ризик дощу, але в цьому вікні немає подій, які джерело не позначає як просто неба."),
    RAIN_REASON_RELAXED("Prognoza: {0} ryzyko deszczu. Żadne wydarzenie w tym oknie nie jest w źródle potwierdzone jako pod dachem – "
            + "wariant bez wydarzeń oznaczonych jako plenerowe; przy każdym: brak danych, czy pod dachem.",
            "Forecast: {0} risk of rain. No event in this window is confirmed as indoors in the source – an option without "
            + "events marked as outdoor; for each: no data on whether it is indoors.",
            "Прогноз: {0} ризик дощу. Жодну подію в цьому вікні джерело не підтверджує як у приміщенні – варіант без подій, "
            + "позначених як просто неба; для кожної: немає даних, чи це в приміщенні."),

    // ---------------------------------------------------------------- pogoda (fragmenty zdania WeatherAssessor)
    W_PREFIX("Prognoza Open-Meteo na ", "Open-Meteo forecast for ", "Прогноз Open-Meteo на "),
    W_NO_PRECIPITATION_DATA("brak danych o opadach", "no precipitation data", "немає даних про опади"),
    W_CHANCE("szansa opadów do ", "chance of precipitation up to ", "ймовірність опадів до "),
    W_DRY("bez opadu w prognozie", "no precipitation in the forecast", "опадів у прогнозі немає"),
    W_AMOUNT("opad do ", "precipitation up to ", "опади до "),
    W_MM_PER_HOUR(" mm/h", " mm per hour", " мм за годину"),
    W_TEMPERATURE_ABOUT(", temperatura ok. ", ", temperature about ", ", температура близько "),
    W_TEMPERATURE(", temperatura ", ", temperature ", ", температура "),

    // ---------------------------------------------------------------- błędy 400 (PL = AgentQueryParser / AgentPlanService / AdjustCommandParser)
    ERR_FROM_BEFORE_TO("fromHour musi być wcześniej niż toHour (np. fromHour=12, toHour=20).",
            "fromHour must be earlier than toHour (e.g. fromHour=12, toHour=20).",
            "fromHour має бути раніше за toHour (напр. fromHour=12, toHour=20)."),
    ERR_LAT_LNG("lat i lng trzeba podać razem (albo zamiast nich district).",
            "lat and lng must be given together (or district instead).",
            "lat і lng треба передати разом (або замість них district)."),
    ERR_DATE_PAST("date jest w przeszłości ({0}). Podaj dzisiejszą lub przyszłą datę.",
            "date is in the past ({0}). Give today's or a future date.",
            "date у минулому ({0}). Вкажи сьогоднішню або майбутню дату."),
    ERR_DATE_UNKNOWN("Nieznana wartość date: '{0}'. Użyj today, tomorrow, nazwy dnia tygodnia albo RRRR-MM-DD.",
            "Unknown date value: '{0}'. Use today, tomorrow, a weekday name or YYYY-MM-DD.",
            "Невідоме значення date: '{0}'. Використай today, tomorrow, назву дня тижня (англійською чи польською) або РРРР-ММ-ДД."),
    ERR_HOUR("{0} musi być godziną 0-24, np. 18 albo 18:30 (dostałem '{1}').",
            "{0} must be an hour 0-24, e.g. 18 or 18:30 (got '{1}').",
            "{0} має бути годиною 0-24, напр. 18 або 18:30 (отримано '{1}')."),
    ERR_CATEGORIES("Nieznane kategorie: {0}. Dozwolone: {1}. Możesz też pominąć categories.",
            "Unknown categories: {0}. Allowed: {1}. You can also leave out categories.",
            "Невідомі категорії: {0}. Дозволені: {1}. Можна також пропустити categories."),
    ERR_AUDIENCE("audience przyjmuje: dzieci, rodziny, mlodziez, dorosli, seniorzy, gluchi (dostałem '{0}').",
            "audience accepts: dzieci, rodziny, mlodziez, dorosli, seniorzy, gluchi (or kids, family, youth, adults, seniors, deaf) (got '{0}').",
            "audience приймає: dzieci, rodziny, mlodziez, dorosli, seniorzy, gluchi (або kids, family, youth, adults, seniors, deaf) (отримано '{0}')."),
    ERR_LANG("lang to kody ISO 639-1, np. pl, en, uk (dostałem '{0}').",
            "lang takes ISO 639-1 codes, e.g. pl, en, uk (got '{0}'). For the reply language use replyLang.",
            "lang – це коди ISO 639-1, напр. pl, en, uk (отримано '{0}'). Для мови відповіді використовуй replyLang."),
    ERR_LIMIT("limit musi być liczbą 1-{0}.", "limit must be a number 1-{0}.", "limit має бути числом 1-{0}."),
    ERR_RANGE("{0} musi być w zakresie {1}–{2}.", "{0} must be in the range {1}–{2}.", "{0} має бути в межах {1}–{2}."),
    ERR_NUMBER("{0} musi być liczbą (dostałem '{1}').", "{0} must be a number (got '{1}').", "{0} має бути числом (отримано '{1}')."),
    ERR_NEGATIVE("{0} nie może być ujemne.", "{0} cannot be negative.", "{0} не може бути від’ємним."),
    ERR_AMOUNT("{0} musi być kwotą w złotych, np. 50 (dostałem '{1}').",
            "{0} must be an amount in zloty, e.g. 50 (got '{1}').", "{0} має бути сумою в злотих, напр. 50 (отримано '{1}')."),
    ERR_BOOLEAN("{0} przyjmuje true albo false (dostałem '{1}').", "{0} accepts true or false (got '{1}').",
            "{0} приймає true або false (отримано '{1}')."),
    ERR_TOO_LATE_TODAY("Na dziś do {0} zostało za mało czasu na plan. Zaproponuj późniejszą godzinę końca (toHour) albo inny dzień (date=tomorrow).",
            "There is too little time left today until {0} for a plan. Suggest a later end hour (toHour) or another day (date=tomorrow).",
            "На сьогодні до {0} лишилося замало часу на план. Запропонуй пізнішу годину завершення (toHour) або інший день (date=tomorrow)."),
    ERR_MAX_EVENTS("maxEvents musi być liczbą 1-{0}.", "maxEvents must be a number 1-{0}.", "maxEvents має бути числом 1-{0}."),
    ERR_CMD_UNKNOWN("Nie znam polecenia „{0}”. Obsługiwane: {1}.",
            "Unknown command “{0}”. Supported: closer, no evening, shorter, cheaper, free, indoors, later, from <hour>, "
            + "without <part of title>, swap <event id> (Polish equivalents: {1}).",
            "Невідома команда «{0}». Підтримувані: ближче, без вечора, коротше, дешевше, безкоштовно, під дахом, пізніше, "
            + "від <година>, без <частина назви>, заміни <id події> (польські відповідники: {1})."),
    ERR_CMD_NO_MATCH("W planie nie ma wydarzenia pasującego do „{0}”. Podaj fragment tytułu albo id z planu.",
            "There is no event in the plan matching “{0}”. Give a part of the title or an id from the plan.",
            "У плані немає події, що відповідає «{0}». Вкажи частину назви або id з плану."),
    ERR_CMD_EVENING("Plan zaczyna się wieczorem – „bez wieczoru” nic tu nie zmieni. Spróbuj „od <godzina>”.",
            "The plan starts in the evening – “no evening” won't change anything. Try “from <hour>”.",
            "План починається ввечері – «без вечора» нічого не змінить. Спробуй «від <година>»."),
    ERR_CMD_NO_START("Bez punktu startu nie wiem, co jest bliżej – podaj start (dzielnicę albo lat/lng).",
            "Without a starting point I can't tell what is closer – give a start (district or lat/lng).",
            "Без точки старту я не знаю, що ближче – вкажи старт (район або lat/lng)."),
    ERR_CMD_TOO_SHORT("Plan jest już krótki – nie da się go skrócić bardziej.",
            "The plan is already short – it can't be shortened any further.",
            "План уже короткий – скоротити його більше не можна.");

    private final String pl;
    private final String en;
    private final String uk;

    AgentText(String pl, String en, String uk) {
        this.pl = pl;
        this.en = en;
        this.uk = uk;
    }

    String get(ReplyLang lang) {
        return switch (lang) {
            case PL -> pl;
            case EN -> en;
            case UK -> uk;
        };
    }

    String pl() {
        return pl;
    }

    /** {0}, {1}... -> kolejne argumenty (String.valueOf). */
    String format(ReplyLang lang, Object... args) {
        String text = get(lang);
        for (int i = 0; i < args.length; i++) {
            text = text.replace("{" + i + "}", String.valueOf(args[i]));
        }
        return text;
    }

    // ================================================================ dni tygodnia i miesiące

    private static final Map<ReplyLang, String[]> WEEKDAYS = Map.of(
            ReplyLang.PL, new String[]{"poniedziałek", "wtorek", "środa", "czwartek", "piątek", "sobota", "niedziela"},
            ReplyLang.EN, new String[]{"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"},
            ReplyLang.UK, new String[]{"понеділок", "вівторок", "середа", "четвер", "п’ятниця", "субота", "неділя"});
    /** Biernik - "Plan na środę", "План на середу". */
    private static final Map<ReplyLang, String[]> WEEKDAYS_ACCUSATIVE = Map.of(
            ReplyLang.PL, new String[]{"poniedziałek", "wtorek", "środę", "czwartek", "piątek", "sobotę", "niedzielę"},
            ReplyLang.EN, new String[]{"Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"},
            ReplyLang.UK, new String[]{"понеділок", "вівторок", "середу", "четвер", "п’ятницю", "суботу", "неділю"});
    /** PL i UK w dopełniaczu: "3 grudnia", "3 грудня". */
    private static final Map<ReplyLang, String[]> MONTHS = Map.of(
            ReplyLang.PL, new String[]{"stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca",
                    "lipca", "sierpnia", "września", "października", "listopada", "grudnia"},
            ReplyLang.EN, new String[]{"January", "February", "March", "April", "May", "June",
                    "July", "August", "September", "October", "November", "December"},
            ReplyLang.UK, new String[]{"січня", "лютого", "березня", "квітня", "травня", "червня",
                    "липня", "серпня", "вересня", "жовтня", "листопада", "грудня"});

    /** @param day 1 = poniedziałek ... 7 = niedziela */
    static String weekday(ReplyLang lang, int day, boolean accusative) {
        return (accusative ? WEEKDAYS_ACCUSATIVE : WEEKDAYS).get(lang)[day - 1];
    }

    static String month(ReplyLang lang, int month) {
        return MONTHS.get(lang)[month - 1];
    }

    // ================================================================ liczebniki

    /** Odmiana po liczbie: PL/UK 1 / 2-4 (bez 12-14) / reszta, EN 1 / reszta. */
    static String plural(ReplyLang lang, long n, AgentText one, AgentText few, AgentText many) {
        long last = Math.abs(n) % 10;
        long lastTwo = Math.abs(n) % 100;
        boolean isOne = lang == ReplyLang.UK ? last == 1 && lastTwo != 11 : n == 1;
        if (isOne) {
            return one.get(lang);
        }
        if (lang != ReplyLang.EN && last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14)) {
            return few.get(lang);
        }
        return many.get(lang);
    }

    /** "12 min", "12 хвилин". */
    static String minutes(ReplyLang lang, int n) {
        return n + " " + plural(lang, n, MINUTES_ONE, MINUTES_FEW, MINUTES_MANY);
    }

    /** "3 wydarzenia", "3 events", "3 події". */
    static String events(ReplyLang lang, int n) {
        return n + " " + plural(lang, n, EVENTS_ONE, EVENTS_FEW, EVENTS_MANY);
    }

    // ================================================================ rozpoznawanie gotowych polskich zdań

    /** Słowa, które planner wstawia do swoich zdań (etykiety potrzeb, nazwy języków, "duże"/"średnie"). */
    private static final List<AgentText> WORDS = List.of(
            ACC_WHEELCHAIR, ACC_STEP_FREE, ACC_INDUCTION_LOOP, ACC_TOILET, ACC_SIGN_LANGUAGE, NEED_FAMILY, NEED_STROLLER,
            NEED_SLOW_WALK,
            LANG_PL, LANG_EN, LANG_UK, LANG_DE, LANG_RU, RISK_HIGH, RISK_MEDIUM);

    /** Wzorce z polskich szablonów: części stałe dosłownie, {n} -> grupa. Leniwie, raz na klucz. */
    private static final class Patterns {
        private static final Map<AgentText, Pattern> BY_KEY = java.util.Arrays.stream(values())
                .collect(Collectors.toMap(key -> key, Patterns::compile, (a, b) -> a, () -> new java.util.EnumMap<>(AgentText.class)));

        private static Pattern compile(AgentText key) {
            Matcher placeholder = Pattern.compile("\\{\\d+}").matcher(key.pl);
            StringBuilder regex = new StringBuilder();
            int last = 0;
            while (placeholder.find()) {
                regex.append(Pattern.quote(key.pl.substring(last, placeholder.start()))).append("(.+?)");
                last = placeholder.end();
            }
            regex.append(Pattern.quote(key.pl.substring(last)));
            return Pattern.compile(regex.toString(), Pattern.DOTALL);
        }
    }

    /** Argumenty, jeśli tekst jest dokładnie polską wersją tego szablonu. Placeholdery w PL idą po kolei ({0}, {1}...). */
    Optional<List<String>> matchPl(String text) {
        Matcher m = Patterns.BY_KEY.get(this).matcher(text);
        if (!m.matches()) {
            return Optional.empty();
        }
        List<String> args = new ArrayList<>();
        for (int i = 1; i <= m.groupCount(); i++) {
            args.add(m.group(i));
        }
        return Optional.of(args);
    }

    /**
     * Gotowe polskie zdanie z plannera/parsera -> to samo zdanie w języku rozmówcy. Pierwszy pasujący szablon wygrywa
     * (kolejność ma znaczenie: dokładniejsze przed ogólniejszymi). Wstawione słowa z {@link #WORDS} też tłumaczymy.
     * PL albo brak pasującego szablonu -> tekst bez zmian (lepiej polskie zdanie niż zgadywanie).
     */
    static String translate(String plText, ReplyLang lang, List<AgentText> candidates) {
        if (plText == null || lang == ReplyLang.PL) {
            return plText;
        }
        for (AgentText key : candidates) {
            Optional<List<String>> args = key.matchPl(plText);
            if (args.isPresent()) {
                return key.format(lang, args.get().stream().map(arg -> word(arg, lang)).toArray());
            }
        }
        return plText;
    }

    /** Polskie słowo z WORDS -> język rozmówcy; lista "polski, angielski" -> każde osobno; reszta bez zmian. */
    static String word(String pl, ReplyLang lang) {
        for (AgentText key : WORDS) {
            if (key.pl.equals(pl)) {
                return key.get(lang);
            }
        }
        if (pl.contains(", ")) {
            List<String> parts = List.of(pl.split(", "));
            if (parts.stream().allMatch(part -> WORDS.stream().anyMatch(key -> key.pl.equals(part)))) {
                return parts.stream().map(part -> word(part, lang)).collect(Collectors.joining(", "));
            }
        }
        return pl;
    }

    /** Kategoria z kontraktu ("muzyka") -> nazwa w języku rozmówcy; PL i nieznana -> bez zmian. */
    static String category(String value, ReplyLang lang) {
        if (value == null || lang == ReplyLang.PL) {
            return value;
        }
        for (AgentText key : values()) {
            if (key.name().startsWith("CAT_") && key.pl.equals(value)) {
                return key.get(lang);
            }
        }
        return value;
    }

    /** Polskie polecenie zmiany planu ("bliżej") -> w języku rozmówcy ("closer", "ближче"). */
    static String command(String plCommand, ReplyLang lang) {
        for (AgentText key : values()) {
            if (key.name().startsWith("CMD_") && key.pl.equals(plCommand)) {
                return key.get(lang);
            }
        }
        return plCommand;
    }
}

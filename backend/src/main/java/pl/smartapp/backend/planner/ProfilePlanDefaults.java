package pl.smartapp.backend.planner;

import lombok.extern.slf4j.Slf4j;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.LabelCount;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.LabelRef;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.Member;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Scalanie profilu połączonego (POST /api/profiles/combined) z żądaniem planu. Czysta logika, bez Springa.
 *
 * Zasady (docs/PLANS_API.md, "Plan dla profilu lub grupy"):
 *  - needs:     SUMA potrzeb z żądania i z profilu (etykiety NEED zmapowane na kody Need; bez odpowiednika - pomijamy);
 *  - interests: tylko gdy żądanie ich nie ma - najpierw wspólne, potem pozostałe (słowa z eventMapping: category/tags);
 *  - lang:      tylko gdy żądanie go nie ma - wspólne języki osób;
 *  - audience:  tylko gdy żądanie go nie ma i w składzie jest dziecko -> "dzieci" (planner rozszerza na dzieci + rodziny);
 *  - budget:    tylko gdy żądanie go nie ma - najniższy maxBudget wśród osób (null = nikt nie podał).
 * Niczego nie zgadujemy ponad dane profilu: np. "family" nie wynika z żadnej etykiety, więc go nie dodajemy.
 */
@Slf4j
public final class ProfilePlanDefaults {

    /** Wiek, poniżej którego osoba w składzie zmienia audience na "dzieci". */
    static final int CHILD_AGE_LIMIT = 13;
    static final String CHILD_AUDIENCE = "dzieci";

    /** Etykiety NEED z profilu -> potrzeby planera. Reszta (winda, dieta, cisza, prosty język) nie ma odpowiednika. */
    static final Map<String, Need> NEED_BY_LABEL = Map.of(
            "need.wheelchair", Need.WHEELCHAIR,
            "need.step_free", Need.STEP_FREE,
            "need.induction_loop", Need.INDUCTION_LOOP,
            "need.accessible_toilet", Need.TOILET,
            "need.stroller", Need.STROLLER,
            "need.sign_language", Need.SIGN_LANGUAGE);

    private ProfilePlanDefaults() {
    }

    /**
     * @param request         żądanie od klienta (wygrywa tam, gdzie coś podał)
     * @param personalizedFor imiona osób z profilu - do "Plan dla: ..." (bez danych zdrowotnych)
     */
    public record Result(PlanRequest request, List<String> personalizedFor) {
    }

    public static Result apply(PlanRequest request, CombinedProfileDto profile) {
        PlanRequest merged = request.withNeeds(needs(request.needs(), profile.needs()));
        if (isEmpty(request.interests())) {
            List<String> interests = interests(profile);
            merged = merged.withInterests(interests.isEmpty() ? request.interests() : interests);
        }
        if (isEmpty(request.lang()) && !isEmpty(profile.languages())) {
            merged = merged.withLang(profile.languages());
        }
        if (isBlank(request.audience()) && hasChild(profile.members())) {
            merged = merged.withAudience(CHILD_AUDIENCE);
        }
        if (request.budget() == null && profile.maxBudgetPerPerson() != null) {
            merged = merged.withBudget(profile.maxBudgetPerPerson());
        }
        List<String> names = profile.members() == null ? List.of()
                : profile.members().stream().map(Member::displayName).filter(Objects::nonNull).toList();
        return new Result(merged, names);
    }

    static List<String> needs(List<String> requested, List<LabelRef> fromProfile) {
        Set<String> result = new LinkedHashSet<>(requested == null ? List.of() : requested);
        if (fromProfile != null) {
            for (LabelRef label : fromProfile) {
                Need need = NEED_BY_LABEL.get(label.code());
                if (need == null) {
                    log.debug("Potrzeba z profilu {} nie ma odpowiednika w planerze - pomijam", label.code());
                } else {
                    result.add(need.code());
                }
            }
        }
        return List.copyOf(result);
    }

    /** Słowa dla EventScorer: wartości category (kategoria) i tags (słowo kluczowe) z eventMapping, także w anyOf. */
    static List<String> interests(CombinedProfileDto profile) {
        if (profile.interests() == null || profile.interests().all() == null) {
            return List.of();
        }
        List<String> common = profile.interests().common() == null ? List.of() : profile.interests().common();
        List<LabelCount> ordered = new ArrayList<>(profile.interests().all().stream()
                .filter(l -> common.contains(l.code())).toList());
        profile.interests().all().stream().filter(l -> !common.contains(l.code())).forEach(ordered::add);

        Set<String> words = new LinkedHashSet<>();
        for (LabelCount label : ordered) {
            if (label.matchable()) {
                collectWords(label.eventMapping(), words);
            }
        }
        return List.copyOf(words);
    }

    private static void collectWords(Object mapping, Set<String> words) {
        if (mapping instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if ("category".equals(entry.getKey()) || "tags".equals(entry.getKey())) {
                    if (entry.getValue() instanceof Collection<?> values) {
                        values.stream().filter(String.class::isInstance).map(String.class::cast).forEach(words::add);
                    }
                } else if ("anyOf".equals(entry.getKey()) && entry.getValue() instanceof Collection<?> options) {
                    options.forEach(option -> collectWords(option, words));
                }
            }
        }
    }

    /** Dziecko = podopieczny z relacją CHILD albo osoba ze znanym wiekiem poniżej 13 lat. */
    static boolean hasChild(List<Member> members) {
        return members != null && members.stream().anyMatch(m ->
                ("DEPENDENT".equals(m.kind()) && "CHILD".equals(m.relation()))
                        || (m.age() != null && m.age() < CHILD_AGE_LIMIT));
    }

    private static boolean isEmpty(List<?> list) {
        return list == null || list.isEmpty();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}

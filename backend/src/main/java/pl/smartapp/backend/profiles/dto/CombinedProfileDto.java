package pl.smartapp.backend.profiles.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Profil połączony - główne wejście silnika rekomendacji. Kontrakt: docs/PROFILES_API.md.
 * Ograniczenia (needs) są sumą dla wszystkich osób i celowo NIE są przypisane do osób
 * (ukryte ograniczenia też działają w planowaniu, ale nie zdradzamy, czyje są).
 */
public record CombinedProfileDto(
        List<Member> members,
        Interests interests,
        List<LabelRef> needs,
        List<LabelCount> preferences,
        BigDecimal maxBudgetPerPerson,
        List<String> languages,
        Ages ages,
        List<String> unmatchableNeeds
) {

    public record Member(UUID profileId, String displayName, String kind, String relation, Integer age) {
    }

    /** common: kody zainteresowań wspólnych dla wszystkich; all: suma z liczbą osób. */
    public record Interests(List<String> common, List<LabelCount> all) {
    }

    public record LabelRef(String code, String name, boolean matchable, Map<String, Object> eventMapping) {
    }

    public record LabelCount(String code, String name, int count, boolean matchable, Map<String, Object> eventMapping) {
    }

    /**
     * @param min / max      wiek najmłodszej / najstarszej osoby z podanym birthYear (null, gdy nikt nie podał)
     * @param unknownCount   ile osób nie podało roku urodzenia
     * @param hasChildUnder  {"6": bool, "12": bool} - czy jest osoba młodsza niż 6 / 12 lat (wśród znanych)
     */
    public record Ages(Integer min, Integer max, int unknownCount, Map<String, Boolean> hasChildUnder) {
    }
}

package pl.smartapp.backend.profiles;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import pl.smartapp.backend.labels.Label;
import pl.smartapp.backend.labels.LabelService;
import pl.smartapp.backend.profiles.dto.ProfileDto;

import java.time.Clock;
import java.time.Year;
import java.time.ZoneId;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/** Encja -> DTO oraz wspólne wyliczenia (wiek, kolejność etykiet), używane też przez moduł groups. */
@Component
public class ProfileMapper {

    private final Clock clock;
    private final ZoneId zone;

    ProfileMapper(Clock clock, @Value("${app.time-zone}") ZoneId zone) {
        this.clock = clock;
        this.zone = zone;
    }

    public ProfileDto toDto(PersonProfile profile, Map<String, Label> dictionary) {
        return new ProfileDto(
                profile.getId(),
                profile.getKind().name(),
                profile.getDisplayName(),
                profile.getRelation() == null ? null : profile.getRelation().name(),
                profile.getBirthYear(),
                ageOf(profile),
                profile.getMaxBudget(),
                List.of(profile.getLanguages()),
                sortedCodes(profile.getLabelCodes(), dictionary),
                profile.getNote(),
                profile.isDependent() ? null : profile.isNeedsVisibleToGroups(),
                profile.getCreatedAt(),
                profile.getUpdatedAt());
    }

    /** Wiek "rocznikowy" (bieżący rok - rok urodzenia) - bez daty urodzenia dokładniej się nie da. */
    public Integer ageOf(PersonProfile profile) {
        Integer birthYear = profile.getBirthYear();
        return birthYear == null ? null : Math.max(0, currentYear() - birthYear);
    }

    public int currentYear() {
        return Year.now(clock.withZone(zone)).getValue();
    }

    /** Kody w kolejności słownika (sort_order), żeby odpowiedzi były stabilne. */
    public static List<String> sortedCodes(Collection<String> codes, Map<String, Label> dictionary) {
        return codes.stream()
                .filter(dictionary::containsKey)
                .map(dictionary::get)
                .sorted(LabelService.ORDER)
                .map(Label::getCode)
                .toList();
    }

    static Comparator<String> byDictionaryOrder(Map<String, Label> dictionary) {
        return Comparator.comparing(dictionary::get, LabelService.ORDER);
    }
}

package pl.smartapp.backend.profiles;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.groups.GroupMember;
import pl.smartapp.backend.groups.GroupMemberRepository;
import pl.smartapp.backend.labels.Label;
import pl.smartapp.backend.labels.LabelLanguage;
import pl.smartapp.backend.labels.LabelService;
import pl.smartapp.backend.labels.LabelType;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.Ages;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.Interests;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.LabelCount;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.LabelRef;
import pl.smartapp.backend.profiles.dto.CombinedProfileDto.Member;
import pl.smartapp.backend.profiles.dto.CombinedProfileRequest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Profil połączony dla wybranych osób - wejście dla silnika rekomendacji.
 *
 * Widoczność: można łączyć tylko profile, które użytkownik widzi (własny, swoi podopieczni,
 * członkowie wspólnych grup). Każdy inny id = 404 (nie zdradzamy, że profil istnieje).
 * Ograniczenia ukryte przed grupą (needsVisibleToGroups = false) WCHODZĄ do sumy needs -
 * bez wskazania, czyje są.
 */
@Service
@Transactional(readOnly = true)
public class CombinedProfileService {

    static final List<Integer> CHILD_AGE_THRESHOLDS = List.of(6, 12);

    private final PersonProfileRepository profiles;
    private final GroupMemberRepository members;
    private final LabelService labelService;
    private final ProfileMapper mapper;

    CombinedProfileService(PersonProfileRepository profiles, GroupMemberRepository members,
                           LabelService labelService, ProfileMapper mapper) {
        this.profiles = profiles;
        this.members = members;
        this.labelService = labelService;
        this.mapper = mapper;
    }

    public CombinedProfileDto combine(UUID userId, CombinedProfileRequest request, LabelLanguage language) {
        List<PersonProfile> selected = resolveProfiles(userId, request);
        return combine(selected, labelService.dictionary(), language);
    }

    // ---------- kto wchodzi do profilu połączonego ----------

    private List<PersonProfile> resolveProfiles(UUID userId, CombinedProfileRequest request) {
        PersonProfile self = profiles.requireSelf(userId);
        List<UUID> requested = request.profileIds() == null ? List.of()
                : request.profileIds().stream().filter(Objects::nonNull).distinct().toList();

        if (request.groupId() != null) {
            if (!members.existsByGroupIdAndProfileId(request.groupId(), self.getId())) {
                throw ApiException.notFound("Nie znaleziono grupy");
            }
            List<UUID> groupMemberIds = members.findByGroupIdOrderByJoinedAtAscProfileIdAsc(request.groupId())
                    .stream().map(GroupMember::getProfileId).toList();
            if (requested.isEmpty()) {
                requested = groupMemberIds;
            } else if (!groupMemberIds.containsAll(requested)) {
                throw ApiException.notFound("Nie znaleziono profilu w tej grupie");
            }
        } else if (requested.isEmpty()) {
            throw ApiException.badRequest("NO_PROFILES", "Podaj profileIds albo groupId.");
        }

        Map<UUID, PersonProfile> byId = profiles.findAllById(requested).stream()
                .collect(Collectors.toMap(PersonProfile::getId, Function.identity()));
        List<PersonProfile> result = new ArrayList<>();
        for (UUID id : requested) {
            PersonProfile profile = byId.get(id);
            if (profile == null || !canSee(userId, self, profile)) {
                throw ApiException.notFound("Nie znaleziono profilu");
            }
            result.add(profile);
        }
        return result;
    }

    private boolean canSee(UUID userId, PersonProfile self, PersonProfile target) {
        return userId.equals(target.managingUserId()) || members.shareAnyGroup(self.getId(), target.getId());
    }

    // ---------- łączenie ----------

    CombinedProfileDto combine(List<PersonProfile> people, Map<String, Label> dictionary, LabelLanguage language) {
        List<Member> memberDtos = people.stream()
                .map(p -> new Member(p.getId(), p.getDisplayName(), p.getKind().name(),
                        p.getRelation() == null ? null : p.getRelation().name(), mapper.ageOf(p)))
                .toList();

        Map<String, Integer> interestCounts = countLabels(people, LabelType.INTEREST, dictionary);
        Map<String, Integer> preferenceCounts = countLabels(people, LabelType.PREFERENCE, dictionary);
        Map<String, Integer> needCounts = countLabels(people, LabelType.NEED, dictionary);

        List<String> commonInterests = interestCounts.entrySet().stream()
                .filter(e -> e.getValue() == people.size())
                .map(Map.Entry::getKey)
                .toList();

        List<LabelRef> needs = needCounts.keySet().stream()
                .map(dictionary::get)
                .map(l -> new LabelRef(l.getCode(), l.name(language), l.isMatchable(), l.getEventMapping()))
                .toList();
        List<String> unmatchable = needs.stream().filter(n -> !n.matchable()).map(LabelRef::code).toList();

        BigDecimal minBudget = people.stream()
                .map(PersonProfile::getMaxBudget)
                .filter(Objects::nonNull)
                .min(Comparator.naturalOrder())
                .orElse(null);

        return new CombinedProfileDto(
                memberDtos,
                new Interests(commonInterests, withCounts(interestCounts, dictionary, language)),
                needs,
                withCounts(preferenceCounts, dictionary, language),
                minBudget,
                commonLanguages(people),
                ages(people),
                unmatchable);
    }

    /** Kod -> liczba osób, w kolejności słownika (sort_order). */
    private static Map<String, Integer> countLabels(List<PersonProfile> people, LabelType type,
                                                    Map<String, Label> dictionary) {
        Map<String, Integer> counts = new HashMap<>();
        for (PersonProfile person : people) {
            for (String code : person.getLabelCodes()) {
                Label label = dictionary.get(code);
                if (label != null && label.getType() == type) {
                    counts.merge(code, 1, Integer::sum);
                }
            }
        }
        Map<String, Integer> ordered = new LinkedHashMap<>();
        counts.keySet().stream()
                .sorted(ProfileMapper.byDictionaryOrder(dictionary))
                .forEach(code -> ordered.put(code, counts.get(code)));
        return ordered;
    }

    /** Najpierw etykiety, które ma najwięcej osób; remis -> kolejność słownika. */
    private static List<LabelCount> withCounts(Map<String, Integer> counts, Map<String, Label> dictionary,
                                               LabelLanguage language) {
        return counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry::getKey, ProfileMapper.byDictionaryOrder(dictionary)))
                .map(e -> {
                    Label l = dictionary.get(e.getKey());
                    return new LabelCount(l.getCode(), l.name(language), e.getValue(), l.isMatchable(), l.getEventMapping());
                })
                .toList();
    }

    /**
     * Języki rozumiane przez wszystkich, którzy podali języki (osoby bez języków pomijamy).
     * null = nikt nie podał języków (brak ograniczenia); [] = brak wspólnego języka.
     */
    private static List<String> commonLanguages(List<PersonProfile> people) {
        Set<String> common = null;
        for (PersonProfile person : people) {
            if (person.getLanguages().length == 0) {
                continue;
            }
            Set<String> languages = new LinkedHashSet<>(List.of(person.getLanguages()));
            if (common == null) {
                common = languages;
            } else {
                common.retainAll(languages);
            }
        }
        return common == null ? null : List.copyOf(new TreeSet<>(common));
    }

    private Ages ages(List<PersonProfile> people) {
        List<Integer> known = people.stream().map(mapper::ageOf).filter(Objects::nonNull).toList();
        Map<String, Boolean> under = new LinkedHashMap<>();
        for (int threshold : CHILD_AGE_THRESHOLDS) {
            under.put(String.valueOf(threshold), known.stream().anyMatch(age -> age < threshold));
        }
        return new Ages(
                known.stream().min(Integer::compare).orElse(null),
                known.stream().max(Integer::compare).orElse(null),
                people.size() - known.size(),
                under);
    }
}

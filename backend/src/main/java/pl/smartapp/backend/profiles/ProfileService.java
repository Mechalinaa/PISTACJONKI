package pl.smartapp.backend.profiles;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.auth.AppUser;
import pl.smartapp.backend.auth.AppUserRepository;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.labels.Label;
import pl.smartapp.backend.labels.LabelService;
import pl.smartapp.backend.labels.LabelType;
import pl.smartapp.backend.profiles.dto.DependentRequest;
import pl.smartapp.backend.profiles.dto.ProfileDto;
import pl.smartapp.backend.profiles.dto.SelfProfileRequest;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Profil własny i podopieczni. Każdy profil edytuje wyłącznie konto, które nim zarządza
 * (właściciel albo opiekun). Cudzy podopieczny = 404, nie 403 (nie zdradzamy, że istnieje).
 */
@Service
@Transactional
public class ProfileService {

    /** Limit przeciw nadużyciom (np. masowe tworzenie profili). */
    static final int MAX_DEPENDENTS = 10;

    private final PersonProfileRepository profiles;
    private final AppUserRepository users;
    private final LabelService labelService;
    private final ProfileMapper mapper;

    ProfileService(PersonProfileRepository profiles, AppUserRepository users, LabelService labelService,
                   ProfileMapper mapper) {
        this.profiles = profiles;
        this.users = users;
        this.labelService = labelService;
        this.mapper = mapper;
    }

    /** Wołane przy rejestracji (email i Google) - pusty profil własny z nazwą wyświetlaną. */
    public void createSelfProfile(UUID userId, String displayName) {
        profiles.save(PersonProfile.self(userId, displayName));
    }

    // ---------- profil własny ----------

    @Transactional(readOnly = true)
    public ProfileDto getOwn(UUID userId) {
        return mapper.toDto(profiles.requireSelf(userId), labelService.dictionary());
    }

    public ProfileDto updateOwn(UUID userId, SelfProfileRequest request) {
        AppUser user = users.requireById(userId);
        PersonProfile profile = profiles.requireSelf(userId);
        Map<String, Label> dictionary = labelService.dictionary();

        applyLabels(profile, request.labels(), user);
        profile.setDisplayName(request.displayName().trim());
        profile.setNeedsVisibleToGroups(Boolean.TRUE.equals(request.needsVisibleToGroups()));
        applyCommon(profile, request.birthYear(), request.maxBudget(), request.languages(), request.note());
        return mapper.toDto(profiles.saveAndFlush(profile), dictionary);
    }

    // ---------- podopieczni ----------

    @Transactional(readOnly = true)
    public List<ProfileDto> listDependents(UUID userId) {
        users.requireById(userId);
        Map<String, Label> dictionary = labelService.dictionary();
        return profiles.findByGuardianUserIdOrderByCreatedAtAscIdAsc(userId).stream()
                .map(profile -> mapper.toDto(profile, dictionary))
                .toList();
    }

    public ProfileDto createDependent(UUID userId, DependentRequest request) {
        AppUser user = users.requireById(userId);
        if (profiles.countByGuardianUserId(userId) >= MAX_DEPENDENTS) {
            throw ApiException.conflict("DEPENDENT_LIMIT",
                    "Można mieć najwyżej " + MAX_DEPENDENTS + " podopiecznych.");
        }
        PersonProfile profile = PersonProfile.dependent(userId, request.displayName().trim(), request.relation());
        applyLabels(profile, request.labels(), user);
        applyCommon(profile, request.birthYear(), request.maxBudget(), request.languages(), request.note());
        return mapper.toDto(profiles.saveAndFlush(profile), labelService.dictionary());
    }

    @Transactional(readOnly = true)
    public ProfileDto getDependent(UUID userId, UUID dependentId) {
        return mapper.toDto(requireDependent(userId, dependentId), labelService.dictionary());
    }

    public ProfileDto updateDependent(UUID userId, UUID dependentId, DependentRequest request) {
        AppUser user = users.requireById(userId);
        PersonProfile profile = requireDependent(userId, dependentId);
        applyLabels(profile, request.labels(), user);
        profile.setDisplayName(request.displayName().trim());
        profile.setRelation(request.relation());
        applyCommon(profile, request.birthYear(), request.maxBudget(), request.languages(), request.note());
        return mapper.toDto(profiles.saveAndFlush(profile), labelService.dictionary());
    }

    /** Członkostwa podopiecznego w grupach znikają kaskadowo (FK ON DELETE CASCADE). */
    public void deleteDependent(UUID userId, UUID dependentId) {
        profiles.delete(requireDependent(userId, dependentId));
    }

    private PersonProfile requireDependent(UUID userId, UUID dependentId) {
        return profiles.findByIdAndGuardianUserId(dependentId, userId)
                .orElseThrow(() -> ApiException.notFound("Nie znaleziono podopiecznego"));
    }

    // ---------- wspólne ----------

    /**
     * Etykiety: nieznane kody -> 400 z listą; etykieta NEED bez zgody zdrowotnej konta -> 409
     * (frontend pokazuje wtedy checkbox zgody i ponawia zapis).
     */
    private void applyLabels(PersonProfile profile, List<String> codes, AppUser user) {
        List<Label> labels = labelService.requireKnown(codes == null ? List.of() : codes);
        boolean hasNeed = labels.stream().anyMatch(label -> label.getType() == LabelType.NEED);
        if (hasNeed && !user.hasHealthDataConsent()) {
            throw ApiException.conflict("HEALTH_DATA_CONSENT_REQUIRED",
                    "Zapisanie ograniczeń zdrowotnych wymaga zgody na przetwarzanie danych o zdrowiu "
                            + "(POST /api/me/consents/health-data).");
        }
        profile.replaceLabels(labels.stream().map(Label::getCode).collect(Collectors.toCollection(LinkedHashSet::new)));
    }

    private void applyCommon(PersonProfile profile, Integer birthYear, BigDecimal maxBudget,
                             List<String> languages, String note) {
        if (birthYear != null && birthYear > mapper.currentYear()) {
            throw ApiException.badRequest("INVALID_BIRTH_YEAR", "Rok urodzenia nie może być z przyszłości.");
        }
        profile.setBirthYear(birthYear);
        profile.setMaxBudget(maxBudget);
        profile.setLanguages(normalizeLanguages(languages));
        profile.setNote(note == null || note.isBlank() ? null : note.trim());
    }

    private static String[] normalizeLanguages(List<String> languages) {
        if (languages == null) {
            return new String[0];
        }
        Set<String> normalized = new LinkedHashSet<>();
        languages.forEach(language -> normalized.add(language.trim().toLowerCase(Locale.ROOT)));
        return normalized.toArray(String[]::new);
    }
}

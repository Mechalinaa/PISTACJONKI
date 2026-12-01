package pl.smartapp.backend.profiles;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.auth.AppUser;
import pl.smartapp.backend.auth.AppUserRepository;
import pl.smartapp.backend.groups.GroupService;
import pl.smartapp.backend.labels.LabelService;
import pl.smartapp.backend.profiles.dto.ConsentDto;
import pl.smartapp.backend.profiles.dto.MeDto;

import java.time.Clock;
import java.util.UUID;

/**
 * Konto zalogowanego użytkownika: /api/me, zgoda na dane o zdrowiu, usunięcie konta.
 */
@Slf4j
@Service
@Transactional
public class AccountService {

    private final AppUserRepository users;
    private final PersonProfileRepository profiles;
    private final GroupService groupService;
    private final LabelService labelService;
    private final ProfileMapper mapper;
    private final Clock clock;

    AccountService(AppUserRepository users, PersonProfileRepository profiles, GroupService groupService,
                   LabelService labelService, ProfileMapper mapper, Clock clock) {
        this.users = users;
        this.profiles = profiles;
        this.groupService = groupService;
        this.labelService = labelService;
        this.mapper = mapper;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public MeDto me(UUID userId) {
        AppUser user = users.requireById(userId);
        PersonProfile self = profiles.requireSelf(userId);
        return new MeDto(user.getId(), user.getEmail(), user.getPasswordHash() != null, user.getGoogleSub() != null,
                user.hasHealthDataConsent(), user.getHealthDataConsentAt(),
                mapper.toDto(self, labelService.dictionary()));
    }

    /** Ponowne wyrażenie zgody nie zmienia daty pierwszej zgody. */
    public ConsentDto giveHealthDataConsent(UUID userId) {
        AppUser user = users.requireById(userId);
        if (user.getHealthDataConsentAt() == null) {
            user.setHealthDataConsentAt(clock.instant());
        }
        return new ConsentDto(true, user.getHealthDataConsentAt());
    }

    /** Wycofanie zgody usuwa etykiety NEED z profilu własnego i wszystkich podopiecznych (RODO art. 7 ust. 3). */
    public ConsentDto withdrawHealthDataConsent(UUID userId) {
        AppUser user = users.requireById(userId);
        user.setHealthDataConsentAt(null);
        users.saveAndFlush(user);
        int removed = profiles.deleteNeedLabelsOfAccount(userId);
        log.info("Konto {} wycofało zgodę zdrowotną, usunięto {} etykiet NEED", userId, removed);
        return new ConsentDto(false, null);
    }

    /**
     * Usuwa konto, profil własny, podopiecznych i wszystkie członkostwa (FK ON DELETE CASCADE).
     * Wcześniej, w tej samej transakcji, grupy, których użytkownik był właścicielem, przechodzą
     * na najdłużej obecnego innego użytkownika albo są usuwane.
     */
    public void deleteAccount(UUID userId) {
        users.requireById(userId);
        groupService.leaveAllGroups(userId);
        users.deleteById(userId);
        users.flush();
        log.info("Usunięto konto {}", userId);
    }
}

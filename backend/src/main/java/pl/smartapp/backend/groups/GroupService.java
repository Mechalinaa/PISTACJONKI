package pl.smartapp.backend.groups;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pl.smartapp.backend.common.error.ApiException;
import pl.smartapp.backend.groups.dto.GroupDetailsDto;
import pl.smartapp.backend.groups.dto.GroupMemberDto;
import pl.smartapp.backend.groups.dto.GroupSummaryDto;
import pl.smartapp.backend.groups.dto.InviteCodeDto;
import pl.smartapp.backend.labels.Label;
import pl.smartapp.backend.labels.LabelService;
import pl.smartapp.backend.labels.LabelType;
import pl.smartapp.backend.profiles.PersonProfile;
import pl.smartapp.backend.profiles.PersonProfileRepository;
import pl.smartapp.backend.profiles.ProfileMapper;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Grupy i członkostwa. Zasady:
 *  - członkami są profile osób; użytkownik "jest w grupie" = jego profil własny jest członkiem;
 *  - grupa, w której nie jestem, = 404 (nie zdradzamy, że istnieje); jestem członkiem, ale brak uprawnień = 403;
 *  - użytkownik wychodzi (lub jest usuwany) zawsze razem ze swoimi podopiecznymi;
 *  - gdy odchodzi właściciel, właścicielem zostaje najdłużej obecny użytkownik, a gdy go nie ma - grupa jest usuwana.
 */
@Slf4j
@Service
@Transactional
public class GroupService {

    static final int MAX_MEMBERS = 20;
    static final Duration INVITE_VALIDITY = Duration.ofDays(7);
    /** Bez znaków łatwych do pomylenia przy dyktowaniu i przepisywaniu: 0/O, 1/I/L. */
    static final String INVITE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    static final int INVITE_LENGTH = 8;

    private static final String GROUP_NOT_FOUND = "Nie znaleziono grupy";

    private final UserGroupRepository groups;
    private final GroupMemberRepository members;
    private final PersonProfileRepository profiles;
    private final LabelService labelService;
    private final ProfileMapper profileMapper;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    GroupService(UserGroupRepository groups, GroupMemberRepository members, PersonProfileRepository profiles,
                 LabelService labelService, ProfileMapper profileMapper, Clock clock) {
        this.groups = groups;
        this.members = members;
        this.profiles = profiles;
        this.labelService = labelService;
        this.profileMapper = profileMapper;
        this.clock = clock;
    }

    // ---------- odczyt ----------

    @Transactional(readOnly = true)
    public List<GroupSummaryDto> list(UUID userId) {
        PersonProfile self = profiles.requireSelf(userId);
        List<GroupMember> memberships = members.findByProfileIdOrderByJoinedAtAsc(self.getId());
        Map<UUID, UserGroup> byId = groups.findAllById(memberships.stream().map(GroupMember::getGroupId).toList())
                .stream().collect(Collectors.toMap(UserGroup::getId, Function.identity()));
        return memberships.stream()
                .map(m -> {
                    UserGroup group = byId.get(m.getGroupId());
                    return new GroupSummaryDto(group.getId(), group.getName(), m.getRole().name(),
                            members.countByGroupId(group.getId()), group.getCreatedAt());
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public GroupDetailsDto get(UUID userId, UUID groupId) {
        Access access = requireMember(userId, groupId);
        return details(userId, access.group(), access.membership());
    }

    // ---------- zarządzanie grupą (właściciel) ----------

    public GroupDetailsDto create(UUID userId, String name) {
        PersonProfile self = profiles.requireSelf(userId);
        UserGroup group = groups.saveAndFlush(new UserGroup(name.trim()));
        GroupMember owner = members.saveAndFlush(new GroupMember(group.getId(), self.getId(), GroupRole.OWNER, clock.instant()));
        return details(userId, group, owner);
    }

    public GroupDetailsDto rename(UUID userId, UUID groupId, String name) {
        Access access = requireOwner(userId, groupId);
        access.group().setName(name.trim());
        groups.saveAndFlush(access.group());
        return details(userId, access.group(), access.membership());
    }

    /** Członkostwa znikają kaskadowo (FK ON DELETE CASCADE). */
    public void delete(UUID userId, UUID groupId) {
        requireOwner(userId, groupId);
        groups.deleteById(groupId);
    }

    /** Nowy kod unieważnia poprzedni (jedna kolumna invite_code na grupę). */
    public InviteCodeDto newInviteCode(UUID userId, UUID groupId) {
        UserGroup group = requireOwner(userId, groupId).group();
        group.setInviteCode(generateUniqueCode());
        group.setInviteCodeExpiresAt(clock.instant().plus(INVITE_VALIDITY));
        groups.saveAndFlush(group);
        return new InviteCodeDto(group.getInviteCode(), group.getInviteCodeExpiresAt());
    }

    // ---------- członkostwa ----------

    /** Dołączenie profilem własnym. Ponowne dołączenie do grupy, w której już jestem, nic nie zmienia (200). */
    public GroupDetailsDto join(UUID userId, String rawCode) {
        PersonProfile self = profiles.requireSelf(userId);
        String code = normalizeCode(rawCode);
        UserGroup group = (code == null ? null : groups.findByInviteCode(code).orElse(null));
        if (group == null) {
            throw ApiException.of(HttpStatus.NOT_FOUND, "INVITE_CODE_INVALID",
                    "Nieprawidłowy kod zaproszenia. Sprawdź, czy został dobrze przepisany.");
        }
        GroupMember existing = members.findByGroupIdAndProfileId(group.getId(), self.getId()).orElse(null);
        if (existing != null) {
            return details(userId, group, existing);
        }
        if (!clock.instant().isBefore(group.getInviteCodeExpiresAt())) {
            throw ApiException.of(HttpStatus.GONE, "INVITE_CODE_EXPIRED",
                    "Kod zaproszenia wygasł. Poproś właściciela grupy o nowy.");
        }
        requireFreeSlot(group.getId());
        GroupMember membership = members.saveAndFlush(
                new GroupMember(group.getId(), self.getId(), GroupRole.MEMBER, clock.instant()));
        return details(userId, group, membership);
    }

    /** Opiekun dodaje swojego podopiecznego do grupy, w której sam jest. Cudzy / nieistniejący podopieczny = 404. */
    public GroupDetailsDto addDependent(UUID userId, UUID groupId, UUID profileId) {
        Access access = requireMember(userId, groupId);
        profiles.findByIdAndGuardianUserId(profileId, userId)
                .orElseThrow(() -> ApiException.notFound("Nie znaleziono podopiecznego"));
        if (!members.existsByGroupIdAndProfileId(groupId, profileId)) {
            requireFreeSlot(groupId);
            members.saveAndFlush(new GroupMember(groupId, profileId, GroupRole.MEMBER, clock.instant()));
        }
        return details(userId, access.group(), access.membership());
    }

    /**
     * Usunięcie członka: właściciel może usunąć każdego (użytkownika razem z jego podopiecznymi),
     * opiekun - swojego podopiecznego. Siebie usuwa się przez /leave.
     */
    public void removeMember(UUID userId, UUID groupId, UUID profileId) {
        Access access = requireMember(userId, groupId);
        if (access.self().getId().equals(profileId)) {
            throw ApiException.badRequest("USE_LEAVE", "Aby wyjść z grupy, użyj POST /api/groups/{id}/leave.");
        }
        PersonProfile target = members.findByGroupIdAndProfileId(groupId, profileId)
                .flatMap(m -> profiles.findById(m.getProfileId()))
                .orElseThrow(() -> ApiException.notFound("Nie znaleziono członka grupy"));

        boolean isMyDependent = target.isDependent() && userId.equals(target.getGuardianUserId());
        if (!access.membership().isOwner() && !isMyDependent) {
            throw ApiException.forbidden("Tylko właściciel grupy albo opiekun podopiecznego może usunąć członka.");
        }
        List<UUID> toRemove = new ArrayList<>();
        toRemove.add(target.getId());
        if (!target.isDependent()) {
            toRemove.addAll(members.findDependentIdsInGroup(groupId, target.getUserId()));
        }
        members.deleteMembers(groupId, toRemove);
    }

    public void leave(UUID userId, UUID groupId) {
        Access access = requireMember(userId, groupId);
        leave(userId, access.self(), access.membership());
    }

    /** Przy usuwaniu konta: wyjście ze wszystkich grup (z przekazaniem własności). */
    public void leaveAllGroups(UUID userId) {
        PersonProfile self = profiles.requireSelf(userId);
        for (GroupMember membership : members.findByProfileIdOrderByJoinedAtAsc(self.getId())) {
            leave(userId, self, membership);
        }
    }

    private void leave(UUID userId, PersonProfile self, GroupMember membership) {
        UUID groupId = membership.getGroupId();
        boolean wasOwner = membership.isOwner();
        List<UUID> toRemove = new ArrayList<>(members.findDependentIdsInGroup(groupId, userId));
        toRemove.add(self.getId());
        members.deleteMembers(groupId, toRemove); // bulk: najpierw usuwamy starego OWNER-a (indeks "jeden OWNER")

        if (wasOwner) {
            List<GroupMember> candidates = members.findUserMembersByJoinOrder(groupId);
            if (candidates.isEmpty()) {
                groups.deleteById(groupId);
                log.info("Grupa {} usunięta - nie został w niej żaden użytkownik", groupId);
            } else {
                members.promoteToOwner(groupId, candidates.getFirst().getProfileId());
            }
        }
    }

    // ---------- pomocnicze ----------

    private record Access(PersonProfile self, UserGroup group, GroupMember membership) {
    }

    private Access requireMember(UUID userId, UUID groupId) {
        PersonProfile self = profiles.requireSelf(userId);
        GroupMember membership = members.findByGroupIdAndProfileId(groupId, self.getId())
                .orElseThrow(() -> ApiException.notFound(GROUP_NOT_FOUND));
        UserGroup group = groups.findById(groupId).orElseThrow(() -> ApiException.notFound(GROUP_NOT_FOUND));
        return new Access(self, group, membership);
    }

    private Access requireOwner(UUID userId, UUID groupId) {
        Access access = requireMember(userId, groupId);
        if (!access.membership().isOwner()) {
            throw ApiException.forbidden("Tę operację może wykonać tylko właściciel grupy.");
        }
        return access;
    }

    private void requireFreeSlot(UUID groupId) {
        if (members.countByGroupId(groupId) >= MAX_MEMBERS) {
            throw ApiException.conflict("GROUP_FULL", "Grupa może mieć najwyżej " + MAX_MEMBERS + " członków.");
        }
    }

    private GroupDetailsDto details(UUID viewerUserId, UserGroup group, GroupMember viewerMembership) {
        List<GroupMember> memberships = members.findByGroupIdOrderByJoinedAtAscProfileIdAsc(group.getId());
        Map<UUID, PersonProfile> byId = profiles.findAllById(memberships.stream().map(GroupMember::getProfileId).toList())
                .stream().collect(Collectors.toMap(PersonProfile::getId, Function.identity()));
        // userId opiekuna -> id jego profilu własnego (opiekun zawsze jest w tej samej grupie co podopieczny)
        Map<UUID, UUID> selfProfileByUser = byId.values().stream()
                .filter(p -> !p.isDependent())
                .collect(Collectors.toMap(PersonProfile::getUserId, PersonProfile::getId));
        Map<String, Label> dictionary = labelService.dictionary();

        // Kolejność: właściciel, potem według dołączenia - stabilna dla UI.
        List<GroupMemberDto> memberDtos = memberships.stream()
                .sorted(Comparator.comparing((GroupMember m) -> !m.isOwner()))
                .map(m -> memberView(viewerUserId, byId.get(m.getProfileId()), m, selfProfileByUser, dictionary))
                .toList();

        InviteCodeDto invite = null;
        if (viewerMembership.isOwner() && group.getInviteCode() != null
                && clock.instant().isBefore(group.getInviteCodeExpiresAt())) {
            invite = new InviteCodeDto(group.getInviteCode(), group.getInviteCodeExpiresAt());
        }
        return new GroupDetailsDto(group.getId(), group.getName(), viewerMembership.getRole().name(),
                group.getCreatedAt(), invite, memberDtos);
    }

    /** Reguły widoczności - jedyne miejsce, które decyduje, co inni członkowie widzą z profilu. */
    private GroupMemberDto memberView(UUID viewerUserId, PersonProfile profile, GroupMember membership,
                                      Map<UUID, UUID> selfProfileByUser, Map<String, Label> dictionary) {
        boolean mine = viewerUserId.equals(profile.managingUserId());
        boolean full = mine || profile.isDependent();
        boolean needsVisible = full || profile.isNeedsVisibleToGroups();
        return new GroupMemberDto(
                profile.getId(),
                profile.getDisplayName(),
                profile.getKind().name(),
                profile.getRelation() == null ? null : profile.getRelation().name(),
                profileMapper.ageOf(profile),
                membership.getRole().name(),
                membership.getJoinedAt(),
                profile.isDependent() ? selfProfileByUser.get(profile.getGuardianUserId()) : null,
                mine,
                full ? "FULL" : "LIMITED",
                codesOfType(profile, LabelType.INTEREST, dictionary),
                codesOfType(profile, LabelType.PREFERENCE, dictionary),
                needsVisible ? codesOfType(profile, LabelType.NEED, dictionary) : null,
                !needsVisible,
                List.of(profile.getLanguages()),
                full ? profile.getMaxBudget() : null,
                full ? profile.getNote() : null);
    }

    private static List<String> codesOfType(PersonProfile profile, LabelType type, Map<String, Label> dictionary) {
        return ProfileMapper.sortedCodes(profile.getLabelCodes(), dictionary).stream()
                .filter(code -> dictionary.get(code).getType() == type)
                .toList();
    }

    private String generateUniqueCode() {
        for (int attempt = 0; attempt < 10; attempt++) {
            StringBuilder code = new StringBuilder(INVITE_LENGTH);
            for (int i = 0; i < INVITE_LENGTH; i++) {
                code.append(INVITE_ALPHABET.charAt(random.nextInt(INVITE_ALPHABET.length())));
            }
            if (!groups.existsByInviteCode(code.toString())) {
                return code.toString();
            }
        }
        throw new IllegalStateException("Nie udało się wygenerować unikalnego kodu zaproszenia");
    }

    /** "abcd-efgh " -> "ABCDEFGH"; null, gdy po normalizacji kod nie może być poprawny. */
    static String normalizeCode(String raw) {
        String code = raw.trim().toUpperCase(Locale.ROOT).replaceAll("[\\s-]", "");
        if (code.length() != INVITE_LENGTH || !code.chars().allMatch(c -> INVITE_ALPHABET.indexOf(c) >= 0)) {
            return null;
        }
        return code;
    }
}

package pl.smartapp.backend.groups;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;
import pl.smartapp.backend.groups.dto.AddMemberRequest;
import pl.smartapp.backend.groups.dto.GroupDetailsDto;
import pl.smartapp.backend.groups.dto.GroupNameRequest;
import pl.smartapp.backend.groups.dto.GroupSummaryDto;
import pl.smartapp.backend.groups.dto.InviteCodeDto;
import pl.smartapp.backend.groups.dto.JoinGroupRequest;

import java.util.List;
import java.util.UUID;

/** Grupy - tylko dla zalogowanych. Uprawnienia (członek / właściciel / opiekun) sprawdza GroupService. */
@RestController
@RequestMapping("/api/groups")
class GroupController {

    private final GroupService groupService;

    GroupController(GroupService groupService) {
        this.groupService = groupService;
    }

    @GetMapping
    List<GroupSummaryDto> list(@AuthenticationPrincipal Jwt jwt) {
        return groupService.list(CurrentUser.id(jwt));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    GroupDetailsDto create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody GroupNameRequest request) {
        return groupService.create(CurrentUser.id(jwt), request.name());
    }

    @PostMapping("/join")
    GroupDetailsDto join(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody JoinGroupRequest request) {
        return groupService.join(CurrentUser.id(jwt), request.code());
    }

    @GetMapping("/{id}")
    GroupDetailsDto get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return groupService.get(CurrentUser.id(jwt), id);
    }

    @PatchMapping("/{id}")
    GroupDetailsDto rename(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                           @Valid @RequestBody GroupNameRequest request) {
        return groupService.rename(CurrentUser.id(jwt), id, request.name());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        groupService.delete(CurrentUser.id(jwt), id);
    }

    @PostMapping("/{id}/invite-code")
    InviteCodeDto newInviteCode(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return groupService.newInviteCode(CurrentUser.id(jwt), id);
    }

    @PostMapping("/{id}/members")
    GroupDetailsDto addDependent(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                 @Valid @RequestBody AddMemberRequest request) {
        return groupService.addDependent(CurrentUser.id(jwt), id, request.profileId());
    }

    @DeleteMapping("/{id}/members/{profileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeMember(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id, @PathVariable UUID profileId) {
        groupService.removeMember(CurrentUser.id(jwt), id, profileId);
    }

    @PostMapping("/{id}/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        groupService.leave(CurrentUser.id(jwt), id);
    }
}

package pl.smartapp.backend.profiles;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pl.smartapp.backend.auth.CurrentUser;
import pl.smartapp.backend.profiles.dto.ConsentDto;
import pl.smartapp.backend.profiles.dto.DependentRequest;
import pl.smartapp.backend.profiles.dto.MeDto;
import pl.smartapp.backend.profiles.dto.ProfileDto;
import pl.smartapp.backend.profiles.dto.SelfProfileRequest;

import java.util.List;
import java.util.UUID;

/** Wszystko pod /api/me dotyczy wyłącznie zalogowanego użytkownika (id z tokenu, nigdy z URL-a). */
@RestController
@RequestMapping("/api/me")
class MeController {

    private final AccountService accountService;
    private final ProfileService profileService;

    MeController(AccountService accountService, ProfileService profileService) {
        this.accountService = accountService;
        this.profileService = profileService;
    }

    @GetMapping
    MeDto me(@AuthenticationPrincipal Jwt jwt) {
        return accountService.me(CurrentUser.id(jwt));
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteAccount(@AuthenticationPrincipal Jwt jwt) {
        accountService.deleteAccount(CurrentUser.id(jwt));
    }

    @PostMapping("/consents/health-data")
    ConsentDto giveConsent(@AuthenticationPrincipal Jwt jwt) {
        return accountService.giveHealthDataConsent(CurrentUser.id(jwt));
    }

    @DeleteMapping("/consents/health-data")
    ConsentDto withdrawConsent(@AuthenticationPrincipal Jwt jwt) {
        return accountService.withdrawHealthDataConsent(CurrentUser.id(jwt));
    }

    @GetMapping("/profile")
    ProfileDto getProfile(@AuthenticationPrincipal Jwt jwt) {
        return profileService.getOwn(CurrentUser.id(jwt));
    }

    @PutMapping("/profile")
    ProfileDto updateProfile(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody SelfProfileRequest request) {
        return profileService.updateOwn(CurrentUser.id(jwt), request);
    }

    @GetMapping("/dependents")
    List<ProfileDto> listDependents(@AuthenticationPrincipal Jwt jwt) {
        return profileService.listDependents(CurrentUser.id(jwt));
    }

    @PostMapping("/dependents")
    @ResponseStatus(HttpStatus.CREATED)
    ProfileDto createDependent(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody DependentRequest request) {
        return profileService.createDependent(CurrentUser.id(jwt), request);
    }

    @GetMapping("/dependents/{id}")
    ProfileDto getDependent(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return profileService.getDependent(CurrentUser.id(jwt), id);
    }

    @PutMapping("/dependents/{id}")
    ProfileDto updateDependent(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                               @Valid @RequestBody DependentRequest request) {
        return profileService.updateDependent(CurrentUser.id(jwt), id, request);
    }

    @DeleteMapping("/dependents/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteDependent(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        profileService.deleteDependent(CurrentUser.id(jwt), id);
    }
}

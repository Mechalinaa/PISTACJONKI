package pl.smartapp.backend.groups.dto;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Id podopiecznego zalogowanego użytkownika (tylko podopiecznych dodaje się ręcznie - użytkownicy dołączają kodem). */
public record AddMemberRequest(
        @NotNull UUID profileId
) {
}

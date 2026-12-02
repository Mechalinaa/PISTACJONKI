package pl.smartapp.backend.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import pl.smartapp.backend.common.error.ApiException;

import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    Optional<AppUser> findByEmail(String email);

    Optional<AppUser> findByGoogleSub(String googleSub);

    boolean existsByEmail(String email);

    /** Sprawdzane przy każdym tokenie (JwtConfig) - zapytanie po kluczu głównym. */
    boolean existsByIdAndActiveFalse(UUID id);

    /**
     * Konto z ważnego tokenu mogło zostać w międzyczasie usunięte (JWT jest bezstanowy, ważny 24 h).
     * Wtedy 401 - klient ma usunąć token, tak jak przy wygaśnięciu.
     */
    default AppUser requireById(UUID id) {
        return findById(id).orElseThrow(() ->
                ApiException.unauthorized("ACCOUNT_NOT_FOUND", "Konto nie istnieje. Zaloguj się ponownie."));
    }
}

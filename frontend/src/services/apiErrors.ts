// Przyjazne komunikaty dla kodów błędów z PROFILES_API.md (sekcja 9).
// Logika opiera się na `code`, nigdy na polskim polu `detail` z backendu.

import { ApiError, NETWORK_ERROR, VALIDATION_ERROR } from './apiClient'

const MESSAGES: Record<string, string> = {
    [NETWORK_ERROR]: 'Brak połączenia z serwerem. Sprawdź internet albo spróbuj za chwilę.',
    UNAUTHORIZED: 'Sesja wygasła. Zaloguj się ponownie.',
    ACCOUNT_NOT_FOUND: 'To konto już nie istnieje. Zaloguj się ponownie.',
    FORBIDDEN: 'Nie masz uprawnień do tej operacji.',
    NOT_FOUND: 'Nie znaleziono – element mógł zostać usunięty.',
    CONFLICT: 'Dane zmieniły się w międzyczasie. Odśwież stronę i spróbuj ponownie.',
    BAD_CREDENTIALS: 'Nieprawidłowy email lub hasło.',
    ACCOUNT_DISABLED: 'To konto jest nieaktywne. Skontaktuj się z administratorem.',
    DATABASE_UNAVAILABLE: 'Serwer ma chwilowy problem z bazą danych. Spróbuj ponownie za chwilę.',
    EMAIL_TAKEN: 'Konto z tym adresem email już istnieje. Zaloguj się.',
    PASSWORD_TOO_LONG: 'Hasło jest za długie (maksymalnie 72 znaki).',
    INVALID_GOOGLE_TOKEN: 'Logowanie przez Google nie powiodło się. Spróbuj ponownie.',
    GOOGLE_EMAIL_NOT_VERIFIED: 'Adres email w koncie Google nie jest zweryfikowany.',
    GOOGLE_ACCOUNT_MISMATCH: 'Ten email jest już połączony z innym kontem Google.',
    GOOGLE_LOGIN_DISABLED: 'Logowanie przez Google jest teraz niedostępne.',
    UNKNOWN_LABELS: 'Niektóre wybrane etykiety nie są już dostępne.',
    INVALID_BIRTH_YEAR: 'Rok urodzenia nie może być z przyszłości.',
    HEALTH_DATA_CONSENT_REQUIRED: 'Zapisanie potrzeb zdrowotnych wymaga Twojej zgody.',
    DEPENDENT_LIMIT: 'Osiągnięto limit 10 podopiecznych na konto.',
    GROUP_FULL: 'Ta grupa jest pełna (maksymalnie 20 osób).',
    INVITE_CODE_INVALID: 'Ten kod zaproszenia jest nieprawidłowy albo został unieważniony.',
    INVITE_CODE_EXPIRED: 'Ten kod zaproszenia wygasł. Poproś właściciela grupy o nowy.',
    USE_LEAVE: 'Aby opuścić grupę, użyj przycisku „Opuść grupę”.',
    NO_PROFILES: 'Wybierz co najmniej jedną osobę.',
    UNSUPPORTED_LANGUAGE: 'Ten język nie jest obsługiwany.',
    [VALIDATION_ERROR]: 'Popraw zaznaczone pola formularza.',
}

// Nazwy pól z backendu → polskie etykiety (do błędów walidacji 400)
const FIELD_NAMES: Record<string, string> = {
    email: 'Email',
    password: 'Hasło',
    displayName: 'Nazwa',
    relation: 'Relacja',
    birthYear: 'Rok urodzenia',
    maxBudget: 'Budżet',
    languages: 'Języki',
    labels: 'Etykiety',
    note: 'Notatka',
    name: 'Nazwa grupy',
    code: 'Kod',
}

export function describeApiError(error: unknown): string {
    if (!(error instanceof ApiError)) return 'Coś poszło nie tak. Spróbuj ponownie.'
    // Znany kod ma pierwszeństwo także przy 5xx (np. 503 DATABASE_UNAVAILABLE, GOOGLE_LOGIN_DISABLED)
    const known = MESSAGES[error.code]
    if (known) return known
    if (error.status >= 500) return 'Serwer ma chwilowy problem. Spróbuj ponownie za chwilę.'
    return 'Coś poszło nie tak. Spróbuj ponownie.'
}

// Nazwy pól, które backend uznał za błędne, np. ["Nazwa", "Rok urodzenia"]
export function describeFieldErrors(error: unknown): string[] {
    if (!(error instanceof ApiError)) return []
    const fields = error.fieldErrors.map((entry) => {
        const field = entry.split(':')[0].split('[')[0].trim()
        return FIELD_NAMES[field] ?? field
    })
    return [...new Set(fields)]
}

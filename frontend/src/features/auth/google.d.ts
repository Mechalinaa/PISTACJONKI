// Minimalne typy biblioteki Google Identity Services (https://accounts.google.com/gsi/client)

export {}

declare global {
    interface GoogleCredentialResponse {
        credential: string // ID token (JWT od Google) – wysyłamy go do POST /api/auth/google
    }

    interface GoogleAccountsId {
        initialize(config: {
            client_id: string
            callback: (response: GoogleCredentialResponse) => void
        }): void
        renderButton(element: HTMLElement, options: Record<string, string | number>): void
    }

    interface Window {
        google?: { accounts: { id: GoogleAccountsId } }
    }
}

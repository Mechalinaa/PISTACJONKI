// Gdzie w rozmowie pokazać blok kart z display_recommended_events.
// Agent zwykle wywołuje narzędzie ZANIM powie, co poleca – karty mają się pojawić PO jego wypowiedzi.
//
// afterIndex = liczba wiadomości w chwili wywołania narzędzia. Zwraca pozycję (wstaw po `pozycja` wiadomościach):
// - po pierwszej wypowiedzi agenta, która przyszła po wywołaniu,
// - jeśli zamiast agenta odezwał się użytkownik – przed jego wiadomością (agent nic nie powiedział),
// - jeśli nic jeszcze nie przyszło: null (czekamy na tekst agenta), a po zakończonej rozmowie – na końcu.

export interface TranscriptRole {
    role: 'agent' | 'user'
}

export function recommendationPosition(
    transcript: TranscriptRole[],
    afterIndex: number,
    conversationActive: boolean
): number | null {
    for (let index = Math.max(0, afterIndex); index < transcript.length; index++) {
        if (transcript[index].role === 'agent') return index + 1
        if (transcript[index].role === 'user') return index
    }
    return conversationActive ? null : transcript.length
}

import { describe, expect, it } from 'vitest'

import { recommendationPosition } from './recommendationPosition'

const user = { role: 'user' as const }
const agent = { role: 'agent' as const }

describe('recommendationPosition', () => {
    it('puts cards after the agent reply that follows the tool call', () => {
        // [user, (narzędzie), agent] → karty po agencie
        expect(recommendationPosition([user, agent], 1, true)).toBe(2)
    })

    it('waits for the agent text while the conversation is active', () => {
        expect(recommendationPosition([user], 1, true)).toBeNull()
    })

    it('shows cards at the end when the conversation ended without agent text', () => {
        expect(recommendationPosition([user], 1, false)).toBe(1)
    })

    it('shows cards before the next user message if the agent said nothing', () => {
        expect(recommendationPosition([user, user, agent], 1, true)).toBe(1)
    })
})

// Typy grup zgodne z PROFILES_API.md (sekcje 6–7).

import type { ProfileKind, Relation } from '../../profiles/types/profile'

export type GroupRole = 'OWNER' | 'MEMBER'

// FULL = cały profil (mój, mój podopieczny, dowolny podopieczny w grupie)
// LIMITED = profil własny innego użytkownika (część pól ukryta)
export type MemberVisibility = 'FULL' | 'LIMITED'

export interface InviteCode {
    code: string
    expiresAt: string
}

// Element listy GET /api/groups
export interface GroupSummary {
    id: string
    name: string
    myRole: GroupRole
    memberCount: number
    createdAt: string
}

export interface GroupMember {
    profileId: string
    displayName: string
    kind: ProfileKind
    relation: Relation | null
    age: number | null
    role: GroupRole
    joinedAt: string
    guardianProfileId: string | null // u podopiecznego: profil opiekuna w tej grupie
    mine: boolean // true = mogę edytować (mój profil albo mój podopieczny)
    visibility: MemberVisibility
    interests: string[]
    preferences: string[]
    needs: string[] | null // null = ukryte (needsHidden) – NIE znaczy „brak ograniczeń”
    needsHidden: boolean
    languages: string[]
    maxBudget: number | null // przy LIMITED zawsze null
    note: string | null // przy LIMITED zawsze null
}

// GET /api/groups/{id}
export interface GroupDetails {
    id: string
    name: string
    myRole: GroupRole
    createdAt: string
    invite: InviteCode | null // tylko właściciel i tylko aktywny kod
    members: GroupMember[]
}

// Punkt startu wpisany ręcznie („Skąd wyruszasz?”) albo wybrany z listy dzielnic.
//
// Źródło współrzędnych: GET /api/districts (środki dzielnic z OSM, słownik backendu).
// Nie wysyłamy wpisanego tekstu do zewnętrznego geokodera i niczego nie zgadujemy:
// tak jak backend (DistrictResolver) dopasowujemy tylko nazwę albo alias dzielnicy,
// także z przedrostkiem „Gdańsk” („Gdańsk Wrzeszcz”).

import { apiRequest } from '../../../services/apiClient'
import { USE_DEMO_DATA } from '../../../services/apiConfig'
import type { UserCoordinates } from '../types/event'

export interface District {
    id: string
    name: string
    aliases: string[]
    lat: number
    lng: number
}

// Punkt, od którego liczymy odległość
export interface StartPoint extends UserCoordinates {
    label: string
    source: 'device' | 'district'
}

export function fetchDistricts(): Promise<District[]> {
    // Tryb demo (brak VITE_API_URL): bez backendu względny adres trafiłby do serwera Vite i dał 404
    if (USE_DEMO_DATA) return Promise.resolve([])
    return apiRequest<District[]>('/api/districts')
}

const normalize = (text: string) =>
    text
        .toLowerCase()
        .normalize('NFD')
        .replace(/[̀-ͯ]/g, '')
        .replace(/ł/g, 'l')
        .replace(/[.,]/g, ' ')
        .replace(/\s+/g, ' ')
        .trim()

const CITY_PREFIX = 'gdansk '

export function districtPoint(district: District): StartPoint {
    return { lat: district.lat, lng: district.lng, label: district.name, source: 'district' }
}

// Tekst → punkt startu. Alias obejmujący kilka dzielnic („Wrzeszcz”, „Zaspa”) daje środek
// ich punktów – tak samo jak backend agenta. null = nie rozpoznano (bez zgadywania).
export function resolveStartPoint(text: string, districts: District[]): StartPoint | null {
    let query = normalize(text)
    if (!query) return null
    if (query.startsWith(CITY_PREFIX)) query = query.slice(CITY_PREFIX.length)

    const byName = districts.filter((district) => normalize(district.name) === query)
    const matches =
        byName.length > 0
            ? byName
            : districts.filter((district) => district.aliases.some((alias) => normalize(alias) === query))
    if (matches.length === 0) return null
    if (matches.length === 1) return districtPoint(matches[0])

    const alias = matches[0].aliases.find((a) => normalize(a) === query) ?? text.trim()
    return {
        lat: matches.reduce((sum, d) => sum + d.lat, 0) / matches.length,
        lng: matches.reduce((sum, d) => sum + d.lng, 0) / matches.length,
        label: alias,
        source: 'district',
    }
}

// Podpowiedzi do pola „Skąd wyruszasz?”: nazwy i aliasy, bez powtórzeń
export function districtSuggestions(districts: District[]): string[] {
    const names = new Set<string>()
    for (const district of districts) {
        names.add(district.name)
        district.aliases.forEach((alias) => names.add(alias))
    }
    return [...names].sort((a, b) => a.localeCompare(b, 'pl'))
}

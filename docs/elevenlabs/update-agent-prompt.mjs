// Dopisuje do agenta zmienne dynamiczne (w tym ui_language), fragment promptu z ELEVENLABS_AGENT.md §11.4
// i zezwolenie na override języka / pierwszej wiadomości (przełącznik PL/EN w aplikacji, §11.5)
// oraz przestawia adres istniejącego narzędzia search_events na podany backend.
//   node docs/elevenlabs/update-agent-prompt.mjs https://twoj-backend.example.com
import { readFileSync } from 'node:fs'
import { dirname, join } from 'node:path'
import { fileURLToPath } from 'node:url'

const here = dirname(fileURLToPath(import.meta.url))
const env = Object.fromEntries(
    readFileSync(join(here, '../../backend/.env'), 'utf8')
        .split(/\r?\n/)
        .filter((line) => /^[A-Z_]+=/.test(line))
        .map((line) => [line.slice(0, line.indexOf('=')), line.slice(line.indexOf('=') + 1).trim()])
)
const backendUrl = process.argv[2]?.replace(/\/$/, '')
if (!backendUrl?.startsWith('https://')) throw new Error('Podaj publiczny adres backendu (https://…).')
const headers = { 'xi-api-key': env.ELEVENLABS_API_KEY, 'Content-Type': 'application/json' }
const api = 'https://api.elevenlabs.io/v1/convai'

// Fragment promptu: blok ```...``` z sekcji 11.4
const docs = readFileSync(join(here, '../ELEVENLABS_AGENT.md'), 'utf8')
const section = docs.slice(docs.indexOf('### 11.4'))
const block = section.slice(section.indexOf('```') + 3, section.indexOf('```', section.indexOf('```') + 3)).trim()

// 1. search_events -> nowy adres (ścieżka bez zmian)
const tools = (await (await fetch(`${api}/tools`, { headers })).json()).tools ?? []
const search = tools.find((tool) => tool.tool_config?.name === 'search_events')
if (search) {
    const config = search.tool_config
    config.api_schema.url = config.api_schema.url.replace(/^https:\/\/[^/]+/, backendUrl)
    const response = await fetch(`${api}/tools/${search.id}`, { method: 'PATCH', headers, body: JSON.stringify({ tool_config: config }) })
    console.log(`search_events -> ${response.status} ${config.api_schema.url}`)
}

// 2. prompt i zmienne dynamiczne (wartości domyślne – start bez zmiennych też działa)
const agentUrl = `${api}/agents/${env.ELEVENLABS_AGENT_ID}`
const agent = await (await fetch(agentUrl, { headers })).json()
const current = agent.conversation_config.agent.prompt.prompt
const marker = 'PLANOWANIE DNIA I MÓJ DZIEŃ'
const base = current.includes(marker) ? current.slice(0, current.indexOf(marker)).trimEnd() : current.trimEnd()
const response = await fetch(agentUrl, {
    method: 'PATCH',
    headers,
    body: JSON.stringify({
        conversation_config: {
            agent: {
                prompt: { prompt: `${base}\n\n${block}\n` },
                dynamic_variables: {
                    dynamic_variable_placeholders: {
                        secret__user_token: '',
                        today: new Date().toISOString().slice(0, 10),
                        plan_date: new Date().toISOString().slice(0, 10),
                        conversation_mode: 'general',
                        user_status: 'guest',
                        ui_language: 'pl',
                        ui_language_name: 'Polish',
                    },
                },
            },
        },
        // Frontend może nadpisać język i pierwszą wiadomość (PL/EN z przełącznika w aplikacji),
        // gdy we frontend/.env.local jest VITE_ELEVENLABS_LANGUAGE_OVERRIDE=true. Bez tego zezwolenia
        // ElevenLabs odrzuca rozmowy z override.
        platform_settings: {
            overrides: {
                conversation_config_override: {
                    agent: { language: true, first_message: true },
                },
            },
        },
    }),
})
console.log(`agent -> ${response.status}${response.ok ? '' : ' ' + (await response.text())}`)

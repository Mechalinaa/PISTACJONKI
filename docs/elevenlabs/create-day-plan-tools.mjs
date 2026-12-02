// Tworzy w ElevenLabs narzędzia planowania dnia z day-plan-tools.json i (opcjonalnie) podpina je pod agenta.
//   node docs/elevenlabs/create-day-plan-tools.mjs https://twoj-backend.example.com           -> tylko tworzy narzędzia
//   node docs/elevenlabs/create-day-plan-tools.mjs https://twoj-backend.example.com --attach  -> dopina je do agenta
// Klucz i id agenta z backend/.env (ELEVENLABS_API_KEY, ELEVENLABS_AGENT_ID). Klucz nie jest wypisywany.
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
const [backendUrl, flag] = process.argv.slice(2)
if (!backendUrl?.startsWith('https://')) throw new Error('Podaj publiczny adres backendu (https://…), np. z tunelu.')
const headers = { 'xi-api-key': env.ELEVENLABS_API_KEY, 'Content-Type': 'application/json' }
const api = 'https://api.elevenlabs.io/v1/convai'

const definitions = JSON.parse(
    readFileSync(join(here, 'day-plan-tools.json'), 'utf8').replaceAll('{BACKEND_URL}', backendUrl.replace(/\/$/, ''))
)
// Ponowne uruchomienie aktualizuje istniejące narzędzia o tej samej nazwie (np. nowy adres tunelu)
const existing = (await (await fetch(`${api}/tools`, { headers })).json()).tools ?? []
const ids = []
for (const definition of definitions) {
    const found = existing.find((tool) => tool.tool_config?.name === definition.tool_config.name)
    const response = await fetch(found ? `${api}/tools/${found.id}` : `${api}/tools`, {
        method: found ? 'PATCH' : 'POST',
        headers,
        body: JSON.stringify(definition),
    })
    const body = await response.json()
    if (!response.ok) throw new Error(`${definition.tool_config.name}: ${response.status} ${JSON.stringify(body)}`)
    console.log(`${definition.tool_config.name} -> ${body.id}`)
    ids.push(body.id)
}

if (flag === '--attach') {
    const agentUrl = `${api}/agents/${env.ELEVENLABS_AGENT_ID}`
    const agent = await (await fetch(agentUrl, { headers })).json()
    const prompt = agent.conversation_config.agent.prompt
    const toolIds = [...new Set([...(prompt.tool_ids ?? []), ...ids])]
    const response = await fetch(agentUrl, {
        method: 'PATCH',
        headers,
        body: JSON.stringify({ conversation_config: { agent: { prompt: { tool_ids: toolIds } } } }),
    })
    if (!response.ok) throw new Error(`Podpięcie do agenta: ${response.status} ${await response.text()}`)
    console.log(`Agent ma teraz ${toolIds.length} narzędzi. Dopisz fragment promptu z docs/ELEVENLABS_AGENT.md §11.`)
}

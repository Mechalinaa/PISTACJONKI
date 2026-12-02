// Dekodowanie „encoded polyline” (format Google, precyzja 5) – tak OTP zwraca geometrię odcinków.

export function decodePolyline(encoded: string | null | undefined): [number, number][] {
    if (!encoded) return []
    const points: [number, number][] = []
    let index = 0
    let lat = 0
    let lng = 0
    while (index < encoded.length) {
        for (const axis of [0, 1]) {
            let result = 0
            let shift = 0
            let byte: number
            do {
                if (index >= encoded.length) return points
                byte = encoded.charCodeAt(index++) - 63
                result |= (byte & 0x1f) << shift
                shift += 5
            } while (byte >= 0x20)
            const delta = result & 1 ? ~(result >> 1) : result >> 1
            if (axis === 0) lat += delta
            else lng += delta
        }
        points.push([lat / 1e5, lng / 1e5])
    }
    return points
}

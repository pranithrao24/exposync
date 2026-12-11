import { encode } from 'uqr'

export type QrVectorData = {
  size: number
  path: string
}

/**
 * Generates an ISO 18004 QR vector path exclusively from a backend-issued opaque token.
 * Runs completely client-side via `uqr` (MIT) without third-party network calls.
 */
export function buildQrVector(token: string): QrVectorData {
  const trimmed = token.trim()
  if (!trimmed) {
    throw new Error('Cannot encode an empty attendance token.')
  }
  const encoded = encode(trimmed, { ecc: 'M', border: 4 })
  const commands: string[] = []
  for (let row = 0; row < encoded.size; row += 1) {
    const line = encoded.data[row]
    let runStart = -1
    for (let col = 0; col < encoded.size; col += 1) {
      if (line[col]) {
        if (runStart === -1) runStart = col
      } else if (runStart !== -1) {
        commands.push(`M${runStart} ${row}h${col - runStart}v1h-${col - runStart}z`)
        runStart = -1
      }
    }
    if (runStart !== -1) {
      commands.push(`M${runStart} ${row}h${encoded.size - runStart}v1h-${encoded.size - runStart}z`)
    }
  }
  return {
    size: encoded.size,
    path: commands.join(''),
  }
}

const LOCAL_DATE_TIME_RE =
  /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/

function pad2(value: number): string {
  return String(value).padStart(2, '0')
}

export function parseLocalDateTimeInput(localValue: string): Date | null {
  const trimmed = localValue.trim()
  const match = LOCAL_DATE_TIME_RE.exec(trimmed)
  if (!match) return null

  const year = Number(match[1])
  const month = Number(match[2])
  const day = Number(match[3])
  const hour = Number(match[4])
  const minute = Number(match[5])
  const second = match[6] ? Number(match[6]) : 0

  if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59 || second > 59) {
    return null
  }

  const parsed = new Date(year, month - 1, day, hour, minute, second, 0)
  if (
    Number.isNaN(parsed.getTime())
    || parsed.getFullYear() !== year
    || parsed.getMonth() !== month - 1
    || parsed.getDate() !== day
    || parsed.getHours() !== hour
    || parsed.getMinutes() !== minute
    || parsed.getSeconds() !== second
  ) {
    return null
  }

  return parsed
}

export function utcIsoToLocalDateTimeInput(utcIso: string | null | undefined): string {
  if (!utcIso || !utcIso.trim()) return ''
  const parsed = new Date(utcIso)
  if (Number.isNaN(parsed.getTime())) return ''

  return `${parsed.getFullYear()}-${pad2(parsed.getMonth() + 1)}-${pad2(parsed.getDate())}T${pad2(parsed.getHours())}:${pad2(parsed.getMinutes())}`
}

export function localDateTimeInputToUtcIso(
  localValue: string,
  originalUtcIso?: string | null,
): string | null {
  const parsed = parseLocalDateTimeInput(localValue)
  if (!parsed) return null

  if (originalUtcIso && originalUtcIso.trim()) {
    const originalParsed = new Date(originalUtcIso)
    if (
      !Number.isNaN(originalParsed.getTime())
      && utcIsoToLocalDateTimeInput(originalUtcIso) === localValue.trim().slice(0, 16)
    ) {
      return originalUtcIso
    }
  }

  return parsed.toISOString()
}

export function isValidDateTimeInput(value: string): boolean {
  if (!value || !value.trim()) return false
  if (parseLocalDateTimeInput(value)) return true
  const parsed = new Date(value)
  return !Number.isNaN(parsed.getTime()) && /(?:Z|[+-]\d{2}:?\d{2})$/i.test(value.trim())
}

export function isEndAfterStart(startValue: string, endValue: string): boolean {
  const startDate = parseLocalDateTimeInput(startValue) ?? new Date(startValue)
  const endDate = parseLocalDateTimeInput(endValue) ?? new Date(endValue)
  if (Number.isNaN(startDate.getTime()) || Number.isNaN(endDate.getTime())) {
    return false
  }
  return endDate.getTime() > startDate.getTime()
}

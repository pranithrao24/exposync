import { useEffect, useRef, useState } from 'react'
import type { FormEvent, ReactNode } from 'react'
import axios from 'axios'
import { ArrowLeft, ArrowRight, Search, ShieldAlert } from 'lucide-react'
import type { Page } from './adminData'
import { humanize } from './adminData'

export const button = 'expo-btn-gold inline-flex items-center justify-center gap-2 rounded-lg px-4 py-2 text-sm font-semibold'
export const secondary = 'expo-btn-outline-gold inline-flex items-center justify-center gap-2 rounded-lg px-4 py-2 text-sm font-semibold disabled:opacity-50'
export const destructive = 'expo-btn-destructive inline-flex items-center justify-center gap-2 rounded-lg px-4 py-2 text-sm font-semibold disabled:opacity-50'
export const field = 'w-full rounded-lg border border-[var(--border-strong)] bg-[var(--bg-surface)] px-3 py-2 text-sm text-[var(--text-primary)] focus:border-[var(--border-gold)] expo-focus-transition'
export const panel = 'rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface)] text-[var(--text-primary)] shadow-[var(--shadow-sm)]'

export function Loading({ result, children }: {
  result: { data?: unknown; failed?: boolean; retry: () => void }; children: ReactNode
}) {
  if (result.failed) return <div className={panel + ' p-5'}><p role="alert">The data could not be loaded.</p>
    <button className={secondary + ' mt-3'} onClick={result.retry}>Try again</button></div>
  if (result.data === undefined) return <div role="status" aria-label="Loading data" className={panel + ' space-y-3 p-5'}>
    <p className="text-sm text-[var(--text-muted)]">Loading data…</p>
    <div className="expo-skeleton h-4 w-1/3" />
    <div className="expo-skeleton h-10 w-full" />
  </div>
  return children
}

export function Table({ headers, children, empty }: { headers: string[]; children: ReactNode; empty: string }) {
  return <div className={panel + ' overflow-x-auto'} tabIndex={0} role="region" aria-label="Results table">
    <table className="w-full text-left text-sm">
      <thead className="border-b border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] text-xs font-semibold text-[var(--text-muted)]">
        <tr>{headers.map(header => <th key={header} scope="col" className="whitespace-nowrap px-5 py-3">{header}</th>)}</tr>
      </thead>
      <tbody className="divide-y divide-[var(--border-subtle)] [&_td]:px-5 [&_td]:py-4">{children ||
        <tr><td colSpan={headers.length} className="text-[var(--text-muted)]">{empty}</td></tr>}</tbody>
    </table>
  </div>
}

export function Status({ value }: { value: string }) {
  const colors = ['ACTIVE', 'VERIFIED', 'ACCEPTED', 'SUCCESS', 'SUCCEEDED', 'CONFIRMED', 'COMPLETED', 'FINALIZED', 'OPEN', 'CHECKED_OUT', 'PUBLISHED'].includes(value)
    ? 'bg-[var(--status-success-bg)] text-[var(--status-success-text)]'
    : ['SUSPENDED', 'REJECTED', 'DISABLED', 'ABSENT', 'CANCELLED', 'REVOKED', 'FAILED'].includes(value)
      ? 'bg-[var(--status-error-bg)] text-[var(--status-error-text)]'
      : 'bg-[var(--status-warning-bg)] text-[var(--status-warning-text)]'
  return <span className={colors + ' inline-block whitespace-nowrap rounded-full px-2.5 py-1 text-xs font-semibold'}>{humanize(value)}</span>
}

export function Pagination({ data, onPage }: { data: Page<unknown>; onPage: (page: number) => void }) {
  const start = data.items.length ? data.page * data.size + 1 : 0
  return <nav aria-label="Pagination" className="mt-4 flex flex-wrap items-center justify-between gap-3 text-sm">
    <p className="text-[var(--text-muted)]">{start}–{start ? start + data.items.length - 1 : 0} of {data.total.toLocaleString()}</p>
    <div className="flex gap-2">
      <button className={secondary} disabled={data.page === 0} onClick={() => onPage(data.page - 1)}><ArrowLeft size={15} /> Previous</button>
      <button className={secondary} disabled={(data.page + 1) * data.size >= data.total} onClick={() => onPage(data.page + 1)}>Next <ArrowRight size={15} /></button>
    </div>
  </nav>
}

export function Filters({ children, onSearch }: { children: ReactNode; onSearch: (value: string) => void }) {
  function search(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    onSearch(String(new FormData(event.currentTarget).get('search')).trim())
  }
  return <div className={panel + ' mb-4 flex flex-wrap items-end gap-3 p-4'}>
    <form onSubmit={search} className="flex min-w-56 flex-1 items-end gap-2">
      <label className="flex-1 text-sm font-medium">Search<input name="search" type="search" maxLength={160} className={field + ' mt-1'} /></label>
      <button className={secondary}><Search size={16} /> Search</button>
    </form>
    {children}
  </div>
}

export function SelectFilter({ label, value, options, onChange }: {
  label: string; value: string; options: string[]; onChange: (value: string) => void
}) {
  return <label className="text-sm font-medium">{label}
    <select aria-label={label} className={field + ' mt-1'} value={value} onChange={event => onChange(event.target.value)}>
      <option value="">All</option>{options.map(option => <option value={option} key={option}>{humanize(option)}</option>)}
    </select>
  </label>
}

export type Action = { title: string; description: string; run: (reason: string) => Promise<unknown> }

export function ActionDialog({ action, close, completed }: { action: Action; close: () => void; completed: () => void }) {
  const dialog = useRef<HTMLDialogElement>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    const previousFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null
    dialog.current?.showModal()
    return () => {
      previousFocus?.focus()
    }
  }, [])

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const reason = String(new FormData(event.currentTarget).get('reason')).trim()
    if (!reason) { setError('Enter a reason before confirming.'); return }
    setBusy(true)
    setError('')
    try {
      await action.run(reason)
      completed()
    } catch (failure) {
      const status = axios.isAxiosError(failure) ? failure.response?.status : undefined
      setError(status === 409 ? 'This action is unavailable. Check the latest status and approval requirements.'
        : 'The action could not be completed. Try again.')
      setBusy(false)
    }
  }

  return <dialog ref={dialog} aria-labelledby="action-title" aria-describedby="action-desc" onCancel={event => { event.preventDefault(); if (!busy) close() }}
    className="expo-sheet-in sm:expo-modal-in fixed inset-0 m-0 mt-auto w-full max-h-[90dvh] overflow-y-auto rounded-t-2xl border border-[var(--border-gold)]/55 bg-[var(--bg-surface)] p-5 pb-6 text-[var(--text-primary)] shadow-[var(--shadow-lg)] backdrop:bg-[#080808]/75 backdrop:backdrop-blur-[2px] sm:m-auto sm:w-[calc(100%-2rem)] sm:max-w-lg sm:rounded-2xl sm:p-6">
    <div className="flex items-start gap-3">
      <span className="mt-0.5 grid size-9 shrink-0 place-items-center rounded-xl border border-[#B68B35]/40 bg-[#B68B35]/15 text-[var(--accent-primary)]">
        <ShieldAlert size={18} aria-hidden="true" />
      </span>
      <div className="min-w-0">
        <h2 id="action-title" className="text-xl font-semibold">{action.title}</h2>
        <p id="action-desc" className="mt-1.5 text-sm text-[var(--text-secondary)]">{action.description}</p>
      </div>
    </div>
    <form onSubmit={event => void submit(event)} className="mt-4">
      <label className="text-sm font-medium">Reason<textarea name="reason" className={field + ' mt-1'} rows={3} maxLength={500} required disabled={busy} /></label>
      {error && <p role="alert" className="mt-2 text-sm text-[var(--status-error-text)] dark:text-rose-300">{error}</p>}
      <div className="mt-5 flex flex-wrap justify-end gap-2">
        <button type="button" className={secondary} onClick={close} disabled={busy}>Cancel</button>
        <button className={button} disabled={busy}>{busy ? 'Saving…' : 'Confirm'}</button>
      </div>
    </form>
  </dialog>
}

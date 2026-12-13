import { Component, Suspense } from 'react'
import type { ErrorInfo, ReactNode } from 'react'
import { Link, useLocation } from 'react-router'

type ErrorBoundaryProps = {
  children: ReactNode
  compact?: boolean
  resetKey: string
}

type ErrorBoundaryState = {
  hasError: boolean
  isChunkError: boolean
  attempt: number
  lastResetKey: string
}

function isDynamicImportError(error: unknown): boolean {
  if (!(error instanceof Error)) return false
  return /Failed to fetch dynamically imported module|Importing a module script failed|Loading chunk/i.test(
    error.message,
  )
}

class ChunkErrorBoundary extends Component<ErrorBoundaryProps, ErrorBoundaryState> {
  state: ErrorBoundaryState = {
    hasError: false,
    isChunkError: false,
    attempt: 0,
    lastResetKey: this.props.resetKey,
  }

  static getDerivedStateFromProps(
    props: ErrorBoundaryProps,
    state: ErrorBoundaryState,
  ): Partial<ErrorBoundaryState> | null {
    if (props.resetKey !== state.lastResetKey) {
      return {
        hasError: false,
        isChunkError: false,
        lastResetKey: props.resetKey,
      }
    }
    return null
  }

  static getDerivedStateFromError(error: Error): Partial<ErrorBoundaryState> {
    return {
      hasError: true,
      isChunkError: isDynamicImportError(error),
    }
  }

  componentDidCatch(error: Error, info: ErrorInfo) {
    void error
    void info
  }

  private retry = () => {
    if (this.state.isChunkError) {
      window.location.reload()
      return
    }
    this.setState(prev => ({ hasError: false, isChunkError: false, attempt: prev.attempt + 1 }))
  }

  render() {
    if (this.state.hasError) {
      return (
        <section
          role="alert"
          className={
            this.props.compact
              ? 'rounded-xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-950'
              : 'mx-auto my-12 max-w-lg rounded-xl border border-rose-200 bg-rose-50 p-6 text-sm text-rose-950'
          }
        >
          <h2 className="text-base font-semibold">This section could not be loaded</h2>
          <p className="mt-2 text-rose-900">
            A network or bundle update issue interrupted loading this view. Retry loading the module or return home.
          </p>
          <div className="mt-4 flex flex-wrap gap-3">
            <button
              type="button"
              onClick={this.retry}
              className="rounded-lg bg-slate-900 px-4 py-2 text-xs font-semibold text-white hover:bg-slate-800"
            >
              Retry loading
            </button>
            {!this.props.compact && (
              <Link
                to="/"
                className="rounded-lg border border-slate-300 bg-white px-4 py-2 text-xs font-semibold text-slate-800 hover:bg-slate-50"
              >
                Return to ExpoSync
              </Link>
            )}
          </div>
        </section>
      )
    }

    return <div key={this.state.attempt}>{this.props.children}</div>
  }
}

export function RouteLoadGuard({
  children,
  label = 'Loading view…',
  compact = false,
}: {
  children: ReactNode
  label?: string
  compact?: boolean
}) {
  const { pathname } = useLocation()
  return (
    <ChunkErrorBoundary compact={compact} resetKey={pathname}>
      <Suspense
        fallback={
          <div
            role="status"
            aria-live="polite"
            className={
              compact
                ? 'rounded-xl border border-slate-200 bg-white p-6 text-sm text-slate-600'
                : 'p-8 text-sm text-slate-600'
            }
          >
            {label}
          </div>
        }
      >
        {children}
      </Suspense>
    </ChunkErrorBoundary>
  )
}

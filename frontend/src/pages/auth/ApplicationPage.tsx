import axios from 'axios'
import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { Link } from 'react-router'
import { api } from '../../services/api'
import { AuthLayout } from './AuthPages'
import { action, beginGoogleFlow, documentTypes, field, useGoogleAvailability } from './authShared'

type Application = {
  application: {
    status: 'PENDING' | 'REJECTED'; kind: 'COLLEGE' | 'INDUSTRY'; applicationRevision: number;
    organizationName: string; displayName: string
  }
  documents: { category: string; accepted: boolean | null; reviewReason: string | null }[]
  rejectionReasons: string[]
}

const path = '/auth/application'
const headers = { 'X-ExpoSync-Auth': '1' }
const statusOf = (failure: unknown) => axios.isAxiosError(failure) ? failure.response?.status : undefined

export default function ApplicationPage() {
  const google = useGoogleAvailability()
  const [application, setApplication] = useState<Application | null>(null)
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')

  async function load() {
    try {
      const { data } = await api.get<Application>(path, { headers })
      setApplication(data)
    } catch (failure) {
      const status = statusOf(failure)
      if (status === 401 || status === 403) setApplication(null)
      else setError('Application details could not be loaded. Try again.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    const controller = new AbortController()
    api.get<Application>(path, { headers, signal: controller.signal })
      .then(({ data }) => {
        if (!controller.signal.aborted) setApplication(data)
      })
      .catch(failure => {
        if (controller.signal.aborted) return
        const status = statusOf(failure)
        if (status === 401 || status === 403) setApplication(null)
        else setError('Application details could not be loaded. Try again.')
      })
      .finally(() => {
        if (!controller.signal.aborted) setLoading(false)
      })
    return () => controller.abort()
  }, [])

  async function signIn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const form = new FormData(event.currentTarget)
    setBusy(true)
    setError('')
    try {
      await api.post(path + '/login', { email: form.get('email'), password: form.get('password') }, { headers })
      await load()
    } catch (failure) {
      setError(statusOf(failure) === 429 ? 'Too many attempts. Wait a minute and try again.'
        : 'Application access could not be verified. Use the credentials and verified email for your organization application.')
    } finally {
      setBusy(false)
    }
  }

  async function googleSignIn() {
    setBusy(true)
    setError('')
    try {
      await beginGoogleFlow('/auth/google/login/start')
    } catch {
      setError('Google sign-in could not be started. Try again.')
      setBusy(false)
    }
  }

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    if (!application) return
    const form = new FormData(event.currentTarget)
    const payload = new FormData()
    payload.append('correction', new Blob([JSON.stringify({
      applicationRevision: application.application.applicationRevision,
      organizationName: form.get('organizationName'), displayName: form.get('displayName'),
    })], { type: 'application/json' }))
    for (const name of ['institution', 'affiliation', 'representative']) {
      const file = form.get(name)
      if (file instanceof File && file.name) payload.append(name, file)
    }
    setBusy(true)
    setError('')
    setNotice('')
    try {
      await api.post(path + '/submit', payload, { headers, timeout: 30000 })
      setNotice('Application submitted for Platform Admin review.')
      await load()
    } catch (failure) {
      const status = statusOf(failure)
      if (status === 401 || status === 403 || status === 409) {
        await load()
        setError('Application access or status changed. Review the current information before trying again.')
      } else {
        setError('Submission failed. Supply all missing or rejected documents as readable PDF, JPG, JPEG or PNG files up to 2 MB.')
      }
    } finally {
      setBusy(false)
    }
  }

  async function signOut() {
    setBusy(true)
    setError('')
    try {
      await api.post(path + '/logout', null, { headers })
      setApplication(null)
      setNotice('')
    } catch {
      setError('Sign-out could not be completed. Try again.')
    } finally {
      setBusy(false)
    }
  }

  const details = application?.application
  const college = details?.kind === 'COLLEGE'
  const fields = [
    { name: 'institution', category: college ? 'RECOGNITION' : 'BUSINESS_REGISTRATION',
      label: college ? 'Institutional recognition' : 'Business registration' },
    ...(college ? [{ name: 'affiliation', category: 'AFFILIATION', label: 'Institutional affiliation' }] : []),
    { name: 'representative', category: 'REPRESENTATIVE', label: 'Representative authorization' },
  ]

  return <AuthLayout title="Organization application">
    {loading && <p role="status">Loading application…</p>}
    {error && <p role="alert" className="mb-4 text-[var(--status-error-text)]">{error}</p>}
    {notice && <p role="status" className="mb-4 text-[var(--accent-primary)]">{notice}</p>}
    {!loading && !details && <>
      <form className="space-y-4" onSubmit={event => void signIn(event)}>
        <label className="block">Email<input className={field} name="email" type="email" autoComplete="username" required /></label>
        <label className="block">Password<input className={field} name="password" type="password" autoComplete="current-password" required /></label>
        <button className={action} disabled={busy}>Open my application</button>
      </form>
      {google.status?.enabled && google.status.browserOrigin === window.location.origin &&
        <button className={action + ' mt-4'} disabled={busy} onClick={() => void googleSignIn()}>Continue with Google</button>}
      <p className="mt-4"><Link className="text-[var(--accent-primary)] underline" to="/login">Portal sign-in</Link></p>
    </>}
    {details && application && <>
      <p className="mb-4 font-semibold">{details.status === 'REJECTED' ? 'Changes requested' : 'Awaiting Platform Admin review'}</p>
      {application.rejectionReasons.length > 0 && <section className="mb-4">
        <h2 className="font-semibold">Rejection history</h2>
        <ul className="list-disc pl-5">{application.rejectionReasons.map((reason, index) =>
          <li key={index} className="break-words">{reason}</li>)}</ul>
      </section>}
      <form className="space-y-4" key={details.applicationRevision} onSubmit={event => void submit(event)}>
        <fieldset disabled={busy} className="space-y-4">
          <label className="block">Organization name<input className={field} name="organizationName" defaultValue={details.organizationName} maxLength={160} required /></label>
          <label className="block">Representative name<input className={field} name="displayName" defaultValue={details.displayName} maxLength={120} required /></label>
          <p className="text-sm">Replace rejected or outdated evidence. Unchanged evidence is reviewed again with the new submission.</p>
          {fields.map(({ name, category, label }) => {
            const document = application.documents.find(item => item.category === category)
            const required = !document || document.accepted === false
            return <div key={name}>
              <label className="block" htmlFor={'application-' + name}>{label}{required ? ' (required)' : ' (optional)'}</label>
              {document?.reviewReason && <p id={'review-' + name} className="text-sm break-words">{document.reviewReason}</p>}
              <input id={'application-' + name} className={field} name={name} type="file" accept={documentTypes} required={required}
                aria-describedby={document?.reviewReason ? 'review-' + name : undefined} />
            </div>
          })}
          <button className={action}>{details.status === 'REJECTED' ? 'Resubmit for review' : 'Submit replacement evidence'}</button>
        </fieldset>
      </form>
      <button className="mt-5 text-[var(--accent-primary)] underline" disabled={busy} onClick={() => void signOut()}>Sign out of application</button>
    </>}
  </AuthLayout>
}

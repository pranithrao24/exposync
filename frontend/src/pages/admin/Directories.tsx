import { useState } from 'react'
import { ArrowLeft, Download } from 'lucide-react'
import type { FormEvent } from 'react'
import { authorized } from '../../context/authSession'
import {
  ActionDialog, Filters, Loading, Pagination, SelectFilter, Status, Table, field, panel, secondary,
} from './AdminComponents'
import type { Action } from './AdminComponents'
import { dateTime, humanize, useAdminData } from './adminData'
import type { Evidence, Organization, OrganizationDetails, Page, Person } from './adminData'
import { documentTypes } from '../auth/authShared'

const statuses = ['PENDING', 'VERIFIED', 'REJECTED', 'SUSPENDED']
const accountStatuses = ['PENDING_VERIFICATION', 'ACTIVE', 'SUSPENDED', 'DISABLED']
const roles = ['STUDENT', 'COLLEGE_ADMIN', 'FACULTY_COORDINATOR', 'INDUSTRY_ADMIN', 'INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR', 'PLATFORM_ADMIN']

function useFilters(statusDefault = '', roleDefault = '') {
  const [page, onPage] = useState(0)
  const [search, setSearch] = useState('')
  const [status, setStatus] = useState(statusDefault)
  const [role, setRole] = useState(roleDefault)
  const params = new URLSearchParams({ page: String(page), search })
  if (status) params.set('status', status)
  if (role) params.set('role', role)
  return {
    params, status, role, onPage,
    onSearch: (value: string) => { setSearch(value); onPage(0) },
    onStatus: (value: string) => { setStatus(value); onPage(0) },
    onRole: (value: string) => { setRole(value); onPage(0) },
  }
}

export function Organizations({ kind, queue }: { kind?: string; queue?: boolean }) {
  const filters = useFilters(queue ? 'PENDING' : '')
  const [selected, setSelected] = useState<number | null>(null)
  const [revision, setRevision] = useState(0)
  if (kind) filters.params.set('kind', kind)
  const result = useAdminData<Page<Organization>>('/admin/organizations?' + filters.params, revision)
  if (selected !== null) return <OrganizationDetail id={selected} back={() => setSelected(null)} changed={() => setRevision(x => x + 1)} />
  return <>
    <Filters onSearch={filters.onSearch}>
      {!queue && <SelectFilter label="Verification status" value={filters.status} options={statuses} onChange={filters.onStatus} />}
    </Filters>
    <Loading result={result}>
      <Table headers={['Organization', 'Type', 'Status', 'Students', 'Staff']} empty={queue ? 'No pending verification requests.' : 'No organizations match these filters.'}>
        {!!result.data?.items.length && result.data.items.map(row => <tr key={row.id} className="hover:bg-[var(--bg-surface-secondary)]">
          <td><button className="text-left font-semibold text-[var(--accent-primary)] hover:underline" onClick={() => setSelected(row.id)}>{row.name}</button></td>
          <td>{humanize(row.kind)}</td><td><Status value={row.status} /></td>
          <td>{row.studentCount.toLocaleString()}</td><td>{row.staffCount.toLocaleString()}</td>
        </tr>)}
      </Table>
      {result.data && <Pagination data={result.data} onPage={filters.onPage} />}
    </Loading>
  </>
}

function OrganizationDetail({ id, back, changed }: { id: number; back: () => void; changed: () => void }) {
  const [revision, setRevision] = useState(0)
  const [action, setAction] = useState<Action | null>(null)
  const [downloadError, setDownloadError] = useState('')
  const [downloading, setDownloading] = useState<number | null>(null)
  const [saved, setSaved] = useState(false)
  const base = '/admin/organizations/' + id
  const result = useAdminData<OrganizationDetails>(base, revision)
  const details = result.data
  const approvalReady = details && details.documents.length === (details.organization.kind === 'COLLEGE' ? 3 : 2)
    && details.documents.every(document => document.accepted === true)
    && details.representatives.some(person => person.emailVerified && person.status === 'PENDING_VERIFICATION')

  function decision(actionName: string, name: string) {
    setAction({
      title: humanize(actionName) + ' organization',
      description: actionName === 'SUSPEND' ? `Suspend ${name} and revoke its members’ active sessions.` : `Record this decision for ${name}.`,
      run: reason => authorized('post', base + '/decision', {
        action: actionName, reason, applicationRevision: details?.organization.applicationRevision,
      }),
    })
  }

  async function download(document: Evidence) {
    setDownloading(document.id)
    setDownloadError('')
    try {
      const file = await authorized<Blob>('get', base + '/documents/' + document.id, undefined, 'blob')
      const url = URL.createObjectURL(file)
      const link = window.document.createElement('a')
      link.href = url
      link.download = 'verification-' + document.id + (document.mediaType === 'application/pdf' ? '.pdf' : '.png')
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch {
      setDownloadError('The document could not be downloaded.')
    } finally {
      setDownloading(null)
    }
  }

  return <>
    <button className={secondary + ' mb-4'} onClick={back}><ArrowLeft size={16} /> Back to organizations</button>
    {saved && <p role="status" className="mb-4 text-sm font-medium text-[var(--accent-primary)]">Decision saved.</p>}
    <Loading result={result}>
      {details && <div className="space-y-5">
        <section className={panel + ' flex flex-wrap justify-between gap-4 p-5'}>
          <div><h2 className="mb-2 text-xl font-bold">{details.organization.name}</h2><Status value={details.organization.status} />
            {details.organization.verifiedAt && <p className="mt-2 text-sm text-[var(--text-muted)]">Verified {dateTime(details.organization.verifiedAt)}</p>}
            <p className="mt-2 text-sm text-[var(--text-muted)]">{details.organization.studentCount} students · {details.organization.staffCount} staff</p>
          </div>
          <div className="flex flex-wrap items-start gap-2">
            {details.organization.status === 'PENDING' && <>
              <button className={secondary} disabled={!approvalReady} onClick={() => decision('APPROVE', details.organization.name)}>Approve</button>
              <button className={secondary} onClick={() => decision('REJECT', details.organization.name)}>Reject</button>
            </>}
            {details.organization.status === 'VERIFIED' && <button className={secondary} onClick={() => decision('SUSPEND', details.organization.name)}>Suspend</button>}
            {details.organization.status === 'SUSPENDED' && <button className={secondary} onClick={() => decision('REACTIVATE', details.organization.name)}>Reactivate</button>}
          </div>
        </section>
        <section><h2 className="mb-3 font-semibold">Authorized representatives</h2>
          <Table headers={['Name', 'Email', 'Email verification', 'Status']} empty="No representative is associated with this organization.">
            {!!details.representatives.length && details.representatives.map(row => <tr key={row.id}>
              <td>{row.name ?? '—'}</td><td>{row.email}</td><td>{row.emailVerified ? 'Verified' : 'Unverified'}</td><td><Status value={row.status} /></td>
            </tr>)}
          </Table>
        </section>
        <section><h2 className="mb-3 font-semibold">Verification documents</h2>
          {details.organization.status === 'PENDING' && !approvalReady && <p className="mb-3 text-sm text-[var(--text-muted)]">
            Approval requires accepted documents and an email-verified representative.
          </p>}
          {downloadError && <p role="alert" className="mb-2 text-rose-800">{downloadError}</p>}
          <Table headers={['Document', 'Review status', 'Actions']} empty="No documents are recorded for this organization.">
            {!!details.documents.length && details.documents.map(doc => <tr key={doc.id}>
              <td><p className="font-medium">{humanize(doc.category)}</p><p className="text-xs text-[var(--text-muted)]">{dateTime(doc.createdAt)}</p></td>
              <td><Status value={doc.accepted === null ? 'PENDING' : doc.accepted ? 'ACCEPTED' : 'REJECTED'} />
                {doc.reviewReason && <p className="mt-1 max-w-56 break-words text-xs text-[var(--text-muted)]">{doc.reviewReason}</p>}</td>
              <td><div className="flex flex-wrap gap-2">
                <button className={secondary} onClick={() => void download(doc)} disabled={downloading !== null}><Download size={15} /> Download</button>
                {details.organization.status === 'PENDING' && [true, false].map(accepted => <button key={String(accepted)} className={secondary}
                  onClick={() => setAction({
                    title: accepted ? 'Accept document' : 'Reject document',
                    description: 'Record the review outcome for this verification document.',
                    run: reason => authorized('post', base + '/documents/' + doc.id + '/review', { accepted, reason }),
                  })}>{accepted ? 'Accept document' : 'Reject document'}</button>)}
              </div></td>
            </tr>)}
          </Table>
          {details.organization.status === 'PENDING' && details.documents.length === 0 &&
            <AttachEvidence college={details.organization.kind === 'COLLEGE'} path={base + '/documents'}
              completed={() => { setSaved(true); setRevision(x => x + 1); changed() }} />}
        </section>
        {details.previousDocuments.length > 0 && <section>
          <h2 className="mb-3 font-semibold">Previous evidence</h2>
          <Table headers={['Submission', 'Document', 'Review status', 'Actions']} empty="No previous evidence.">
            {details.previousDocuments.map(doc => <tr key={doc.id}>
              <td>{doc.applicationRevision}</td><td>{humanize(doc.category)}</td>
              <td><Status value={doc.accepted === null ? 'PENDING' : doc.accepted ? 'ACCEPTED' : 'REJECTED'} />
                {doc.reviewReason && <p className="mt-1 max-w-56 break-words text-xs text-[var(--text-muted)]">{doc.reviewReason}</p>}</td>
              <td><button className={secondary} onClick={() => void download(doc)} disabled={downloading !== null}>
                <Download size={15} /> Download</button></td>
            </tr>)}
          </Table>
        </section>}
      </div>}
    </Loading>
    {action && <ActionDialog action={action} close={() => setAction(null)} completed={() => {
      setAction(null); setSaved(true); setRevision(x => x + 1); changed()
    }} />}
  </>
}

function AttachEvidence({ college, path, completed }: { college: boolean; path: string; completed: () => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function upload(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    setBusy(true)
    setError('')
    try {
      await authorized('post', path, new FormData(event.currentTarget))
      completed()
    } catch {
      setError('Upload failed. Use readable PDF, JPG, JPEG or PNG files up to 2 MB each.')
      setBusy(false)
    }
  }
  return <form className={panel + ' mt-4 space-y-3 p-4'} onSubmit={event => void upload(event)}>
    <h3 className="font-semibold">Attach documents received from the applicant</h3>
    <p className="text-sm text-[var(--text-muted)]">Use PDF, JPG, JPEG or PNG files up to 2 MB each.</p>
    {[
      ['institution', college ? 'Institutional recognition' : 'Business registration'],
      ...(college ? [['affiliation', 'Institutional affiliation']] : []),
      ['representative', 'Representative authorization'],
    ].map(([name, label]) => <label key={name} className="block text-sm font-medium">{label}
      <input className={field + ' mt-1'} name={name} type="file" accept={documentTypes} disabled={busy} required />
    </label>)}
    {error && <p role="alert" className="text-sm text-rose-800">{error}</p>}
    <button className={secondary} disabled={busy}>{busy ? 'Uploading…' : 'Attach documents'}</button>
  </form>
}

export function People({ students, actor }: { students?: boolean; actor: number }) {
  const filters = useFilters('', students ? 'STUDENT' : '')
  const [selected, setSelected] = useState<number | null>(null)
  const [revision, setRevision] = useState(0)
  const result = useAdminData<Page<Person>>('/admin/users?' + filters.params, revision)
  if (selected !== null) return <PersonDetail id={selected} actor={actor} back={() => setSelected(null)} changed={() => setRevision(x => x + 1)} />
  return <>
    <Filters onSearch={filters.onSearch}>
      <SelectFilter label="Account status" value={filters.status} options={accountStatuses} onChange={filters.onStatus} />
      {!students && <SelectFilter label="Role" value={filters.role} options={roles} onChange={filters.onRole} />}
    </Filters>
    <Loading result={result}>
      <Table headers={['Name and email', 'Role', 'Institution', 'Status', 'Email', 'Google']} empty="No accounts match these filters.">
        {!!result.data?.items.length && result.data.items.map(row => <tr key={row.id} className="hover:bg-[var(--bg-surface-secondary)]">
          <td><button className="text-left font-semibold text-[var(--accent-primary)] hover:underline" onClick={() => setSelected(row.id)}>{row.name ?? row.email}</button>
            {row.name && <p className="text-xs text-[var(--text-muted)]">{row.email}</p>}</td>
          <td>{row.roles?.split(',').map(humanize).join(', ') ?? '—'}</td><td>{row.organization ?? '—'}</td>
          <td><Status value={row.status} /></td><td>{row.emailVerified ? 'Verified' : 'Unverified'}</td>
          <td>{row.googleLinked ? 'Connected' : 'Unlinked'}</td>
        </tr>)}
      </Table>
      {result.data && <Pagination data={result.data} onPage={filters.onPage} />}
    </Loading>
  </>
}

function PersonDetail({ id, actor, back, changed }: { id: number; actor: number; back: () => void; changed: () => void }) {
  const [revision, setRevision] = useState(0)
  const [action, setAction] = useState<Action | null>(null)
  const [saved, setSaved] = useState(false)
  const base = '/admin/users/' + id
  const result = useAdminData<Person>(base, revision)
  const person = result.data
  const actionName = person?.status === 'ACTIVE' ? 'SUSPEND'
    : ['SUSPENDED', 'DISABLED'].includes(person?.status ?? '') && person?.emailVerified
      && (person.institutionApproved || (person.organizationId === null && person.roles?.split(',').includes('PLATFORM_ADMIN')))
      ? 'REACTIVATE' : null
  return <>
    <button className={secondary + ' mb-4'} onClick={back}><ArrowLeft size={16} /> Back to directory</button>
    {saved && <p role="status" className="mb-4 text-sm font-medium text-[var(--accent-primary)]">Account status saved.</p>}
    <Loading result={result}>
      {person && <section className={panel + ' p-6'}>
        <div className="flex flex-wrap justify-between gap-3">
          <div><h2 className="mb-2 text-xl font-bold">{person.name ?? person.email}</h2><Status value={person.status} /></div>
          {id !== actor && actionName && <button className={secondary + ' self-start'} onClick={() => setAction({
            title: humanize(actionName) + ' account',
            description: actionName === 'SUSPEND' ? 'Suspend this account and revoke its active sessions.' : 'Restore sign-in for this approved account.',
            run: reason => authorized('post', base + '/status', { action: actionName, reason }),
          })}>{humanize(actionName)} account</button>}
        </div>
        <dl className="mt-5 grid gap-4 text-sm sm:grid-cols-2">
          {[
            ['Email', person.email], ['Roles', person.roles?.split(',').map(humanize).join(', ') ?? '—'],
            ['Institution', person.organization ?? '—'], ['Email verification', person.emailVerified ? 'Verified' : 'Unverified'],
            ['Google account', person.googleLinked ? 'Connected' : 'Unlinked'], ['Registered', dateTime(person.createdAt)],
          ].map(([label, value]) => <div key={label}><dt className="text-[var(--text-muted)]">{label}</dt><dd className="break-words font-medium">{value}</dd></div>)}
        </dl>
      </section>}
    </Loading>
    {action && <ActionDialog action={action} close={() => setAction(null)} completed={() => {
      setAction(null); setSaved(true); setRevision(x => x + 1); changed()
    }} />}
  </>
}

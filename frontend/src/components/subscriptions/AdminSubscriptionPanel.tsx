import { useEffect, useState } from 'react'
import { ShieldAlert } from 'lucide-react'
import {
  ActionDialog,
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  Status,
  Table,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import type { Action } from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  administerOrganizationSubscription,
  listAdminSubscriptions,
} from '../../services/subscriptionService'
import { SUBSCRIPTION_STATUSES } from '../../types/subscription'
import type {
  OrganizationSubscription,
  SubscriptionAdminFilterParams,
  SubscriptionPage,
  SubscriptionServiceResult,
} from '../../types/subscription'

const DEFAULT_FILTERS: SubscriptionAdminFilterParams = {
  search: '',
  organizationKind: '',
  status: '',
  page: 0,
  size: 10,
}

function useAdminSubscriptions(filters: SubscriptionAdminFilterParams, revision: number) {
  const [data, setData] = useState<
    SubscriptionServiceResult<SubscriptionPage<OrganizationSubscription>> | undefined
  >(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    listAdminSubscriptions(filters)
      .then(result => {
        if (!active) return
        setData(result)
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [filters, revision, retryCount])

  return {
    data,
    failed,
    retry: () => {
      setData(undefined)
      setFailed(false)
      setRetryCount(count => count + 1)
    },
  }
}

export default function AdminSubscriptionPanel() {
  const [filters, setFilters] = useState<SubscriptionAdminFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [adminAction, setAdminAction] = useState<Action | null>(null)
  const [notice, setNotice] = useState('')

  const resource = useAdminSubscriptions(filters, revision)
  const result = resource.data
  const apiUnavailable = result?.status !== 'available'

  function openAdminAction(subscription: OrganizationSubscription, action: 'ACTIVATE' | 'SUSPEND' | 'EXPIRE') {
    setAdminAction({
      title: `${humanize(action)} subscription for ${subscription.organizationName}`,
      description: `Plan: ${subscription.planName} (${subscription.organizationKind}). Enter an administrative audit reason.`,
      run: async reason => {
        const res = await administerOrganizationSubscription(subscription.id, action, reason)
        if (res.status === 'unavailable') {
          setNotice(res.reason)
        } else {
          setNotice(`Subscription updated (${action}).`)
        }
      },
    })
  }

  return (
    <div className="space-y-6">
      {notice && (
        <div role="status" className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950">
          <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
          <p>{notice}</p>
        </div>
      )}

      <Loading result={resource}>
        <div className="space-y-5">
          {result?.status === 'unavailable' && (
            <div role="status" className="flex items-start gap-3 rounded-xl border border-amber-200 bg-amber-50 p-4 text-sm text-amber-950">
              <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
              <p>{result.reason}</p>
            </div>
          )}

          <Filters onSearch={search => setFilters(current => ({ ...current, search, page: 0 }))}>
            <SelectFilter
              label="Organization type"
              value={filters.organizationKind}
              onChange={value =>
                setFilters(current => ({
                  ...current,
                  organizationKind: value as SubscriptionAdminFilterParams['organizationKind'],
                  page: 0,
                }))
              }
              options={['COLLEGE', 'INDUSTRY']}
            />
            <SelectFilter
              label="Subscription status"
              value={filters.status}
              onChange={value =>
                setFilters(current => ({
                  ...current,
                  status: value as SubscriptionAdminFilterParams['status'],
                  page: 0,
                }))
              }
              options={[...SUBSCRIPTION_STATUSES]}
            />
          </Filters>

          <section className={panel + ' p-6'}>
            {result?.status === 'available' ? (
              <>
                <Table
                  headers={['Organization', 'Type', 'Plan', 'Validity', 'Status', 'Actions']}
                  empty="No organization subscriptions match the selected filters."
                >
                  {result.data.items.length > 0
                    ? result.data.items.map(item => (
                      <tr key={item.id}>
                        <td className="font-semibold text-slate-900">{item.organizationName}</td>
                        <td>{humanize(item.organizationKind)}</td>
                        <td>{item.planName}</td>
                        <td className="text-xs text-slate-600">
                          {dateTime(item.startsAt)} – {item.expiresAt ? dateTime(item.expiresAt) : 'Ongoing'}
                        </td>
                        <td><Status value={item.status} /></td>
                        <td>
                          <div className="flex flex-wrap gap-2">
                            <button
                              type="button"
                              disabled={apiUnavailable}
                              className={secondary + ' text-xs'}
                              onClick={() => openAdminAction(item, 'ACTIVATE')}
                            >
                              Activate
                            </button>
                            <button
                              type="button"
                              disabled={apiUnavailable}
                              className={secondary + ' text-xs'}
                              onClick={() => openAdminAction(item, 'SUSPEND')}
                            >
                              Suspend
                            </button>
                          </div>
                        </td>
                      </tr>
                    ))
                    : null}
                </Table>
                <Pagination
                  data={{
                    items: result.data.items,
                    page: result.data.page,
                    size: result.data.size,
                    total: result.data.totalElements,
                  }}
                  onPage={page => setFilters(current => ({ ...current, page }))}
                />
              </>
            ) : (
              <div className="rounded-xl border border-dashed border-slate-300 bg-slate-50 p-8 text-center text-sm text-slate-600">
                Organization subscription records will appear once Developer 1 completes the subscription administration endpoints.
              </div>
            )}
          </section>
        </div>
      </Loading>

      {adminAction && (
        <ActionDialog
          action={adminAction}
          close={() => setAdminAction(null)}
          completed={() => {
            setAdminAction(null)
            setRevision(value => value + 1)
          }}
        />
      )}
    </div>
  )
}

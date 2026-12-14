import { useEffect, useRef, useState } from 'react'
import type { FormEvent } from 'react'
import { MessageSquarePlus, RefreshCw, Send, ShieldAlert } from 'lucide-react'
import {
  Filters,
  Loading,
  Pagination,
  SelectFilter,
  button,
  field,
  panel,
  secondary,
} from '../../pages/admin/AdminComponents'
import { dateTime, humanize } from '../../pages/admin/adminData'
import {
  createConversation,
  getConversationSummary,
  getMessagingUnreadCount,
  listAuthorizedRecipients,
  listConversationMessages,
  listConversations,
  markConversationRead,
  sendMessage,
} from '../../services/messageService'
import { formatApiError } from '../../services/serviceHelpers'
import { useToast } from '../../context/toastContextValue'
import {
  CONVERSATION_CONTEXT_TYPES,
  DEFAULT_NEW_CONVERSATION_FORM,
  MAX_MESSAGE_LENGTH,
  validateMessageBody,
  validateNewConversationForm,
} from '../../types/message'
import type {
  AuthorizedRecipientOption,
  ConversationContextType,
  ConversationFilterParams,
  ConversationMessage,
  ConversationSummary,
  MessagePage,
  MessageServiceResult,
  MessagingUnreadSummary,
  NewConversationFormValues,
} from '../../types/message'

const DEFAULT_FILTERS: ConversationFilterParams = {
  search: '',
  contextType: '',
  unreadOnly: false,
  page: 0,
  size: 10,
}

function PendingNotice({ message }: { message: string }) {
  return (
    <div
      role="status"
      className="flex items-start gap-3 rounded-xl border border-amber-500/40 bg-[var(--status-warning-bg)] p-4 text-sm text-[var(--status-warning-text)]"
    >
      <ShieldAlert size={18} className="mt-0.5 shrink-0 text-amber-700" aria-hidden="true" />
      <p>{message}</p>
    </div>
  )
}

function roleScopeDescription(portal: 'student' | 'college' | 'industry'): string {
  switch (portal) {
    case 'student':
      return 'Students may message authorized college coordinators or assigned industry supervisors and mentors strictly within active participation requests, bookings or projects.'
    case 'college':
      return 'College Administrators and Faculty Coordinators may communicate with verified students in their college and partner industries for active requests and bookings.'
    case 'industry':
      return 'Industry staff may communicate only within conversations linked to assigned opportunities, confirmed college bookings or mentored projects.'
  }
}

function useMessagingDirectory(
  portal: 'student' | 'college' | 'industry',
  filters: ConversationFilterParams,
  revision: number,
) {
  const [data, setData] = useState<{
    conversations: MessageServiceResult<MessagePage<ConversationSummary>>
    recipients: MessageServiceResult<AuthorizedRecipientOption[]>
    unread: MessageServiceResult<MessagingUnreadSummary>
  } | undefined>(undefined)
  const [failed, setFailed] = useState(false)
  const [retryCount, setRetryCount] = useState(0)

  useEffect(() => {
    let active = true
    Promise.all([
      listConversations(portal, filters),
      listAuthorizedRecipients(portal),
      getMessagingUnreadCount(portal),
    ])
      .then(([conversations, recipients, unread]) => {
        if (!active) return
        setData({ conversations, recipients, unread })
        setFailed(false)
      })
      .catch(() => {
        if (!active) return
        setFailed(true)
      })
    return () => { active = false }
  }, [portal, filters, revision, retryCount])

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

export default function MessagingPanel({
  portal,
  onOpenContext,
}: {
  portal: 'student' | 'college' | 'industry'
  onOpenContext?: (contextType: ConversationContextType | null) => void
}) {
  const { pushToast } = useToast()
  const [filters, setFilters] = useState<ConversationFilterParams>(DEFAULT_FILTERS)
  const [revision, setRevision] = useState(0)
  const [selectedId, setSelectedId] = useState<number | null>(null)
  const [messagePage, setMessagePage] = useState(0)
  const [threadMessages, setThreadMessages] = useState<ConversationMessage[]>([])
  const [threadTotalPages, setThreadTotalPages] = useState(1)
  const [threadLoading, setThreadLoading] = useState(false)
  const [threadError, setThreadError] = useState(false)

  const [composerText, setComposerText] = useState('')
  const [composerTouched, setComposerTouched] = useState(false)
  const [sendBusy, setSendBusy] = useState(false)

  const [newOpen, setNewOpen] = useState(false)
  const [newValues, setNewValues] = useState<NewConversationFormValues>(DEFAULT_NEW_CONVERSATION_FORM)
  const [newTouched, setNewTouched] = useState<Record<string, boolean>>({})
  const [newShowErrors, setNewShowErrors] = useState(false)
  const [newBusy, setNewBusy] = useState(false)
  const [actionNotice, setActionNotice] = useState('')
  const [selectedRecipientKey, setSelectedRecipientKey] = useState('')

  const mountedRef = useRef(true)
  const threadSeqRef = useRef(0)
  const sendLockRef = useRef(false)
  const createLockRef = useRef(false)

  useEffect(() => {
    mountedRef.current = true
    return () => {
      mountedRef.current = false
    }
  }, [])

  const directory = useMessagingDirectory(portal, filters, revision)
  const conversationsResult = directory.data?.conversations
  const recipientsResult = directory.data?.recipients
  const unreadResult = directory.data?.unread
  const apiUnavailable =
    conversationsResult?.status === 'unavailable' || recipientsResult?.status === 'unavailable'

  const conversations =
    conversationsResult?.status === 'available' ? conversationsResult.data.items : []
  const selectedConversation =
    conversations.find(item => item.id === selectedId) ?? conversations[0] ?? null
  const activeConversationId = selectedConversation?.id ?? null

  const recipients =
    recipientsResult?.status === 'available' ? recipientsResult.data : []

  useEffect(() => {
    if (activeConversationId === null) {
      return
    }
    const seq = ++threadSeqRef.current
    Promise.all([
      listConversationMessages(activeConversationId, messagePage, 25),
      messagePage === 0 ? getConversationSummary(activeConversationId) : Promise.resolve(null),
    ])
      .then(([result]) => {
        if (!mountedRef.current || threadSeqRef.current !== seq) return
        setThreadLoading(false)
        setThreadError(false)
        if (result.status === 'available') {
          setThreadMessages(current =>
            messagePage === 0 ? result.data.items : [...result.data.items, ...current],
          )
          setThreadTotalPages(result.data.totalPages)
          if (selectedConversation && selectedConversation.unreadCount > 0) {
            void markConversationRead(activeConversationId).then(() => {
              if (mountedRef.current && threadSeqRef.current === seq) {
                setRevision(value => value + 1)
              }
            })
          }
        } else {
          setThreadMessages([])
        }
      })
      .catch(() => {
        if (!mountedRef.current || threadSeqRef.current !== seq) return
        setThreadLoading(false)
        setThreadError(true)
      })
  }, [activeConversationId, messagePage, revision, selectedConversation])

  const composerError = validateMessageBody(composerText)
  const newFormErrors = validateNewConversationForm(newValues)

  async function handleSend(event: FormEvent) {
    event.preventDefault()
    setComposerTouched(true)
    if (composerError || activeConversationId === null || apiUnavailable || sendLockRef.current) return
    sendLockRef.current = true
    setSendBusy(true)
    setActionNotice('')
    try {
      const response = await sendMessage(activeConversationId, composerText.trim())
      if (!mountedRef.current) return
      if (response.status === 'unavailable') {
        setActionNotice(response.reason)
      } else {
        setComposerText('')
        setComposerTouched(false)
        setRevision(value => value + 1)
        pushToast({ variant: 'success', title: 'Message submitted' })
      }
    } catch (failure) {
      if (mountedRef.current) {
        setActionNotice(formatApiError(failure, 'Message delivery failed. Your draft is preserved—please retry.'))
      }
    } finally {
      sendLockRef.current = false
      if (mountedRef.current) setSendBusy(false)
    }
  }

  async function handleCreateConversation(event: FormEvent) {
    event.preventDefault()
    setNewShowErrors(true)
    if (Object.keys(newFormErrors).length > 0 || apiUnavailable || createLockRef.current) return
    createLockRef.current = true
    setNewBusy(true)
    setActionNotice('')
    try {
      const response = await createConversation(portal, newValues)
      if (!mountedRef.current) return
      if (response.status === 'unavailable') {
        setActionNotice(response.reason)
      } else {
        setNewValues(DEFAULT_NEW_CONVERSATION_FORM)
        setSelectedRecipientKey('')
        setNewTouched({})
        setNewShowErrors(false)
        setNewOpen(false)
        setSelectedId(response.data.id)
        setMessagePage(0)
        setRevision(value => value + 1)
      }
    } catch (failure) {
      if (mountedRef.current) {
        setActionNotice(formatApiError(failure, 'Could not start conversation. Verify participant permissions and try again.'))
      }
    } finally {
      createLockRef.current = false
      if (mountedRef.current) setNewBusy(false)
    }
  }

  return (
    <div className="space-y-6">
      <div role="status" className="rounded-xl border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] p-4 text-sm text-[var(--text-primary)]">
        {roleScopeDescription(portal)}
      </div>

      {actionNotice && <PendingNotice message={actionNotice} />}

      <Loading result={directory}>
        <div className="space-y-6">
          {apiUnavailable && (
            <PendingNotice
              message={
                conversationsResult?.status === 'unavailable'
                  ? conversationsResult.reason
                  : recipientsResult?.status === 'unavailable'
                    ? recipientsResult.reason
                    : 'Messaging APIs are currently unavailable.'
              }
            />
          )}

          <div className="flex flex-wrap items-center justify-between gap-3">
            <Filters onSearch={search => setFilters(current => ({ ...current, search, page: 0 }))}>
              <SelectFilter
                label="Context"
                value={filters.contextType}
                onChange={value =>
                  setFilters(current => ({
                    ...current,
                    contextType: value as ConversationFilterParams['contextType'],
                    page: 0,
                  }))
                }
                options={[...CONVERSATION_CONTEXT_TYPES]}
              />
              <label className="flex items-center gap-2 pb-2 text-sm font-medium text-[var(--text-secondary)]">
                <input
                  type="checkbox"
                  checked={filters.unreadOnly}
                  onChange={event =>
                    setFilters(current => ({ ...current, unreadOnly: event.target.checked, page: 0 }))
                  }
                />
                Unread only
              </label>
            </Filters>

            <button
              type="button"
              className={button + ' inline-flex items-center gap-2'}
              onClick={() => setNewOpen(current => !current)}
            >
              <MessageSquarePlus size={16} aria-hidden="true" />
              {newOpen ? 'Close new conversation' : 'New authorized conversation'}
            </button>
          </div>

          {newOpen && (
            <section className={panel + ' space-y-4 p-6'} aria-labelledby="new-conv-heading">
              <div>
                <h2 id="new-conv-heading" className="text-lg font-semibold text-[var(--text-primary)]">
                  Start an authorized conversation
                </h2>
                <p className="mt-1 text-xs text-[var(--text-muted)]">
                  Recipients are restricted to authorized participants within shared bookings, custom requests or projects.
                </p>
              </div>
              <form noValidate onSubmit={event => void handleCreateConversation(event)} className="grid gap-4 sm:grid-cols-2">
                <label className="block text-sm">
                  <span className="mb-1 block font-medium text-[var(--text-primary)]">Authorized recipient *</span>
                  <select
                    value={selectedRecipientKey}
                    onChange={event => {
                      const key = event.target.value
                      setSelectedRecipientKey(key)
                      const chosen = recipients.find(
                        item => `${item.userId}:${item.contextType}:${item.contextId}` === key,
                      )
                      if (chosen) {
                        setNewValues(current => ({
                          ...current,
                          recipientUserId: String(chosen.userId),
                          contextType: chosen.contextType,
                          contextId: String(chosen.contextId),
                        }))
                      } else {
                        setNewValues(current => ({
                          ...current,
                          recipientUserId: '',
                          contextId: '',
                        }))
                      }
                    }}
                    onBlur={() => setNewTouched(current => ({ ...current, recipientUserId: true }))}
                    disabled={apiUnavailable || recipients.length === 0}
                    className={field}
                  >
                    <option value="">
                      {recipients.length > 0 ? 'Select recipient & workflow context' : 'No authorized recipients loaded'}
                    </option>
                    {recipients.map(recipient => {
                      const key = `${recipient.userId}:${recipient.contextType}:${recipient.contextId}`
                      return (
                        <option key={key} value={key}>
                          {recipient.displayName} ({recipient.roleLabel}
                          {recipient.organizationName ? ` · ${recipient.organizationName}` : ''}) —{' '}
                          {humanize(recipient.contextType)}
                          {recipient.contextReference ? ` (${recipient.contextReference})` : ''}
                        </option>
                      )
                    })}
                  </select>
                  {(newTouched.recipientUserId || newShowErrors) && newFormErrors.recipientUserId && (
                    <span className="mt-1 block text-xs text-[var(--status-error-text)]">{newFormErrors.recipientUserId}</span>
                  )}
                </label>

                <div className="block text-sm">
                  <span className="mb-1 block font-medium text-[var(--text-primary)]">Bound workflow context</span>
                  <div className="rounded-lg border border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)] px-3 py-2 text-xs text-[var(--text-secondary)]">
                    {newValues.contextId
                      ? `${humanize(newValues.contextType || 'BOOKING')} #${newValues.contextId}`
                      : 'Automatically bound from selected authorized recipient'}
                  </div>
                  {(newTouched.recipientUserId || newShowErrors) && newFormErrors.contextId && (
                    <span className="mt-1 block text-xs text-[var(--status-error-text)]">{newFormErrors.contextId}</span>
                  )}
                </div>

                <label className="block text-sm sm:col-span-2">
                  <span className="mb-1 block font-medium text-[var(--text-primary)]">Subject *</span>
                  <input
                    type="text"
                    maxLength={160}
                    value={newValues.subject}
                    onChange={event =>
                      setNewValues(current => ({ ...current, subject: event.target.value }))
                    }
                    onBlur={() => setNewTouched(current => ({ ...current, subject: true }))}
                    placeholder="e.g. Pre-visit safety instructions for Batch A"
                    className={field}
                  />
                  {(newTouched.subject || newShowErrors) && newFormErrors.subject && (
                    <span className="mt-1 block text-xs text-[var(--status-error-text)]">{newFormErrors.subject}</span>
                  )}
                </label>

                <label className="block text-sm sm:col-span-2">
                  <span className="mb-1 block font-medium text-[var(--text-primary)]">Message *</span>
                  <textarea
                    rows={3}
                    maxLength={MAX_MESSAGE_LENGTH}
                    value={newValues.initialMessage}
                    onChange={event =>
                      setNewValues(current => ({ ...current, initialMessage: event.target.value }))
                    }
                    onBlur={() => setNewTouched(current => ({ ...current, initialMessage: true }))}
                    placeholder="Write your message within documented communication guidelines"
                    className={field}
                  />
                  {(newTouched.initialMessage || newShowErrors) && newFormErrors.initialMessage && (
                    <span className="mt-1 block text-xs text-[var(--status-error-text)]">{newFormErrors.initialMessage}</span>
                  )}
                </label>

                <div className="flex flex-wrap gap-2 sm:col-span-2">
                  <button
                    type="submit"
                    disabled={apiUnavailable || newBusy}
                    className={button}
                  >
                    {apiUnavailable ? 'Send unavailable (pending API)' : newBusy ? 'Creating…' : 'Create conversation'}
                  </button>
                  <button
                    type="button"
                    className={secondary}
                    onClick={() => setNewOpen(false)}
                  >
                    Cancel
                  </button>
                </div>
              </form>
            </section>
          )}

          <div className="grid gap-6 lg:grid-cols-12">
            <section className={panel + ' space-y-4 p-5 lg:col-span-5'}>
              <div className="flex items-center justify-between gap-2">
                <h2 className="text-base font-semibold text-[var(--text-primary)]">Conversations</h2>
                <div className="flex items-center gap-2 text-xs text-[var(--text-muted)]">
                  {unreadResult?.status === 'available' && unreadResult.data.unreadMessagesCount > 0 && (
                    <span className="rounded-full bg-[#B68B35] px-2 py-0.5 font-semibold text-white">
                      {unreadResult.data.unreadMessagesCount} unread
                    </span>
                  )}
                  <span>
                    {conversationsResult?.status === 'available'
                      ? `${conversationsResult.data.totalElements} threads`
                      : 'Pending API'}
                  </span>
                </div>
              </div>

              {conversations.length > 0 ? (
                <>
                  <ul className="space-y-2">
                    {conversations.map(item => {
                      const active = item.id === activeConversationId
                      return (
                        <li key={item.id}>
                          <button
                            type="button"
                            onClick={() => {
                              setSelectedId(item.id)
                              setMessagePage(0)
                              setThreadLoading(true)
                            }}
                            className={`w-full rounded-xl border p-3.5 text-left transition ${
                              active
                                ? 'border-[var(--border-gold)] bg-[#B68B35]/15/70'
                                : 'border-[var(--border-subtle)] bg-[var(--bg-surface)] hover:bg-[var(--bg-surface-secondary)]'
                            }`}
                          >
                            <div className="flex items-start justify-between gap-2">
                              <p className="font-semibold text-[var(--text-primary)]">{item.subject}</p>
                              {item.unreadCount > 0 && (
                                <span className="rounded-full bg-[#B68B35] px-2 py-0.5 text-xs font-semibold text-white">
                                  {item.unreadCount} unread
                                </span>
                              )}
                            </div>
                            <p className="mt-1 text-xs text-[var(--text-muted)]">
                              {item.participants.map(p => `${p.displayName} (${p.roleLabel})`).join(', ')}
                            </p>
                            {item.contextType && (
                              <p className="mt-1 text-xs font-medium text-[var(--accent-primary)]">
                                {humanize(item.contextType)}
                                {item.contextTitle ? `: ${item.contextTitle}` : ''}
                              </p>
                            )}
                            {item.lastMessagePreview && (
                              <p className="mt-1 line-clamp-1 text-xs text-[var(--text-muted)]">
                                {item.lastMessagePreview}
                              </p>
                            )}
                            <p className="mt-1 text-[11px] text-[var(--text-muted)]">
                              {item.lastMessageAt ? dateTime(item.lastMessageAt) : 'No messages yet'}
                            </p>
                          </button>
                        </li>
                      )
                    })}
                  </ul>
                  {conversationsResult?.status === 'available' && (
                    <Pagination
                      data={{
                        items: conversationsResult.data.items,
                        page: conversationsResult.data.page,
                        size: conversationsResult.data.size,
                        total: conversationsResult.data.totalElements,
                      }}
                      onPage={page => setFilters(current => ({ ...current, page }))}
                    />
                  )}
                </>
              ) : (
                <div className="rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-6 text-center text-sm text-[var(--text-muted)]">
                  {apiUnavailable
                    ? 'Conversation threads will populate once Developer 1 enables messaging endpoints.'
                    : 'No authorized conversations match your filters yet.'}
                </div>
              )}
            </section>

            <section className={panel + ' flex flex-col justify-between space-y-4 p-5 lg:col-span-7'}>
              {selectedConversation ? (
                <>
                  <div className="flex flex-wrap items-start justify-between gap-3 border-b border-[var(--border-subtle)] pb-4">
                    <div>
                      <h2 className="text-lg font-semibold text-[var(--text-primary)]">{selectedConversation.subject}</h2>
                      <p className="mt-1 text-xs text-[var(--text-muted)]">
                        Participants:{' '}
                        {selectedConversation.participants
                          .map(p => `${p.displayName} (${p.roleLabel})`)
                          .join(', ')}
                      </p>
                    </div>
                    {selectedConversation.contextType && onOpenContext && (
                      <button
                        type="button"
                        className={secondary + ' text-xs'}
                        onClick={() => onOpenContext(selectedConversation.contextType)}
                      >
                        Open {humanize(selectedConversation.contextType).toLowerCase()}
                      </button>
                    )}
                  </div>

                  {threadError ? (
                    <div role="alert" className="flex items-center justify-between gap-3 rounded-lg bg-[var(--status-error-bg)] p-4 text-sm text-[var(--status-error-text)]">
                      <span>Could not load messages for this thread.</span>
                      <button
                        type="button"
                        className={secondary + ' text-xs'}
                        onClick={() => setRevision(value => value + 1)}
                      >
                        <RefreshCw size={14} aria-hidden="true" /> Retry
                      </button>
                    </div>
                  ) : threadLoading ? (
                    <p role="status" className="py-8 text-center text-sm text-[var(--text-muted)]">
                      Loading messages…
                    </p>
                  ) : (
                    <div className="space-y-3">
                      {messagePage + 1 < threadTotalPages && (
                        <button
                          type="button"
                          className={secondary + ' w-full text-xs'}
                          onClick={() => setMessagePage(current => current + 1)}
                        >
                          Load older messages
                        </button>
                      )}
                      {threadMessages.length > 0 ? (
                        <ul className="max-h-96 space-y-3 overflow-y-auto pr-1">
                          {threadMessages.map(msg => (
                            <li
                              key={msg.id}
                              className={`rounded-xl border p-3.5 text-sm ${
                                msg.ownMessage
                                  ? 'ml-6 border-[var(--border-gold)]/50 bg-[#B68B35]/15/70'
                                  : 'mr-6 border-[var(--border-subtle)] bg-[var(--bg-surface-secondary)]'
                              }`}
                            >
                              <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-[var(--text-muted)]">
                                <span className="font-semibold text-[var(--text-primary)]">
                                  {msg.senderName} ({msg.senderRoleLabel})
                                </span>
                                <span>
                                  {dateTime(msg.sentAt)} · {msg.readAt ? 'Read' : 'Sent'}
                                </span>
                              </div>
                              <p className="mt-1.5 whitespace-pre-wrap text-[var(--text-primary)]">{msg.body}</p>
                            </li>
                          ))}
                        </ul>
                      ) : (
                        <p className="py-6 text-center text-sm text-[var(--text-muted)]">
                          No messages in this thread yet.
                        </p>
                      )}
                    </div>
                  )}

                  <form noValidate onSubmit={event => void handleSend(event)} className="space-y-3 border-t border-[var(--border-subtle)] pt-4">
                    <label className="block text-sm">
                      <span className="mb-1 flex items-center justify-between font-medium text-[var(--text-primary)]">
                        <span>Reply to conversation</span>
                        <span className="text-xs font-normal text-[var(--text-muted)]">
                          {composerText.length} / {MAX_MESSAGE_LENGTH}
                        </span>
                      </span>
                      <textarea
                        rows={3}
                        maxLength={MAX_MESSAGE_LENGTH}
                        value={composerText}
                        onChange={event => setComposerText(event.target.value)}
                        onBlur={() => setComposerTouched(true)}
                        placeholder="Write your reply..."
                        className={field}
                      />
                      {composerTouched && composerError && (
                        <span className="mt-1 block text-xs text-[var(--status-error-text)]">{composerError}</span>
                      )}
                    </label>
                    <button
                      type="submit"
                      disabled={apiUnavailable || sendBusy}
                      className={button + ' inline-flex items-center gap-2'}
                    >
                      <Send size={15} aria-hidden="true" />
                      {apiUnavailable ? 'Send unavailable (pending API)' : sendBusy ? 'Sending…' : 'Send message'}
                    </button>
                  </form>
                </>
              ) : (
                <div className="flex min-h-64 flex-col items-center justify-center rounded-xl border border-dashed border-[var(--border-strong)] bg-[var(--bg-surface-secondary)] p-8 text-center text-sm text-[var(--text-muted)]">
                  Select a conversation thread or start an authorized conversation when backend messaging APIs are active.
                </div>
              )}
            </section>
          </div>
        </div>
      </Loading>
    </div>
  )
}

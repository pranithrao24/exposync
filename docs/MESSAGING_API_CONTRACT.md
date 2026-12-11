# ExpoSync Messaging API Contract (Phase 8)

## Overview

Phase 8 Module A implements database-backed **Authorized, Context-Bound Messaging** (`feature/backend`, Flyway `V14__messaging_notifications_and_reviews.sql`) in `com.exposync.messaging`.

- **Architecture**: REST APIs + periodic polling (no WebSockets, attachments, voice/video, or external brokers).
- **Principal & Privacy**: Sender identity is derived exclusively from the authenticated JWT principal (`principal.getName()`). Every route returns `Cache-Control: no-store`. Messages are stored and returned as plain text (length `1..2000`); clients must render message bodies and subjects strictly as escaped plain text without HTML interpretation.
- **`PLATFORM_ADMIN` exclusion**: `PLATFORM_ADMIN` is denied (`403 Forbidden`) at both `SecurityConfiguration` and `MessagingService` layers on all private conversation endpoints.

---

## Context Types & Authorization Matrix

### `ConversationContextType`
`BOOKING` | `PARTICIPATION_REQUEST` | `OPPORTUNITY`

(`CUSTOM_REQUEST` and `PROJECT` frontend enum values remain deferred; unrequested modules were not invented to satisfy messaging.)

| Role | `BOOKING` Context | `PARTICIPATION_REQUEST` Context | `OPPORTUNITY` Context |
|---|---|---|---|
| `STUDENT` | Active `booking_participants` on **`CONFIRMED` / `COMPLETED`** bookings only: may message own College Admin / matching Faculty Coordinator OR hosting Industry Admin / Supervisor / assigned Mentor. | Own active request (`SUBMITTED`/`UNDER_REVIEW`/`NOMINATED`/`APPROVED`) only: may message **own College Admin or student-department Faculty Coordinator only** (College-mediated; **no direct Industry messaging**). | **Forbidden (`403`)** (prevents unsolicited Student-to-Industry cold messaging). |
| `COLLEGE_ADMIN`, scoped `FACULTY_COORDINATOR` | Own college bookings (`REQUESTED`/`APPROVED`/`CONFIRMED`/`COMPLETED`; coordinator department-scoped): may message active booking Students OR hosting Industry Admin/Supervisor/assigned Mentor. | Own college active requests (coordinator department-scoped): may message requesting Student OR (only after `NOMINATED`/`APPROVED`) hosting Industry Admin/Supervisor. | Verified College reps may initiate/participate on `PUBLISHED` opportunities with hosting Industry Admin/Supervisor. |
| `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, assigned `INDUSTRY_MENTOR` | Own industry active bookings (mentor strictly restricted to assigned `session_id`): may message College reps OR (strictly if booking is `CONFIRMED`/`COMPLETED`) active booking Students. | Own industry **`NOMINATED`/`APPROVED`** requests only (mentor requires active assigned session): may message College Admin/Coordinator only (College-mediated). | `INDUSTRY_ADMIN`/`INDUSTRY_SUPERVISOR` may message verified College reps on own `PUBLISHED` opportunities (`INDUSTRY_MENTOR` blocked from opportunity-wide chats). |

---

## Read/Unread & Idempotency Rules

- **Duplicate conversation lock**: `pair_dedupe_key = contextType:contextId:min(userId1,userId2):max(userId1,userId2)` (`uq_conversation_context_pair`) prevents concurrent duplicate conversation creation (`409 Conflict`).
- **Sender & read-state invariants**: Sending a message never marks prior unread incoming messages as read; sender messages are simply excluded from unread counts via `sender_user_id <> member.user_id`. Per-member `last_read_message_id` advances monotonically (`FOR UPDATE`) on `POST .../read`.
- **Historical post-cancellation access**: When an underlying booking is cancelled, rejected, or expired (or a participation request is closed/withdrawn), `POST .../messages` and new conversation creation are blocked (`409 Conflict`), while existing conversation members retain read-only historical transcript access (unless a Student was removed from an active booking roster or a mentor assignment/department scope was revoked).
- **Idempotent sends**: Optional `clientRequestId` (`<= 64` chars) maps to `uq_message_idempotency (conversation_id, sender_user_id, client_request_id)`. Identical retries return the existing message without creating duplicate rows or duplicate `INCOMING_MESSAGE` notifications; reusing a `clientRequestId` with **different body text** returns `409 Conflict`.

---

## API Endpoints (`16` Messaging Endpoints)

### Portal-Scoped Conversation Management (`/api/v1/{student|college|industry}/messages`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/{portal}/messages/conversations` | List member conversations (`search`, `contextType`, `unreadOnly`, `page`, `size`) | `200 OK` |
| `GET` | `/api/v1/{portal}/messages/recipients` | Discover currently authorized recipients & context metadata (`contextType`, `contextId`) | `200 OK` |
| `POST` | `/api/v1/{portal}/messages/conversations` | Create context-bound conversation with initial message | `201 Created` |
| `GET` | `/api/v1/{portal}/messages/unread-count` | Return `{ unreadConversationsCount, unreadMessagesCount }` | `200 OK` |

### Shared Member Thread Operations (`/api/v1/messages/conversations`)

| Method | Path | Purpose | Success |
|---|---|---|---|
| `GET` | `/api/v1/messages/conversations/{conversationId}` | View conversation summary (`404` for non-members or revoked coordinator scope; `403` for unassigned mentor) | `200 OK` |
| `GET` | `/api/v1/messages/conversations/{conversationId}/messages` | Paginated chronological messages (`page`, `size <= 100`) | `200 OK` |
| `POST` | `/api/v1/messages/conversations/{conversationId}/messages` | Send plain-text message (`1..2000` chars, optional `clientRequestId`) & trigger `INCOMING_MESSAGE` notification | `201 Created` |
| `POST` | `/api/v1/messages/conversations/{conversationId}/read` | Mark all current messages read for authenticated member (idempotent) | `200 OK` |

---

## Request & Response Examples

### Create Conversation (`POST /api/v1/college/messages/conversations`)

```json
{
  "recipientUserId": 22,
  "contextType": "BOOKING",
  "contextId": 12,
  "subject": "Schedule query",
  "initialMessage": "Confirming morning arrival roster.",
  "clientRequestId": "conv-bk-12-init"
}
```

---

## Frontend Integration Notes & Limitations

- **`origin/feature/frontend` (`948600a`)**: `frontend/src/services/messageService.ts` can wire directly to `/api/v1/{portal}/messages/*` and `/api/v1/messages/conversations/{conversationId}*`. Pass `contextId` from `AuthorizedRecipientOption` (`listAuthorizedRecipients` returns `contextType`, `contextId`, `contextReference`, `contextTitle`) when creating conversations.
- **Verification**: Clean Maven build (`123` main files, `42` test classes, **269 tests passing**, `0` failures/errors/skipped, `BUILD SUCCESS`, including `MessagingControllerTests` (17) and `MessagingServiceTests` (3)) and isolated MySQL verification ([verify_v14_communication.py](file:///c:/Users/sajeed/OneDrive/Documents/expo/scripts/verify_v14_communication.py), exit code `0`).
- **Limitations**: Plain text only (`CUSTOM_REQUEST` and `PROJECT` contexts deferred until their underlying domain modules are built; WebSockets, attachments, and real-time push excluded). Live `V8–V14` migrations and frontend integration remain pending.

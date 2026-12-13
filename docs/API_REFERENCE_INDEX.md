# API Reference Index

All ExpoSync REST endpoints are served under `/api/v1` and protected by Spring Security JWT authentication (`X-ExpoSync-Auth` / Bearer) and role/organization/department scoping unless explicitly marked public.

---

## 1. Domain API Groups & Verified Controller Base Paths

| Domain | Controller(s) | Base Path(s) | Access / Notes | Canonical Contract |
|---|---|---|---|---|
| **Health & Readiness** | `HealthController`, `DatabaseReadinessController` | `/api/v1/health`, `/api/v1/health/db` | Public (`GET`) | — |
| **Authentication & Invitations** | `AuthController`, `EmailVerificationController`, `GoogleOAuthController`, `ApplicantController`, `FacultyInvitationController`, `IndustryInvitationController`, `PortalController` | `/api/v1/auth`, `/api/v1/auth/email`, `/api/v1/auth/google`, `/api/v1/auth/application`, `/api/v1/auth/faculty-invitations`, `/api/v1/auth/industry-invitations`, `/api/v1/portals` | Public login/register/refresh (`HttpOnly` cookie), authenticated logout (`POST /logout` → `204`) | [AUTHENTICATION.md](AUTHENTICATION.md), [EMAIL_VERIFICATION.md](EMAIL_VERIFICATION.md), [GOOGLE_AUTHENTICATION.md](GOOGLE_AUTHENTICATION.md) |
| **Platform Administration** | `AdminController`, `VerificationController` | `/api/v1`, `/api/v1/verification` | `PLATFORM_ADMIN` | [PLATFORM_ADMIN.md](PLATFORM_ADMIN.md) |
| **College & Faculty Coordination** | `CollegeController` | `/api/v1/college` | `COLLEGE_ADMIN`, `FACULTY_COORDINATOR` (department-scoped) | [COLLEGE_DASHBOARD.md](COLLEGE_DASHBOARD.md) |
| **Industry, Supervisor & Mentor** | `IndustryController` | `/api/v1/industry` | `INDUSTRY_ADMIN`, `INDUSTRY_SUPERVISOR`, `INDUSTRY_MENTOR` | [INDUSTRY_DASHBOARD.md](INDUSTRY_DASHBOARD.md) |
| **Student Profile & Safety** | `StudentController` | `/api/v1/student` (incl. `/safety-consent`) | `STUDENT` | [STUDENT_API_CONTRACT.md](STUDENT_API_CONTRACT.md) |
| **Opportunities & Discovery** | `IndustryOpportunityController`, `OpportunityDiscoveryController` | `/api/v1/industry`, `/api/v1` | Industry publish/manage; authenticated discovery | [OPPORTUNITY_API_CONTRACT.md](OPPORTUNITY_API_CONTRACT.md) |
| **Participation & Bookings** | `CollegeBookingController`, `IndustryBookingController`, `StudentBookingController` | `/api/v1/college`, `/api/v1/industry`, `/api/v1/student` | Role-scoped participation, nominations, bookings | [BOOKING_API_CONTRACT.md](BOOKING_API_CONTRACT.md) |
| **Payments** | `CollegePaymentController`, `IndustryPaymentController`, `StudentPaymentController`, `PaymentWebhookController` | `/api/v1/college`, `/api/v1/industry`, `/api/v1/student`, `/api/v1/payments/webhooks` | Free lifecycle `NOT_REQUIRED`; Razorpay disabled in prod | [PAYMENT_API_CONTRACT.md](PAYMENT_API_CONTRACT.md) |
| **Attendance & QR** | `CollegeAttendanceController`, `IndustryAttendanceController`, `StudentAttendanceController` | `/api/v1/college`, `/api/v1/industry`, `/api/v1/student` | Supervisor/Admin QR verification; Admin finalization | [ATTENDANCE_API_CONTRACT.md](ATTENDANCE_API_CONTRACT.md) |
| **Assessments & Feedback** | `CollegeAssessmentController`, `IndustryAssessmentController`, `StudentAssessmentController` | `/api/v1/college`, `/api/v1/industry`, `/api/v1/student` | Mentor/Supervisor draft/submit; College approve; Industry publish | [ASSESSMENT_API_CONTRACT.md](ASSESSMENT_API_CONTRACT.md) |
| **Certificates & Public Verification** | `IndustryCertificateController`, `CollegeCredentialController`, `StudentCertificateController`, `PublicCertificateVerificationController` | `/api/v1/industry/certificates`, `/api/v1/college`, `/api/v1/student/certificates`, `/api/v1/public/certificates` | Industry issue/revoke; Student/College view/PDF; Public `GET /verify` | [CERTIFICATE_API_CONTRACT.md](CERTIFICATE_API_CONTRACT.md) |
| **Digital Exposure Passport** | `StudentPassportController`, `PublicPassportController` | `/api/v1/student/passport`, `/api/v1/public/passport` | Student view/PDF/share/revoke; Public `GET` & `GET /pdf` (token) | [PASSPORT_API_CONTRACT.md](PASSPORT_API_CONTRACT.md) |
| **Industry Projects** | `AdminProjectController`, `CollegeProjectController`, `IndustryProjectController`, `StudentProjectController` | `/api/v1/admin`, `/api/v1/college`, `/api/v1/industry`, `/api/v1/student` | Role-scoped project lifecycle & multipart submissions | [PROJECT_API_CONTRACT.md](PROJECT_API_CONTRACT.md) |
| **Custom Exposure Requests** | `AdminCustomRequestController`, `CollegeCustomRequestController`, `IndustryCustomRequestController` | `/api/v1/admin`, `/api/v1/college`, `/api/v1/industry` | College create/accept; Industry schedule; Admin oversight | [CUSTOM_EXPOSURE_REQUEST_API_CONTRACT.md](CUSTOM_EXPOSURE_REQUEST_API_CONTRACT.md) |
| **Messaging** | `CollegeMessagingController`, `IndustryMessagingController`, `StudentMessagingController`, `SharedMessagingController` | `/api/v1/college/messages`, `/api/v1/industry/messages`, `/api/v1/student/messages`, `/api/v1/messages/conversations` | Participant-scoped conversation threads | [MESSAGING_API_CONTRACT.md](MESSAGING_API_CONTRACT.md) |
| **Notifications** | `NotificationController` | `/api/v1/notifications` | Authenticated user notifications | [NOTIFICATION_API_CONTRACT.md](NOTIFICATION_API_CONTRACT.md) |
| **Reviews & Moderation** | `AdminReviewController`, `CollegeReviewController`, `IndustryReviewController`, `StudentReviewController`, `ReviewDiscoveryController` | `/api/v1/admin/reviews`, `/api/v1/college/reviews`, `/api/v1/industry/reviews`, `/api/v1/student/reviews`, `/api/v1` | Verified student reviews, industry replies, admin moderation | [REVIEW_API_CONTRACT.md](REVIEW_API_CONTRACT.md) |
| **Subscriptions** | `AdminSubscriptionController`, `CollegeSubscriptionController`, `IndustrySubscriptionController` | `/api/v1/admin`, `/api/v1/college/subscription`, `/api/v1/industry/subscription` | Admin plans/policies; College & Industry subscription view/manage | [SUBSCRIPTION_API_CONTRACT.md](SUBSCRIPTION_API_CONTRACT.md) |

See [BACKEND_API_INVENTORY.md](BACKEND_API_INVENTORY.md) for the complete endpoint inventory.

# ExpoSync Seven-Role User Guide

This guide uses the exact navigation labels shown in the ExpoSync web portals (`https://exposync.vercel.app`).

---

## 1. Platform Admin (`/portals/admin`)
- **Overview:** View platform-wide counts of colleges, industries, students, and active users.
- **Colleges** & **Industries:** Browse verified and registered institutions.
- **Students:** Inspect registered student records across colleges.
- **User management:** View user accounts and role assignments.
- **Verification requests:** Review pending organization applications and inspect uploaded verification documents.
- **Live projects:** Monitor V16 industry projects across organizations.
- **Custom requests:** Oversee V17 college-to-industry custom exposure requests.
- **Review moderation:** Filter reviews (`Exposure type`, `Rating`, `Moderation state: All`) and moderate flagged feedback.
- **Subscriptions:** Manage subscription plans, policies, and organization usage.
- **Notifications** & **Audit logs:** View system notifications and administrative audit trails.
- **Account settings:** View administrator account details (`Google Sign-In` is disabled in prototype mode).

---

## 2. College Admin (`/portals/college`)
- **Overview:** View college verification status, department/student/coordinator counts, and recent college activity.
- **College Profile:** View and manage verified college details.
- **Departments:** Create and manage academic departments.
- **Faculty Coordinators:** Invite and manage department-scoped faculty coordinators.
- **Students** & **Student Verification:** Review student directories and approve/reject student registrations.
- **Opportunities:** Discover published industry opportunities and sessions.
- **Participation Requests:** Review student requests and faculty nominations.
- **Bookings:** Create, submit, and track institutional bookings (`EXP-...`).
- **Custom Requests:** Submit custom exposure requests to industries and accept scheduled proposals.
- **Attendance**, **Projects**, **Assessments**, **Certificates**, **Reviews & Feedback**, **Messages**, **Notifications**, **Subscription**, and **Account Settings**.

---

## 3. Faculty Coordinator (`/portals/college`)
- Operates within the **assigned department scope** (`College Profile`, `Departments`, and `Faculty Coordinators` are hidden).
- **Overview:** Department-scoped student and activity summary.
- **Students** & **Student Verification:** View and verify students in the coordinator's department.
- **Opportunities** & **Participation Requests:** Review student participation requests and submit faculty nominations.
- **Bookings:** View department bookings and assist with booking workflows.
- **Attendance** & **Assessments:** Monitor student attendance records and assessment approval history.
- **Projects**, **Certificates**, **Custom Requests**, **Reviews & Feedback**, **Messages**, **Notifications**, **Subscription** (read-only), and **Account Settings**.

---

## 4. Industry Admin (`/portals/industry`)
- **Overview:** View active supervisors, active mentors, pending invitations, and recent industry activity.
- **Industry Profile:** Manage verified organization details.
- **Supervisors & Mentors:** Invite and manage industry staff accounts.
- **Opportunities:** Publish opportunities and schedule sessions with seat capacities.
- **Requests:** Review student participation requests and college custom exposure requests.
- **Bookings:** Approve, reject, or confirm college bookings.
- **Attendance:** Monitor session rosters and finalize attendance after sessions end.
- **Assessments:** Review draft evaluations and officially publish approved assessments.
- **Certificates:** Issue, reissue, or revoke official certificates.
- **Projects:** Create live industry projects, assign mentors, manage milestones, and complete/archive projects.
- **Reviews & Feedback**, **Messages**, **Notifications**, **Subscription**, and **Account Settings**.

---

## 5. Industry Supervisor (`/portals/industry`)
- **Overview:** View supervisor role scope (`Supervisors & Mentors` is hidden; org profile edits, booking confirmations, assessment publication, certificate issuance, and subscription changes are restricted to Industry Admins).
- **Opportunities** & **Bookings:** View assigned sessions and bookings (read-only).
- **Attendance:** View session attendance rosters, display session QR challenges, and verify participant QR passes.
- **Assessments**, **Projects**, **Certificates**, **Requests**, **Reviews & Feedback**, **Messages**, **Notifications**, **Subscription** (read-only), and **Account Settings**.

---

## 6. Industry Mentor (`/portals/industry`)
- **Overview:** View mentor role scope (`Supervisors & Mentors` is hidden; administrative actions are restricted).
- **Assessments:** Prepare rubric evaluations, rate student skills, and view published assessment audit trails for assigned sessions.
- **Projects:** View assigned live industry projects, inspect student submissions, and post mentor feedback/reviews.
- **Opportunities**, **Bookings**, **Attendance** (read-only), **Certificates** (read-only), **Requests**, **Reviews & Feedback**, **Messages**, **Notifications**, **Subscription** (read-only), and **Account Settings**.

---

## 7. Student (`/portals/student`)
- **Overview:** View verification status, bookings, completed exposures, certificates, active projects, and recent activity.
- **My Profile:** Manage academic profile, **Emergency Contact**, and **Safety Consent** acceptance.
- **Opportunities:** Browse published industrial visits, practical training, and sessions.
- **My Requests & Bookings:** Submit participation requests and track booking/payment status.
- **Attendance:** View verified attendance history and display participant QR passes.
- **Projects:** Discover live industry projects, apply, view milestones, and submit deliverables.
- **Assessments:** View published assessments, rubric scores, and verified skills.
- **Certificates:** Preview earned certificates and download official PDFs.
- **Exposure Passport:** View the dynamically compiled Digital Exposure Passport, export the **private official passport PDF**, and create/revoke time-limited **public share links** (`MINIMAL_VERIFIED` or `STANDARD`).
- **Reviews & Feedback**, **Messages**, **Notifications**, and **Account Settings**.

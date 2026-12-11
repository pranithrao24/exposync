package com.exposync.attendance;

import com.exposync.attendance.AttendanceModels.*;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class AttendanceService implements AttendanceOperations {
    private static final DateTimeFormatter UTC_FORMATTER =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'").withZone(ZoneOffset.UTC);

    private static final String STUDENT_ATTENDANCE_SELECT = """
            SELECT bp.id AS participant_id, bp.booking_id, b.booking_reference,
                   b.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                   b.industry_id, ind.name AS industry_name,
                   b.session_id, es.title AS session_title,
                   DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                   DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                   opp.location, b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state,
                   COALESCE(ar.status, 'EXPECTED') AS attendance_status,
                   ar.method_used,
                   DATE_FORMAT(ar.check_in_at, '%Y-%m-%dT%H:%i:%sZ') AS check_in_at,
                   DATE_FORMAT(ar.check_out_at, '%Y-%m-%dT%H:%i:%sZ') AS check_out_at,
                   DATE_FORMAT(ar.verified_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at,
                   COALESCE(aw.status, 'NOT_OPENED') AS window_status
            FROM booking_participants bp
            JOIN bookings b ON b.id = bp.booking_id
            JOIN industry_opportunities opp ON opp.id = b.opportunity_id
            JOIN organizations ind ON ind.id = b.industry_id
            JOIN exposure_sessions es ON es.id = b.session_id
            LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
            LEFT JOIN attendance_windows aw ON aw.session_id = b.session_id
            """;

    private static final String INDUSTRY_ROSTER_SELECT = """
            SELECT bp.id AS participant_id, bp.booking_id, b.booking_reference,
                   bp.student_user_id, reg.display_name AS student_name, stu.email_normalized AS student_email,
                   prof.roll_number, col.name AS college_name, dept.name AS department_name,
                   b.opportunity_id, opp.title AS opportunity_title, opp.exposure_type, b.session_id,
                   COALESCE(ar.status, 'EXPECTED') AS attendance_status,
                   ar.method_used,
                   DATE_FORMAT(ar.check_in_at, '%Y-%m-%dT%H:%i:%sZ') AS check_in_at,
                   DATE_FORMAT(ar.check_out_at, '%Y-%m-%dT%H:%i:%sZ') AS check_out_at,
                   DATE_FORMAT(ar.verified_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at,
                   ar.correction_status, ar.correction_reason,
                   ar.id AS record_id
            FROM booking_participants bp
            JOIN bookings b ON b.id = bp.booking_id
            JOIN industry_opportunities opp ON opp.id = b.opportunity_id
            JOIN organizations col ON col.id = b.college_id
            JOIN account_registrations reg ON reg.organization_id = bp.college_id AND reg.user_id = bp.student_user_id
            JOIN users stu ON stu.id = bp.student_user_id
            JOIN exposure_sessions es ON es.id = b.session_id
            LEFT JOIN college_student_profiles prof
                ON prof.student_user_id = bp.student_user_id AND prof.college_id = bp.college_id
            LEFT JOIN college_departments dept
                ON dept.id = prof.department_id AND dept.college_id = bp.college_id
            LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
            """;

    private static final String COLLEGE_ATTENDANCE_SELECT = """
            SELECT bp.id AS participant_id, bp.student_user_id, reg.display_name AS student_name,
                   stu.email_normalized AS student_email, prof.roll_number,
                   COALESCE(prof.department_id, b.department_id) AS department_id,
                   COALESCE(dept.name, b.department_name) AS department_name,
                   bp.booking_id, b.booking_reference,
                   b.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                   b.industry_id, ind.name AS industry_name,
                   b.session_id, es.title AS session_title,
                   DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                   DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                   COALESCE(ar.status, 'EXPECTED') AS attendance_status,
                   ar.method_used,
                   DATE_FORMAT(ar.check_in_at, '%Y-%m-%dT%H:%i:%sZ') AS check_in_at,
                   DATE_FORMAT(ar.check_out_at, '%Y-%m-%dT%H:%i:%sZ') AS check_out_at,
                   DATE_FORMAT(ar.verified_at, '%Y-%m-%dT%H:%i:%sZ') AS verified_at
            FROM booking_participants bp
            JOIN bookings b ON b.id = bp.booking_id
            JOIN industry_opportunities opp ON opp.id = b.opportunity_id
            JOIN organizations ind ON ind.id = b.industry_id
            JOIN exposure_sessions es ON es.id = b.session_id
            JOIN account_registrations reg ON reg.organization_id = bp.college_id AND reg.user_id = bp.student_user_id
            JOIN users stu ON stu.id = bp.student_user_id
            LEFT JOIN college_student_profiles prof
                ON prof.student_user_id = bp.student_user_id AND prof.college_id = bp.college_id
            LEFT JOIN college_departments dept
                ON dept.id = prof.department_id AND dept.college_id = bp.college_id
            LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
            """;

    private final JdbcClient jdbc;
    private final AttendanceQrTokenService tokenService;
    private final NotificationEventSink notifications;

    public AttendanceService(JdbcClient jdbc, AttendanceQrTokenService tokenService) {
        this(jdbc, tokenService, NotificationEventSink.NOOP);
    }

    @Autowired
    public AttendanceService(JdbcClient jdbc, AttendanceQrTokenService tokenService, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.tokenService = tokenService;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    // -------------------------------------------------------------------------
    // Student Endpoints
    // -------------------------------------------------------------------------

    @Override
    public AttendancePage<StudentAttendanceRecord> listStudentAttendance(long actorId, AttendanceFilters filters) {
        requireStudentScope(actorId);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.attendanceStatus(), AttendanceStatus.class, "attendance status");

        StringBuilder where = new StringBuilder(" WHERE bp.student_user_id = ? AND bp.is_active = TRUE");
        List<Object> params = new ArrayList<>();
        params.add(actorId);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append(" AND (LOWER(b.booking_reference) LIKE LOWER(?) OR LOWER(opp.title) LIKE LOWER(?) OR LOWER(ind.name) LIKE LOWER(?))");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND COALESCE(ar.status, 'EXPECTED') = ?");
            params.add(status);
        }

        long total = jdbc.sql("""
                SELECT COUNT(*)
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                JOIN organizations ind ON ind.id = b.industry_id
                LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
                """ + where).params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<StudentAttendanceRecord> items = jdbc.sql(
                        STUDENT_ATTENDANCE_SELECT + where + " ORDER BY es.start_at DESC, bp.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(this::studentAttendanceRow).list();
        return new AttendancePage<>(items, total, page, size);
    }

    @Override
    public StudentAttendanceRecord getStudentAttendance(long actorId, long participantId) {
        requireStudentScope(actorId);
        StudentAttendanceRecord base = jdbc.sql(STUDENT_ATTENDANCE_SELECT + """
                 WHERE bp.id = ? AND bp.student_user_id = ? AND bp.is_active = TRUE
                """).params(participantId, actorId).query(this::studentAttendanceRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Attendance record not found."));
        List<AttendanceAuditEntry> history = loadAuditHistoryForStudent(base.sessionId(), actorId);
        return new StudentAttendanceRecord(
                base.id(), base.bookingId(), base.bookingReference(), base.opportunityId(), base.opportunityTitle(),
                base.exposureType(), base.industryId(), base.industryName(), base.sessionId(), base.sessionTitle(),
                base.sessionStartAt(), base.sessionEndAt(), base.location(), base.bookingStatus(), base.paymentStatus(),
                base.eligibleForAttendance(), base.ineligibilityReason(), base.attendanceStatus(), base.methodUsed(),
                base.checkInAt(), base.checkOutAt(), base.verifiedAt(), base.qrTokenAvailable(),
                base.windowStatus(), history);
    }

    @Override
    public AttendanceQrToken getStudentParticipantQrStatus(long actorId, long bookingId, long sessionId) {
        requireStudentScope(actorId);
        ParticipantEligibilityRow participant = jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, b.booking_reference, b.industry_id, b.college_id,
                       b.session_id, b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN exposure_sessions es ON es.id = b.session_id
                WHERE bp.booking_id = ? AND b.session_id = ? AND bp.student_user_id = ? AND bp.is_active = TRUE
                """).params(bookingId, sessionId, actorId).query(AttendanceService::participantEligibilityRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking participant not found."));

        String ineligibility = checkIneligibility(participant.pricingType(), participant.bookingStatus(),
                participant.paymentStatus(), participant.sessionState(), true);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        AttendanceWindowStatus windowStatus = jdbc.sql("SELECT status FROM attendance_windows WHERE session_id = ?")
                .param(sessionId).query((r, n) -> AttendanceWindowStatus.valueOf(r.getString("status")))
                .optional().orElse(AttendanceWindowStatus.NOT_OPENED);

        QrTokenMetadata active = jdbc.sql("""
                SELECT DATE_FORMAT(issued_at, '%Y-%m-%dT%H:%i:%sZ') AS issued_at,
                       DATE_FORMAT(expires_at, '%Y-%m-%dT%H:%i:%sZ') AS expires_at
                FROM attendance_qr_tokens
                WHERE session_id = ? AND booking_id = ? AND student_user_id = ?
                  AND token_type = 'PARTICIPANT_QR' AND revoked_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
                ORDER BY id DESC LIMIT 1
                """).params(sessionId, bookingId, actorId)
                .query((r, n) -> new QrTokenMetadata(r.getString("issued_at"), r.getString("expires_at")))
                .optional().orElse(null);

        return new AttendanceQrToken(
                null, null, AttendanceMethod.PARTICIPANT_QR, bookingId, sessionId,
                active == null ? null : active.issuedAt(),
                active == null ? null : active.expiresAt(),
                active == null, windowStatus);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttendanceQrToken issueStudentParticipantQr(long actorId, long bookingId, long sessionId, boolean refresh) {
        requireStudentScope(actorId);
        ParticipantEligibilityRow participant = jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, b.booking_reference, b.industry_id, b.college_id,
                       b.session_id, b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN exposure_sessions es ON es.id = b.session_id
                WHERE bp.booking_id = ? AND b.session_id = ? AND bp.student_user_id = ? AND bp.is_active = TRUE
                """).params(bookingId, sessionId, actorId).query(AttendanceService::participantEligibilityRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking participant not found."));

        // Canonical lock hierarchy: bookings -> exposure_sessions -> attendance_windows
        BookingLock booking = lockBooking(bookingId);
        SessionTiming session = lockSession(sessionId);
        AttendanceWindowRow window = lockAttendanceWindow(sessionId);

        String ineligibility = checkIneligibility(booking.pricingType(), booking.status(),
                booking.paymentStatus(), session.state(), false);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }
        AttendanceWindowStatus windowStatus = window == null ? AttendanceWindowStatus.NOT_OPENED : window.status();
        if (windowStatus == AttendanceWindowStatus.FINALIZED) {
            throw new ResponseStatusException(CONFLICT, "Attendance has already been finalized for this session.");
        }
        Instant now = Instant.now();
        int effectiveTtl = ensureWithinQrWindowAndComputeTtl(session.startAt(), session.endAt(), now);

        // Revoke any existing active PARTICIPANT_QR for this student/session before issuing rotated opaque token
        jdbc.sql("""
                UPDATE attendance_qr_tokens
                SET revoked_at = UTC_TIMESTAMP(6), revoked_by = ?
                WHERE session_id = ? AND student_user_id = ? AND token_type = 'PARTICIPANT_QR' AND revoked_at IS NULL
                """).params(actorId, sessionId, actorId).update();

        String rawToken = tokenService.generateOpaqueToken();
        String digest = tokenService.digestHex(rawToken);
        jdbc.sql("""
                INSERT INTO attendance_qr_tokens
                    (token_digest, token_type, industry_id, session_id, booking_id, student_user_id, issued_by, expires_at)
                VALUES (?, 'PARTICIPANT_QR', ?, ?, ?, ?, ?, DATE_ADD(UTC_TIMESTAMP(6), INTERVAL ? SECOND))
                """).params(digest, participant.industryId(), sessionId, bookingId, actorId, actorId, effectiveTtl).update();

        return new AttendanceQrToken(
                rawToken, null, AttendanceMethod.PARTICIPANT_QR, bookingId, sessionId,
                UTC_FORMATTER.format(now), UTC_FORMATTER.format(now.plusSeconds(effectiveTtl)), false, windowStatus);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public QrVerificationResult submitStudentSessionQr(long actorId, String rawToken, QrAction action) {
        requireStudentScope(actorId);
        if (rawToken == null || rawToken.isBlank() || rawToken.strip().length() < 8) {
            throw new ResponseStatusException(BAD_REQUEST, "A valid attendance QR token is required.");
        }
        QrAction effectiveAction = action == null ? QrAction.CHECK_IN : action;
        String digest = tokenService.digestHex(rawToken);

        QrTokenRow tokenLookup = jdbc.sql("""
                SELECT id, token_type, industry_id, session_id, booking_id, student_user_id,
                       revoked_at IS NOT NULL AS revoked, expires_at <= UTC_TIMESTAMP(6) AS expired
                FROM attendance_qr_tokens
                WHERE token_digest = ?
                """).param(digest).query(AttendanceService::qrTokenRow).optional()
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Invalid attendance QR token."));

        if (tokenLookup.tokenType() != AttendanceMethod.SESSION_QR) {
            throw new ResponseStatusException(BAD_REQUEST, "Submitted token is not a valid session QR token.");
        }
        if (tokenLookup.revoked()) {
            throw new ResponseStatusException(CONFLICT, "This QR token has been revoked.");
        }
        if (tokenLookup.expired()) {
            throw new ResponseStatusException(CONFLICT, "This QR token has expired. Request a new session QR.");
        }

        ParticipantEligibilityRow participant = jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, b.booking_reference, b.industry_id, b.college_id,
                       b.session_id, b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN exposure_sessions es ON es.id = b.session_id
                WHERE b.session_id = ? AND b.industry_id = ? AND bp.student_user_id = ? AND bp.is_active = TRUE
                """).params(tokenLookup.sessionId(), tokenLookup.industryId(), actorId)
                .query(AttendanceService::participantEligibilityRow).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN,
                        "You are not an active confirmed participant for this session."));

        // Canonical lock order: bookings -> exposure_sessions -> attendance_windows -> attendance_qr_tokens -> attendance_records
        BookingLock booking = lockBooking(participant.bookingId());
        SessionTiming session = lockSession(tokenLookup.sessionId());
        AttendanceWindowRow window = lockAttendanceWindow(tokenLookup.sessionId());
        QrTokenRow lockedToken = lockQrToken(tokenLookup.id());

        if (lockedToken.revoked()) {
            throw new ResponseStatusException(CONFLICT, "This QR token has been revoked.");
        }
        if (lockedToken.expired()) {
            throw new ResponseStatusException(CONFLICT, "This QR token has expired.");
        }
        if (window == null || window.status() != AttendanceWindowStatus.OPEN) {
            throw new ResponseStatusException(CONFLICT, "Attendance window is not open for this session.");
        }
        ensureWithinQrWindowAndComputeTtl(session.startAt(), session.endAt(), Instant.now());
        String ineligibility = checkIneligibility(booking.pricingType(), booking.status(), booking.paymentStatus(), session.state(), false);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        return applyQrAction(
                participant.participantId(), participant.bookingId(), participant.bookingReference(),
                tokenLookup.sessionId(), participant.industryId(), participant.collegeId(),
                actorId, actorId, AttendanceMethod.SESSION_QR, lockedToken.id(), effectiveAction);
    }

    // -------------------------------------------------------------------------
    // College Monitoring Endpoints (Read-Only)
    // -------------------------------------------------------------------------

    @Override
    public CollegeAttendanceResponse listCollegeAttendance(long actorId, AttendanceFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        return queryCollegeAttendance(scope, null, filters);
    }

    @Override
    public CollegeAttendanceResponse listCollegeBookingAttendance(long actorId, long bookingId, AttendanceFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        String deptPredicate = scope.departmentId() == null ? "" : " AND b.department_id = ?";
        List<Object> params = new ArrayList<>(List.of(bookingId, scope.collegeId()));
        if (scope.departmentId() != null) params.add(scope.departmentId());
        boolean exists = jdbc.sql("SELECT b.id FROM bookings b WHERE b.id = ? AND b.college_id = ?" + deptPredicate)
                .params(params.toArray()).query(Long.class).optional().isPresent();
        if (!exists) {
            throw new ResponseStatusException(NOT_FOUND, "Booking not found in this college.");
        }
        return queryCollegeAttendance(scope, bookingId, filters);
    }

    // -------------------------------------------------------------------------
    // Industry Endpoints
    // -------------------------------------------------------------------------

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttendanceWindow openAttendanceWindow(long actorId, long sessionId) {
        long industryId = requireIndustryScope(actorId, true, false);
        // Canonical lock order: exposure_sessions -> attendance_windows
        SessionTarget session = lockIndustrySession(industryId, sessionId);
        if ("CANCELLED".equals(session.state()) || "COMPLETED".equals(session.state())) {
            throw new ResponseStatusException(CONFLICT, "Attendance window cannot be opened for a cancelled or completed session.");
        }
        ensureWithinQrWindowAndComputeTtl(session.startAt(), session.endAt(), Instant.now());
        AttendanceWindowRow window = lockAttendanceWindow(sessionId);
        if (window == null) {
            jdbc.sql("""
                    INSERT INTO attendance_windows (session_id, industry_id, status, opened_by)
                    VALUES (?, ?, 'OPEN', ?)
                    """).params(sessionId, industryId, actorId).update();
        } else if (window.status() == AttendanceWindowStatus.FINALIZED) {
            throw new ResponseStatusException(CONFLICT, "Attendance has already been finalized for this session.");
        } else if (window.status() == AttendanceWindowStatus.CLOSED) {
            jdbc.sql("""
                    UPDATE attendance_windows
                    SET status = 'OPEN', opened_by = ?, opened_at = UTC_TIMESTAMP(6)
                    WHERE session_id = ?
                    """).params(actorId, sessionId).update();
        }
        auditIndustry(industryId, actorId, "ATTENDANCE_WINDOW_OPENED", "EXPOSURE_SESSION", sessionId, "OPEN");
        List<Long> sessionStudents = jdbc.sql("""
                SELECT DISTINCT bp.student_user_id
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                WHERE b.session_id = ? AND bp.is_active = TRUE
                  AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                  AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                """).param(sessionId).query(Long.class).list();
        notifications.emitToUsers(sessionStudents, "att-open-sess-" + sessionId, NotificationType.ATTENDANCE,
                "Attendance window opened",
                "Attendance check-in is now open for your scheduled session.",
                "/student/attendance", "Open Attendance");
        return loadAttendanceWindow(sessionId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttendanceWindow closeAttendanceWindow(long actorId, long sessionId) {
        long industryId = requireIndustryScope(actorId, true, false);
        lockIndustrySession(industryId, sessionId);
        AttendanceWindowRow window = lockAttendanceWindow(sessionId);
        if (window == null) {
            throw new ResponseStatusException(CONFLICT, "Attendance window has not been opened for this session.");
        }
        if (window.status() == AttendanceWindowStatus.FINALIZED) {
            throw new ResponseStatusException(CONFLICT, "Attendance has already been finalized for this session.");
        }
        if (window.status() == AttendanceWindowStatus.OPEN) {
            jdbc.sql("""
                    UPDATE attendance_windows
                    SET status = 'CLOSED', closed_by = ?, closed_at = UTC_TIMESTAMP(6)
                    WHERE session_id = ?
                    """).params(actorId, sessionId).update();
        }
        revokeAllSessionTokens(sessionId, actorId);
        auditIndustry(industryId, actorId, "ATTENDANCE_WINDOW_CLOSED", "EXPOSURE_SESSION", sessionId, "CLOSED");
        return loadAttendanceWindow(sessionId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttendanceWindow finalizeSessionAttendance(long actorId, long sessionId) {
        long industryId = requireIndustryScope(actorId, false, true);

        // Lock all session bookings in deterministic order FIRST (bookings -> exposure_sessions -> attendance_windows -> records)
        List<SessionBookingRow> sessionBookings = jdbc.sql("""
                SELECT id, booking_status FROM bookings
                WHERE session_id = ? AND industry_id = ?
                ORDER BY id ASC FOR UPDATE
                """).params(sessionId, industryId)
                .query((r, n) -> new SessionBookingRow(r.getLong("id"), BookingStatus.valueOf(r.getString("booking_status"))))
                .list();

        boolean hasUnresolved = sessionBookings.stream()
                .anyMatch(b -> b.status() == BookingStatus.REQUESTED || b.status() == BookingStatus.APPROVED);
        if (hasUnresolved) {
            throw new ResponseStatusException(CONFLICT,
                    "Resolve, confirm, or cancel all pending REQUESTED or APPROVED bookings before finalizing attendance.");
        }
        List<Long> confirmedBookingIds = sessionBookings.stream()
                .filter(b -> b.status() == BookingStatus.CONFIRMED)
                .map(SessionBookingRow::id)
                .toList();

        SessionTarget session = lockIndustrySession(industryId, sessionId);
        if ("CANCELLED".equals(session.state())) {
            throw new ResponseStatusException(CONFLICT, "Cancelled sessions cannot be finalized.");
        }
        Instant now = Instant.now();
        if (now.isBefore(session.startAt())) {
            throw new ResponseStatusException(CONFLICT, "Attendance cannot be finalized before the session starts.");
        }
        if (now.isBefore(session.endAt())) {
            throw new ResponseStatusException(CONFLICT, "Attendance cannot be finalized before the session ends.");
        }
        AttendanceWindowRow window = lockAttendanceWindow(sessionId);
        if (window == null) {
            throw new ResponseStatusException(CONFLICT, "Open an attendance window before finalizing attendance.");
        }
        if (window.status() == AttendanceWindowStatus.FINALIZED) {
            throw new ResponseStatusException(CONFLICT, "Attendance has already been finalized for this session.");
        }

        revokeAllSessionTokens(sessionId, actorId);

        // Lock existing attendance records and reconcile EXPECTED -> ABSENT and CHECKED_OUT -> VERIFIED
        List<FinalizeParticipantRow> participants = jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, bp.college_id, bp.student_user_id,
                       b.pricing_type, b.booking_status, b.payment_status,
                       ar.id AS record_id, COALESCE(ar.status, 'EXPECTED') AS current_status
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
                WHERE bp.session_id = ? AND b.industry_id = ? AND bp.is_active = TRUE
                  AND b.booking_status = 'CONFIRMED'
                  AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                ORDER BY bp.id ASC FOR UPDATE
                """).params(sessionId, industryId).query((row, n) -> new FinalizeParticipantRow(
                row.getLong("participant_id"),
                row.getLong("booking_id"),
                row.getLong("college_id"),
                row.getLong("student_user_id"),
                row.getObject("record_id", Long.class),
                AttendanceStatus.valueOf(row.getString("current_status")))).list();

        for (FinalizeParticipantRow p : participants) {
            if (p.recordId() == null) {
                jdbc.sql("""
                        INSERT INTO attendance_records
                            (booking_participant_id, booking_id, session_id, industry_id, college_id, student_user_id,
                             status, method_used, correction_reason)
                        VALUES (?, ?, ?, ?, ?, ?, 'ABSENT', 'MANUAL', 'Marked absent during attendance finalization.')
                        """).params(p.participantId(), p.bookingId(), sessionId, industryId, p.collegeId(), p.studentUserId()).update();
                long recId = lastInsertedId();
                recordAudit(recId, sessionId, p.bookingId(), p.studentUserId(), actorId,
                        "FINALIZATION_AUTO_ABSENT", AttendanceStatus.EXPECTED, AttendanceStatus.ABSENT,
                        AttendanceMethod.MANUAL, "Marked absent during attendance finalization.");
            } else if (p.currentStatus() == AttendanceStatus.EXPECTED) {
                jdbc.sql("""
                        UPDATE attendance_records
                        SET status = 'ABSENT', method_used = COALESCE(method_used, 'MANUAL'),
                            correction_reason = COALESCE(correction_reason, 'Marked absent during attendance finalization.')
                        WHERE id = ?
                        """).param(p.recordId()).update();
                recordAudit(p.recordId(), sessionId, p.bookingId(), p.studentUserId(), actorId,
                        "FINALIZATION_AUTO_ABSENT", AttendanceStatus.EXPECTED, AttendanceStatus.ABSENT,
                        AttendanceMethod.MANUAL, "Marked absent during attendance finalization.");
            } else if (p.currentStatus() == AttendanceStatus.CHECKED_IN) {
                // Do not auto-verify CHECKED_IN participants without a completed check-out; preserve evidence explicitly
                recordAudit(p.recordId(), sessionId, p.bookingId(), p.studentUserId(), actorId,
                        "FINALIZATION_INCOMPLETE_CHECKIN", AttendanceStatus.CHECKED_IN, AttendanceStatus.CHECKED_IN,
                        null, "Participant checked in without check-out; preserved as CHECKED_IN and excluded from VERIFIED attendance.");
            } else if (p.currentStatus() == AttendanceStatus.CHECKED_OUT) {
                jdbc.sql("""
                        UPDATE attendance_records
                        SET status = 'VERIFIED', verified_at = UTC_TIMESTAMP(6), verified_by = ?
                        WHERE id = ?
                        """).params(actorId, p.recordId()).update();
                recordAudit(p.recordId(), sessionId, p.bookingId(), p.studentUserId(), actorId,
                        "FINALIZATION_VERIFIED", AttendanceStatus.CHECKED_OUT, AttendanceStatus.VERIFIED,
                        null, "Attendance verified upon session finalization.");
            }
        }

        jdbc.sql("""
                UPDATE attendance_windows
                SET status = 'FINALIZED',
                    closed_by = COALESCE(closed_by, ?),
                    closed_at = COALESCE(closed_at, UTC_TIMESTAMP(6)),
                    finalized_by = ?,
                    finalized_at = UTC_TIMESTAMP(6)
                WHERE session_id = ?
                """).params(actorId, actorId, sessionId).update();

        // Transition eligible CONFIRMED bookings -> COMPLETED without altering seats or payment_status
        for (Long bid : confirmedBookingIds) {
            int updated = jdbc.sql("""
                    UPDATE bookings
                    SET booking_status = 'COMPLETED', decision_by_user_id = ?,
                        decision_reason = 'Completed following attendance finalization.',
                        decision_at = UTC_TIMESTAMP(6)
                    WHERE id = ? AND booking_status = 'CONFIRMED'
                      AND (pricing_type = 'FREE' OR payment_status = 'SUCCEEDED')
                    """).params(actorId, bid).update();
            if (updated == 1) {
                jdbc.sql("""
                        INSERT INTO booking_status_history (booking_id, actor_id, from_status, to_status, reason)
                        VALUES (?, ?, 'CONFIRMED', 'COMPLETED', 'Completed following attendance finalization.')
                        """).params(bid, actorId).update();
            }
        }

        if (!"COMPLETED".equals(session.state())) {
            jdbc.sql("UPDATE exposure_sessions SET state = 'COMPLETED' WHERE id = ? AND state <> 'CANCELLED'")
                    .param(sessionId).update();
        }
        auditIndustry(industryId, actorId, "ATTENDANCE_FINALIZED", "EXPOSURE_SESSION", sessionId, "FINALIZED");
        for (FinalizeParticipantRow p : participants) {
            AttendanceStatus finalStatus = (p.recordId() == null || p.currentStatus() == AttendanceStatus.EXPECTED)
                    ? AttendanceStatus.ABSENT
                    : (p.currentStatus() == AttendanceStatus.CHECKED_OUT ? AttendanceStatus.VERIFIED : p.currentStatus());
            notifications.emit(p.studentUserId(), "att-fin-" + sessionId + "-" + p.participantId(),
                    NotificationType.ATTENDANCE,
                    "Session attendance finalized: " + finalStatus.name(),
                    "Your attendance for session #" + sessionId + " was finalized as " + finalStatus.name() + ".",
                    "/student/attendance", "View Attendance");
        }
        return loadAttendanceWindow(sessionId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttendanceQrToken issueSessionQr(long actorId, long sessionId, boolean regenerate) {
        long industryId = requireIndustryScope(actorId, true, false);
        SessionTarget session = lockIndustrySession(industryId, sessionId);
        if ("CANCELLED".equals(session.state()) || "COMPLETED".equals(session.state())) {
            throw new ResponseStatusException(CONFLICT, "QR tokens cannot be issued for cancelled or completed sessions.");
        }
        AttendanceWindowRow window = lockAttendanceWindow(sessionId);
        if (window == null || window.status() != AttendanceWindowStatus.OPEN) {
            throw new ResponseStatusException(CONFLICT, "Open the attendance window before generating a session QR token.");
        }
        Instant now = Instant.now();
        int effectiveTtl = ensureWithinQrWindowAndComputeTtl(session.startAt(), session.endAt(), now);

        jdbc.sql("""
                UPDATE attendance_qr_tokens
                SET revoked_at = UTC_TIMESTAMP(6), revoked_by = ?
                WHERE session_id = ? AND token_type = 'SESSION_QR' AND revoked_at IS NULL
                """).params(actorId, sessionId).update();

        String rawToken = tokenService.generateOpaqueToken();
        String digest = tokenService.digestHex(rawToken);
        jdbc.sql("""
                INSERT INTO attendance_qr_tokens
                    (token_digest, token_type, industry_id, session_id, booking_id, student_user_id, issued_by, expires_at)
                VALUES (?, 'SESSION_QR', ?, ?, NULL, NULL, ?, DATE_ADD(UTC_TIMESTAMP(6), INTERVAL ? SECOND))
                """).params(digest, industryId, sessionId, actorId, effectiveTtl).update();

        auditIndustry(industryId, actorId, regenerate ? "ATTENDANCE_QR_REGENERATED" : "ATTENDANCE_QR_ISSUED",
                "EXPOSURE_SESSION", sessionId, "TTL=" + effectiveTtl + "s");
        return new AttendanceQrToken(
                rawToken, null, AttendanceMethod.SESSION_QR, null, sessionId,
                UTC_FORMATTER.format(now), UTC_FORMATTER.format(now.plusSeconds(effectiveTtl)),
                false, AttendanceWindowStatus.OPEN);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public AttendanceQrToken revokeSessionQr(long actorId, long sessionId) {
        long industryId = requireIndustryScope(actorId, true, false);
        lockIndustrySession(industryId, sessionId);
        AttendanceWindowRow window = lockAttendanceWindow(sessionId);
        AttendanceWindowStatus status = window == null ? AttendanceWindowStatus.NOT_OPENED : window.status();
        jdbc.sql("""
                UPDATE attendance_qr_tokens
                SET revoked_at = UTC_TIMESTAMP(6), revoked_by = ?
                WHERE session_id = ? AND token_type = 'SESSION_QR' AND revoked_at IS NULL
                """).params(actorId, sessionId).update();
        auditIndustry(industryId, actorId, "ATTENDANCE_QR_REVOKED", "EXPOSURE_SESSION", sessionId, "REVOKED");
        return new AttendanceQrToken(
                null, null, AttendanceMethod.SESSION_QR, null, sessionId,
                null, null, true, status);
    }

    @Override
    public IndustryRosterResponse listIndustrySessionRoster(long actorId, Long sessionId, AttendanceFilters filters) {
        long industryId = requireIndustryScope(actorId, false, false);
        if (sessionId != null) {
            boolean owns = jdbc.sql("SELECT id FROM exposure_sessions WHERE id = ? AND industry_id = ?")
                    .params(sessionId, industryId).query(Long.class).optional().isPresent();
            if (!owns) {
                throw new ResponseStatusException(NOT_FOUND, "Exposure session not found in this industry.");
            }
        }
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 20);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.attendanceStatus(), AttendanceStatus.class, "attendance status");

        StringBuilder where = new StringBuilder("""
                 WHERE b.industry_id = ? AND bp.is_active = TRUE
                   AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                   AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                """);
        List<Object> params = new ArrayList<>();
        params.add(industryId);
        if (sessionId != null) {
            where.append(" AND b.session_id = ?");
            params.add(sessionId);
        }
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append(" AND (LOWER(b.booking_reference) LIKE LOWER(?) OR LOWER(reg.display_name) LIKE LOWER(?) OR LOWER(col.name) LIKE LOWER(?) OR LOWER(COALESCE(prof.roll_number,'')) LIKE LOWER(?))");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND COALESCE(ar.status, 'EXPECTED') = ?");
            params.add(status);
        }

        SessionAttendanceSummary summary = computeSummary(where.toString(), params, sessionId);
        long total = summary.totalRegistered();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<IndustryAttendanceRosterItem> items = jdbc.sql(
                        INDUSTRY_ROSTER_SELECT + where + " ORDER BY reg.display_name ASC, bp.id ASC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(this::industryRosterRow).list();
        return new IndustryRosterResponse(summary, new AttendancePage<>(items, total, page, size));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public QrVerificationResult verifyParticipantQr(long actorId, long sessionId, String rawToken, QrAction action) {
        long industryId = requireIndustryScope(actorId, true, false);
        if (rawToken == null || rawToken.isBlank() || rawToken.strip().length() < 8) {
            throw new ResponseStatusException(BAD_REQUEST, "A valid attendance QR token is required.");
        }
        QrAction effectiveAction = action == null ? QrAction.CHECK_IN : action;
        String digest = tokenService.digestHex(rawToken);

        QrTokenRow tokenLookup = jdbc.sql("""
                SELECT id, token_type, industry_id, session_id, booking_id, student_user_id,
                       revoked_at IS NOT NULL AS revoked, expires_at <= UTC_TIMESTAMP(6) AS expired
                FROM attendance_qr_tokens
                WHERE token_digest = ?
                """).param(digest).query(AttendanceService::qrTokenRow).optional()
                .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Invalid attendance QR token."));

        if (tokenLookup.industryId() != industryId) {
            throw new ResponseStatusException(NOT_FOUND, "Attendance token does not belong to this industry.");
        }
        if (tokenLookup.sessionId() != sessionId) {
            throw new ResponseStatusException(CONFLICT, "QR token belongs to a different session.");
        }
        if (tokenLookup.tokenType() != AttendanceMethod.PARTICIPANT_QR
                || tokenLookup.bookingId() == null || tokenLookup.studentUserId() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Submitted token is not a participant QR token.");
        }
        if (tokenLookup.revoked()) {
            throw new ResponseStatusException(CONFLICT, "This QR token has been revoked.");
        }
        if (tokenLookup.expired()) {
            throw new ResponseStatusException(CONFLICT, "This QR token has expired.");
        }

        ParticipantEligibilityRow participant = jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, b.booking_reference, b.industry_id, b.college_id,
                       b.session_id, b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN exposure_sessions es ON es.id = b.session_id
                WHERE bp.booking_id = ? AND b.session_id = ? AND bp.student_user_id = ? AND bp.is_active = TRUE
                """).params(tokenLookup.bookingId(), sessionId, tokenLookup.studentUserId())
                .query(AttendanceService::participantEligibilityRow).optional()
                .orElseThrow(() -> new ResponseStatusException(CONFLICT, "Participant booking eligibility changed."));

        BookingLock booking = lockBooking(participant.bookingId());
        SessionTiming session = lockSession(sessionId);
        AttendanceWindowRow window = lockAttendanceWindow(sessionId);
        QrTokenRow lockedToken = lockQrToken(tokenLookup.id());

        if (lockedToken.revoked()) {
            throw new ResponseStatusException(CONFLICT, "This QR token has been revoked.");
        }
        if (lockedToken.expired()) {
            throw new ResponseStatusException(CONFLICT, "This QR token has expired.");
        }
        if (window == null || window.status() != AttendanceWindowStatus.OPEN) {
            throw new ResponseStatusException(CONFLICT, "Attendance window is not open for this session.");
        }
        ensureWithinQrWindowAndComputeTtl(session.startAt(), session.endAt(), Instant.now());
        String ineligibility = checkIneligibility(booking.pricingType(), booking.status(), booking.paymentStatus(), session.state(), false);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        return applyQrAction(
                participant.participantId(), participant.bookingId(), participant.bookingReference(),
                sessionId, industryId, participant.collegeId(),
                tokenLookup.studentUserId(), actorId, AttendanceMethod.PARTICIPANT_QR,
                lockedToken.id(), effectiveAction);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IndustryAttendanceRosterItem markManualAttendance(
            long actorId, long rosterParticipantId, AttendanceStatus targetStatus, String reason) {
        long industryId = requireIndustryScope(actorId, true, false);
        if (targetStatus == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Target attendance status is required.");
        }
        String cleanedReason = requiredLengthText(reason, 5, 500,
                "Manual attendance update requires an audit reason between 5 and 500 characters.");

        ParticipantEligibilityRow participant = jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, b.booking_reference, b.industry_id, b.college_id,
                       b.session_id, b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN exposure_sessions es ON es.id = b.session_id
                WHERE bp.id = ? AND b.industry_id = ? AND bp.is_active = TRUE
                """).params(rosterParticipantId, industryId).query(AttendanceService::participantEligibilityRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participant not found in this industry."));

        BookingLock booking = lockBooking(participant.bookingId());
        SessionTiming session = lockSession(participant.sessionId());
        AttendanceWindowRow window = lockAttendanceWindow(participant.sessionId());
        if (window != null && window.status() == AttendanceWindowStatus.FINALIZED) {
            throw new ResponseStatusException(CONFLICT, "Attendance has already been finalized and locked for this session.");
        }
        if (window == null) {
            throw new ResponseStatusException(CONFLICT, "Open an attendance window before recording manual attendance.");
        }
        String ineligibility = checkIneligibility(booking.pricingType(), booking.status(), booking.paymentStatus(), session.state(), false);
        if (ineligibility != null) {
            throw new ResponseStatusException(CONFLICT, ineligibility);
        }

        AttendanceRecordLock existing = jdbc.sql("""
                SELECT id, status, check_in_at IS NOT NULL AS has_check_in, check_out_at IS NOT NULL AS has_check_out, correction_status
                FROM attendance_records
                WHERE booking_participant_id = ? FOR UPDATE
                """).param(rosterParticipantId).query(AttendanceService::attendanceRecordLockRow).optional().orElse(null);

        long studentUserId = jdbc.sql("SELECT student_user_id FROM booking_participants WHERE id = ?")
                .param(rosterParticipantId).query(Long.class).single();
        AttendanceStatus previous = existing == null ? AttendanceStatus.EXPECTED : existing.status();

        if (existing == null) {
            jdbc.sql("""
                    INSERT INTO attendance_records
                        (booking_participant_id, booking_id, session_id, industry_id, college_id, student_user_id,
                         status, method_used, check_in_at, check_out_at, verified_at, verified_by, correction_reason)
                    VALUES (?, ?, ?, ?, ?, ?, ?, 'MANUAL',
                            CASE WHEN ? IN ('CHECKED_IN', 'CHECKED_OUT', 'VERIFIED') THEN UTC_TIMESTAMP(6) ELSE NULL END,
                            CASE WHEN ? IN ('CHECKED_OUT', 'VERIFIED') THEN UTC_TIMESTAMP(6) ELSE NULL END,
                            CASE WHEN ? = 'VERIFIED' THEN UTC_TIMESTAMP(6) ELSE NULL END,
                            CASE WHEN ? = 'VERIFIED' THEN ? ELSE NULL END,
                            ?)
                    """).params(
                    rosterParticipantId, participant.bookingId(), participant.sessionId(), industryId,
                    participant.collegeId(), studentUserId, targetStatus.name(),
                    targetStatus.name(), targetStatus.name(), targetStatus.name(), targetStatus.name(), actorId,
                    cleanedReason).update();
            long recordId = lastInsertedId();
            recordAudit(recordId, participant.sessionId(), participant.bookingId(), studentUserId, actorId,
                    "MANUAL_MARKED", previous, targetStatus, AttendanceMethod.MANUAL, cleanedReason);
        } else {
            jdbc.sql("""
                    UPDATE attendance_records
                    SET status = ?,
                        method_used = 'MANUAL',
                        check_in_at = CASE
                            WHEN ? IN ('CHECKED_IN', 'CHECKED_OUT', 'VERIFIED') THEN COALESCE(check_in_at, UTC_TIMESTAMP(6))
                            ELSE check_in_at END,
                        check_out_at = CASE
                            WHEN ? IN ('CHECKED_OUT', 'VERIFIED') THEN COALESCE(check_out_at, UTC_TIMESTAMP(6))
                            ELSE check_out_at END,
                        verified_at = CASE WHEN ? = 'VERIFIED' THEN UTC_TIMESTAMP(6) ELSE NULL END,
                        verified_by = CASE WHEN ? = 'VERIFIED' THEN ? ELSE NULL END,
                        correction_reason = ?
                    WHERE id = ?
                    """).params(
                    targetStatus.name(), targetStatus.name(), targetStatus.name(), targetStatus.name(),
                    targetStatus.name(), actorId, cleanedReason, existing.id()).update();
            recordAudit(existing.id(), participant.sessionId(), participant.bookingId(), studentUserId, actorId,
                    "MANUAL_CORRECTED", previous, targetStatus, AttendanceMethod.MANUAL, cleanedReason);
        }

        auditIndustry(industryId, actorId, "MANUAL_ATTENDANCE_" + targetStatus.name(),
                "BOOKING_PARTICIPANT", rosterParticipantId, cleanedReason);
        return jdbc.sql(INDUSTRY_ROSTER_SELECT + " WHERE bp.id = ?")
                .param(rosterParticipantId).query(this::industryRosterRow).single();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IndustryAttendanceRosterItem decideAttendanceCorrection(
            long actorId, long rosterParticipantId, AttendanceCorrectionStatus decision, String reason) {
        long industryId = requireIndustryScope(actorId, false, true);
        if (decision != AttendanceCorrectionStatus.APPROVED && decision != AttendanceCorrectionStatus.REJECTED) {
            throw new ResponseStatusException(BAD_REQUEST, "Correction decision must be APPROVED or REJECTED.");
        }
        String cleanedReason = requiredLengthText(reason, 5, 500,
                "Correction decision requires a reason between 5 and 500 characters.");

        ParticipantEligibilityRow participant = jdbc.sql("""
                SELECT bp.id AS participant_id, bp.booking_id, b.booking_reference, b.industry_id, b.college_id,
                       b.session_id, b.pricing_type, b.booking_status, b.payment_status, es.state AS session_state
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN exposure_sessions es ON es.id = b.session_id
                WHERE bp.id = ? AND b.industry_id = ? AND bp.is_active = TRUE
                """).params(rosterParticipantId, industryId).query(AttendanceService::participantEligibilityRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participant not found in this industry."));

        lockBooking(participant.bookingId());
        lockSession(participant.sessionId());
        AttendanceWindowRow window = lockAttendanceWindow(participant.sessionId());
        if (window != null && window.status() == AttendanceWindowStatus.FINALIZED) {
            throw new ResponseStatusException(CONFLICT, "Finalized attendance cannot be modified.");
        }

        AttendanceRecordLock existing = jdbc.sql("""
                SELECT id, status, check_in_at IS NOT NULL AS has_check_in, check_out_at IS NOT NULL AS has_check_out, correction_status
                FROM attendance_records
                WHERE booking_participant_id = ? FOR UPDATE
                """).param(rosterParticipantId).query(AttendanceService::attendanceRecordLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(CONFLICT, "No attendance record exists to review."));
        if (existing.correctionStatus() != AttendanceCorrectionStatus.REQUESTED) {
            throw new ResponseStatusException(CONFLICT, "No pending correction request exists for this attendance record.");
        }

        long studentUserId = jdbc.sql("SELECT student_user_id FROM booking_participants WHERE id = ?")
                .param(rosterParticipantId).query(Long.class).single();

        AttendanceStatus nextStatus = existing.status();
        if (decision == AttendanceCorrectionStatus.APPROVED && existing.status() == AttendanceStatus.CHECKED_OUT) {
            nextStatus = AttendanceStatus.VERIFIED;
        }
        jdbc.sql("""
                UPDATE attendance_records
                SET status = ?, correction_status = ?, correction_reason = ?,
                    verified_at = CASE WHEN ? = 'VERIFIED' THEN COALESCE(verified_at, UTC_TIMESTAMP(6)) ELSE verified_at END,
                    verified_by = CASE WHEN ? = 'VERIFIED' THEN COALESCE(verified_by, ?) ELSE verified_by END
                WHERE id = ?
                """).params(nextStatus.name(), decision.name(), cleanedReason, nextStatus.name(),
                nextStatus.name(), actorId, existing.id()).update();

        recordAudit(existing.id(), participant.sessionId(), participant.bookingId(), studentUserId, actorId,
                "CORRECTION_" + decision.name(), existing.status(), nextStatus, AttendanceMethod.MANUAL, cleanedReason);
        notifications.emit(studentUserId, "att-corr-" + existing.id() + "-" + decision.name(),
                NotificationType.ATTENDANCE,
                "Attendance correction " + decision.name().toLowerCase(Locale.ROOT),
                "Your attendance correction for booking " + participant.bookingReference() + " was " + decision.name() + ".",
                "/student/attendance", "View Attendance");
        return jdbc.sql(INDUSTRY_ROSTER_SELECT + " WHERE bp.id = ?")
                .param(rosterParticipantId).query(this::industryRosterRow).single();
    }

    // -------------------------------------------------------------------------
    // Shared Transactional Helpers
    // -------------------------------------------------------------------------

    private QrVerificationResult applyQrAction(
            long participantId, long bookingId, String bookingReference, long sessionId,
            long industryId, long collegeId, long studentUserId, long actorId,
            AttendanceMethod method, long tokenId, QrAction action) {
        AttendanceRecordLock existing = jdbc.sql("""
                SELECT id, status, check_in_at IS NOT NULL AS has_check_in, check_out_at IS NOT NULL AS has_check_out, correction_status
                FROM attendance_records
                WHERE booking_participant_id = ? FOR UPDATE
                """).param(participantId).query(AttendanceService::attendanceRecordLockRow).optional().orElse(null);

        String participantName = jdbc.sql("""
                SELECT display_name FROM account_registrations
                WHERE organization_id = ? AND user_id = ?
                """).params(collegeId, studentUserId).query(String.class).single();

        if (action == QrAction.CHECK_IN) {
            if (existing != null && existing.status() != AttendanceStatus.EXPECTED) {
                throw new ResponseStatusException(CONFLICT,
                        "Attendance check-in has already been recorded for this participant.");
            }
            if (existing == null) {
                try {
                    jdbc.sql("""
                            INSERT INTO attendance_records
                                (booking_participant_id, booking_id, session_id, industry_id, college_id, student_user_id,
                                 status, method_used, qr_token_id, check_in_at)
                            VALUES (?, ?, ?, ?, ?, ?, 'CHECKED_IN', ?, ?, UTC_TIMESTAMP(6))
                            """).params(participantId, bookingId, sessionId, industryId, collegeId, studentUserId,
                            method.name(), tokenId).update();
                } catch (DuplicateKeyException duplicate) {
                    throw new ResponseStatusException(CONFLICT,
                            "Attendance has already been recorded for this student and session.");
                }
                long recordId = lastInsertedId();
                recordAudit(recordId, sessionId, bookingId, studentUserId, actorId,
                        "QR_CHECK_IN", AttendanceStatus.EXPECTED, AttendanceStatus.CHECKED_IN,
                        method, "Checked in using verified QR token.");
            } else {
                jdbc.sql("""
                        UPDATE attendance_records
                        SET status = 'CHECKED_IN', method_used = ?, qr_token_id = ?,
                            check_in_at = COALESCE(check_in_at, UTC_TIMESTAMP(6))
                        WHERE id = ?
                        """).params(method.name(), tokenId, existing.id()).update();
                recordAudit(existing.id(), sessionId, bookingId, studentUserId, actorId,
                        "QR_CHECK_IN", AttendanceStatus.EXPECTED, AttendanceStatus.CHECKED_IN,
                        method, "Checked in using verified QR token.");
            }
            return new QrVerificationResult(
                    true, null, participantName, bookingReference, AttendanceStatus.CHECKED_IN,
                    UTC_FORMATTER.format(Instant.now()), "Check-in verified successfully.");
        }

        // CHECK_OUT action
        if (existing == null || existing.status() == AttendanceStatus.EXPECTED) {
            throw new ResponseStatusException(CONFLICT, "Participant must check in before checking out.");
        }
        if (existing.status() != AttendanceStatus.CHECKED_IN) {
            throw new ResponseStatusException(CONFLICT, "Check-out has already been recorded or finalized.");
        }
        jdbc.sql("""
                UPDATE attendance_records
                SET status = 'CHECKED_OUT', method_used = ?, qr_token_id = ?, check_out_at = UTC_TIMESTAMP(6)
                WHERE id = ?
                """).params(method.name(), tokenId, existing.id()).update();
        recordAudit(existing.id(), sessionId, bookingId, studentUserId, actorId,
                "QR_CHECK_OUT", AttendanceStatus.CHECKED_IN, AttendanceStatus.CHECKED_OUT,
                method, "Checked out using verified QR token.");
        return new QrVerificationResult(
                true, null, participantName, bookingReference, AttendanceStatus.CHECKED_OUT,
                UTC_FORMATTER.format(Instant.now()), "Check-out verified successfully.");
    }

    private CollegeAttendanceResponse queryCollegeAttendance(CollegeScope scope, Long bookingId, AttendanceFilters filters) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.attendanceStatus(), AttendanceStatus.class, "attendance status");

        StringBuilder where = new StringBuilder("""
                 WHERE b.college_id = ? AND bp.is_active = TRUE
                   AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                   AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')
                """);
        List<Object> params = new ArrayList<>();
        params.add(scope.collegeId());

        if (scope.departmentId() != null) {
            where.append(" AND (prof.department_id = ? OR (prof.department_id IS NULL AND b.department_id = ?))");
            params.add(scope.departmentId());
            params.add(scope.departmentId());
        } else if (filters.departmentId() != null) {
            where.append(" AND (prof.department_id = ? OR b.department_id = ?)");
            params.add(filters.departmentId());
            params.add(filters.departmentId());
        }
        if (bookingId != null) {
            where.append(" AND b.id = ?");
            params.add(bookingId);
        }
        if (filters.opportunityId() != null) {
            where.append(" AND b.opportunity_id = ?");
            params.add(filters.opportunityId());
        }
        if (filters.sessionId() != null) {
            where.append(" AND b.session_id = ?");
            params.add(filters.sessionId());
        }
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append(" AND (LOWER(reg.display_name) LIKE LOWER(?) OR LOWER(b.booking_reference) LIKE LOWER(?) OR LOWER(opp.title) LIKE LOWER(?) OR LOWER(COALESCE(prof.roll_number,'')) LIKE LOWER(?))");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND COALESCE(ar.status, 'EXPECTED') = ?");
            params.add(status);
        }

        SessionAttendanceSummary summary = computeSummary(where.toString(), params, filters.sessionId());
        long total = summary.totalRegistered();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<CollegeAttendanceRecord> items = jdbc.sql(
                        COLLEGE_ATTENDANCE_SELECT + where + " ORDER BY es.start_at DESC, reg.display_name ASC, bp.id ASC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(AttendanceService::collegeAttendanceRow).list();
        return new CollegeAttendanceResponse(summary, new AttendancePage<>(items, total, page, size));
    }

    private SessionAttendanceSummary computeSummary(String whereSql, List<Object> params, Long sessionId) {
        SummaryCounts counts = jdbc.sql("""
                SELECT COUNT(*) AS total_registered,
                       COALESCE(SUM(CASE WHEN COALESCE(ar.status, 'EXPECTED') IN ('CHECKED_IN', 'CHECKED_OUT', 'VERIFIED') THEN 1 ELSE 0 END), 0) AS present_count,
                       COALESCE(SUM(CASE WHEN COALESCE(ar.status, 'EXPECTED') = 'ABSENT' THEN 1 ELSE 0 END), 0) AS absent_count,
                       COALESCE(SUM(CASE WHEN COALESCE(ar.status, 'EXPECTED') = 'EXPECTED' THEN 1 ELSE 0 END), 0) AS pending_count,
                       COALESCE(SUM(CASE WHEN COALESCE(ar.status, 'EXPECTED') IN ('CHECKED_OUT', 'VERIFIED') THEN 1 ELSE 0 END), 0) AS completed_count
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                JOIN organizations col ON col.id = b.college_id
                JOIN account_registrations reg ON reg.organization_id = bp.college_id AND reg.user_id = bp.student_user_id
                LEFT JOIN college_student_profiles prof
                    ON prof.student_user_id = bp.student_user_id AND prof.college_id = bp.college_id
                LEFT JOIN attendance_records ar ON ar.booking_participant_id = bp.id
                """ + whereSql).params(params.toArray())
                .query((row, n) -> new SummaryCounts(
                        row.getLong("total_registered"),
                        row.getLong("present_count"),
                        row.getLong("absent_count"),
                        row.getLong("pending_count"),
                        row.getLong("completed_count"))).single();

        AttendanceWindowStatus windowStatus = AttendanceWindowStatus.NOT_OPENED;
        if (sessionId != null) {
            String rawStatus = jdbc.sql("SELECT status FROM attendance_windows WHERE session_id = ?")
                    .param(sessionId).query(String.class).optional().orElse(null);
            if (rawStatus != null) windowStatus = AttendanceWindowStatus.valueOf(rawStatus);
        }

        double pct = counts.total() == 0 ? 0.0
                : Math.round((counts.present() * 1000.0) / counts.total()) / 10.0;
        return new SessionAttendanceSummary(
                counts.total(), counts.present(), counts.absent(),
                counts.pending(), counts.completed(), pct, windowStatus);
    }

    private AttendanceWindow loadAttendanceWindow(long sessionId) {
        WindowDetailRow row = jdbc.sql("""
                SELECT aw.id, aw.session_id, es.opportunity_id, opp.title AS opportunity_title, aw.status,
                       DATE_FORMAT(aw.opened_at, '%Y-%m-%dT%H:%i:%sZ') AS opened_at,
                       DATE_FORMAT(aw.closed_at, '%Y-%m-%dT%H:%i:%sZ') AS closed_at,
                       DATE_FORMAT(aw.finalized_at, '%Y-%m-%dT%H:%i:%sZ') AS finalized_at
                FROM attendance_windows aw
                JOIN exposure_sessions es ON es.id = aw.session_id
                JOIN industry_opportunities opp ON opp.id = es.opportunity_id
                WHERE aw.session_id = ?
                """).param(sessionId).query((r, n) -> new WindowDetailRow(
                r.getLong("id"), r.getLong("session_id"), r.getLong("opportunity_id"),
                r.getString("opportunity_title"), AttendanceWindowStatus.valueOf(r.getString("status")),
                r.getString("opened_at"), r.getString("closed_at"), r.getString("finalized_at"))).single();
        SessionAttendanceSummary summary = computeSummary(
                " WHERE b.session_id = ? AND bp.is_active = TRUE AND b.booking_status IN ('CONFIRMED', 'COMPLETED') AND (b.pricing_type = 'FREE' OR b.payment_status = 'SUCCEEDED')",
                List.of(sessionId), sessionId);
        return new AttendanceWindow(row.id(), row.sessionId(), row.opportunityId(), row.opportunityTitle(),
                row.status(), row.openedAt(), row.closedAt(), row.finalizedAt(), summary);
    }

    private void revokeAllSessionTokens(long sessionId, long actorId) {
        jdbc.sql("""
                UPDATE attendance_qr_tokens
                SET revoked_at = UTC_TIMESTAMP(6), revoked_by = ?
                WHERE session_id = ? AND revoked_at IS NULL
                """).params(actorId, sessionId).update();
    }

    private List<AttendanceAuditEntry> loadAuditHistoryForStudent(long sessionId, long studentUserId) {
        return jdbc.sql("""
                SELECT e.id, e.event_type, e.previous_status, e.new_status, e.method_used,
                       CASE
                           WHEN e.actor_id = e.student_user_id THEN 'Student'
                           WHEN e.event_type LIKE 'FINALIZATION_%' THEN 'Attendance Finalization'
                           ELSE 'Industry Representative'
                       END AS actor_name,
                       e.reason, DATE_FORMAT(e.occurred_at, '%Y-%m-%dT%H:%i:%sZ') AS occurred_at
                FROM attendance_audit_events e
                WHERE e.session_id = ? AND e.student_user_id = ?
                ORDER BY e.id ASC
                """).params(sessionId, studentUserId).query(AttendanceService::auditRow).list();
    }

    private List<AttendanceAuditEntry> loadAuditHistoryForRecord(Long recordId) {
        if (recordId == null) return List.of();
        return jdbc.sql("""
                SELECT e.id, e.event_type, e.previous_status, e.new_status, e.method_used,
                       COALESCE((SELECT reg.display_name FROM account_registrations reg WHERE reg.user_id = e.actor_id LIMIT 1), u.email_normalized) AS actor_name,
                       e.reason, DATE_FORMAT(e.occurred_at, '%Y-%m-%dT%H:%i:%sZ') AS occurred_at
                FROM attendance_audit_events e
                JOIN users u ON u.id = e.actor_id
                WHERE e.attendance_record_id = ?
                ORDER BY e.id ASC
                """).param(recordId).query(AttendanceService::auditRow).list();
    }

    private void recordAudit(
            Long recordId, long sessionId, long bookingId, long studentUserId, long actorId,
            String eventType, AttendanceStatus previous, AttendanceStatus next,
            AttendanceMethod method, String reason) {
        jdbc.sql("""
                INSERT INTO attendance_audit_events
                    (attendance_record_id, session_id, booking_id, student_user_id, actor_id,
                     event_type, previous_status, new_status, method_used, reason)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(
                recordId, sessionId, bookingId, studentUserId, actorId,
                eventType, previous == null ? null : previous.name(), next.name(),
                method == null ? null : method.name(), clean(reason)).update();
    }

    private void auditIndustry(long industryId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(industryId, actorId, action, targetType, targetId, clean(details)).update();
    }

    private static String checkIneligibility(
            PricingType pricingType, BookingStatus bookingStatus, PaymentStatus paymentStatus,
            String sessionState, boolean allowCompletedRead) {
        if ("CANCELLED".equals(sessionState)) {
            return "Attendance is unavailable for cancelled exposure sessions.";
        }
        if (bookingStatus == BookingStatus.CANCELLED || bookingStatus == BookingStatus.REJECTED || bookingStatus == BookingStatus.EXPIRED) {
            return "Attendance is unavailable for " + bookingStatus.name().toLowerCase(Locale.ROOT) + " bookings.";
        }
        if (bookingStatus == BookingStatus.DRAFT || bookingStatus == BookingStatus.REQUESTED) {
            return "Booking must be confirmed before attendance is enabled.";
        }
        if (bookingStatus == BookingStatus.APPROVED) {
            return "Booking requires payment settlement and confirmation before attendance is enabled.";
        }
        if (bookingStatus == BookingStatus.COMPLETED && !allowCompletedRead) {
            return "Attendance has already been completed and locked for this booking.";
        }
        if (pricingType == PricingType.PAID && paymentStatus != PaymentStatus.SUCCEEDED) {
            return "Paid booking requires verified payment settlement before attendance is enabled.";
        }
        return null;
    }

    private BookingLock lockBooking(long bookingId) {
        return jdbc.sql("""
                SELECT id, pricing_type, booking_status, payment_status
                FROM bookings WHERE id = ? FOR UPDATE
                """).param(bookingId).query((r, n) -> new BookingLock(
                r.getLong("id"), PricingType.valueOf(r.getString("pricing_type")),
                BookingStatus.valueOf(r.getString("booking_status")),
                PaymentStatus.valueOf(r.getString("payment_status")))).single();
    }

    private int ensureWithinQrWindowAndComputeTtl(Instant startAt, Instant endAt, Instant now) {
        Instant earliest = startAt.minusSeconds(tokenService.earlyOpenMinutes() * 60L);
        Instant latest = endAt.plusSeconds(tokenService.lateCloseMinutes() * 60L);
        if (now.isBefore(earliest)) {
            throw new ResponseStatusException(CONFLICT,
                    "Attendance window opens at most " + tokenService.earlyOpenMinutes() + " minutes before session start.");
        }
        if (now.isAfter(latest)) {
            throw new ResponseStatusException(CONFLICT,
                    "Attendance window and post-session grace period have closed.");
        }
        long remainingSeconds = Math.max(1L, Duration.between(now, latest).getSeconds());
        return (int) Math.min(tokenService.ttlSeconds(), remainingSeconds);
    }

    private SessionTiming lockSession(long sessionId) {
        return jdbc.sql("""
                SELECT state,
                       DATE_FORMAT(start_at, '%Y-%m-%dT%H:%i:%sZ') AS start_at_iso,
                       DATE_FORMAT(end_at, '%Y-%m-%dT%H:%i:%sZ') AS end_at_iso
                FROM exposure_sessions WHERE id = ? FOR UPDATE
                """).param(sessionId).query((r, n) -> new SessionTiming(
                r.getString("state"),
                Instant.parse(r.getString("start_at_iso")),
                Instant.parse(r.getString("end_at_iso")))).single();
    }

    private SessionTarget lockIndustrySession(long industryId, long sessionId) {
        return jdbc.sql("""
                SELECT id, industry_id, state,
                       DATE_FORMAT(start_at, '%Y-%m-%dT%H:%i:%sZ') AS start_at_iso,
                       DATE_FORMAT(end_at, '%Y-%m-%dT%H:%i:%sZ') AS end_at_iso
                FROM exposure_sessions WHERE id = ? AND industry_id = ? FOR UPDATE
                """).params(sessionId, industryId)
                .query((r, n) -> new SessionTarget(
                        r.getLong("id"), r.getLong("industry_id"), r.getString("state"),
                        Instant.parse(r.getString("start_at_iso")),
                        Instant.parse(r.getString("end_at_iso"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Exposure session not found in this industry."));
    }

    private AttendanceWindowRow lockAttendanceWindow(long sessionId) {
        return jdbc.sql("SELECT id, status FROM attendance_windows WHERE session_id = ? FOR UPDATE")
                .param(sessionId)
                .query((r, n) -> new AttendanceWindowRow(r.getLong("id"), AttendanceWindowStatus.valueOf(r.getString("status"))))
                .optional().orElse(null);
    }

    private QrTokenRow lockQrToken(long tokenId) {
        return jdbc.sql("""
                SELECT id, token_type, industry_id, session_id, booking_id, student_user_id,
                       revoked_at IS NOT NULL AS revoked, expires_at <= UTC_TIMESTAMP(6) AS expired
                FROM attendance_qr_tokens WHERE id = ? FOR UPDATE
                """).param(tokenId).query(AttendanceService::qrTokenRow).single();
    }

    private long requireStudentScope(long actorId) {
        return jdbc.sql("""
                SELECT a.organization_id
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                """).param(actorId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private CollegeScope requireCollegeScope(long actorId) {
        List<CollegeRoleRow> rows = jdbc.sql("""
                SELECT a.organization_id AS college_id, r.code,
                       CASE WHEN d.is_active = TRUE THEN f.department_id ELSE NULL END AS department_id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_faculty_coordinators f
                    ON f.user_id = u.id AND f.college_id = o.id AND f.is_active = TRUE
                LEFT JOIN college_departments d
                    ON d.id = f.department_id AND d.college_id = o.id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (r.code = 'COLLEGE_ADMIN' OR (r.code = 'FACULTY_COORDINATOR' AND d.is_active = TRUE))
                """).param(actorId).query((row, n) -> new CollegeRoleRow(
                row.getLong("college_id"), row.getString("code"), row.getObject("department_id", Long.class))).list();
        if (rows.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        var admin = rows.stream().filter(r -> "COLLEGE_ADMIN".equals(r.code())).findFirst().orElse(null);
        if (admin != null) return new CollegeScope(admin.collegeId(), null);
        var coordinator = rows.stream().filter(r -> "FACULTY_COORDINATOR".equals(r.code())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
        if (coordinator.departmentId() == null) throw new ResponseStatusException(FORBIDDEN);
        return new CollegeScope(coordinator.collegeId(), coordinator.departmentId());
    }

    private long requireIndustryScope(long actorId, boolean verifyRequired, boolean adminOnly) {
        List<IndustryRoleRow> rows = jdbc.sql("""
                SELECT a.organization_id AS industry_id, r.code
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'INDUSTRY'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff s ON s.industry_id = o.id AND s.user_id = u.id
                    AND s.role_code = r.code AND s.is_active = TRUE
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    AND (r.code = 'INDUSTRY_ADMIN'
                         OR (r.code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR') AND s.user_id IS NOT NULL))
                """).param(actorId).query((r, n) -> new IndustryRoleRow(
                r.getLong("industry_id"), r.getString("code"))).list();
        if (rows.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        boolean isAdmin = rows.stream().anyMatch(r -> "INDUSTRY_ADMIN".equals(r.code()));
        boolean isSupervisor = rows.stream().anyMatch(r -> "INDUSTRY_SUPERVISOR".equals(r.code()));
        if (adminOnly && !isAdmin) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators may perform this action.");
        }
        if (verifyRequired && !isAdmin && !isSupervisor) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators or supervisors may manage attendance.");
        }
        return rows.getFirst().industryId();
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private StudentAttendanceRecord studentAttendanceRow(ResultSet row, int ignored) throws SQLException {
        PricingType pricingType = PricingType.valueOf(row.getString("pricing_type"));
        BookingStatus bookingStatus = BookingStatus.valueOf(row.getString("booking_status"));
        PaymentStatus paymentStatus = PaymentStatus.valueOf(row.getString("payment_status"));
        String sessionState = row.getString("session_state");
        String ineligibility = checkIneligibility(pricingType, bookingStatus, paymentStatus, sessionState, true);
        boolean eligible = ineligibility == null;
        AttendanceWindowStatus windowStatus = AttendanceWindowStatus.valueOf(row.getString("window_status"));
        String methodRaw = row.getString("method_used");
        return new StudentAttendanceRecord(
                row.getLong("participant_id"),
                row.getLong("booking_id"),
                row.getString("booking_reference"),
                row.getLong("opportunity_id"),
                row.getString("opportunity_title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getLong("session_id"),
                row.getString("session_title"),
                row.getString("session_start_at"),
                row.getString("session_end_at"),
                row.getString("location"),
                bookingStatus,
                paymentStatus,
                eligible,
                ineligibility,
                AttendanceStatus.valueOf(row.getString("attendance_status")),
                methodRaw == null ? null : AttendanceMethod.valueOf(methodRaw),
                row.getString("check_in_at"),
                row.getString("check_out_at"),
                row.getString("verified_at"),
                eligible && windowStatus != AttendanceWindowStatus.FINALIZED && bookingStatus == BookingStatus.CONFIRMED,
                windowStatus,
                List.of());
    }

    private IndustryAttendanceRosterItem industryRosterRow(ResultSet row, int ignored) throws SQLException {
        String methodRaw = row.getString("method_used");
        String corrRaw = row.getString("correction_status");
        Long recordId = row.getObject("record_id", Long.class);
        return new IndustryAttendanceRosterItem(
                row.getLong("participant_id"),
                row.getLong("booking_id"),
                row.getString("booking_reference"),
                row.getLong("student_user_id"),
                row.getString("student_name"),
                row.getString("student_email"),
                row.getString("roll_number"),
                row.getString("college_name"),
                row.getString("department_name"),
                row.getLong("opportunity_id"),
                row.getString("opportunity_title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getLong("session_id"),
                AttendanceStatus.valueOf(row.getString("attendance_status")),
                methodRaw == null ? null : AttendanceMethod.valueOf(methodRaw),
                row.getString("check_in_at"),
                row.getString("check_out_at"),
                row.getString("verified_at"),
                corrRaw == null ? null : AttendanceCorrectionStatus.valueOf(corrRaw),
                row.getString("correction_reason"),
                loadAuditHistoryForRecord(recordId));
    }

    private static CollegeAttendanceRecord collegeAttendanceRow(ResultSet row, int ignored) throws SQLException {
        String methodRaw = row.getString("method_used");
        return new CollegeAttendanceRecord(
                row.getLong("participant_id"),
                row.getLong("student_user_id"),
                row.getString("student_name"),
                row.getString("student_email"),
                row.getString("roll_number"),
                row.getObject("department_id", Long.class),
                row.getString("department_name"),
                row.getLong("booking_id"),
                row.getString("booking_reference"),
                row.getLong("opportunity_id"),
                row.getString("opportunity_title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getLong("session_id"),
                row.getString("session_title"),
                row.getString("session_start_at"),
                row.getString("session_end_at"),
                AttendanceStatus.valueOf(row.getString("attendance_status")),
                methodRaw == null ? null : AttendanceMethod.valueOf(methodRaw),
                row.getString("check_in_at"),
                row.getString("check_out_at"),
                row.getString("verified_at"));
    }

    private static AttendanceAuditEntry auditRow(ResultSet row, int ignored) throws SQLException {
        String prevRaw = row.getString("previous_status");
        String methodRaw = row.getString("method_used");
        return new AttendanceAuditEntry(
                row.getLong("id"),
                row.getString("event_type"),
                prevRaw == null ? null : AttendanceStatus.valueOf(prevRaw),
                AttendanceStatus.valueOf(row.getString("new_status")),
                methodRaw == null ? null : AttendanceMethod.valueOf(methodRaw),
                row.getString("actor_name"),
                row.getString("reason"),
                row.getString("occurred_at"));
    }

    private static ParticipantEligibilityRow participantEligibilityRow(ResultSet row, int ignored) throws SQLException {
        return new ParticipantEligibilityRow(
                row.getLong("participant_id"),
                row.getLong("booking_id"),
                row.getString("booking_reference"),
                row.getLong("industry_id"),
                row.getLong("college_id"),
                row.getLong("session_id"),
                PricingType.valueOf(row.getString("pricing_type")),
                BookingStatus.valueOf(row.getString("booking_status")),
                PaymentStatus.valueOf(row.getString("payment_status")),
                row.getString("session_state"));
    }

    private static QrTokenRow qrTokenRow(ResultSet row, int ignored) throws SQLException {
        return new QrTokenRow(
                row.getLong("id"),
                AttendanceMethod.valueOf(row.getString("token_type")),
                row.getLong("industry_id"),
                row.getLong("session_id"),
                row.getObject("booking_id", Long.class),
                row.getObject("student_user_id", Long.class),
                row.getBoolean("revoked"),
                row.getBoolean("expired"));
    }

    private static AttendanceRecordLock attendanceRecordLockRow(ResultSet row, int ignored) throws SQLException {
        String corrRaw = row.getString("correction_status");
        return new AttendanceRecordLock(
                row.getLong("id"),
                AttendanceStatus.valueOf(row.getString("status")),
                row.getBoolean("has_check_in"),
                row.getBoolean("has_check_out"),
                corrRaw == null ? null : AttendanceCorrectionStatus.valueOf(corrRaw));
    }

    private static <E extends Enum<E>> String parseEnumFilter(String raw, Class<E> enumType, String label) {
        String cleaned = clean(raw);
        if (cleaned == null) return "";
        try {
            return Enum.valueOf(enumType, cleaned.toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported " + label + " filter.");
        }
    }

    private static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must not be negative.");
        return page;
    }

    private static int clampSize(int size, int defaultSize) {
        return size <= 0 ? defaultSize : Math.min(size, 100);
    }

    private static String requiredLengthText(String raw, int min, int max, String message) {
        String cleaned = clean(raw);
        if (cleaned == null || cleaned.length() < min || cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, message);
        }
        return cleaned;
    }

    private static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static String normalizedSearch(String value) {
        return value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
    }

    private record CollegeScope(long collegeId, Long departmentId) {}
    private record CollegeRoleRow(long collegeId, String code, Long departmentId) {}
    private record IndustryRoleRow(long industryId, String code) {}
    private record BookingLock(long id, PricingType pricingType, BookingStatus status, PaymentStatus paymentStatus) {}
    private record SessionBookingRow(long id, BookingStatus status) {}
    private record SessionTiming(String state, Instant startAt, Instant endAt) {}
    private record SessionTarget(long id, long industryId, String state, Instant startAt, Instant endAt) {}
    private record QrTokenMetadata(String issuedAt, String expiresAt) {}
    private record AttendanceWindowRow(long id, AttendanceWindowStatus status) {}
    private record WindowDetailRow(
            long id, long sessionId, long opportunityId, String opportunityTitle,
            AttendanceWindowStatus status, String openedAt, String closedAt, String finalizedAt) {}
    private record QrTokenRow(
            long id, AttendanceMethod tokenType, long industryId, long sessionId,
            Long bookingId, Long studentUserId, boolean revoked, boolean expired) {}
    private record ParticipantEligibilityRow(
            long participantId, long bookingId, String bookingReference, long industryId, long collegeId,
            long sessionId, PricingType pricingType, BookingStatus bookingStatus,
            PaymentStatus paymentStatus, String sessionState) {}
    private record AttendanceRecordLock(
            long id, AttendanceStatus status, boolean hasCheckIn, boolean hasCheckOut,
            AttendanceCorrectionStatus correctionStatus) {}
    private record FinalizeParticipantRow(
            long participantId, long bookingId, long collegeId, long studentUserId,
            Long recordId, AttendanceStatus currentStatus) {}
    private record SummaryCounts(long total, long present, long absent, long pending, long completed) {}
}

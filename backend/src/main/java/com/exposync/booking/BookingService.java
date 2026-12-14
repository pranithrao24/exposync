package com.exposync.booking;

import com.exposync.booking.BookingModels.*;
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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class BookingService implements BookingOperations {
    private static final String PARTICIPATION_SELECT = """
            SELECT pr.id, pr.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                   pr.industry_id, ind.name AS industry_name,
                   pr.session_id, es.title AS session_title,
                   DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                   DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                   pr.student_user_id, reg.display_name AS student_name, stu.email_normalized AS student_email,
                   pr.college_id, col.name AS college_name, dept.name AS department_name, prof.roll_number,
                   pr.reason, pr.learning_objectives, pr.additional_notes,
                   pr.eligibility_confirmed, pr.safety_acknowledged, pr.status,
                   pr.reviewer_remarks, rev_reg.display_name AS reviewed_by_name,
                   DATE_FORMAT(pr.reviewed_at, '%Y-%m-%dT%H:%i:%sZ') AS reviewed_at,
                   DATE_FORMAT(pr.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                   DATE_FORMAT(pr.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
            FROM participation_requests pr
            JOIN industry_opportunities opp ON opp.id = pr.opportunity_id
            JOIN organizations ind ON ind.id = pr.industry_id
            JOIN organizations col ON col.id = pr.college_id
            JOIN account_registrations reg ON reg.organization_id = pr.college_id AND reg.user_id = pr.student_user_id
            JOIN users stu ON stu.id = pr.student_user_id
            LEFT JOIN exposure_sessions es ON es.id = pr.session_id
            LEFT JOIN college_student_profiles prof ON prof.student_user_id = pr.student_user_id AND prof.college_id = pr.college_id
            LEFT JOIN college_departments dept ON dept.id = prof.department_id AND dept.college_id = pr.college_id
            LEFT JOIN account_registrations rev_reg ON rev_reg.user_id = pr.reviewer_id
            """;

    private static final String BOOKING_SELECT = """
            SELECT b.id, b.booking_reference, b.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                   b.industry_id, ind.name AS industry_name, b.college_id, col.name AS college_name,
                   b.session_id, es.title AS session_title,
                   DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS session_start_at,
                   DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS session_end_at,
                   es.capacity AS session_capacity, es.booked_count AS session_booked_count,
                   opp.location, b.department_id, b.department_name, b.participant_count,
                   b.pricing_type, b.per_participant_fee, b.total_amount, b.currency,
                   b.booking_status, b.payment_status,
                   opp.eligibility_criteria, opp.safety_notes, b.additional_requirements,
                   b.approved_participation_request_id, b.decision_reason,
                   DATE_FORMAT(b.decision_at, '%Y-%m-%dT%H:%i:%sZ') AS decision_at,
                   DATE_FORMAT(b.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                   DATE_FORMAT(b.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
            FROM bookings b
            JOIN industry_opportunities opp ON opp.id = b.opportunity_id
            JOIN exposure_sessions es ON es.id = b.session_id
            JOIN organizations ind ON ind.id = b.industry_id
            JOIN organizations col ON col.id = b.college_id
            """;

    private final JdbcClient jdbc;
    private final NotificationEventSink notifications;

    public BookingService(JdbcClient jdbc) {
        this(jdbc, NotificationEventSink.NOOP);
    }

    @Autowired
    public BookingService(JdbcClient jdbc, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    // -------------------------------------------------------------------------
    // Participation Requests
    // -------------------------------------------------------------------------

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ParticipationRequest submitParticipationRequest(long actorId, ParticipationSubmit request) {
        long collegeId = requireStudentScope(actorId);
        if (request == null) throw new ResponseStatusException(BAD_REQUEST, "Participation request details are required.");
        String reason = requiredLengthText(request.reason(), 10, 1000,
                "Reason must be between 10 and 1000 characters.");
        String learningObjectives = requiredLengthText(request.learningObjectives(), 10, 1500,
                "Learning objectives must be between 10 and 1500 characters.");
        String additionalNotes = optionalMaxText(request.additionalNotes(), 1000,
                "Additional notes must be 1000 characters or fewer.");
        if (!request.eligibilityConfirmed()) {
            throw new ResponseStatusException(BAD_REQUEST, "Confirm eligibility requirements before submitting.");
        }
        if (!request.safetyAcknowledged()) {
            throw new ResponseStatusException(BAD_REQUEST, "Acknowledge safety instructions before submitting.");
        }

        OpportunityTarget opportunity = loadPublishedOpportunity(request.opportunityId(), collegeId);
        if (request.sessionId() != null) {
            SessionTarget session = loadBookableSession(request.sessionId(), collegeId, false);
            if (session.opportunityId() != request.opportunityId()) {
                throw new ResponseStatusException(BAD_REQUEST, "Selected session does not belong to this opportunity.");
            }
            validateSessionOpenForBooking(session, 1);
        }

        try {
            jdbc.sql("""
                    INSERT INTO participation_requests
                        (opportunity_id, session_id, industry_id, college_id, student_user_id,
                         reason, learning_objectives, additional_notes, eligibility_confirmed, safety_acknowledged, status)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SUBMITTED')
                    """).params(
                    request.opportunityId(), request.sessionId(), opportunity.industryId(), collegeId, actorId,
                    reason, learningObjectives, additionalNotes,
                    request.eligibilityConfirmed(), request.safetyAcknowledged()).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT,
                    "You already have an active participation request for this opportunity and session.");
        }
        ParticipationRequest created = findParticipationRequestById(lastInsertedId());
        notifications.emitToUsers(
                collegeNotifyUsersForStudent(collegeId, actorId),
                "pr-submitted-" + created.id(),
                NotificationType.PARTICIPATION_REQUEST,
                "Participation request submitted",
                created.studentName() + " requested participation in " + created.opportunityTitle() + ".",
                "/college/bookings", "Review Requests");
        return created;
    }

    @Override
    public ParticipationRequestPage listStudentParticipationRequests(long actorId, ParticipationFilters filters) {
        requireStudentScope(actorId);
        return queryParticipationRequests("pr.student_user_id = ?", List.of(actorId), filters);
    }

    @Override
    public List<ParticipationRequest> listApprovedStudentParticipationRequests(long actorId) {
        requireStudentScope(actorId);
        return jdbc.sql(PARTICIPATION_SELECT + """
                 WHERE pr.student_user_id = ? AND pr.status = 'APPROVED'
                 ORDER BY pr.updated_at DESC, pr.id DESC
                """).param(actorId).query(BookingService::participationRow).list();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ParticipationRequest withdrawParticipationRequest(long actorId, long requestId) {
        requireStudentScope(actorId);
        String currentStatus = jdbc.sql("""
                SELECT status FROM participation_requests
                WHERE id = ? AND student_user_id = ? FOR UPDATE
                """).params(requestId, actorId).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participation request not found."));
        ParticipationStatus status = ParticipationStatus.valueOf(currentStatus);
        if (status != ParticipationStatus.SUBMITTED && status != ParticipationStatus.UNDER_REVIEW) {
            throw new ResponseStatusException(CONFLICT, "Only submitted or under-review requests can be withdrawn.");
        }
        jdbc.sql("UPDATE participation_requests SET status = 'WITHDRAWN' WHERE id = ? AND student_user_id = ?")
                .params(requestId, actorId).update();
        return findParticipationRequestById(requestId);
    }

    @Override
    public ParticipationRequestPage listCollegeParticipationRequests(long actorId, ParticipationFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        if (scope.departmentId() == null) {
            return queryParticipationRequests("pr.college_id = ?", List.of(scope.collegeId()), filters);
        }
        return queryParticipationRequests(
                "pr.college_id = ? AND prof.department_id = ?",
                List.of(scope.collegeId(), scope.departmentId()),
                filters);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ParticipationRequest decideCollegeParticipationRequest(
            long actorId, long requestId, ParticipationDecisionAction action, String remarks) {
        if (action == null) throw new ResponseStatusException(BAD_REQUEST, "Decision action is required.");
        CollegeScope scope = requireCollegeScope(actorId);
        String departmentPredicate = scope.departmentId() == null ? "" : " AND prof.department_id = ?";
        List<Object> params = new ArrayList<>(List.of(requestId, scope.collegeId()));
        if (scope.departmentId() != null) params.add(scope.departmentId());

        String currentStatus = jdbc.sql("""
                SELECT pr.status
                FROM participation_requests pr
                LEFT JOIN college_student_profiles prof
                    ON prof.student_user_id = pr.student_user_id AND prof.college_id = pr.college_id
                WHERE pr.id = ? AND pr.college_id = ?
                """ + departmentPredicate + " FOR UPDATE")
                .params(params.toArray()).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participation request not found in this college."));

        ParticipationStatus current = ParticipationStatus.valueOf(currentStatus);
        String cleanedRemarks = clean(remarks);
        ParticipationStatus next = switch (action) {
            case UNDER_REVIEW -> {
                if (current != ParticipationStatus.SUBMITTED) {
                    throw new ResponseStatusException(CONFLICT, "Only submitted requests can be marked under review.");
                }
                yield ParticipationStatus.UNDER_REVIEW;
            }
            case NOMINATE -> {
                if (current != ParticipationStatus.SUBMITTED && current != ParticipationStatus.UNDER_REVIEW) {
                    throw new ResponseStatusException(CONFLICT, "Only submitted or under-review requests can be nominated.");
                }
                yield ParticipationStatus.NOMINATED;
            }
            case APPROVE -> {
                if (current != ParticipationStatus.SUBMITTED
                        && current != ParticipationStatus.UNDER_REVIEW
                        && current != ParticipationStatus.NOMINATED) {
                    throw new ResponseStatusException(CONFLICT, "This participation request can no longer be approved.");
                }
                yield ParticipationStatus.APPROVED;
            }
            case REJECT -> {
                if (current != ParticipationStatus.SUBMITTED
                        && current != ParticipationStatus.UNDER_REVIEW
                        && current != ParticipationStatus.NOMINATED) {
                    throw new ResponseStatusException(CONFLICT, "This participation request can no longer be rejected.");
                }
                if (cleanedRemarks == null) {
                    throw new ResponseStatusException(BAD_REQUEST, "A rejection reason is required.");
                }
                yield ParticipationStatus.REJECTED;
            }
        };

        jdbc.sql("""
                UPDATE participation_requests
                SET status = ?, reviewer_id = ?, reviewer_remarks = ?, reviewed_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND college_id = ?
                """).params(next.name(), actorId, cleanedRemarks, requestId, scope.collegeId()).update();
        auditCollege(scope.collegeId(), actorId, "COLLEGE_PARTICIPATION_REQUEST_" + next.name(),
                "PARTICIPATION_REQUEST", requestId, cleanedRemarks);
        ParticipationRequest updated = findParticipationRequestById(requestId);
        notifications.emit(
                updated.studentUserId(),
                "pr-col-" + requestId + "-" + next.name(),
                NotificationType.PARTICIPATION_REQUEST,
                "Participation request " + next.name().toLowerCase(Locale.ROOT).replace('_', ' '),
                "Your request for " + updated.opportunityTitle() + " is now " + next.name() + ".",
                "/student/requests", "View Request");
        if (next == ParticipationStatus.NOMINATED) {
            notifications.emitToUsers(
                    industryNotifyUsers(updated.industryId()),
                    "pr-nom-" + requestId,
                    NotificationType.PARTICIPATION_REQUEST,
                    "New college-nominated student",
                    updated.collegeName() + " nominated a student for " + updated.opportunityTitle() + ".",
                    "/industry/requests", "Review Nominations");
        }
        return updated;
    }

    @Override
    public ParticipationRequestPage listIndustryParticipationRequests(long actorId, ParticipationFilters filters) {
        long industryId = requireIndustryScope(actorId, false);
        return queryParticipationRequests(
                "pr.industry_id = ? AND pr.status IN ('NOMINATED', 'APPROVED', 'REJECTED')",
                List.of(industryId), filters);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ParticipationRequest decideIndustryParticipationRequest(
            long actorId, long requestId, ParticipationDecisionAction action, String remarks) {
        if (action != ParticipationDecisionAction.APPROVE && action != ParticipationDecisionAction.REJECT) {
            throw new ResponseStatusException(BAD_REQUEST, "Industry reviewers may only APPROVE or REJECT requests.");
        }
        long industryId = requireIndustryScope(actorId, true);
        String currentStatus = jdbc.sql("""
                SELECT status FROM participation_requests
                WHERE id = ? AND industry_id = ? FOR UPDATE
                """).params(requestId, industryId).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participation request not found in this industry."));

        ParticipationStatus current = ParticipationStatus.valueOf(currentStatus);
        if (current == ParticipationStatus.SUBMITTED || current == ParticipationStatus.UNDER_REVIEW) {
            throw new ResponseStatusException(CONFLICT,
                    "Participation requests must be nominated by the student's college before industry review.");
        }
        if (current != ParticipationStatus.NOMINATED) {
            throw new ResponseStatusException(CONFLICT, "This participation request has already reached a final decision.");
        }
        String cleanedRemarks = clean(remarks);
        if (action == ParticipationDecisionAction.REJECT && cleanedRemarks == null) {
            throw new ResponseStatusException(BAD_REQUEST, "A rejection reason is required.");
        }
        ParticipationStatus next = action == ParticipationDecisionAction.APPROVE
                ? ParticipationStatus.APPROVED : ParticipationStatus.REJECTED;
        jdbc.sql("""
                UPDATE participation_requests
                SET status = ?, reviewer_id = ?, reviewer_remarks = ?, reviewed_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND industry_id = ?
                """).params(next.name(), actorId, cleanedRemarks, requestId, industryId).update();
        auditIndustry(industryId, actorId, "INDUSTRY_PARTICIPATION_REQUEST_" + next.name(),
                "PARTICIPATION_REQUEST", requestId, cleanedRemarks);
        ParticipationRequest updated = findParticipationRequestById(requestId);
        notifications.emit(
                updated.studentUserId(),
                "pr-ind-" + requestId + "-" + next.name(),
                NotificationType.PARTICIPATION_REQUEST,
                "Industry decision on participation request",
                updated.industryName() + " marked your request as " + next.name() + ".",
                "/student/requests", "View Request");
        notifications.emitToUsers(
                collegeNotifyUsersForStudent(updated.collegeId(), updated.studentUserId()),
                "pr-ind-" + requestId + "-" + next.name(),
                NotificationType.PARTICIPATION_REQUEST,
                "Industry updated participation request",
                updated.industryName() + " marked request #" + requestId + " as " + next.name() + ".",
                "/college/bookings", "View Requests");
        return updated;
    }

    // -------------------------------------------------------------------------
    // Student Bookings
    // -------------------------------------------------------------------------

    @Override
    public BookingPage listStudentBookings(long actorId, BookingFilters filters) {
        requireStudentScope(actorId);
        return queryBookings(
                "EXISTS (SELECT 1 FROM booking_participants bp WHERE bp.booking_id = b.id AND bp.student_user_id = ?)",
                List.of(actorId), filters, actorId);
    }

    @Override
    public Booking getStudentBooking(long actorId, long bookingId) {
        requireStudentScope(actorId);
        BookingRow row = jdbc.sql(BOOKING_SELECT + """
                 WHERE b.id = ?
                   AND EXISTS (SELECT 1 FROM booking_participants bp WHERE bp.booking_id = b.id AND bp.student_user_id = ?)
                """).params(bookingId, actorId).query(BookingService::bookingRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found."));
        return hydrateBooking(row, actorId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking cancelStudentBooking(long actorId, long bookingId, String reason) {
        requireStudentScope(actorId);
        String cleanedReason = requiredLengthText(reason, 2, 500, "A cancellation reason is required.");

        BookingLock booking = jdbc.sql("""
                SELECT b.id, b.session_id, b.industry_id, b.college_id, b.department_id,
                       b.participant_count, b.pricing_type, b.booking_status, b.payment_status, b.seats_reserved
                FROM bookings b
                WHERE b.id = ?
                  AND EXISTS (SELECT 1 FROM booking_participants bp
                              WHERE bp.booking_id = b.id AND bp.student_user_id = ?)
                FOR UPDATE
                """).params(bookingId, actorId).query(BookingService::bookingLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found."));

        if (booking.participantCount() > 1) {
            throw new ResponseStatusException(CONFLICT,
                    "Group bookings can only be cancelled by your college or the host industry.");
        }
        if (booking.status() != BookingStatus.REQUESTED && booking.status() != BookingStatus.APPROVED) {
            throw new ResponseStatusException(CONFLICT, "Only pending or approved individual bookings can be cancelled by the student.");
        }

        releaseBookingSeatsAndSetStatus(booking, actorId, BookingStatus.CANCELLED, cleanedReason);
        return hydrateBooking(loadBookingRowById(bookingId), actorId);
    }

    // -------------------------------------------------------------------------
    // College Bookings
    // -------------------------------------------------------------------------

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking createCollegeBooking(long actorId, CollegeBookingCreate request) {
        CollegeScope scope = requireCollegeScope(actorId);
        if (request == null) throw new ResponseStatusException(BAD_REQUEST, "Booking details are required.");
        if (request.participantCount() < 1 || request.participantCount() > 500) {
            throw new ResponseStatusException(BAD_REQUEST, "Participant count must be between 1 and 500.");
        }
        String additionalRequirements = optionalMaxText(request.additionalRequirements(), 1000,
                "Additional requirements must be 1000 characters or fewer.");

        DepartmentResolution department = resolveBookingDepartment(scope, request.departmentId(), request.departmentName());
        List<Long> participantIds = sanitizeParticipantIds(request.selectedStudentIds(), request.participantCount());
        Long approvedStudentId = null;

        if (request.approvedParticipationRequestId() != null) {
            ParticipationBinding bound = bindApprovedParticipationRequest(
                    scope, request.approvedParticipationRequestId(), request.opportunityId(),
                    request.sessionId(), participantIds, request.participantCount());
            approvedStudentId = bound.studentUserId();
            if (participantIds.isEmpty() && request.participantCount() == 1) {
                participantIds = List.of(approvedStudentId);
            }
        }
        validateEligibleCollegeStudents(scope, department.departmentId(), participantIds);

        boolean submitImmediately = request.submitImmediately() == null || request.submitImmediately();
        SessionTarget session = loadBookableSession(request.sessionId(), scope.collegeId(), submitImmediately);
        if (session.opportunityId() != request.opportunityId()) {
            throw new ResponseStatusException(BAD_REQUEST, "Selected session does not belong to the selected opportunity.");
        }
        validateSessionOpenForBooking(session, submitImmediately ? request.participantCount() : 0);

        BookingStatus initialStatus = submitImmediately ? BookingStatus.REQUESTED : BookingStatus.DRAFT;
        PaymentStatus initialPayment = session.pricingType() == PricingType.FREE
                ? PaymentStatus.NOT_REQUIRED : PaymentStatus.PENDING;
        BigDecimal fee = session.price().setScale(2, RoundingMode.UNNECESSARY);
        BigDecimal totalAmount = fee.multiply(BigDecimal.valueOf(request.participantCount()))
                .setScale(2, RoundingMode.UNNECESSARY);

        String reference = generateBookingReference();
        jdbc.sql("""
                INSERT INTO bookings
                    (booking_reference, opportunity_id, session_id, industry_id, college_id,
                     department_id, department_name, created_by_user_id, approved_participation_request_id,
                     participant_count, pricing_type, per_participant_fee, total_amount, currency,
                     booking_status, payment_status, additional_requirements, seats_reserved)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(
                reference, request.opportunityId(), request.sessionId(), session.industryId(), scope.collegeId(),
                department.departmentId(), department.departmentName(), actorId, request.approvedParticipationRequestId(),
                request.participantCount(), session.pricingType().name(), fee, totalAmount, session.currency(),
                initialStatus.name(), initialPayment.name(), additionalRequirements, submitImmediately).update();

        long bookingId = lastInsertedId();
        insertParticipants(bookingId, request.sessionId(), scope.collegeId(),
                participantIds, request.approvedParticipationRequestId(), approvedStudentId, submitImmediately);

        if (submitImmediately) {
            reserveSessionSeats(session.id(), request.participantCount());
        }
        recordHistory(bookingId, actorId, null, initialStatus,
                submitImmediately ? "College submitted booking request." : "College created booking draft.");
        auditCollege(scope.collegeId(), actorId, "COLLEGE_BOOKING_CREATED", "BOOKING", bookingId, initialStatus.name());
        Booking created = hydrateBooking(loadBookingRowById(bookingId));
        if (submitImmediately) {
            notifications.emitToUsers(
                    industryNotifyUsers(session.industryId()),
                    "bk-req-" + bookingId,
                    NotificationType.BOOKING_CONFIRMATION,
                    "New booking request: " + created.bookingReference(),
                    created.collegeName() + " submitted a booking request for " + created.opportunityTitle() + ".",
                    "/industry/bookings", "Review Bookings");
        }
        return created;
    }

    @Override
    public BookingPage listCollegeBookings(long actorId, BookingFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        if (scope.departmentId() == null) {
            return queryBookings("b.college_id = ?", List.of(scope.collegeId()), filters);
        }
        return queryBookings(
                "b.college_id = ? AND b.department_id = ?",
                List.of(scope.collegeId(), scope.departmentId()), filters);
    }

    @Override
    public Booking getCollegeBooking(long actorId, long bookingId) {
        CollegeScope scope = requireCollegeScope(actorId);
        String deptPredicate = scope.departmentId() == null ? "" : " AND b.department_id = ?";
        List<Object> params = new ArrayList<>(List.of(bookingId, scope.collegeId()));
        if (scope.departmentId() != null) params.add(scope.departmentId());
        BookingRow row = jdbc.sql(BOOKING_SELECT + " WHERE b.id = ? AND b.college_id = ?" + deptPredicate)
                .params(params.toArray()).query(BookingService::bookingRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found in this college."));
        return hydrateBooking(row);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking submitCollegeBookingDraft(long actorId, long bookingId) {
        CollegeScope scope = requireCollegeScope(actorId);
        BookingLock booking = lockCollegeScopedBooking(scope, bookingId);
        if (booking.status() != BookingStatus.DRAFT) {
            throw new ResponseStatusException(CONFLICT, "Only DRAFT bookings can be submitted.");
        }
        List<Long> draftParticipants = jdbc.sql("""
                SELECT student_user_id FROM booking_participants WHERE booking_id = ? ORDER BY id
                """).param(bookingId).query(Long.class).list();
        validateEligibleCollegeStudents(scope, booking.departmentId(), draftParticipants);
        SessionTarget session = loadBookableSession(booking.sessionId(), scope.collegeId(), true);
        validateSessionOpenForBooking(session, booking.participantCount());

        try {
            jdbc.sql("UPDATE booking_participants SET is_active = TRUE WHERE booking_id = ?")
                    .param(bookingId).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT,
                    "One or more participants already have an active booking for this session.");
        }
        reserveSessionSeats(session.id(), booking.participantCount());
        jdbc.sql("""
                UPDATE bookings SET booking_status = 'REQUESTED', seats_reserved = TRUE
                WHERE id = ? AND college_id = ?
                """).params(bookingId, scope.collegeId()).update();
        recordHistory(bookingId, actorId, BookingStatus.DRAFT, BookingStatus.REQUESTED,
                "College submitted draft booking.");
        auditCollege(scope.collegeId(), actorId, "COLLEGE_BOOKING_SUBMITTED", "BOOKING", bookingId, "REQUESTED");
        Booking updated = hydrateBooking(loadBookingRowById(bookingId));
        notifications.emitToUsers(
                industryNotifyUsers(booking.industryId()),
                "bk-req-" + bookingId,
                NotificationType.BOOKING_CONFIRMATION,
                "New booking request: " + updated.bookingReference(),
                updated.collegeName() + " submitted draft booking " + updated.bookingReference() + ".",
                "/industry/bookings", "Review Bookings");
        return updated;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking updateCollegeBookingParticipants(long actorId, long bookingId, List<Long> selectedStudentIds) {
        CollegeScope scope = requireCollegeScope(actorId);
        BookingLock booking = lockCollegeScopedBooking(scope, bookingId);
        if (booking.status() != BookingStatus.DRAFT
                && booking.status() != BookingStatus.REQUESTED
                && booking.status() != BookingStatus.APPROVED) {
            throw new ResponseStatusException(CONFLICT, "Participants cannot be changed for this booking status.");
        }
        List<Long> participantIds = sanitizeParticipantIds(selectedStudentIds, booking.participantCount());
        validateEligibleCollegeStudents(scope, booking.departmentId(), participantIds);
        loadBookableSession(booking.sessionId(), scope.collegeId(), false);

        jdbc.sql("DELETE FROM booking_participants WHERE booking_id = ?").param(bookingId).update();
        insertParticipants(bookingId, booking.sessionId(), scope.collegeId(),
                participantIds, null, null, booking.seatsReserved());
        auditCollege(scope.collegeId(), actorId, "COLLEGE_BOOKING_PARTICIPANTS_UPDATED",
                "BOOKING", bookingId, String.valueOf(participantIds.size()));
        return hydrateBooking(loadBookingRowById(bookingId));
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking cancelCollegeBooking(long actorId, long bookingId, String reason) {
        CollegeScope scope = requireCollegeScope(actorId);
        String cleanedReason = requiredLengthText(reason, 2, 500, "A cancellation reason is required.");
        BookingLock booking = lockCollegeScopedBooking(scope, bookingId);
        if (booking.status() != BookingStatus.DRAFT
                && booking.status() != BookingStatus.REQUESTED
                && booking.status() != BookingStatus.APPROVED
                && booking.status() != BookingStatus.CONFIRMED) {
            throw new ResponseStatusException(CONFLICT, "This booking cannot be cancelled in its current status.");
        }
        releaseBookingSeatsAndSetStatus(booking, actorId, BookingStatus.CANCELLED, cleanedReason);
        auditCollege(scope.collegeId(), actorId, "COLLEGE_BOOKING_CANCELLED", "BOOKING", bookingId, cleanedReason);
        Booking cancelled = hydrateBooking(loadBookingRowById(bookingId));
        notifications.emitToUsers(
                industryNotifyUsers(booking.industryId()),
                "bk-canc-" + bookingId,
                NotificationType.BOOKING_CONFIRMATION,
                "Booking cancelled: " + cancelled.bookingReference(),
                cancelled.collegeName() + " cancelled booking " + cancelled.bookingReference() + ".",
                "/industry/bookings", "View Bookings");
        notifications.emitToUsers(
                bookingStudentUsers(bookingId),
                "bk-canc-" + bookingId,
                NotificationType.BOOKING_CONFIRMATION,
                "Booking cancelled",
                "Your college cancelled booking " + cancelled.bookingReference() + ".",
                "/student/bookings", "View Bookings");
        return cancelled;
    }

    // -------------------------------------------------------------------------
    // Industry Bookings
    // -------------------------------------------------------------------------

    @Override
    public BookingPage listIndustryBookings(long actorId, BookingFilters filters) {
        long industryId = requireIndustryScope(actorId, false);
        return queryBookings("b.industry_id = ?", List.of(industryId), filters);
    }

    @Override
    public Booking getIndustryBooking(long actorId, long bookingId) {
        long industryId = requireIndustryScope(actorId, false);
        BookingRow row = jdbc.sql(BOOKING_SELECT + " WHERE b.id = ? AND b.industry_id = ?")
                .params(bookingId, industryId).query(BookingService::bookingRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found in this industry."));
        return hydrateBooking(row);
    }

    @Override
    public List<Booking> listIndustrySessionBookings(long actorId, long sessionId) {
        long industryId = requireIndustryScope(actorId, false);
        boolean sessionExists = jdbc.sql("SELECT id FROM exposure_sessions WHERE id = ? AND industry_id = ?")
                .params(sessionId, industryId).query(Long.class).optional().isPresent();
        if (!sessionExists) {
            throw new ResponseStatusException(NOT_FOUND, "Session not found in this industry.");
        }
        return jdbc.sql(BOOKING_SELECT + " WHERE b.industry_id = ? AND b.session_id = ? ORDER BY b.created_at DESC, b.id DESC")
                .params(industryId, sessionId).query(BookingService::bookingRow).list()
                .stream().map(this::hydrateBooking).toList();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking decideIndustryBooking(
            long actorId, long bookingId, BookingDecisionAction action, String remarks) {
        if (action == null) throw new ResponseStatusException(BAD_REQUEST, "Decision action is required.");
        long industryId = requireIndustryScope(actorId, true);
        BookingLock booking = lockIndustryScopedBooking(industryId, bookingId);
        String cleanedRemarks = clean(remarks);

        if (action == BookingDecisionAction.REJECT) {
            if (booking.status() != BookingStatus.REQUESTED && booking.status() != BookingStatus.APPROVED) {
                throw new ResponseStatusException(CONFLICT, "Only requested or approved bookings can be rejected.");
            }
            if (cleanedRemarks == null) {
                throw new ResponseStatusException(BAD_REQUEST, "A rejection reason is required.");
            }
            releaseBookingSeatsAndSetStatus(booking, actorId, BookingStatus.REJECTED, cleanedRemarks);
            auditIndustry(industryId, actorId, "INDUSTRY_BOOKING_REJECTED", "BOOKING", bookingId, cleanedRemarks);
            Booking rejected = hydrateBooking(loadBookingRowById(bookingId));
            notifyBookingOutcome(bookingId, "bk-rej-" + bookingId,
                    "Booking rejected: " + rejected.bookingReference(),
                    rejected.industryName() + " rejected booking " + rejected.bookingReference() + ": " + cleanedRemarks,
                    true);
            return rejected;
        }

        if (action == BookingDecisionAction.APPROVE) {
            if (booking.status() != BookingStatus.REQUESTED) {
                throw new ResponseStatusException(CONFLICT, "Only requested bookings can be approved.");
            }
            String reason = cleanedRemarks != null ? cleanedRemarks : "Approved by industry administrator.";
            jdbc.sql("""
                    UPDATE bookings
                    SET booking_status = 'APPROVED', decision_by_user_id = ?, decision_reason = ?, decision_at = UTC_TIMESTAMP(6)
                    WHERE id = ? AND industry_id = ?
                    """).params(actorId, reason, bookingId, industryId).update();
            recordHistory(bookingId, actorId, BookingStatus.REQUESTED, BookingStatus.APPROVED, reason);
            auditIndustry(industryId, actorId, "INDUSTRY_BOOKING_APPROVED", "BOOKING", bookingId, reason);
            Booking approved = hydrateBooking(loadBookingRowById(bookingId));
            notifyBookingOutcome(bookingId, "bk-app-" + bookingId,
                    "Booking approved: " + approved.bookingReference(),
                    approved.industryName() + " approved booking " + approved.bookingReference() + ".",
                    false);
            return approved;
        }

        // CONFIRM action
        if (booking.status() != BookingStatus.REQUESTED && booking.status() != BookingStatus.APPROVED) {
            throw new ResponseStatusException(CONFLICT, "This booking cannot be confirmed in its current status.");
        }
        boolean paymentSettledOrFree = booking.pricingType() == PricingType.FREE
                || booking.paymentStatus() == PaymentStatus.SUCCEEDED;
        if (!paymentSettledOrFree) {
            if (booking.status() == BookingStatus.APPROVED) {
                throw new ResponseStatusException(CONFLICT,
                        "Paid bookings remain in APPROVED state until payment settlement is completed.");
            }
            String reason = cleanedRemarks != null
                    ? cleanedRemarks : "Approved by industry administrator; awaiting payment settlement.";
            jdbc.sql("""
                    UPDATE bookings
                    SET booking_status = 'APPROVED', decision_by_user_id = ?, decision_reason = ?, decision_at = UTC_TIMESTAMP(6)
                    WHERE id = ? AND industry_id = ?
                    """).params(actorId, reason, bookingId, industryId).update();
            recordHistory(bookingId, actorId, BookingStatus.REQUESTED, BookingStatus.APPROVED, reason);
            auditIndustry(industryId, actorId, "INDUSTRY_BOOKING_APPROVED", "BOOKING", bookingId, reason);
            Booking approved = hydrateBooking(loadBookingRowById(bookingId));
            notifyBookingOutcome(bookingId, "bk-app-" + bookingId,
                    "Booking approved (payment pending): " + approved.bookingReference(),
                    approved.industryName() + " approved booking " + approved.bookingReference() + ". Payment required to confirm.",
                    false);
            return approved;
        }

        String reason = cleanedRemarks != null ? cleanedRemarks : "Confirmed by industry administrator.";
        jdbc.sql("""
                UPDATE bookings
                SET booking_status = 'CONFIRMED', decision_by_user_id = ?, decision_reason = ?, decision_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND industry_id = ?
                """).params(actorId, reason, bookingId, industryId).update();
        recordHistory(bookingId, actorId, booking.status(), BookingStatus.CONFIRMED, reason);
        auditIndustry(industryId, actorId, "INDUSTRY_BOOKING_CONFIRMED", "BOOKING", bookingId, reason);
        Booking confirmed = hydrateBooking(loadBookingRowById(bookingId));
        notifyBookingOutcome(bookingId, "bk-conf-" + bookingId,
                "Booking confirmed: " + confirmed.bookingReference(),
                confirmed.industryName() + " confirmed booking " + confirmed.bookingReference() + " for " + confirmed.opportunityTitle() + ".",
                true);
        return confirmed;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Booking cancelIndustryBooking(long actorId, long bookingId, String reason) {
        long industryId = requireIndustryScope(actorId, true);
        String cleanedReason = requiredLengthText(reason, 2, 500, "A cancellation reason is required.");
        BookingLock booking = lockIndustryScopedBooking(industryId, bookingId);
        if (booking.status() != BookingStatus.REQUESTED
                && booking.status() != BookingStatus.APPROVED
                && booking.status() != BookingStatus.CONFIRMED) {
            throw new ResponseStatusException(CONFLICT, "This booking cannot be cancelled in its current status.");
        }
        releaseBookingSeatsAndSetStatus(booking, actorId, BookingStatus.CANCELLED, cleanedReason);
        auditIndustry(industryId, actorId, "INDUSTRY_BOOKING_CANCELLED", "BOOKING", bookingId, cleanedReason);
        Booking cancelled = hydrateBooking(loadBookingRowById(bookingId));
        notifyBookingOutcome(bookingId, "bk-canc-" + bookingId,
                "Booking cancelled: " + cancelled.bookingReference(),
                cancelled.industryName() + " cancelled booking " + cancelled.bookingReference() + ".",
                true);
        return cancelled;
    }

    // -------------------------------------------------------------------------
    // Shared Helpers & Transactional Capacity Operations
    // -------------------------------------------------------------------------

    private void releaseBookingSeatsAndSetStatus(
            BookingLock booking, long actorId, BookingStatus targetStatus, String reason) {
        if (booking.seatsReserved()) {
            jdbc.sql("SELECT id FROM exposure_sessions WHERE id = ? FOR UPDATE").param(booking.sessionId()).query(Long.class).single();
            jdbc.sql("""
                    UPDATE exposure_sessions
                    SET state = CASE
                            WHEN state = 'FULL' AND GREATEST(0, booked_count - ?) < capacity AND end_at > UTC_TIMESTAMP(6)
                                THEN 'OPEN'
                            ELSE state
                        END,
                        booked_count = GREATEST(0, booked_count - ?)
                    WHERE id = ?
                    """).params(booking.participantCount(), booking.participantCount(), booking.sessionId()).update();
            jdbc.sql("UPDATE booking_participants SET is_active = FALSE WHERE booking_id = ?")
                    .param(booking.id()).update();
        }
        jdbc.sql("""
                UPDATE bookings
                SET booking_status = ?, seats_reserved = FALSE,
                    decision_by_user_id = ?, decision_reason = ?, decision_at = UTC_TIMESTAMP(6)
                WHERE id = ?
                """).params(targetStatus.name(), actorId, reason, booking.id()).update();
        recordHistory(booking.id(), actorId, booking.status(), targetStatus, reason);
    }

    private void reserveSessionSeats(long sessionId, int count) {
        int updated = jdbc.sql("""
                UPDATE exposure_sessions
                SET state = CASE WHEN booked_count + ? >= capacity THEN 'FULL' ELSE state END,
                    booked_count = booked_count + ?
                WHERE id = ? AND booked_count + ? <= capacity
                """).params(count, count, sessionId, count).update();
        if (updated != 1) {
            throw new ResponseStatusException(CONFLICT, "Requested participant count exceeds remaining session capacity.");
        }
    }

    private DepartmentResolution resolveBookingDepartment(CollegeScope scope, Long requestedDeptId, String rawDeptName) {
        if (scope.departmentId() != null) {
            if (requestedDeptId != null && !requestedDeptId.equals(scope.departmentId())) {
                throw new ResponseStatusException(FORBIDDEN,
                        "Faculty coordinators may only create bookings for their assigned department.");
            }
            String deptName = jdbc.sql("""
                    SELECT name FROM college_departments
                    WHERE id = ? AND college_id = ? AND is_active = TRUE
                    """).params(scope.departmentId(), scope.collegeId()).query(String.class).optional()
                    .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
            return new DepartmentResolution(scope.departmentId(), deptName);
        }
        if (requestedDeptId != null) {
            String deptName = jdbc.sql("""
                    SELECT name FROM college_departments
                    WHERE id = ? AND college_id = ? AND is_active = TRUE
                    """).params(requestedDeptId, scope.collegeId()).query(String.class).optional()
                    .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Selected department is unavailable in this college."));
            return new DepartmentResolution(requestedDeptId, deptName);
        }
        String deptName = requiredLengthText(rawDeptName, 2, 120,
                "Department or academic program name must be between 2 and 120 characters.");
        return new DepartmentResolution(null, deptName);
    }

    private List<Long> sanitizeParticipantIds(List<Long> rawIds, int participantCount) {
        if (rawIds == null || rawIds.isEmpty()) return List.of();
        Set<Long> unique = new LinkedHashSet<>();
        for (Long id : rawIds) {
            if (id == null || id <= 0) {
                throw new ResponseStatusException(BAD_REQUEST, "Selected student IDs must be positive numbers.");
            }
            if (!unique.add(id)) {
                throw new ResponseStatusException(BAD_REQUEST, "Duplicate student selection is not allowed.");
            }
        }
        if (unique.size() > participantCount) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Selected students cannot exceed total participant count.");
        }
        return List.copyOf(unique);
    }

    private void validateEligibleCollegeStudents(
            CollegeScope scope, Long bookingDepartmentId, List<Long> studentIds) {
        for (Long studentId : studentIds) {
            Long deptId = jdbc.sql("""
                    SELECT COALESCE(prof.department_id, 0)
                    FROM users u
                    JOIN user_roles ur ON ur.user_id = u.id
                    JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                    JOIN account_registrations a ON a.user_id = u.id
                        AND a.organization_id = ? AND a.verified_at IS NOT NULL
                    LEFT JOIN college_student_profiles prof
                        ON prof.student_user_id = u.id AND prof.college_id = a.organization_id
                    WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                    """).params(scope.collegeId(), studentId).query(Long.class).optional()
                    .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST,
                            "Selected participant #" + studentId + " is not an approved active student of this college."));
            if (scope.departmentId() != null && !scope.departmentId().equals(deptId)) {
                throw new ResponseStatusException(FORBIDDEN,
                        "Faculty coordinators may only select students assigned to their department.");
            }
            if (bookingDepartmentId != null && !bookingDepartmentId.equals(deptId)) {
                throw new ResponseStatusException(BAD_REQUEST,
                        "Selected participant #" + studentId + " is not assigned to the selected department.");
            }
        }
    }

    private ParticipationBinding bindApprovedParticipationRequest(
            CollegeScope scope, long requestId, long opportunityId, long sessionId,
            List<Long> participantIds, int participantCount) {
        ParticipationBinding req = jdbc.sql("""
                SELECT pr.id, pr.student_user_id, pr.opportunity_id, pr.session_id, pr.status,
                       prof.department_id
                FROM participation_requests pr
                LEFT JOIN college_student_profiles prof
                    ON prof.student_user_id = pr.student_user_id AND prof.college_id = pr.college_id
                WHERE pr.id = ? AND pr.college_id = ? FOR UPDATE
                """).params(requestId, scope.collegeId())
                .query((row, n) -> new ParticipationBinding(
                        row.getLong("id"),
                        row.getLong("student_user_id"),
                        row.getLong("opportunity_id"),
                        row.getObject("session_id", Long.class),
                        ParticipationStatus.valueOf(row.getString("status")),
                        row.getObject("department_id", Long.class)))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participation request not found in this college."));

        if (scope.departmentId() != null && !scope.departmentId().equals(req.departmentId())) {
            throw new ResponseStatusException(FORBIDDEN,
                    "Faculty coordinators cannot book participation requests outside their department.");
        }
        if (req.opportunityId() != opportunityId || (req.sessionId() != null && !req.sessionId().equals(sessionId))) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Participation request does not match the selected opportunity or session.");
        }
        if (req.status() != ParticipationStatus.APPROVED && req.status() != ParticipationStatus.NOMINATED) {
            throw new ResponseStatusException(CONFLICT,
                    "Only NOMINATED or APPROVED participation requests can be converted to a booking.");
        }
        if (!(participantIds.isEmpty() && participantCount == 1) && !participantIds.contains(req.studentUserId())) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "The approved participation request student must be included in selected participants.");
        }
        if (req.status() == ParticipationStatus.NOMINATED) {
            jdbc.sql("UPDATE participation_requests SET status = 'APPROVED' WHERE id = ?").param(requestId).update();
        }
        return req;
    }

    private void insertParticipants(
            long bookingId, long sessionId, long collegeId, List<Long> studentIds,
            Long participationRequestId, Long approvedStudentId, boolean active) {
        for (Long studentId : studentIds) {
            Long boundRequestId = Objects.equals(studentId, approvedStudentId) ? participationRequestId : null;
            try {
                jdbc.sql("""
                        INSERT INTO booking_participants
                            (booking_id, session_id, college_id, student_user_id, participation_request_id, is_active)
                        VALUES (?, ?, ?, ?, ?, ?)
                        """).params(bookingId, sessionId, collegeId, studentId, boundRequestId, active).update();
            } catch (DuplicateKeyException duplicate) {
                throw new ResponseStatusException(CONFLICT,
                        "Student #" + studentId + " already has an active booking for this session.");
            }
        }
    }

    private OpportunityTarget loadPublishedOpportunity(long opportunityId, long collegeId) {
        return jdbc.sql("""
                SELECT opp.id, opp.industry_id
                FROM industry_opportunities opp
                JOIN organizations o ON o.id = opp.industry_id
                WHERE opp.id = ? AND opp.status = 'PUBLISHED'
                  AND (opp.target_college_id IS NULL OR opp.target_college_id = ?)
                  AND o.kind = 'INDUSTRY' AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                """).params(opportunityId, collegeId)
                .query((row, n) -> new OpportunityTarget(row.getLong("id"), row.getLong("industry_id")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Published opportunity not found."));
    }

    private SessionTarget loadBookableSession(long sessionId, long collegeId, boolean forUpdate) {
        String lockClause = forUpdate ? " FOR UPDATE" : "";
        return jdbc.sql("""
                SELECT es.id, es.opportunity_id, es.industry_id, es.capacity, es.booked_count,
                       es.pricing_type, es.price, es.currency, es.state,
                       es.end_at > UTC_TIMESTAMP(6) AS upcoming
                FROM exposure_sessions es
                JOIN industry_opportunities opp ON opp.id = es.opportunity_id
                JOIN organizations o ON o.id = es.industry_id
                WHERE es.id = ?
                  AND opp.status = 'PUBLISHED'
                  AND (opp.target_college_id IS NULL OR opp.target_college_id = ?)
                  AND (es.target_college_id IS NULL OR es.target_college_id = ?)
                  AND o.kind = 'INDUSTRY' AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                """ + lockClause).params(sessionId, collegeId, collegeId)
                .query((row, n) -> new SessionTarget(
                        row.getLong("id"),
                        row.getLong("opportunity_id"),
                        row.getLong("industry_id"),
                        row.getInt("capacity"),
                        row.getInt("booked_count"),
                        PricingType.valueOf(row.getString("pricing_type")),
                        row.getBigDecimal("price"),
                        row.getString("currency"),
                        row.getString("state"),
                        row.getBoolean("upcoming")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Published exposure session not found."));
    }

    private static void validateSessionOpenForBooking(SessionTarget session, int requestedSeats) {
        if (!session.upcoming()) {
            throw new ResponseStatusException(CONFLICT, "This session has already ended.");
        }
        if (!"SCHEDULED".equals(session.state()) && !"OPEN".equals(session.state())) {
            throw new ResponseStatusException(CONFLICT, "This session is not open for booking.");
        }
        if (session.bookedCount() + requestedSeats > session.capacity()) {
            throw new ResponseStatusException(CONFLICT, "Requested participant count exceeds remaining session capacity.");
        }
    }

    private ParticipationRequestPage queryParticipationRequests(
            String basePredicate, List<Object> baseParams, ParticipationFilters filters) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.status(), ParticipationStatus.class, "status");

        StringBuilder where = new StringBuilder(" WHERE ").append(basePredicate);
        List<Object> params = new ArrayList<>(baseParams);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append(" AND (LOWER(opp.title) LIKE LOWER(?) OR LOWER(reg.display_name) LIKE LOWER(?) OR LOWER(col.name) LIKE LOWER(?))");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND pr.status = ?");
            params.add(status);
        }

        String countSql = """
                SELECT COUNT(*)
                FROM participation_requests pr
                JOIN industry_opportunities opp ON opp.id = pr.opportunity_id
                JOIN organizations col ON col.id = pr.college_id
                JOIN account_registrations reg ON reg.organization_id = pr.college_id AND reg.user_id = pr.student_user_id
                LEFT JOIN college_student_profiles prof ON prof.student_user_id = pr.student_user_id AND prof.college_id = pr.college_id
                """ + where;
        long total = jdbc.sql(countSql).params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<ParticipationRequest> items = jdbc.sql(PARTICIPATION_SELECT + where + " ORDER BY pr.created_at DESC, pr.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(BookingService::participationRow).list();
        return new ParticipationRequestPage(items, total, page, size);
    }

    private BookingPage queryBookings(String basePredicate, List<Object> baseParams, BookingFilters filters) {
        return queryBookings(basePredicate, baseParams, filters, null);
    }

    private BookingPage queryBookings(
            String basePredicate, List<Object> baseParams, BookingFilters filters, Long studentOnlyUserId) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String bookingStatus = parseEnumFilter(filters.bookingStatus(), BookingStatus.class, "booking status");
        String paymentStatus = parseEnumFilter(filters.paymentStatus(), PaymentStatus.class, "payment status");

        StringBuilder where = new StringBuilder(" WHERE ").append(basePredicate);
        List<Object> params = new ArrayList<>(baseParams);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append(" AND (LOWER(b.booking_reference) LIKE LOWER(?) OR LOWER(opp.title) LIKE LOWER(?) OR LOWER(col.name) LIKE LOWER(?) OR LOWER(ind.name) LIKE LOWER(?))");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!bookingStatus.isEmpty()) {
            where.append(" AND b.booking_status = ?");
            params.add(bookingStatus);
        }
        if (!paymentStatus.isEmpty()) {
            where.append(" AND b.payment_status = ?");
            params.add(paymentStatus);
        }

        String countSql = """
                SELECT COUNT(*)
                FROM bookings b
                JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                JOIN organizations ind ON ind.id = b.industry_id
                JOIN organizations col ON col.id = b.college_id
                """ + where;
        long total = jdbc.sql(countSql).params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<Booking> items = jdbc.sql(BOOKING_SELECT + where + " ORDER BY b.created_at DESC, b.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(BookingService::bookingRow).list()
                .stream().map(row -> hydrateBooking(row, studentOnlyUserId)).toList();
        return new BookingPage(items, total, page, size);
    }

    private ParticipationRequest findParticipationRequestById(long id) {
        return jdbc.sql(PARTICIPATION_SELECT + " WHERE pr.id = ?").param(id)
                .query(BookingService::participationRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participation request not found."));
    }

    private BookingRow loadBookingRowById(long bookingId) {
        return jdbc.sql(BOOKING_SELECT + " WHERE b.id = ?").param(bookingId)
                .query(BookingService::bookingRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found."));
    }

    private Booking hydrateBooking(BookingRow row) {
        return hydrateBooking(row, null);
    }

    private Booking hydrateBooking(BookingRow row, Long studentOnlyUserId) {
        String participantFilter = studentOnlyUserId == null ? "" : " AND bp.student_user_id = ?";
        List<Object> participantParams = studentOnlyUserId == null
                ? List.of(row.id()) : List.of(row.id(), studentOnlyUserId);
        List<BookingParticipant> participants = jdbc.sql("""
                SELECT bp.student_user_id AS user_id, reg.display_name AS name, u.email_normalized AS email,
                       prof.roll_number, dept.name AS department_name, bp.participation_request_id AS nomination_id
                FROM booking_participants bp
                JOIN account_registrations reg ON reg.organization_id = bp.college_id AND reg.user_id = bp.student_user_id
                JOIN users u ON u.id = bp.student_user_id
                LEFT JOIN college_student_profiles prof
                    ON prof.student_user_id = bp.student_user_id AND prof.college_id = bp.college_id
                LEFT JOIN college_departments dept
                    ON dept.id = prof.department_id AND dept.college_id = bp.college_id
                WHERE bp.booking_id = ?""" + participantFilter + """

                ORDER BY reg.display_name, bp.student_user_id
                """).params(participantParams.toArray()).query(BookingParticipant.class).list();

        List<BookingHistoryEntry> history = jdbc.sql("""
                SELECT h.id, h.actor_id, COALESCE(reg.display_name, u.email_normalized) AS actor_name,
                       h.from_status, h.to_status, h.reason,
                       DATE_FORMAT(h.occurred_at, '%Y-%m-%dT%H:%i:%sZ') AS occurred_at
                FROM booking_status_history h
                JOIN users u ON u.id = h.actor_id
                LEFT JOIN account_registrations reg ON reg.user_id = h.actor_id
                WHERE h.booking_id = ?
                ORDER BY h.id ASC
                """).param(row.id()).query(BookingHistoryEntry.class).list();

        return new Booking(
                row.id(), row.bookingReference(), row.opportunityId(), row.opportunityTitle(),
                row.exposureType(), row.industryId(), row.industryName(), row.collegeId(), row.collegeName(),
                row.sessionId(), row.sessionTitle(), row.sessionStartAt(), row.sessionEndAt(),
                row.sessionCapacity(), row.sessionBookedCount(), row.location(),
                row.departmentId(), row.departmentName(), row.participantCount(), participants,
                row.pricingType(), row.perParticipantFee(), row.totalAmount(), row.currency(),
                row.bookingStatus(), row.paymentStatus(), row.eligibilityCriteria(), row.safetyNotes(),
                row.additionalRequirements(), row.approvedParticipationRequestId(), row.decisionReason(),
                row.decisionAt(), history, row.createdAt(), row.updatedAt());
    }

    private BookingLock lockCollegeScopedBooking(CollegeScope scope, long bookingId) {
        String deptPredicate = scope.departmentId() == null ? "" : " AND department_id = ?";
        List<Object> params = new ArrayList<>(List.of(bookingId, scope.collegeId()));
        if (scope.departmentId() != null) params.add(scope.departmentId());
        return jdbc.sql("""
                SELECT id, session_id, industry_id, college_id, department_id,
                       participant_count, pricing_type, booking_status, payment_status, seats_reserved
                FROM bookings
                WHERE id = ? AND college_id = ?
                """ + deptPredicate + " FOR UPDATE").params(params.toArray())
                .query(BookingService::bookingLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found in this college."));
    }

    private BookingLock lockIndustryScopedBooking(long industryId, long bookingId) {
        return jdbc.sql("""
                SELECT id, session_id, industry_id, college_id, department_id,
                       participant_count, pricing_type, booking_status, payment_status, seats_reserved
                FROM bookings
                WHERE id = ? AND industry_id = ? FOR UPDATE
                """).params(bookingId, industryId)
                .query(BookingService::bookingLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Booking not found in this industry."));
    }

    private void recordHistory(
            long bookingId, long actorId, BookingStatus from, BookingStatus to, String reason) {
        jdbc.sql("""
                INSERT INTO booking_status_history (booking_id, actor_id, from_status, to_status, reason)
                VALUES (?, ?, ?, ?, ?)
                """).params(bookingId, actorId, from == null ? null : from.name(), to.name(), clean(reason)).update();
    }

    private void auditCollege(long collegeId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(collegeId, actorId, action, targetType, targetId, clean(details)).update();
    }

    private void auditIndustry(long industryId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(industryId, actorId, action, targetType, targetId, clean(details)).update();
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

    private long requireIndustryScope(long actorId, boolean adminOnly) {
        IndustryScope scope = jdbc.sql("""
                SELECT a.organization_id AS industry_id,
                       MAX(r.code = 'INDUSTRY_ADMIN') AS industry_admin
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
                GROUP BY a.organization_id
                """).param(actorId).query((row, n) -> new IndustryScope(
                row.getLong("industry_id"), row.getBoolean("industry_admin"))).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
        if (adminOnly && !scope.industryAdmin()) throw new ResponseStatusException(FORBIDDEN);
        return scope.industryId();
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private static String generateBookingReference() {
        return "EXP-" + UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
    }

    private static <E extends Enum<E>> String parseEnumFilter(String raw, Class<E> enumType, String label) {
        String cleaned = clean(raw);
        if (cleaned == null) return "";
        String normalized = cleaned.toUpperCase(Locale.ROOT);
        try {
            return Enum.valueOf(enumType, normalized).name();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported " + label + " filter.");
        }
    }

    private static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must not be negative.");
        return page;
    }

    private static int clampSize(int size, int defaultSize) {
        if (size <= 0) return defaultSize;
        return Math.min(size, 100);
    }

    private static String requiredLengthText(String raw, int min, int max, String message) {
        String cleaned = clean(raw);
        if (cleaned == null || cleaned.length() < min || cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, message);
        }
        return cleaned;
    }

    private static String optionalMaxText(String raw, int max, String message) {
        String cleaned = clean(raw);
        if (cleaned != null && cleaned.length() > max) {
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

    private static ParticipationRequest participationRow(ResultSet row, int ignored) throws SQLException {
        return new ParticipationRequest(
                row.getLong("id"),
                row.getLong("opportunity_id"),
                row.getString("opportunity_title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getObject("session_id", Long.class),
                row.getString("session_title"),
                row.getString("session_start_at"),
                row.getString("session_end_at"),
                row.getLong("student_user_id"),
                row.getString("student_name"),
                row.getString("student_email"),
                row.getLong("college_id"),
                row.getString("college_name"),
                row.getString("department_name"),
                row.getString("roll_number"),
                row.getString("reason"),
                row.getString("learning_objectives"),
                row.getString("additional_notes"),
                row.getBoolean("eligibility_confirmed"),
                row.getBoolean("safety_acknowledged"),
                ParticipationStatus.valueOf(row.getString("status")),
                row.getString("reviewer_remarks"),
                row.getString("reviewed_by_name"),
                row.getString("reviewed_at"),
                row.getString("created_at"),
                row.getString("updated_at"));
    }

    private static BookingRow bookingRow(ResultSet row, int ignored) throws SQLException {
        return new BookingRow(
                row.getLong("id"),
                row.getString("booking_reference"),
                row.getLong("opportunity_id"),
                row.getString("opportunity_title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getLong("college_id"),
                row.getString("college_name"),
                row.getLong("session_id"),
                row.getString("session_title"),
                row.getString("session_start_at"),
                row.getString("session_end_at"),
                row.getInt("session_capacity"),
                row.getInt("session_booked_count"),
                row.getString("location"),
                row.getObject("department_id", Long.class),
                row.getString("department_name"),
                row.getInt("participant_count"),
                PricingType.valueOf(row.getString("pricing_type")),
                row.getBigDecimal("per_participant_fee"),
                row.getBigDecimal("total_amount"),
                row.getString("currency"),
                BookingStatus.valueOf(row.getString("booking_status")),
                PaymentStatus.valueOf(row.getString("payment_status")),
                row.getString("eligibility_criteria"),
                row.getString("safety_notes"),
                row.getString("additional_requirements"),
                row.getObject("approved_participation_request_id", Long.class),
                row.getString("decision_reason"),
                row.getString("decision_at"),
                row.getString("created_at"),
                row.getString("updated_at"));
    }

    private static BookingLock bookingLockRow(ResultSet row, int ignored) throws SQLException {
        return new BookingLock(
                row.getLong("id"),
                row.getLong("session_id"),
                row.getLong("industry_id"),
                row.getLong("college_id"),
                row.getObject("department_id", Long.class),
                row.getInt("participant_count"),
                PricingType.valueOf(row.getString("pricing_type")),
                BookingStatus.valueOf(row.getString("booking_status")),
                PaymentStatus.valueOf(row.getString("payment_status")),
                row.getBoolean("seats_reserved"));
    }

    private record CollegeScope(long collegeId, Long departmentId) {}
    private record CollegeRoleRow(long collegeId, String code, Long departmentId) {}
    private record IndustryScope(long industryId, boolean industryAdmin) {}
    private record DepartmentResolution(Long departmentId, String departmentName) {}
    private record OpportunityTarget(long id, long industryId) {}
    private record SessionTarget(long id, long opportunityId, long industryId, int capacity, int bookedCount,
                                 PricingType pricingType, BigDecimal price, String currency, String state, boolean upcoming) {}
    private record ParticipationBinding(long id, long studentUserId, long opportunityId, Long sessionId,
                                        ParticipationStatus status, Long departmentId) {}
    private record BookingLock(long id, long sessionId, long industryId, long collegeId, Long departmentId,
                               int participantCount, PricingType pricingType, BookingStatus status,
                               PaymentStatus paymentStatus, boolean seatsReserved) {}
    private record BookingRow(
            long id, String bookingReference, long opportunityId, String opportunityTitle,
            ExposureType exposureType, long industryId, String industryName, long collegeId, String collegeName,
            long sessionId, String sessionTitle, String sessionStartAt, String sessionEndAt,
            int sessionCapacity, int sessionBookedCount, String location, Long departmentId, String departmentName,
            int participantCount, PricingType pricingType, BigDecimal perParticipantFee, BigDecimal totalAmount,
            String currency, BookingStatus bookingStatus, PaymentStatus paymentStatus,
            String eligibilityCriteria, String safetyNotes, String additionalRequirements,
            Long approvedParticipationRequestId, String decisionReason, String decisionAt,
            String createdAt, String updatedAt) {}

    private void notifyBookingOutcome(long bookingId, String eventKey, String title, String description, boolean includeStudents) {
        Long creatorId = jdbc.sql("SELECT created_by_user_id FROM bookings WHERE id = ?")
                .param(bookingId).query(Long.class).optional().orElse(null);
        if (creatorId != null) {
            notifications.emit(creatorId, eventKey, NotificationType.BOOKING_CONFIRMATION,
                    title, description, "/college/bookings", "View Booking");
        }
        if (includeStudents) {
            notifications.emitToUsers(bookingStudentUsers(bookingId), eventKey, NotificationType.BOOKING_CONFIRMATION,
                    title, description, "/student/bookings", "View Bookings");
        }
    }

    private List<Long> collegeNotifyUsersForStudent(long collegeId, long studentId) {
        return jdbc.sql("""
                SELECT DISTINCT u.id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.organization_id = ? AND a.verified_at IS NOT NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_student_profiles sp ON sp.student_user_id = ? AND sp.college_id = ?
                LEFT JOIN college_faculty_coordinators fc
                    ON fc.user_id = u.id AND fc.college_id = ? AND fc.is_active = TRUE
                WHERE u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND (r.code = 'COLLEGE_ADMIN'
                       OR (r.code = 'FACULTY_COORDINATOR' AND sp.department_id IS NOT NULL AND fc.department_id = sp.department_id))
                """).params(collegeId, studentId, collegeId, collegeId).query(Long.class).list();
    }

    private List<Long> industryNotifyUsers(long industryId) {
        return jdbc.sql("""
                SELECT DISTINCT u.id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.organization_id = ? AND a.verified_at IS NOT NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff ist
                    ON ist.industry_id = ? AND ist.user_id = u.id AND ist.role_code = r.code AND ist.is_active = TRUE
                WHERE u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND (r.code = 'INDUSTRY_ADMIN' OR (r.code = 'INDUSTRY_SUPERVISOR' AND ist.user_id IS NOT NULL))
                """).params(industryId, industryId).query(Long.class).list();
    }

    private List<Long> bookingStudentUsers(long bookingId) {
        return jdbc.sql("SELECT DISTINCT student_user_id FROM booking_participants WHERE booking_id = ?")
                .param(bookingId).query(Long.class).list();
    }
}

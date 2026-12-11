package com.exposync.review;

import com.exposync.attendance.AttendanceModels.AttendanceStatus;
import com.exposync.attendance.AttendanceModels.AttendanceWindowStatus;
import com.exposync.booking.BookingModels.BookingStatus;
import com.exposync.booking.BookingModels.PaymentStatus;
import com.exposync.certificate.CredentialEligibilityService;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.PricingType;
import com.exposync.review.ReviewModels.*;
import static com.exposync.review.ReviewModels.*;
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
public class ReviewService implements ReviewOperations {
    private final JdbcClient jdbc;
    private final NotificationEventSink notifications;

    public ReviewService(JdbcClient jdbc) {
        this(jdbc, NotificationEventSink.NOOP);
    }

    @Autowired
    public ReviewService(JdbcClient jdbc, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    // -------------------------------------------------------------------------
    // Student
    // -------------------------------------------------------------------------

    @Override
    public List<EligibleReviewTarget> listEligibleReviewTargets(long actorId) {
        long collegeId = requireStudentScope(actorId);
        return jdbc.sql("""
                SELECT bp.id AS booking_participant_id, b.id AS booking_id, b.booking_reference,
                       b.opportunity_id, opp.title AS opportunity_title, opp.exposure_type,
                       b.session_id, es.title AS session_title,
                       b.industry_id, ind.name AS industry_name,
                       DATE_FORMAT(COALESCE(aw.finalized_at, es.end_at), '%Y-%m-%dT%H:%i:%sZ') AS completed_at,
                       rv.id AS existing_review_id
                FROM booking_participants bp
                JOIN bookings b ON b.id = bp.booking_id
                JOIN industry_opportunities opp ON opp.id = b.opportunity_id
                JOIN exposure_sessions es ON es.id = b.session_id
                JOIN organizations ind ON ind.id = b.industry_id
                JOIN attendance_windows aw ON aw.session_id = b.session_id AND aw.status = 'FINALIZED'
                JOIN attendance_records ar ON ar.booking_participant_id = bp.id AND ar.status = 'VERIFIED'
                LEFT JOIN reviews rv ON rv.booking_participant_id = bp.id
                WHERE bp.student_user_id = ? AND b.college_id = ? AND bp.is_active = TRUE
                  AND b.booking_status = 'COMPLETED'
                  AND es.state <> 'CANCELLED'
                  AND ((b.pricing_type = 'FREE' AND b.payment_status = 'NOT_REQUIRED')
                       OR (b.pricing_type = 'PAID' AND b.payment_status = 'SUCCEEDED'))
                ORDER BY es.end_at DESC, bp.id DESC
                """).params(actorId, collegeId)
                .query((r, n) -> new EligibleReviewTarget(
                        r.getLong("booking_participant_id"), r.getLong("booking_id"), r.getString("booking_reference"),
                        r.getLong("opportunity_id"), r.getString("opportunity_title"),
                        ExposureType.valueOf(r.getString("exposure_type")),
                        r.getLong("session_id"), r.getString("session_title"),
                        r.getLong("industry_id"), r.getString("industry_name"),
                        r.getString("completed_at"), r.getObject("existing_review_id", Long.class))).list();
    }

    @Override
    public ReviewOverviewResponse listStudentReviews(long actorId, ReviewFilterParams filters) {
        long collegeId = requireStudentScope(actorId);
        return queryReviews(actorId, collegeId, null, null, null, true, false, false, filters);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReviewRecord submitReview(long actorId, long bookingId, Long optionalParticipantId, int rating, String rawComment) {
        long collegeId = requireStudentScope(actorId);
        validateRating(rating);
        String comment = validateComment(rawComment);

        LockedParticipant target = lockParticipantForReview(actorId, collegeId, bookingId, optionalParticipantId);
        boolean alreadyExists = jdbc.sql("SELECT COUNT(*) FROM reviews WHERE booking_participant_id = ? FOR UPDATE")
                .param(target.participantId()).query(Long.class).single() > 0;
        if (alreadyExists) {
            throw new ResponseStatusException(CONFLICT, "You have already submitted a review for this completed exposure.");
        }

        long reviewId;
        try {
            jdbc.sql("""
                    INSERT INTO reviews (
                        booking_id, booking_participant_id, opportunity_id, session_id,
                        industry_id, college_id, department_id, student_user_id,
                        rating, comment, moderation_status
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PUBLISHED')
                    """).params(
                    target.bookingId(), target.participantId(), target.opportunityId(), target.sessionId(),
                    target.industryId(), target.collegeId(), target.departmentId(), actorId,
                    rating, comment).update();
            reviewId = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "You have already submitted a review for this completed exposure.");
        }

        return querySingleReview(" WHERE r.id = ? AND r.student_user_id = ?",
                List.of(reviewId, actorId), true, true);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReviewRecord updateReview(long actorId, long reviewId, int rating, String rawComment) {
        requireStudentScope(actorId);
        validateRating(rating);
        String comment = validateComment(rawComment);

        ReviewStatusRow locked = jdbc.sql("""
                SELECT id, moderation_status FROM reviews
                WHERE id = ? AND student_user_id = ?
                FOR UPDATE
                """).params(reviewId, actorId)
                .query((r, n) -> new ReviewStatusRow(r.getLong("id"), ReviewModerationStatus.valueOf(r.getString("moderation_status"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Review not found."));

        if (locked.status() == ReviewModerationStatus.HIDDEN || locked.status() == ReviewModerationStatus.REMOVED) {
            throw new ResponseStatusException(CONFLICT, "Moderated reviews that are hidden or removed cannot be edited.");
        }

        jdbc.sql("""
                UPDATE reviews
                SET rating = ?, comment = ?, updated_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND student_user_id = ?
                """).params(rating, comment, reviewId, actorId).update();

        return querySingleReview(" WHERE r.id = ? AND r.student_user_id = ?",
                List.of(reviewId, actorId), true, true);
    }

    // -------------------------------------------------------------------------
    // College (Read-Only Monitoring)
    // -------------------------------------------------------------------------

    @Override
    public ReviewOverviewResponse listCollegeReviews(long actorId, ReviewFilterParams filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        return queryReviews(null, scope.collegeId(), scope.departmentId(), null, null, false, false, false, filters);
    }

    // -------------------------------------------------------------------------
    // Industry (View, Respond, Report)
    // -------------------------------------------------------------------------

    @Override
    public ReviewOverviewResponse listIndustryReviews(long actorId, ReviewFilterParams filters) {
        IndustryScope scope = requireIndustryScope(actorId);
        Long mentorScope = (!scope.isAdmin() && !scope.isSupervisor()) ? actorId : null;
        return queryReviews(null, null, null, scope.industryId(), mentorScope, false, false, true, filters);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReviewRecord respondToIndustryReview(long actorId, long reviewId, String rawResponse) {
        IndustryScope scope = requireIndustryScope(actorId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators or supervisors may respond to reviews.");
        }
        String response = validateText(rawResponse, 3, MAX_REVIEW_RESPONSE_LENGTH, "Industry response");

        ReviewStatusRow locked = jdbc.sql("""
                SELECT id, moderation_status FROM reviews
                WHERE id = ? AND industry_id = ?
                FOR UPDATE
                """).params(reviewId, scope.industryId())
                .query((r, n) -> new ReviewStatusRow(r.getLong("id"), ReviewModerationStatus.valueOf(r.getString("moderation_status"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Review not found in this industry."));

        if (locked.status() == ReviewModerationStatus.HIDDEN || locked.status() == ReviewModerationStatus.REMOVED) {
            throw new ResponseStatusException(CONFLICT, "Cannot respond to a hidden or removed review.");
        }

        jdbc.sql("""
                UPDATE reviews
                SET industry_response = ?, industry_responded_by = ?, industry_responded_at = UTC_TIMESTAMP(6)
                WHERE id = ? AND industry_id = ?
                """).params(response, actorId, reviewId, scope.industryId()).update();

        return querySingleReview(" WHERE r.id = ? AND r.industry_id = ?",
                List.of(reviewId, scope.industryId()), false, false);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReviewRecord reportReview(long actorId, long reviewId, String rawReason) {
        IndustryScope scope = requireIndustryScope(actorId);
        if (!scope.isAdmin() && !scope.isSupervisor()) {
            throw new ResponseStatusException(FORBIDDEN, "Only industry administrators or supervisors may report reviews.");
        }
        String reason = validateText(rawReason, 5, MAX_MODERATION_REASON_LENGTH, "Report reason");

        ReviewStatusRow locked = jdbc.sql("""
                SELECT id, moderation_status FROM reviews
                WHERE id = ? AND industry_id = ?
                FOR UPDATE
                """).params(reviewId, scope.industryId())
                .query((r, n) -> new ReviewStatusRow(r.getLong("id"), ReviewModerationStatus.valueOf(r.getString("moderation_status"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Review not found in this industry."));

        if (locked.status() == ReviewModerationStatus.HIDDEN || locked.status() == ReviewModerationStatus.REMOVED) {
            throw new ResponseStatusException(CONFLICT, "Review has already been removed from public visibility.");
        }

        try {
            jdbc.sql("INSERT INTO review_reports (review_id, reporter_user_id, reason) VALUES (?, ?, ?)")
                    .params(reviewId, actorId, reason).update();
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(CONFLICT, "You have already reported this review for moderation.");
        }

        // Flag as REPORTED for Platform Admin review without hiding or subtracting from visible rating averages
        jdbc.sql("""
                UPDATE reviews
                SET report_count = report_count + 1,
                    moderation_status = 'REPORTED'
                WHERE id = ? AND industry_id = ?
                """).params(reviewId, scope.industryId()).update();

        return querySingleReview(" WHERE r.id = ? AND r.industry_id = ?",
                List.of(reviewId, scope.industryId()), false, false);
    }

    // -------------------------------------------------------------------------
    // Platform Admin Moderation
    // -------------------------------------------------------------------------

    @Override
    public ReviewOverviewResponse listAdminReviews(ReviewFilterParams filters) {
        return queryReviews(null, null, null, null, null, false, true, false, filters);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ReviewRecord moderateReview(long actorId, long reviewId, ReviewModerationDecision decision, String rawReason) {
        if (decision == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Moderation decision is required.");
        }
        String reason = validateText(rawReason, 5, MAX_MODERATION_REASON_LENGTH, "Moderation reason");

        LockedAdminReview locked = jdbc.sql("""
                SELECT id, student_user_id, moderation_status
                FROM reviews
                WHERE id = ?
                FOR UPDATE
                """).param(reviewId)
                .query((r, n) -> new LockedAdminReview(
                        r.getLong("id"), r.getLong("student_user_id"),
                        ReviewModerationStatus.valueOf(r.getString("moderation_status"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Review not found."));

        ReviewModerationStatus nextStatus = switch (decision) {
            case PUBLISH -> ReviewModerationStatus.PUBLISHED;
            case HIDE -> ReviewModerationStatus.HIDDEN;
            case REMOVE -> ReviewModerationStatus.REMOVED;
        };

        if (locked.status() == ReviewModerationStatus.REMOVED && nextStatus != ReviewModerationStatus.REMOVED) {
            throw new ResponseStatusException(CONFLICT, "Removed reviews cannot be restored.");
        }
        if (locked.status() == nextStatus && locked.status() != ReviewModerationStatus.REPORTED) {
            throw new ResponseStatusException(CONFLICT, "Review is already in " + nextStatus.name() + " status.");
        }

        jdbc.sql("""
                UPDATE reviews
                SET moderation_status = ?, moderation_reason = ?, moderated_by = ?, moderated_at = UTC_TIMESTAMP(6)
                WHERE id = ?
                """).params(nextStatus.name(), reason, actorId, reviewId).update();

        jdbc.sql("""
                INSERT INTO review_moderation_events (review_id, actor_id, decision, previous_status, new_status, reason)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(reviewId, actorId, decision.name(), locked.status().name(), nextStatus.name(), reason).update();
        long modEventId = jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();

        notifications.emit(
                locked.studentUserId(),
                "rev-mod-" + modEventId,
                NotificationType.REVIEW_MODERATION,
                "Review moderation decision: " + nextStatus.name(),
                "Your exposure review moderation status is now " + nextStatus.name() + " (" + reason + ").",
                "/student/reviews",
                "View Reviews");

        return querySingleReview(" WHERE r.id = ?", List.of(reviewId), false, true);
    }

    // -------------------------------------------------------------------------
    // Discovery Views (Visible PUBLISHED/REPORTED Reviews & Aggregates)
    // -------------------------------------------------------------------------

    @Override
    public ReviewOverviewResponse listOpportunityDiscoveryReviews(
            long actorId, long opportunityId, String ratingFilter, int page, int size) {
        requireStudentOrCollegeDiscoveryActor(actorId);
        boolean publishedOpp = jdbc.sql("""
                SELECT COUNT(*) FROM industry_opportunities
                WHERE id = ? AND status = 'PUBLISHED'
                """).param(opportunityId).query(Long.class).single() > 0;
        if (!publishedOpp) {
            throw new ResponseStatusException(NOT_FOUND, "Published opportunity not found.");
        }
        return queryReviews(null, null, null, null, null, false, false, true,
                new ReviewFilterParams("", ratingFilter, "", "", null, opportunityId, page, size));
    }

    @Override
    public ReviewRatingSummary getIndustryRatingSummary(long actorId, long industryId) {
        requireStudentOrCollegeDiscoveryActor(actorId);
        boolean validIndustry = jdbc.sql("""
                SELECT COUNT(*) FROM organizations
                WHERE id = ? AND kind = 'INDUSTRY' AND verified_at IS NOT NULL AND suspended_at IS NULL
                """).param(industryId).query(Long.class).single() > 0;
        if (!validIndustry) {
            throw new ResponseStatusException(NOT_FOUND, "Verified industry not found.");
        }
        return computeSummary(" WHERE r.industry_id = ?", List.of(industryId));
    }

    // -------------------------------------------------------------------------
    // Shared Query & Locking Internals
    // -------------------------------------------------------------------------

    private LockedParticipant lockParticipantForReview(
            long studentId, long collegeId, long bookingId, Long optionalParticipantId) {
        List<Long> participantIds = jdbc.sql("""
                SELECT id FROM booking_participants
                WHERE booking_id = ? AND student_user_id = ?
                ORDER BY is_active DESC, id DESC
                """).params(bookingId, studentId).query(Long.class).list();
        if (participantIds.isEmpty()) {
            throw new ResponseStatusException(NOT_FOUND, "Booking participation not found for your account.");
        }
        long participantId = optionalParticipantId != null ? optionalParticipantId : participantIds.get(0);
        if (!participantIds.contains(participantId)) {
            throw new ResponseStatusException(NOT_FOUND, "Booking participant does not belong to you.");
        }

        // Strict lock order: bookings -> booking_participants -> exposure_sessions -> attendance_windows -> attendance_records
        BookingLockRow b = jdbc.sql("""
                SELECT b.id, b.opportunity_id, b.session_id, b.industry_id, b.college_id, b.department_id,
                       b.pricing_type, b.booking_status, b.payment_status
                FROM bookings b
                WHERE b.id = ?
                FOR UPDATE
                """).param(bookingId).query((r, n) -> new BookingLockRow(
                r.getLong("id"), r.getLong("opportunity_id"), r.getLong("session_id"),
                r.getLong("industry_id"), r.getLong("college_id"), r.getObject("department_id", Long.class),
                PricingType.valueOf(r.getString("pricing_type")),
                BookingStatus.valueOf(r.getString("booking_status")),
                PaymentStatus.valueOf(r.getString("payment_status")))).single();

        if (b.collegeId() != collegeId) {
            throw new ResponseStatusException(NOT_FOUND, "Booking not found in your college.");
        }

        boolean activeParticipant = jdbc.sql("SELECT is_active FROM booking_participants WHERE id = ? FOR UPDATE")
                .param(participantId).query(Boolean.class).single();
        if (!activeParticipant) {
            throw new ResponseStatusException(CONFLICT, "Only active booking participants can review this exposure.");
        }

        String sessionState = jdbc.sql("SELECT state FROM exposure_sessions WHERE id = ? FOR UPDATE")
                .param(b.sessionId()).query(String.class).single();
        if ("CANCELLED".equals(sessionState)) {
            throw new ResponseStatusException(CONFLICT, "Cancelled sessions cannot be reviewed.");
        }
        if (b.bookingStatus() != BookingStatus.COMPLETED) {
            throw new ResponseStatusException(CONFLICT,
                    "Booking must reach COMPLETED status before submitting a review (current: " + b.bookingStatus().name() + ").");
        }
        if (b.pricingType() == PricingType.FREE && b.paymentStatus() != PaymentStatus.NOT_REQUIRED) {
            throw new ResponseStatusException(CONFLICT, "Booking payment state is invalid.");
        }
        if (b.pricingType() == PricingType.PAID && b.paymentStatus() != PaymentStatus.SUCCEEDED) {
            throw new ResponseStatusException(CONFLICT, "Paid participation must have verified SUCCEEDED payment settlement.");
        }

        AttendanceWindowStatus windowStatus = jdbc.sql("SELECT status FROM attendance_windows WHERE session_id = ? FOR UPDATE")
                .param(b.sessionId()).query((r, n) -> AttendanceWindowStatus.valueOf(r.getString("status")))
                .optional().orElse(AttendanceWindowStatus.NOT_OPENED);
        if (windowStatus != AttendanceWindowStatus.FINALIZED) {
            throw new ResponseStatusException(CONFLICT, "Attendance must be FINALIZED before submitting a review.");
        }

        AttendanceStatus attendanceStatus = jdbc.sql("SELECT status FROM attendance_records WHERE booking_participant_id = ? FOR UPDATE")
                .param(participantId).query((r, n) -> AttendanceStatus.valueOf(r.getString("status")))
                .optional().orElse(AttendanceStatus.EXPECTED);
        if (attendanceStatus != AttendanceStatus.VERIFIED) {
            throw new ResponseStatusException(CONFLICT,
                    "Individual VERIFIED attendance is required to review this exposure (current: " + attendanceStatus.name() + ").");
        }

        return new LockedParticipant(participantId, b.id(), b.opportunityId(), b.sessionId(),
                b.industryId(), b.collegeId(), b.departmentId());
    }

    private ReviewOverviewResponse queryReviews(
            Long studentId, Long collegeId, Long forcedDeptId, Long industryId, Long mentorScopeUserId,
            boolean ownerView, boolean includeModerationReason, boolean excludeHiddenAndRemoved, ReviewFilterParams filters) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        Integer ratingFilter = parseOptionalRating(filters.rating());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String modStatusFilter = parseEnumFilter(filters.moderationStatus(), ReviewModerationStatus.class, "moderation status");

        StringBuilder baseWhere = new StringBuilder(" WHERE 1=1");
        List<Object> baseParams = new ArrayList<>();

        if (studentId != null) {
            baseWhere.append(" AND r.student_user_id = ?");
            baseParams.add(studentId);
        }
        if (collegeId != null) {
            baseWhere.append(" AND r.college_id = ?");
            baseParams.add(collegeId);
        }
        if (forcedDeptId != null) {
            baseWhere.append(" AND COALESCE(sp.department_id, r.department_id) = ?");
            baseParams.add(forcedDeptId);
        } else if (filters.departmentId() != null) {
            if (filters.departmentId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid department filter.");
            baseWhere.append(" AND COALESCE(sp.department_id, r.department_id) = ?");
            baseParams.add(filters.departmentId());
        }
        if (industryId != null) {
            baseWhere.append(" AND r.industry_id = ?");
            baseParams.add(industryId);
        }
        if (mentorScopeUserId != null) {
            baseWhere.append("""
                     AND EXISTS (
                         SELECT 1 FROM session_mentor_assignments sma
                         WHERE sma.session_id = r.session_id AND sma.mentor_user_id = ? AND sma.is_active = TRUE
                     )
                    """);
            baseParams.add(mentorScopeUserId);
        }
        if (filters.opportunityId() != null) {
            if (filters.opportunityId() <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid opportunity filter.");
            baseWhere.append(" AND r.opportunity_id = ?");
            baseParams.add(filters.opportunityId());
        }
        if (!exposureType.isEmpty()) {
            baseWhere.append(" AND opp.exposure_type = ?");
            baseParams.add(exposureType);
        }

        // Authoritative aggregate summary computed across visible (PUBLISHED/REPORTED) records matching the base scope
        ReviewRatingSummary summary = computeSummary(baseWhere.toString(), baseParams);

        StringBuilder listWhere = new StringBuilder(baseWhere);
        List<Object> listParams = new ArrayList<>(baseParams);
        if (excludeHiddenAndRemoved) {
            listWhere.append(" AND r.moderation_status IN ('PUBLISHED', 'REPORTED')");
        } else if (!includeModerationReason && !ownerView) {
            listWhere.append(" AND r.moderation_status <> 'REMOVED'");
        }
        if (ratingFilter != null) {
            listWhere.append(" AND r.rating = ?");
            listParams.add(ratingFilter);
        }
        if (!modStatusFilter.isEmpty()) {
            if (excludeHiddenAndRemoved && ("HIDDEN".equals(modStatusFilter) || "REMOVED".equals(modStatusFilter))) {
                return new ReviewOverviewResponse(new ReviewPage<>(List.of(), page, size, 0, 0), summary);
            }
            listWhere.append(" AND r.moderation_status = ?");
            listParams.add(modStatusFilter);
        }
        if (!search.isEmpty()) {
            String like = "%" + search + "%";
            listWhere.append("""
                     AND (LOWER(opp.title) LIKE ? OR LOWER(ind.name) LIKE ? OR LOWER(r.comment) LIKE ?
                          OR LOWER(col.name) LIKE ?)
                    """);
            listParams.addAll(List.of(like, like, like, like));
        }

        long total = jdbc.sql("SELECT COUNT(*) " + REVIEW_FROM + listWhere)
                .params(listParams.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(listParams);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<ReviewRecord> items = jdbc.sql(REVIEW_SELECT + REVIEW_FROM + listWhere
                        + " ORDER BY r.created_at DESC, r.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray())
                .query((rs, n) -> mapReviewRow(rs, ownerView, includeModerationReason)).list();
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / size);
        return new ReviewOverviewResponse(new ReviewPage<>(items, page, size, total, totalPages), summary);
    }

    private ReviewRecord querySingleReview(String where, List<Object> params, boolean ownerView, boolean includeModerationReason) {
        return jdbc.sql(REVIEW_SELECT + REVIEW_FROM + where)
                .params(params.toArray())
                .query((rs, n) -> mapReviewRow(rs, ownerView, includeModerationReason))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Review not found."));
    }

    private ReviewRatingSummary computeSummary(String whereSql, List<Object> params) {
        SummaryStats stats = jdbc.sql("""
                SELECT COUNT(*) AS total_cnt,
                       AVG(r.rating) AS avg_rating,
                       COALESCE(SUM(CASE WHEN r.rating = 5 THEN 1 ELSE 0 END), 0) AS r5,
                       COALESCE(SUM(CASE WHEN r.rating = 4 THEN 1 ELSE 0 END), 0) AS r4,
                       COALESCE(SUM(CASE WHEN r.rating = 3 THEN 1 ELSE 0 END), 0) AS r3,
                       COALESCE(SUM(CASE WHEN r.rating = 2 THEN 1 ELSE 0 END), 0) AS r2,
                       COALESCE(SUM(CASE WHEN r.rating = 1 THEN 1 ELSE 0 END), 0) AS r1
                """ + REVIEW_FROM + whereSql + " AND r.moderation_status IN ('PUBLISHED', 'REPORTED')")
                .params(params.toArray())
                .query((rs, n) -> new SummaryStats(
                        rs.getLong("total_cnt"),
                        rs.getBigDecimal("avg_rating"),
                        rs.getLong("r5"), rs.getLong("r4"), rs.getLong("r3"),
                        rs.getLong("r2"), rs.getLong("r1")))
                .single();

        BigDecimal avg = (stats.totalCount() == 0 || stats.rawAvg() == null)
                ? null
                : stats.rawAvg().setScale(2, RoundingMode.HALF_UP);
        Map<Integer, Long> distribution = new LinkedHashMap<>();
        distribution.put(5, stats.r5());
        distribution.put(4, stats.r4());
        distribution.put(3, stats.r3());
        distribution.put(2, stats.r2());
        distribution.put(1, stats.r1());
        return new ReviewRatingSummary(avg, stats.totalCount(), true, distribution);
    }

    private static ReviewRecord mapReviewRow(ResultSet r, boolean ownerView, boolean includeModerationReason)
            throws SQLException {
        ReviewModerationStatus status = ReviewModerationStatus.valueOf(r.getString("moderation_status"));
        String rawName = r.getString("student_name");
        String displayLabel = ownerView ? rawName : CredentialEligibilityService.maskRecipientName(rawName);
        boolean editable = ownerView && (status == ReviewModerationStatus.PUBLISHED || status == ReviewModerationStatus.REPORTED);
        String reason = includeModerationReason ? r.getString("moderation_reason") : null;
        return new ReviewRecord(
                r.getLong("id"), r.getLong("booking_id"), r.getLong("booking_participant_id"),
                r.getLong("opportunity_id"), r.getString("opportunity_title"),
                ExposureType.valueOf(r.getString("exposure_type")),
                r.getLong("industry_id"), r.getString("industry_name"),
                r.getLong("college_id"), r.getString("college_name"), r.getString("department_name"),
                displayLabel, r.getInt("rating"), r.getString("comment"),
                r.getString("created_at"), r.getString("updated_at"),
                r.getString("industry_response"), r.getString("industry_responded_at"),
                status, reason, r.getInt("report_count"), editable);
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
                       CASE WHEN d.is_active = TRUE THEN fc.department_id ELSE NULL END AS department_id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN college_faculty_coordinators fc
                    ON fc.user_id = u.id AND fc.college_id = o.id AND fc.is_active = TRUE
                LEFT JOIN college_departments d ON d.id = fc.department_id AND d.college_id = o.id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND (r.code = 'COLLEGE_ADMIN' OR (r.code = 'FACULTY_COORDINATOR' AND d.is_active = TRUE))
                """).param(actorId).query((r, n) -> new CollegeRoleRow(
                r.getLong("college_id"), r.getString("code"), r.getObject("department_id", Long.class))).list();
        if (rows.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        var admin = rows.stream().filter(r -> "COLLEGE_ADMIN".equals(r.code())).findFirst().orElse(null);
        if (admin != null) return new CollegeScope(admin.collegeId(), null);
        var coord = rows.stream().filter(r -> "FACULTY_COORDINATOR".equals(r.code())).findFirst()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
        if (coord.departmentId() == null) throw new ResponseStatusException(FORBIDDEN);
        return new CollegeScope(coord.collegeId(), coord.departmentId());
    }

    private IndustryScope requireIndustryScope(long actorId) {
        List<IndustryRoleRow> rows = jdbc.sql("""
                SELECT a.organization_id AS industry_id, r.code
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'INDUSTRY'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff ist ON ist.industry_id = o.id AND ist.user_id = u.id
                    AND ist.role_code = r.code AND ist.is_active = TRUE
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                  AND (r.code = 'INDUSTRY_ADMIN'
                       OR (r.code IN ('INDUSTRY_SUPERVISOR', 'INDUSTRY_MENTOR') AND ist.user_id IS NOT NULL))
                """).param(actorId).query((r, n) -> new IndustryRoleRow(
                r.getLong("industry_id"), r.getString("code"))).list();
        if (rows.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        boolean admin = rows.stream().anyMatch(r -> "INDUSTRY_ADMIN".equals(r.code()));
        boolean sup = rows.stream().anyMatch(r -> "INDUSTRY_SUPERVISOR".equals(r.code()));
        boolean mentor = rows.stream().anyMatch(r -> "INDUSTRY_MENTOR".equals(r.code()));
        return new IndustryScope(rows.get(0).industryId(), admin, sup, mentor);
    }

    private void requireStudentOrCollegeDiscoveryActor(long actorId) {
        boolean allowed = jdbc.sql("""
                SELECT COUNT(*) FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code IN ('STUDENT', 'COLLEGE_ADMIN', 'FACULTY_COORDINATOR')
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                """).param(actorId).query(Long.class).single() > 0;
        if (!allowed) {
            throw new ResponseStatusException(FORBIDDEN, "Verified Student or College account required.");
        }
    }

    private static void validateRating(int rating) {
        if (rating < 1 || rating > 5) {
            throw new ResponseStatusException(BAD_REQUEST, "Rating must be an integer between 1 and 5.");
        }
    }

    private static String validateComment(String raw) {
        return validateText(raw, 10, MAX_REVIEW_COMMENT_LENGTH, "Review feedback");
    }

    private static String validateText(String raw, int min, int max, String label) {
        String cleaned = raw == null ? null : raw.replace("\0", "").strip();
        if (cleaned == null || cleaned.length() < min || cleaned.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST, label + " must be between " + min + " and " + max + " characters.");
        }
        return cleaned;
    }

    private static Integer parseOptionalRating(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            int val = Integer.parseInt(raw.strip());
            validateRating(val);
            return val;
        } catch (NumberFormatException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Rating filter must be an integer between 1 and 5.");
        }
    }

    private static <E extends Enum<E>> String parseEnumFilter(String raw, Class<E> enumType, String label) {
        if (raw == null || raw.isBlank()) return "";
        try {
            return Enum.valueOf(enumType, raw.strip().toUpperCase(Locale.ROOT)).name();
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported " + label + " filter.");
        }
    }

    private static String normalizedSearch(String raw) {
        return raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
    }

    private static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must not be negative.");
        return page;
    }

    private static int clampSize(int size, int defaultSize) {
        return size <= 0 ? defaultSize : Math.min(size, 100);
    }

    private static final String REVIEW_SELECT = """
            SELECT r.id, r.booking_id, r.booking_participant_id, r.opportunity_id, opp.title AS opportunity_title,
                   opp.exposure_type, r.industry_id, ind.name AS industry_name,
                   r.college_id, col.name AS college_name, d.name AS department_name,
                   reg.display_name AS student_name, r.rating, r.comment,
                   DATE_FORMAT(r.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                   DATE_FORMAT(r.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at,
                   r.industry_response,
                   DATE_FORMAT(r.industry_responded_at, '%Y-%m-%dT%H:%i:%sZ') AS industry_responded_at,
                   r.moderation_status, r.moderation_reason, r.report_count
            """;

    private static final String REVIEW_FROM = """
            FROM reviews r
            JOIN industry_opportunities opp ON opp.id = r.opportunity_id
            JOIN organizations ind ON ind.id = r.industry_id
            JOIN organizations col ON col.id = r.college_id
            JOIN account_registrations reg ON reg.organization_id = r.college_id AND reg.user_id = r.student_user_id
            LEFT JOIN college_student_profiles sp ON sp.student_user_id = r.student_user_id AND sp.college_id = r.college_id
            LEFT JOIN college_departments d ON d.id = COALESCE(sp.department_id, r.department_id) AND d.college_id = r.college_id
            """;

    private record ReviewStatusRow(long id, ReviewModerationStatus status) {}
    private record LockedAdminReview(long id, long studentUserId, ReviewModerationStatus status) {}
    private record BookingLockRow(
            long id, long opportunityId, long sessionId, long industryId, long collegeId, Long departmentId,
            PricingType pricingType, BookingStatus bookingStatus, PaymentStatus paymentStatus) {}
    private record LockedParticipant(
            long participantId, long bookingId, long opportunityId, long sessionId,
            long industryId, long collegeId, Long departmentId) {}
    private record SummaryStats(long totalCount, BigDecimal rawAvg, long r5, long r4, long r3, long r2, long r1) {}
    private record CollegeRoleRow(long collegeId, String code, Long departmentId) {}
    private record CollegeScope(long collegeId, Long departmentId) {}
    private record IndustryRoleRow(long industryId, String code) {}
    private record IndustryScope(long industryId, boolean isAdmin, boolean isSupervisor, boolean isMentor) {}
}

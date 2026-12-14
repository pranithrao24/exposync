package com.exposync.customrequest;

import com.exposync.customrequest.CustomRequestModels.*;
import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.opportunity.OpportunityModels.DeliveryMode;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.opportunity.OpportunityModels.OpportunityStatus;
import com.exposync.opportunity.OpportunityModels.PricingType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class CustomRequestService implements CustomRequestOperations {
    private static final BigDecimal ZERO_PRICE = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
    private static final BigDecimal MAX_PRICE = new BigDecimal("99999999.99");

    private static final String REQUEST_SELECT = """
            SELECT cr.id, cr.college_id, col.name AS college_name,
                   cr.industry_id, ind.name AS industry_name,
                   COALESCE(creg.display_name, cu.email_normalized) AS requested_by_name,
                   cr.title, cr.exposure_type, cr.description,
                   cr.department_id, cr.department_name, cr.participant_count,
                   DATE_FORMAT(cr.preferred_start_date, '%Y-%m-%d') AS preferred_start_date,
                   DATE_FORMAT(cr.preferred_end_date, '%Y-%m-%d') AS preferred_end_date,
                   cr.learning_objectives, cr.special_requirements, cr.additional_notes,
                   cr.status, cr.reviewer_remarks,
                   COALESCE(rreg.display_name, ru.email_normalized) AS reviewed_by_name,
                   DATE_FORMAT(cr.reviewed_at, '%Y-%m-%dT%H:%i:%sZ') AS reviewed_at,
                   DATE_FORMAT(cr.proposed_start_at, '%Y-%m-%dT%H:%i:%sZ') AS proposed_start_at,
                   DATE_FORMAT(cr.proposed_end_at, '%Y-%m-%dT%H:%i:%sZ') AS proposed_end_at,
                   cr.proposed_delivery_mode, cr.proposed_location, cr.proposed_capacity,
                   cr.proposed_pricing_type, cr.proposed_price, cr.proposed_currency,
                   cr.schedule_proposal_notes,
                   cr.college_schedule_response, cr.college_schedule_remarks,
                   DATE_FORMAT(cr.college_schedule_responded_at, '%Y-%m-%dT%H:%i:%sZ') AS college_schedule_responded_at,
                   cr.resulting_opportunity_id, cr.resulting_session_id,
                   DATE_FORMAT(cr.scheduled_at, '%Y-%m-%dT%H:%i:%sZ') AS scheduled_at,
                   DATE_FORMAT(cr.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                   DATE_FORMAT(cr.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
            FROM custom_exposure_requests cr
            JOIN organizations col ON col.id = cr.college_id
            JOIN organizations ind ON ind.id = cr.industry_id
            JOIN users cu ON cu.id = cr.created_by_user_id
            LEFT JOIN account_registrations creg ON creg.organization_id = cr.college_id AND creg.user_id = cr.created_by_user_id
            LEFT JOIN users ru ON ru.id = cr.reviewed_by_user_id
            LEFT JOIN account_registrations rreg ON rreg.organization_id = cr.industry_id AND rreg.user_id = cr.reviewed_by_user_id
            """;

    private static final Set<CustomRequestStatus> CANCELLABLE_STATUSES = Set.of(
            CustomRequestStatus.DRAFT,
            CustomRequestStatus.SUBMITTED,
            CustomRequestStatus.UNDER_REVIEW,
            CustomRequestStatus.APPROVED);

    private final JdbcClient jdbc;
    private final NotificationEventSink notifications;

    public CustomRequestService(JdbcClient jdbc) {
        this(jdbc, NotificationEventSink.NOOP);
    }

    @Autowired
    public CustomRequestService(JdbcClient jdbc, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    @Override
    public List<IndustryOption> listVerifiedIndustries(long actorId) {
        requireCollegeScope(actorId);
        return jdbc.sql("""
                SELECT id, name
                FROM organizations
                WHERE kind = 'INDUSTRY' AND verified_at IS NOT NULL AND suspended_at IS NULL
                ORDER BY name ASC, id ASC
                """).query(IndustryOption.class).list();
    }

    @Override
    public CustomRequestPage listCollegeRequests(long actorId, CustomRequestFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        StringBuilder base = new StringBuilder("cr.college_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(scope.collegeId());
        if (scope.departmentId() != null) {
            base.append(" AND cr.department_id = ?");
            params.add(scope.departmentId());
        }
        return queryRequests(base.toString(), params, filters);
    }

    @Override
    public CustomExposureRequest getCollegeRequest(long actorId, long requestId) {
        CollegeScope scope = requireCollegeScope(actorId);
        String deptPredicate = scope.departmentId() == null ? "" : " AND cr.department_id = ?";
        List<Object> params = new ArrayList<>(List.of(requestId, scope.collegeId()));
        if (scope.departmentId() != null) params.add(scope.departmentId());

        RequestRow row = jdbc.sql(REQUEST_SELECT + " WHERE cr.id = ? AND cr.college_id = ?" + deptPredicate)
                .params(params.toArray()).query(CustomRequestService::requestRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Custom exposure request not found in this college."));
        return hydrateRequest(row);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CustomExposureRequest createCollegeRequest(long actorId, CustomRequestSave save) {
        CollegeScope scope = requireCollegeScope(actorId);
        ValidatedCustomRequest valid = validateCustomRequest(scope, save);
        boolean submit = save.submitImmediately() == null || Boolean.TRUE.equals(save.submitImmediately());
        CustomRequestStatus initial = submit ? CustomRequestStatus.SUBMITTED : CustomRequestStatus.DRAFT;

        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO custom_exposure_requests (
                    college_id, department_id, department_name, industry_id, created_by_user_id,
                    title, exposure_type, description, learning_objectives, participant_count,
                    preferred_start_date, preferred_end_date, special_requirements, additional_notes, status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(
                scope.collegeId(), valid.departmentId(), valid.departmentName(), valid.industryId(), actorId,
                valid.title(), valid.exposureType().name(), valid.description(), valid.learningObjectives(),
                valid.participantCount(), Date.valueOf(valid.startDate()), Date.valueOf(valid.endDate()),
                valid.specialRequirements(), valid.additionalNotes(), initial.name()).update(keys);

        long requestId = requireGeneratedId(keys);
        recordHistory(
                requestId, actorId, null, initial,
                submit ? "SUBMITTED" : "DRAFT_CREATED",
                submit ? "College submitted custom exposure request." : "College saved custom exposure draft.");
        auditCollege(scope.collegeId(), actorId, "CUSTOM_REQUEST_" + initial.name(), "CUSTOM_REQUEST", requestId,
                valid.title());

        if (submit) {
            notifyIndustryAdmins(
                    valid.industryId(),
                    "cust-submit-" + requestId,
                    "New custom exposure request",
                    valid.title() + " requested by " + valid.departmentName() + ".",
                    "/industry/requests",
                    "Review Request");
        }
        return getCollegeRequest(actorId, requestId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CustomExposureRequest updateCollegeRequest(long actorId, long requestId, CustomRequestSave save) {
        CollegeScope scope = requireCollegeScope(actorId);
        RequestLock lock = lockCollegeScopedRequest(scope, requestId);
        if (lock.status() != CustomRequestStatus.DRAFT) {
            throw new ResponseStatusException(CONFLICT, "Only DRAFT custom exposure requests can be edited.");
        }
        ValidatedCustomRequest valid = validateCustomRequest(scope, save);
        jdbc.sql("""
                UPDATE custom_exposure_requests
                SET industry_id = ?, department_id = ?, department_name = ?,
                    title = ?, exposure_type = ?, description = ?, learning_objectives = ?,
                    participant_count = ?, preferred_start_date = ?, preferred_end_date = ?,
                    special_requirements = ?, additional_notes = ?
                WHERE id = ?
                """).params(
                valid.industryId(), valid.departmentId(), valid.departmentName(),
                valid.title(), valid.exposureType().name(), valid.description(), valid.learningObjectives(),
                valid.participantCount(), Date.valueOf(valid.startDate()), Date.valueOf(valid.endDate()),
                valid.specialRequirements(), valid.additionalNotes(), requestId).update();

        recordHistory(requestId, actorId, lock.status(), CustomRequestStatus.DRAFT,
                "DRAFT_UPDATED", "Updated custom exposure request draft.");
        auditCollege(scope.collegeId(), actorId, "CUSTOM_REQUEST_UPDATED", "CUSTOM_REQUEST", requestId, valid.title());
        return getCollegeRequest(actorId, requestId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CustomExposureRequest submitCollegeRequest(long actorId, long requestId) {
        CollegeScope scope = requireCollegeScope(actorId);
        RequestLock lock = lockCollegeScopedRequest(scope, requestId);
        if (lock.status() != CustomRequestStatus.DRAFT) {
            throw new ResponseStatusException(CONFLICT, "Only DRAFT custom exposure requests can be submitted.");
        }
        requireVerifiedIndustry(lock.industryId());
        jdbc.sql("UPDATE custom_exposure_requests SET status = 'SUBMITTED' WHERE id = ?")
                .param(requestId).update();
        recordHistory(requestId, actorId, CustomRequestStatus.DRAFT, CustomRequestStatus.SUBMITTED,
                "SUBMITTED", "Submitted custom exposure request to industry.");
        auditCollege(scope.collegeId(), actorId, "CUSTOM_REQUEST_SUBMITTED", "CUSTOM_REQUEST", requestId, lock.title());

        notifyIndustryAdmins(
                lock.industryId(),
                "cust-submit-" + requestId,
                "New custom exposure request",
                lock.title() + " submitted for industry review.",
                "/industry/requests",
                "Review Request");
        return getCollegeRequest(actorId, requestId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CustomExposureRequest respondToScheduleProposal(
            long actorId, long requestId, CollegeScheduleResponseAction decision, String rawRemarks) {
        CollegeScope scope = requireCollegeScope(actorId);
        if (decision == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Schedule response decision is required.");
        }
        RequestLock lock = lockCollegeScopedRequest(scope, requestId);
        if (lock.status() != CustomRequestStatus.UNDER_REVIEW && lock.status() != CustomRequestStatus.APPROVED) {
            throw new ResponseStatusException(CONFLICT, "Request is not awaiting schedule agreement.");
        }
        if (lock.scheduleProposedAt() == null || !"PENDING".equals(lock.collegeScheduleResponse())) {
            throw new ResponseStatusException(CONFLICT, "No pending schedule proposal exists on this request.");
        }

        String remarks = clean(rawRemarks, 500);
        if (decision == CollegeScheduleResponseAction.DECLINE && (remarks == null || remarks.length() < 3)) {
            throw new ResponseStatusException(BAD_REQUEST, "Provide remarks when declining a proposed schedule.");
        }

        String responseValue = decision == CollegeScheduleResponseAction.ACCEPT ? "ACCEPTED" : "DECLINED";
        jdbc.sql("""
                UPDATE custom_exposure_requests
                SET college_schedule_response = ?, college_schedule_remarks = ?,
                    college_schedule_responded_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """).params(responseValue, remarks, requestId).update();

        String eventType = decision == CollegeScheduleResponseAction.ACCEPT ? "SCHEDULE_ACCEPTED" : "SCHEDULE_DECLINED";
        recordHistory(requestId, actorId, lock.status(), lock.status(), eventType,
                remarks != null ? remarks : "College " + responseValue.toLowerCase(Locale.ROOT) + " proposed schedule.");
        auditCollege(scope.collegeId(), actorId, "CUSTOM_REQUEST_" + eventType, "CUSTOM_REQUEST", requestId, responseValue);

        notifyIndustryAdmins(
                lock.industryId(),
                "cust-sched-resp-" + requestId + "-" + eventType + "-" + lock.scheduleProposedAt().getTime(),
                decision == CollegeScheduleResponseAction.ACCEPT
                        ? "College accepted proposed schedule"
                        : "College requested schedule adjustment",
                lock.title() + (remarks != null ? ": " + truncate(remarks, 200) : ""),
                "/industry/requests",
                "View Request");
        return getCollegeRequest(actorId, requestId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CustomExposureRequest cancelCollegeRequest(long actorId, long requestId, String rawReason, boolean withdraw) {
        CollegeScope scope = requireCollegeScope(actorId);
        RequestLock lock = lockCollegeScopedRequest(scope, requestId);
        if (!CANCELLABLE_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT,
                    "Requests in " + lock.status().name() + " state cannot be cancelled or withdrawn.");
        }
        CustomRequestStatus nextStatus = withdraw ? CustomRequestStatus.WITHDRAWN : CustomRequestStatus.CANCELLED;
        String remarks = clean(rawReason, 500) != null
                ? clean(rawReason, 500)
                : (withdraw ? "Withdrawn by college." : "Cancelled by college.");

        jdbc.sql("UPDATE custom_exposure_requests SET status = ? WHERE id = ?")
                .params(nextStatus.name(), requestId).update();
        recordHistory(requestId, actorId, lock.status(), nextStatus,
                nextStatus.name(), remarks);
        auditCollege(scope.collegeId(), actorId, "CUSTOM_REQUEST_" + nextStatus.name(), "CUSTOM_REQUEST", requestId, remarks);

        if (lock.status() != CustomRequestStatus.DRAFT) {
            notifyIndustryAdmins(
                    lock.industryId(),
                    "cust-cancel-" + requestId + "-" + nextStatus.name(),
                    "Custom exposure request " + nextStatus.name().toLowerCase(Locale.ROOT),
                    lock.title() + ": " + truncate(remarks, 200),
                    "/industry/requests",
                    "View Requests");
        }
        return getCollegeRequest(actorId, requestId);
    }

    @Override
    public CustomRequestPage listIndustryRequests(long actorId, CustomRequestFilters filters) {
        IndustryScope scope = requireIndustryScope(actorId, false);
        return queryRequests("cr.industry_id = ? AND cr.status <> 'DRAFT'", List.of(scope.industryId()), filters);
    }

    @Override
    public CustomExposureRequest getIndustryRequest(long actorId, long requestId) {
        IndustryScope scope = requireIndustryScope(actorId, false);
        RequestRow row = jdbc.sql(REQUEST_SELECT + " WHERE cr.id = ? AND cr.industry_id = ? AND cr.status <> 'DRAFT'")
                .params(requestId, scope.industryId()).query(CustomRequestService::requestRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Custom exposure request not found in this industry."));
        return hydrateRequest(row);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CustomExposureRequest decideIndustryRequest(
            long actorId, long requestId, CustomRequestDecisionAction action, String rawRemarks) {
        IndustryScope scope = requireIndustryScope(actorId, true);
        if (action == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Decision action is required.");
        }
        RequestLock lock = lockIndustryScopedRequest(scope.industryId(), requestId);
        String remarks = clean(rawRemarks, 500);

        CustomRequestStatus nextStatus = switch (action) {
            case UNDER_REVIEW -> {
                if (lock.status() != CustomRequestStatus.SUBMITTED) {
                    throw new ResponseStatusException(CONFLICT, "Only SUBMITTED requests can be marked UNDER_REVIEW.");
                }
                yield CustomRequestStatus.UNDER_REVIEW;
            }
            case APPROVE -> {
                if (lock.status() != CustomRequestStatus.SUBMITTED && lock.status() != CustomRequestStatus.UNDER_REVIEW) {
                    throw new ResponseStatusException(CONFLICT, "Only SUBMITTED or UNDER_REVIEW requests can be approved.");
                }
                yield CustomRequestStatus.APPROVED;
            }
            case REJECT -> {
                if (lock.status() != CustomRequestStatus.SUBMITTED && lock.status() != CustomRequestStatus.UNDER_REVIEW) {
                    throw new ResponseStatusException(CONFLICT, "Only SUBMITTED or UNDER_REVIEW requests can be rejected.");
                }
                if (remarks == null || remarks.length() < 3) {
                    throw new ResponseStatusException(BAD_REQUEST, "Rejection reason of at least 3 characters is required.");
                }
                yield CustomRequestStatus.REJECTED;
            }
        };

        jdbc.sql("""
                UPDATE custom_exposure_requests
                SET status = ?, reviewed_by_user_id = ?, reviewer_remarks = ?, reviewed_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """).params(nextStatus.name(), actorId, remarks, requestId).update();

        String eventType = switch (nextStatus) {
            case UNDER_REVIEW -> "MARKED_UNDER_REVIEW";
            case APPROVED -> "APPROVED";
            case REJECTED -> "REJECTED";
            default -> nextStatus.name();
        };
        recordHistory(requestId, actorId, lock.status(), nextStatus, eventType,
                remarks != null ? remarks : "Industry marked request " + nextStatus.name() + ".");
        auditIndustry(scope.industryId(), actorId, "CUSTOM_REQUEST_" + eventType, "CUSTOM_REQUEST", requestId, remarks);

        if (nextStatus == CustomRequestStatus.APPROVED || nextStatus == CustomRequestStatus.REJECTED) {
            notifications.emit(
                    lock.createdByUserId(),
                    "cust-decision-" + requestId + "-" + nextStatus.name(),
                    NotificationType.CUSTOM_REQUEST,
                    nextStatus == CustomRequestStatus.APPROVED
                            ? "Custom exposure request approved"
                            : "Custom exposure request rejected",
                    lock.title() + (remarks != null ? ": " + truncate(remarks, 200) : ""),
                    "/college/requests",
                    "View Request");
        }
        return getIndustryRequest(actorId, requestId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CustomExposureRequest proposeSchedule(long actorId, long requestId, ScheduleProposalSave proposal) {
        IndustryScope scope = requireIndustryScope(actorId, true);
        if (proposal == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Schedule proposal details are required.");
        }
        RequestLock lock = lockIndustryScopedRequest(scope.industryId(), requestId);
        if (lock.status() != CustomRequestStatus.UNDER_REVIEW && lock.status() != CustomRequestStatus.APPROVED) {
            throw new ResponseStatusException(CONFLICT,
                    "Schedule proposals require the request to be UNDER_REVIEW or APPROVED.");
        }

        ValidatedSchedule valid = validateScheduleTerms(
                proposal.startAt(),
                proposal.endAt(),
                proposal.deliveryMode(),
                proposal.location(),
                proposal.capacity(),
                lock.participantCount(),
                proposal.pricingType(),
                proposal.price(),
                proposal.currency());
        String notes = clean(proposal.notes(), 500);

        jdbc.sql("""
                UPDATE custom_exposure_requests
                SET proposed_start_at = ?, proposed_end_at = ?,
                    proposed_delivery_mode = ?, proposed_location = ?, proposed_capacity = ?,
                    proposed_pricing_type = ?, proposed_price = ?, proposed_currency = ?,
                    schedule_proposal_notes = ?, schedule_proposed_by_user_id = ?,
                    schedule_proposed_at = CURRENT_TIMESTAMP(6),
                    college_schedule_response = 'PENDING',
                    college_schedule_remarks = NULL,
                    college_schedule_responded_at = NULL
                WHERE id = ?
                """).params(
                valid.startAt(), valid.endAt(),
                valid.deliveryMode().name(), valid.location(), valid.capacity(),
                valid.pricingType().name(), valid.price(), valid.currency(),
                notes, actorId, requestId).update();

        recordHistory(requestId, actorId, lock.status(), lock.status(), "SCHEDULE_PROPOSED",
                notes != null ? notes : "Industry proposed schedule slot.");
        auditIndustry(scope.industryId(), actorId, "CUSTOM_REQUEST_SCHEDULE_PROPOSED",
                "CUSTOM_REQUEST", requestId, valid.deliveryMode().name());

        notifications.emit(
                lock.createdByUserId(),
                "cust-prop-" + requestId + "-" + valid.startAt().getTime(),
                NotificationType.CUSTOM_REQUEST,
                "Schedule proposed for custom exposure request",
                lock.title() + " has a proposed schedule awaiting college confirmation.",
                "/college/requests",
                "Review Schedule");
        return getIndustryRequest(actorId, requestId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CustomExposureRequest scheduleApprovedRequest(long actorId, long requestId, ScheduleConfirmSave schedule) {
        IndustryScope scope = requireIndustryScope(actorId, true);
        RequestLock lock = lockIndustryScopedRequest(scope.industryId(), requestId);
        if (lock.status() == CustomRequestStatus.SCHEDULED || lock.resultingSessionId() != null) {
            throw new ResponseStatusException(CONFLICT, "This custom exposure request has already been scheduled.");
        }
        if (lock.status() != CustomRequestStatus.APPROVED) {
            throw new ResponseStatusException(CONFLICT, "Only APPROVED custom exposure requests can be scheduled.");
        }

        ScheduleConfirmSave input = schedule == null
                ? new ScheduleConfirmSave(null, null, null, null, null, null, null, null, null, null, null, null, null)
                : schedule;
        if ("DECLINED".equals(lock.collegeScheduleResponse()) && input.startAt() == null && input.endAt() == null) {
            throw new ResponseStatusException(CONFLICT,
                    "Proposed schedule was declined by the college; provide updated schedule dates before confirming.");
        }

        String startStr = input.startAt() != null ? input.startAt() : lock.proposedStartAtIso();
        String endStr = input.endAt() != null ? input.endAt() : lock.proposedEndAtIso();
        DeliveryMode mode = input.deliveryMode() != null ? input.deliveryMode() : lock.proposedDeliveryMode();
        String location = input.location() != null ? input.location() : lock.proposedLocation();
        Integer cap = input.capacity() != null ? input.capacity() : lock.proposedCapacity();
        PricingType pricing = input.pricingType() != null ? input.pricingType() : lock.proposedPricingType();
        BigDecimal price = input.price() != null ? input.price() : lock.proposedPrice();
        String currency = input.currency() != null ? input.currency() : lock.proposedCurrency();

        ValidatedSchedule valid = validateScheduleTerms(
                startStr, endStr, mode, location, cap, lock.participantCount(), pricing, price, currency);

        long opportunityId = resolveOrCreateOpportunity(scope.industryId(), actorId, lock, input, valid);
        String sessionTitle = clean(input.sessionTitle(), 120) != null
                ? clean(input.sessionTitle(), 120)
                : truncate(lock.title() + " Session", 120);

        var sessionKeys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO exposure_sessions (
                    opportunity_id, industry_id, target_college_id, created_by, title, start_at, end_at,
                    capacity, booked_count, pricing_type, price, currency, state
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, 'OPEN')
                """).params(
                opportunityId, scope.industryId(), lock.collegeId(), actorId, sessionTitle,
                valid.startAt(), valid.endAt(), valid.capacity(),
                valid.pricingType().name(), valid.price(), valid.currency()).update(sessionKeys);
        long sessionId = requireGeneratedId(sessionKeys);
        auditIndustry(scope.industryId(), actorId, "EXPOSURE_SESSION_CREATED", "SESSION", sessionId, "OPEN");

        try {
            jdbc.sql("""
                    UPDATE custom_exposure_requests
                    SET status = 'SCHEDULED',
                        proposed_start_at = ?, proposed_end_at = ?,
                        proposed_delivery_mode = ?, proposed_location = ?, proposed_capacity = ?,
                        proposed_pricing_type = ?, proposed_price = ?, proposed_currency = ?,
                        resulting_opportunity_id = ?, resulting_session_id = ?,
                        scheduled_at = CURRENT_TIMESTAMP(6)
                    WHERE id = ?
                    """).params(
                    valid.startAt(), valid.endAt(),
                    valid.deliveryMode().name(), valid.location(), valid.capacity(),
                    valid.pricingType().name(), valid.price(), valid.currency(),
                    opportunityId, sessionId, requestId).update();
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT, "Duplicate session assignment for custom request.");
        }

        recordHistory(requestId, actorId, CustomRequestStatus.APPROVED, CustomRequestStatus.SCHEDULED,
                "SCHEDULED", "Scheduled session #" + sessionId + " on opportunity #" + opportunityId + ".");
        auditIndustry(scope.industryId(), actorId, "CUSTOM_REQUEST_SCHEDULED",
                "CUSTOM_REQUEST", requestId, "Opportunity #" + opportunityId + " / Session #" + sessionId);

        notifications.emit(
                lock.createdByUserId(),
                "cust-scheduled-" + requestId,
                NotificationType.CUSTOM_REQUEST,
                "Custom exposure session scheduled",
                lock.title() + " is scheduled and ready for college booking.",
                "/college/bookings",
                "Create Booking");
        return getIndustryRequest(actorId, requestId);
    }

    @Override
    public CustomRequestPage listAdminRequests(long actorId, CustomRequestFilters filters) {
        requireAdminScope(actorId);
        return queryRequests("1 = 1", List.of(), filters);
    }

    @Override
    public CustomExposureRequest getAdminRequest(long actorId, long requestId) {
        requireAdminScope(actorId);
        RequestRow row = jdbc.sql(REQUEST_SELECT + " WHERE cr.id = ?").param(requestId)
                .query(CustomRequestService::requestRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Custom exposure request not found."));
        return hydrateRequest(row);
    }

    private long resolveOrCreateOpportunity(
            long industryId, long actorId, RequestLock lock, ScheduleConfirmSave input, ValidatedSchedule valid) {
        if (input.opportunityId() != null) {
            ExistingOpp opp = jdbc.sql("""
                    SELECT id, exposure_type, status, target_college_id
                    FROM industry_opportunities
                    WHERE id = ? AND industry_id = ?
                    FOR UPDATE
                    """).params(input.opportunityId(), industryId)
                    .query((row, n) -> new ExistingOpp(
                            row.getLong("id"),
                            ExposureType.valueOf(row.getString("exposure_type")),
                            OpportunityStatus.valueOf(row.getString("status")),
                            row.getObject("target_college_id", Long.class)))
                    .optional()
                    .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Opportunity not found in this industry."));
            if (opp.status() == OpportunityStatus.ARCHIVED) {
                throw new ResponseStatusException(CONFLICT, "Cannot link a custom request to an archived opportunity.");
            }
            if (opp.exposureType() != lock.exposureType()) {
                throw new ResponseStatusException(BAD_REQUEST,
                        "Linked opportunity exposure type does not match this custom request.");
            }
            if (opp.targetCollegeId() != null && !opp.targetCollegeId().equals(lock.collegeId())) {
                throw new ResponseStatusException(CONFLICT,
                        "Linked private opportunity belongs to another college.");
            }
            if (opp.status() == OpportunityStatus.DRAFT || opp.status() == OpportunityStatus.PAUSED) {
                jdbc.sql("UPDATE industry_opportunities SET status = 'PUBLISHED' WHERE id = ?")
                        .param(opp.id()).update();
            }
            return opp.id();
        }

        String oppTitle = clean(input.opportunityTitle(), 160) != null
                ? clean(input.opportunityTitle(), 160)
                : lock.title();
        String oppDesc = lock.description() != null && lock.description().length() >= 20
                ? lock.description()
                : padMinDescription(lock.learningObjectives());
        String eligibility = clean(input.eligibilityCriteria(), 500) != null
                ? clean(input.eligibilityCriteria(), 500)
                : "Approved cohort students from requesting department (" + lock.departmentName() + ").";
        String safety = clean(input.safetyNotes(), 1000) != null
                ? clean(input.safetyNotes(), 1000)
                : clean(lock.specialRequirements(), 1000);

        var oppKeys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO industry_opportunities (
                    industry_id, target_college_id, created_by, title, exposure_type, description, delivery_mode,
                    location, pricing_type, base_price, currency, eligibility_criteria, safety_notes, status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'PUBLISHED')
                """).params(
                industryId, lock.collegeId(), actorId, oppTitle, lock.exposureType().name(), oppDesc,
                valid.deliveryMode().name(), valid.location(), valid.pricingType().name(),
                valid.price(), valid.currency(), eligibility, safety).update(oppKeys);
        long oppId = requireGeneratedId(oppKeys);
        auditIndustry(industryId, actorId, "INDUSTRY_OPPORTUNITY_CREATED", "OPPORTUNITY", oppId, "PUBLISHED");
        return oppId;
    }

    private CustomRequestPage queryRequests(
            String basePredicate, List<Object> baseParams, CustomRequestFilters filters) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.status(), CustomRequestStatus.class, "custom request status");
        Long industryId = parsePositiveLongFilter(filters.industryId(), "industryId");
        Long collegeId = parsePositiveLongFilter(filters.collegeId(), "collegeId");

        StringBuilder where = new StringBuilder(" WHERE ").append(basePredicate);
        List<Object> params = new ArrayList<>(baseParams);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append("""
                     AND (LOWER(cr.title) LIKE LOWER(?)
                          OR LOWER(cr.department_name) LIKE LOWER(?)
                          OR LOWER(col.name) LIKE LOWER(?)
                          OR LOWER(ind.name) LIKE LOWER(?))
                    """);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND cr.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND cr.status = ?");
            params.add(status);
        }
        if (industryId != null) {
            where.append(" AND cr.industry_id = ?");
            params.add(industryId);
        }
        if (collegeId != null) {
            where.append(" AND cr.college_id = ?");
            params.add(collegeId);
        }

        long total = jdbc.sql("""
                SELECT COUNT(*)
                FROM custom_exposure_requests cr
                JOIN organizations col ON col.id = cr.college_id
                JOIN organizations ind ON ind.id = cr.industry_id
                """ + where).params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);

        List<RequestRow> rows = jdbc.sql(
                REQUEST_SELECT + where + " ORDER BY cr.created_at DESC, cr.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(CustomRequestService::requestRow).list();
        List<CustomExposureRequest> items = rows.stream().map(this::hydrateRequest).toList();
        return new CustomRequestPage(items, total, page, size);
    }

    private CustomExposureRequest hydrateRequest(RequestRow row) {
        List<CustomRequestHistoryEntry> history = jdbc.sql("""
                SELECT h.id, h.actor_id,
                       COALESCE(reg.display_name, u.email_normalized) AS actor_name,
                       h.from_status, h.to_status, h.event_type, h.remarks,
                       DATE_FORMAT(h.occurred_at, '%Y-%m-%dT%H:%i:%sZ') AS occurred_at
                FROM custom_request_status_history h
                JOIN users u ON u.id = h.actor_id
                LEFT JOIN account_registrations reg ON reg.user_id = h.actor_id
                WHERE h.custom_request_id = ?
                ORDER BY h.id ASC
                """).param(row.id()).query(CustomRequestHistoryEntry.class).list();

        return new CustomExposureRequest(
                row.id(), row.collegeId(), row.collegeName(),
                row.industryId(), row.industryName(), row.requestedByName(),
                row.title(), row.exposureType(), row.description(),
                row.departmentId(), row.departmentName(), row.participantCount(),
                row.preferredStartDate(), row.preferredEndDate(),
                row.learningObjectives(), row.specialRequirements(), row.additionalNotes(),
                row.status(), row.reviewerRemarks(), row.reviewedByName(), row.reviewedAt(),
                row.proposedStartAt(), row.proposedEndAt(), row.proposedDeliveryMode(),
                row.proposedLocation(), row.proposedCapacity(), row.proposedPricingType(),
                row.proposedPrice(), row.proposedCurrency(), row.scheduleProposalNotes(),
                row.collegeScheduleResponse(), row.collegeScheduleRemarks(), row.collegeScheduleRespondedAt(),
                row.resultingOpportunityId(), row.resultingSessionId(), row.scheduledAt(),
                history, row.createdAt(), row.updatedAt());
    }

    private ValidatedCustomRequest validateCustomRequest(CollegeScope scope, CustomRequestSave save) {
        if (save == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Custom exposure request payload is required.");
        }
        if (save.industryId() == null || save.industryId() <= 0) {
            throw new ResponseStatusException(BAD_REQUEST, "Select a verified target industry.");
        }
        requireVerifiedIndustry(save.industryId());

        String title = requireText(save.title(), 3, 160, "request title");
        if (save.exposureType() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Exposure type is required.");
        }
        String description = clean(save.description(), 2000);
        String objectives = requireText(save.learningObjectives(), 10, 1500, "learning objectives");
        if (save.participantCount() == null || save.participantCount() < 1 || save.participantCount() > 500) {
            throw new ResponseStatusException(BAD_REQUEST, "Participant count must be between 1 and 500.");
        }
        LocalDate start = parseIsoDate(save.preferredStartDate(), "preferred start date");
        LocalDate end = parseIsoDate(save.preferredEndDate(), "preferred end date");
        if (end.isBefore(start)) {
            throw new ResponseStatusException(BAD_REQUEST, "Preferred end date must be on or after the start date.");
        }
        String specialReq = clean(save.specialRequirements(), 1000);
        String notes = clean(save.additionalNotes(), 1000);

        DepartmentInfo dept = resolveDepartment(scope, save.departmentId(), save.departmentName());
        return new ValidatedCustomRequest(
                save.industryId(), title, save.exposureType(), description,
                dept.departmentId(), dept.departmentName(), save.participantCount(),
                start, end, objectives, specialReq, notes);
    }

    private DepartmentInfo resolveDepartment(CollegeScope scope, Long requestedDeptId, String rawDeptName) {
        Long effectiveDeptId = requestedDeptId;
        if (scope.departmentId() != null) {
            if (requestedDeptId != null && !Objects.equals(requestedDeptId, scope.departmentId())) {
                throw new ResponseStatusException(FORBIDDEN,
                        "Faculty coordinator can only create or edit requests for their assigned department.");
            }
            effectiveDeptId = scope.departmentId();
        }
        if (effectiveDeptId != null) {
            String activeName = jdbc.sql("""
                    SELECT name FROM college_departments
                    WHERE id = ? AND college_id = ? AND is_active = TRUE
                    """).params(effectiveDeptId, scope.collegeId()).query(String.class).optional()
                    .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Active college department not found."));
            return new DepartmentInfo(effectiveDeptId, activeName);
        }
        String deptName = requireText(rawDeptName, 2, 120, "department name");
        return new DepartmentInfo(null, deptName);
    }

    private ValidatedSchedule validateScheduleTerms(
            String rawStartAt, String rawEndAt, DeliveryMode deliveryMode, String rawLocation,
            Integer rawCapacity, int minParticipants, PricingType pricingType, BigDecimal rawPrice, String rawCurrency) {
        Timestamp startAt = parseUtcTimestamp(rawStartAt, "schedule start time");
        Timestamp endAt = parseUtcTimestamp(rawEndAt, "schedule end time");
        if (!endAt.after(startAt)) {
            throw new ResponseStatusException(BAD_REQUEST, "Schedule end time must be after start time.");
        }
        if (!endAt.toInstant().isAfter(Instant.now())) {
            throw new ResponseStatusException(BAD_REQUEST, "Schedule end time must be in the future.");
        }
        if (deliveryMode == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Delivery mode is required.");
        }
        String location = clean(rawLocation, 255);
        if (deliveryMode != DeliveryMode.REMOTE && location == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Location is required for ON_SITE and HYBRID sessions.");
        }

        int capacity = rawCapacity != null ? rawCapacity : minParticipants;
        if (capacity < minParticipants || capacity > 5000) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Session capacity must be between " + minParticipants + " and 5000.");
        }

        PricingType resolvedPricing = pricingType == null ? PricingType.FREE : pricingType;
        BigDecimal resolvedPrice;
        if (resolvedPricing == PricingType.FREE) {
            if (rawPrice != null && rawPrice.compareTo(BigDecimal.ZERO) != 0) {
                throw new ResponseStatusException(BAD_REQUEST, "FREE exposure pricing requires 0.00 price.");
            }
            resolvedPrice = ZERO_PRICE;
        } else {
            if (rawPrice == null || rawPrice.compareTo(BigDecimal.ZERO) <= 0 || rawPrice.compareTo(MAX_PRICE) > 0) {
                throw new ResponseStatusException(BAD_REQUEST, "PAID exposure pricing requires a positive price.");
            }
            resolvedPrice = rawPrice.setScale(2, RoundingMode.HALF_UP);
        }

        String currency = rawCurrency == null || rawCurrency.isBlank()
                ? "INR"
                : rawCurrency.strip().toUpperCase(Locale.ROOT);
        if (!currency.matches("[A-Z]{3}")) {
            throw new ResponseStatusException(BAD_REQUEST, "Currency must be a 3-letter ISO code.");
        }

        return new ValidatedSchedule(startAt, endAt, deliveryMode, location, capacity, resolvedPricing, resolvedPrice, currency);
    }

    private void requireVerifiedIndustry(long industryId) {
        boolean verified = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM organizations
                    WHERE id = ? AND kind = 'INDUSTRY' AND verified_at IS NOT NULL AND suspended_at IS NULL
                )
                """).param(industryId).query(Boolean.class).single();
        if (!verified) {
            throw new ResponseStatusException(BAD_REQUEST, "Target organization must be a verified active industry.");
        }
    }

    private RequestLock lockCollegeScopedRequest(CollegeScope scope, long requestId) {
        String deptPredicate = scope.departmentId() == null ? "" : " AND department_id = ?";
        List<Object> params = new ArrayList<>(List.of(requestId, scope.collegeId()));
        if (scope.departmentId() != null) params.add(scope.departmentId());
        return jdbc.sql("""
                SELECT id, college_id, department_id, department_name, industry_id, created_by_user_id,
                       title, exposure_type, description, learning_objectives, participant_count,
                       special_requirements, status,
                       DATE_FORMAT(proposed_start_at, '%Y-%m-%dT%H:%i:%sZ') AS proposed_start_at_iso,
                       DATE_FORMAT(proposed_end_at, '%Y-%m-%dT%H:%i:%sZ') AS proposed_end_at_iso,
                       proposed_delivery_mode, proposed_location, proposed_capacity,
                       proposed_pricing_type, proposed_price, proposed_currency,
                       schedule_proposed_at, college_schedule_response, resulting_session_id
                FROM custom_exposure_requests
                WHERE id = ? AND college_id = ?
                """ + deptPredicate + " FOR UPDATE").params(params.toArray())
                .query(CustomRequestService::requestLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Custom exposure request not found in this college."));
    }

    private RequestLock lockIndustryScopedRequest(long industryId, long requestId) {
        return jdbc.sql("""
                SELECT id, college_id, department_id, department_name, industry_id, created_by_user_id,
                       title, exposure_type, description, learning_objectives, participant_count,
                       special_requirements, status,
                       DATE_FORMAT(proposed_start_at, '%Y-%m-%dT%H:%i:%sZ') AS proposed_start_at_iso,
                       DATE_FORMAT(proposed_end_at, '%Y-%m-%dT%H:%i:%sZ') AS proposed_end_at_iso,
                       proposed_delivery_mode, proposed_location, proposed_capacity,
                       proposed_pricing_type, proposed_price, proposed_currency,
                       schedule_proposed_at, college_schedule_response, resulting_session_id
                FROM custom_exposure_requests
                WHERE id = ? AND industry_id = ? AND status <> 'DRAFT'
                FOR UPDATE
                """).params(requestId, industryId)
                .query(CustomRequestService::requestLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Custom exposure request not found in this industry."));
    }

    private void recordHistory(
            long requestId, long actorId, CustomRequestStatus from, CustomRequestStatus to,
            String eventType, String remarks) {
        jdbc.sql("""
                INSERT INTO custom_request_status_history (
                    custom_request_id, actor_id, from_status, to_status, event_type, remarks
                ) VALUES (?, ?, ?, ?, ?, ?)
                """).params(
                requestId, actorId, from == null ? null : from.name(), to.name(), eventType, clean(remarks, 500)).update();
    }

    private void notifyIndustryAdmins(
            long industryId, String eventKey, String title, String description, String targetPath, String targetLabel) {
        List<Long> recipients = jdbc.sql("""
                SELECT u.id
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.organization_id = ? AND a.verified_at IS NOT NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'INDUSTRY_ADMIN'
                WHERE u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                """).param(industryId).query(Long.class).list();
        notifications.emitToUsers(
                recipients, eventKey, NotificationType.CUSTOM_REQUEST, title, description, targetPath, targetLabel);
    }

    private void auditCollege(long collegeId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(collegeId, actorId, action, targetType, targetId, clean(details, 500)).update();
    }

    private void auditIndustry(long industryId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(industryId, actorId, action, targetType, targetId, clean(details, 500)).update();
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
                """).param(actorId).query((row, n) -> new CollegeRoleRow(
                row.getLong("college_id"),
                row.getString("code"),
                row.getObject("department_id", Long.class))).list();
        if (rows.isEmpty()) throw new ResponseStatusException(FORBIDDEN);
        long collegeId = rows.getFirst().collegeId();
        boolean collegeAdmin = rows.stream().anyMatch(r -> "COLLEGE_ADMIN".equals(r.code()));
        Long deptId = collegeAdmin ? null : rows.stream()
                .filter(r -> "FACULTY_COORDINATOR".equals(r.code()))
                .map(CollegeRoleRow::departmentId)
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
        boolean faculty = rows.stream().anyMatch(r -> "FACULTY_COORDINATOR".equals(r.code()));
        if (!collegeAdmin && (!faculty || deptId == null)) throw new ResponseStatusException(FORBIDDEN);
        return new CollegeScope(collegeId, deptId);
    }

    private IndustryScope requireIndustryScope(long actorId, boolean adminOnly) {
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
        if (adminOnly && !scope.industryAdmin()) {
            throw new ResponseStatusException(FORBIDDEN,
                    "Industry administrator authority is required for custom request decisions and scheduling.");
        }
        return scope;
    }

    private void requireAdminScope(long actorId) {
        boolean isAdmin = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM users u
                    JOIN user_roles ur ON ur.user_id = u.id
                    JOIN roles r ON r.id = ur.role_id AND r.code = 'PLATFORM_ADMIN'
                    WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                )
                """).param(actorId).query(Boolean.class).single();
        if (!isAdmin) throw new ResponseStatusException(FORBIDDEN);
    }

    private static RequestRow requestRow(ResultSet row, int n) throws SQLException {
        String dMode = row.getString("proposed_delivery_mode");
        String pType = row.getString("proposed_pricing_type");
        return new RequestRow(
                row.getLong("id"),
                row.getLong("college_id"),
                row.getString("college_name"),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getString("requested_by_name"),
                row.getString("title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getString("description"),
                row.getObject("department_id", Long.class),
                row.getString("department_name"),
                row.getInt("participant_count"),
                row.getString("preferred_start_date"),
                row.getString("preferred_end_date"),
                row.getString("learning_objectives"),
                row.getString("special_requirements"),
                row.getString("additional_notes"),
                CustomRequestStatus.valueOf(row.getString("status")),
                row.getString("reviewer_remarks"),
                row.getString("reviewed_by_name"),
                row.getString("reviewed_at"),
                row.getString("proposed_start_at"),
                row.getString("proposed_end_at"),
                dMode == null ? null : DeliveryMode.valueOf(dMode),
                row.getString("proposed_location"),
                row.getObject("proposed_capacity", Integer.class),
                pType == null ? null : PricingType.valueOf(pType),
                row.getBigDecimal("proposed_price"),
                row.getString("proposed_currency"),
                row.getString("schedule_proposal_notes"),
                row.getString("college_schedule_response"),
                row.getString("college_schedule_remarks"),
                row.getString("college_schedule_responded_at"),
                row.getObject("resulting_opportunity_id", Long.class),
                row.getObject("resulting_session_id", Long.class),
                row.getString("scheduled_at"),
                row.getString("created_at"),
                row.getString("updated_at"));
    }

    private static RequestLock requestLockRow(ResultSet row, int n) throws SQLException {
        String dMode = row.getString("proposed_delivery_mode");
        String pType = row.getString("proposed_pricing_type");
        return new RequestLock(
                row.getLong("id"),
                row.getLong("college_id"),
                row.getObject("department_id", Long.class),
                row.getString("department_name"),
                row.getLong("industry_id"),
                row.getLong("created_by_user_id"),
                row.getString("title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getString("description"),
                row.getString("learning_objectives"),
                row.getInt("participant_count"),
                row.getString("special_requirements"),
                CustomRequestStatus.valueOf(row.getString("status")),
                row.getString("proposed_start_at_iso"),
                row.getString("proposed_end_at_iso"),
                dMode == null ? null : DeliveryMode.valueOf(dMode),
                row.getString("proposed_location"),
                row.getObject("proposed_capacity", Integer.class),
                pType == null ? null : PricingType.valueOf(pType),
                row.getBigDecimal("proposed_price"),
                row.getString("proposed_currency"),
                row.getTimestamp("schedule_proposed_at"),
                row.getString("college_schedule_response"),
                row.getObject("resulting_session_id", Long.class));
    }

    private static Timestamp parseUtcTimestamp(String raw, String label) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "Enter a valid " + label + ".");
        }
        String text = raw.strip();
        try {
            if (text.endsWith("Z")) {
                return Timestamp.from(Instant.parse(text));
            }
            if (text.length() > 10 && (text.charAt(10) == 'T' || text.charAt(10) == ' ')) {
                if (text.matches(".*[+-]\\d{2}:\\d{2}$")) {
                    return Timestamp.from(OffsetDateTime.parse(text).toInstant());
                }
                return Timestamp.from(LocalDateTime.parse(text.replace(' ', 'T')).toInstant(ZoneOffset.UTC));
            }
            throw new ResponseStatusException(BAD_REQUEST, "Invalid ISO date-time for " + label + ".");
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid ISO date-time for " + label + ".");
        }
    }

    private static LocalDate parseIsoDate(String raw, String label) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "Select a valid " + label + ".");
        }
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException ex) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid ISO date for " + label + " (expected YYYY-MM-DD).");
        }
    }

    private static String padMinDescription(String objectives) {
        String text = objectives == null ? "" : objectives.strip();
        if (text.length() >= 20) {
            return truncate(text, 2000);
        }
        return truncate(text + " — Custom college exposure session.", 2000);
    }

    private static String requireText(String raw, int min, int max, String label) {
        if (raw == null || raw.isBlank()) {
            throw new ResponseStatusException(BAD_REQUEST, "Enter a valid " + label + ".");
        }
        String trimmed = raw.strip();
        if (trimmed.length() < min || trimmed.length() > max) {
            throw new ResponseStatusException(BAD_REQUEST,
                    label + " must be between " + min + " and " + max + " characters.");
        }
        return trimmed;
    }

    private static String clean(String raw, int max) {
        if (raw == null) return null;
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) return null;
        return trimmed.length() <= max ? trimmed : trimmed.substring(0, max);
    }

    private static String normalizedSearch(String raw) {
        return raw == null ? "" : raw.strip();
    }

    private static <E extends Enum<E>> String parseEnumFilter(String raw, Class<E> enumType, String label) {
        if (raw == null || raw.isBlank()) return "";
        String upper = raw.strip().toUpperCase(Locale.ROOT);
        try {
            return Enum.valueOf(enumType, upper).name();
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid " + label + " filter.");
        }
    }

    private static Long parsePositiveLongFilter(String raw, String label) {
        if (raw == null || raw.isBlank()) return null;
        try {
            long value = Long.parseLong(raw.strip());
            if (value <= 0) throw new ResponseStatusException(BAD_REQUEST, "Invalid " + label + " filter.");
            return value;
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid " + label + " filter.");
        }
    }

    private static int clampPage(int page) {
        if (page < 0) throw new ResponseStatusException(BAD_REQUEST, "Page index must be non-negative.");
        return page;
    }

    private static int clampSize(int size, int defaultSize) {
        if (size <= 0) return defaultSize;
        return Math.min(size, 50);
    }

    private static long requireGeneratedId(GeneratedKeyHolder keys) {
        Number key = keys.getKey();
        if (key == null) throw new IllegalStateException("Expected generated primary key.");
        return key.longValue();
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    private record CollegeRoleRow(long collegeId, String code, Long departmentId) {}

    private record CollegeScope(long collegeId, Long departmentId) {}

    private record IndustryScope(long industryId, boolean industryAdmin) {}

    private record DepartmentInfo(Long departmentId, String departmentName) {}

    private record ExistingOpp(long id, ExposureType exposureType, OpportunityStatus status, Long targetCollegeId) {}

    private record ValidatedCustomRequest(
            long industryId,
            String title,
            ExposureType exposureType,
            String description,
            Long departmentId,
            String departmentName,
            int participantCount,
            LocalDate startDate,
            LocalDate endDate,
            String learningObjectives,
            String specialRequirements,
            String additionalNotes) {}

    private record ValidatedSchedule(
            Timestamp startAt,
            Timestamp endAt,
            DeliveryMode deliveryMode,
            String location,
            int capacity,
            PricingType pricingType,
            BigDecimal price,
            String currency) {}

    private record RequestLock(
            long id,
            long collegeId,
            Long departmentId,
            String departmentName,
            long industryId,
            long createdByUserId,
            String title,
            ExposureType exposureType,
            String description,
            String learningObjectives,
            int participantCount,
            String specialRequirements,
            CustomRequestStatus status,
            String proposedStartAtIso,
            String proposedEndAtIso,
            DeliveryMode proposedDeliveryMode,
            String proposedLocation,
            Integer proposedCapacity,
            PricingType proposedPricingType,
            BigDecimal proposedPrice,
            String proposedCurrency,
            Timestamp scheduleProposedAt,
            String collegeScheduleResponse,
            Long resultingSessionId) {}

    private record RequestRow(
            long id,
            long collegeId,
            String collegeName,
            long industryId,
            String industryName,
            String requestedByName,
            String title,
            ExposureType exposureType,
            String description,
            Long departmentId,
            String departmentName,
            int participantCount,
            String preferredStartDate,
            String preferredEndDate,
            String learningObjectives,
            String specialRequirements,
            String additionalNotes,
            CustomRequestStatus status,
            String reviewerRemarks,
            String reviewedByName,
            String reviewedAt,
            String proposedStartAt,
            String proposedEndAt,
            DeliveryMode proposedDeliveryMode,
            String proposedLocation,
            Integer proposedCapacity,
            PricingType proposedPricingType,
            BigDecimal proposedPrice,
            String proposedCurrency,
            String scheduleProposalNotes,
            String collegeScheduleResponse,
            String collegeScheduleRemarks,
            String collegeScheduleRespondedAt,
            Long resultingOpportunityId,
            Long resultingSessionId,
            String scheduledAt,
            String createdAt,
            String updatedAt) {}
}

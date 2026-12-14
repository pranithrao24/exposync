package com.exposync.opportunity;

import com.exposync.opportunity.OpportunityModels.*;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class OpportunityService implements OpportunityOperations {
    private static final Set<String> AVAILABILITY_FILTERS = Set.of("AVAILABLE_ONLY", "UPCOMING", "ALL");
    private static final BigDecimal ZERO_PRICE = BigDecimal.ZERO.setScale(2, RoundingMode.UNNECESSARY);
    private static final BigDecimal MAX_PRICE = new BigDecimal("99999999.99");

    private static String opportunitySelectForCollege() {
        return """
                SELECT opp.id, opp.industry_id, o.name AS industry_name, opp.title,
                       opp.exposure_type, opp.description, opp.delivery_mode, opp.location,
                       opp.pricing_type, opp.base_price, opp.currency,
                       opp.eligibility_criteria, opp.safety_notes, opp.status,
                       (SELECT COUNT(*) FROM exposure_sessions es
                        WHERE es.opportunity_id = opp.id
                          AND es.state <> 'CANCELLED'
                          AND (es.target_college_id IS NULL OR es.target_college_id = ?)) AS session_count,
                       (SELECT COUNT(*) FROM exposure_sessions es
                        WHERE es.opportunity_id = opp.id
                          AND (es.target_college_id IS NULL OR es.target_college_id = ?)
                          AND es.state IN ('SCHEDULED', 'OPEN')
                          AND es.booked_count < es.capacity
                          AND es.end_at > UTC_TIMESTAMP(6)) AS available_sessions_count,
                       (SELECT DATE_FORMAT(MIN(es.start_at), '%Y-%m-%dT%H:%i:%sZ')
                        FROM exposure_sessions es
                        WHERE es.opportunity_id = opp.id
                          AND (es.target_college_id IS NULL OR es.target_college_id = ?)
                          AND es.state IN ('SCHEDULED', 'OPEN')
                          AND es.booked_count < es.capacity
                          AND es.end_at > UTC_TIMESTAMP(6)) AS next_session_start_at,
                       DATE_FORMAT(opp.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
                FROM industry_opportunities opp
                JOIN organizations o ON o.id = opp.industry_id
                """;
    }

    private static final String OPPORTUNITY_SELECT = """
            SELECT opp.id, opp.industry_id, o.name AS industry_name, opp.title,
                   opp.exposure_type, opp.description, opp.delivery_mode, opp.location,
                   opp.pricing_type, opp.base_price, opp.currency,
                   opp.eligibility_criteria, opp.safety_notes, opp.status,
                   (SELECT COUNT(*) FROM exposure_sessions es
                    WHERE es.opportunity_id = opp.id) AS session_count,
                   (SELECT COUNT(*) FROM exposure_sessions es
                    WHERE es.opportunity_id = opp.id
                      AND es.state IN ('SCHEDULED', 'OPEN')
                      AND es.booked_count < es.capacity
                      AND es.end_at > UTC_TIMESTAMP(6)) AS available_sessions_count,
                   (SELECT DATE_FORMAT(MIN(es.start_at), '%Y-%m-%dT%H:%i:%sZ')
                    FROM exposure_sessions es
                    WHERE es.opportunity_id = opp.id
                      AND es.state IN ('SCHEDULED', 'OPEN')
                      AND es.booked_count < es.capacity
                      AND es.end_at > UTC_TIMESTAMP(6)) AS next_session_start_at,
                   DATE_FORMAT(opp.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
            FROM industry_opportunities opp
            JOIN organizations o ON o.id = opp.industry_id
            """;

    private static final String SESSION_SELECT = """
            SELECT es.id, es.opportunity_id, es.title,
                   DATE_FORMAT(es.start_at, '%Y-%m-%dT%H:%i:%sZ') AS start_at,
                   DATE_FORMAT(es.end_at, '%Y-%m-%dT%H:%i:%sZ') AS end_at,
                   es.capacity, es.booked_count, es.pricing_type, es.price, es.currency, es.state
            FROM exposure_sessions es
            """;

    private final JdbcClient jdbc;

    public OpportunityService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public OpportunityPage listIndustryOpportunities(long actorId, IndustryFilters filters) {
        long industryId = requireIndustryScope(actorId, false);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 20);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.status(), OpportunityStatus.class, "status");
        String pricingType = parseEnumFilter(filters.pricingType(), PricingType.class, "pricing type");

        StringBuilder where = new StringBuilder(" WHERE opp.industry_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(industryId);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append(" AND (LOWER(opp.title) LIKE LOWER(?) OR LOWER(opp.description) LIKE LOWER(?) OR LOWER(COALESCE(opp.location, '')) LIKE LOWER(?))");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND opp.status = ?");
            params.add(status);
        }
        if (!pricingType.isEmpty()) {
            where.append(" AND opp.pricing_type = ?");
            params.add(pricingType);
        }

        long total = jdbc.sql("SELECT COUNT(*) FROM industry_opportunities opp JOIN organizations o ON o.id = opp.industry_id" + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<Opportunity> items = jdbc.sql(OPPORTUNITY_SELECT + where + " ORDER BY opp.updated_at DESC, opp.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(OpportunityService::opportunityRow).list();
        return new OpportunityPage(items, total, page, size);
    }

    @Override
    public Opportunity getIndustryOpportunity(long actorId, long opportunityId) {
        long industryId = requireIndustryScope(actorId, false);
        return findIndustryOpportunity(industryId, opportunityId);
    }

    @Override
    @Transactional
    public Opportunity createOpportunity(long actorId, OpportunitySave request) {
        long industryId = requireIndustryScope(actorId, true);
        lockVerifiedIndustry(industryId);
        ValidatedOpportunity valid = validateOpportunity(request, true);
        jdbc.sql("""
                INSERT INTO industry_opportunities
                    (industry_id, created_by, title, exposure_type, description, delivery_mode,
                     location, pricing_type, base_price, currency, eligibility_criteria, safety_notes, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """).params(
                industryId, actorId, valid.title(), valid.exposureType().name(), valid.description(),
                valid.deliveryMode().name(), valid.location(), valid.pricingType().name(),
                valid.basePrice(), valid.currency(), valid.eligibilityCriteria(), valid.safetyNotes(),
                valid.status().name()).update();
        long id = lastInsertedId();
        auditIndustry(industryId, actorId, "INDUSTRY_OPPORTUNITY_CREATED", "OPPORTUNITY", id, valid.status().name());
        return findIndustryOpportunity(industryId, id);
    }

    @Override
    @Transactional
    public Opportunity updateOpportunity(long actorId, long opportunityId, OpportunitySave request) {
        long industryId = requireIndustryScope(actorId, true);
        lockVerifiedIndustry(industryId);
        lockIndustryOpportunity(industryId, opportunityId);
        ValidatedOpportunity valid = validateOpportunity(request, false);
        jdbc.sql("""
                UPDATE industry_opportunities
                SET title = ?, exposure_type = ?, description = ?, delivery_mode = ?,
                    location = ?, pricing_type = ?, base_price = ?, currency = ?,
                    eligibility_criteria = ?, safety_notes = ?, status = ?
                WHERE id = ? AND industry_id = ?
                """).params(
                valid.title(), valid.exposureType().name(), valid.description(), valid.deliveryMode().name(),
                valid.location(), valid.pricingType().name(), valid.basePrice(), valid.currency(),
                valid.eligibilityCriteria(), valid.safetyNotes(), valid.status().name(),
                opportunityId, industryId).update();
        auditIndustry(industryId, actorId, "INDUSTRY_OPPORTUNITY_UPDATED", "OPPORTUNITY", opportunityId, valid.status().name());
        return findIndustryOpportunity(industryId, opportunityId);
    }

    @Override
    @Transactional
    public Opportunity updateOpportunityStatus(long actorId, long opportunityId, OpportunityStatus status) {
        if (status == null) throw new ResponseStatusException(BAD_REQUEST, "Publication status is required.");
        long industryId = requireIndustryScope(actorId, true);
        lockVerifiedIndustry(industryId);
        lockIndustryOpportunity(industryId, opportunityId);
        jdbc.sql("UPDATE industry_opportunities SET status = ? WHERE id = ? AND industry_id = ?")
                .params(status.name(), opportunityId, industryId).update();
        auditIndustry(industryId, actorId, "INDUSTRY_OPPORTUNITY_STATUS_CHANGED", "OPPORTUNITY", opportunityId, status.name());
        return findIndustryOpportunity(industryId, opportunityId);
    }

    @Override
    public List<OpportunitySession> listIndustrySessions(long actorId, Long opportunityId) {
        long industryId = requireIndustryScope(actorId, false);
        if (opportunityId != null) {
            findIndustryOpportunity(industryId, opportunityId);
            return jdbc.sql(SESSION_SELECT + " WHERE es.industry_id = ? AND es.opportunity_id = ? ORDER BY es.start_at ASC, es.id ASC")
                    .params(industryId, opportunityId).query(OpportunityService::sessionRow).list();
        }
        return jdbc.sql(SESSION_SELECT + " WHERE es.industry_id = ? ORDER BY es.start_at ASC, es.id ASC")
                .param(industryId).query(OpportunityService::sessionRow).list();
    }

    @Override
    @Transactional
    public OpportunitySession createSession(long actorId, long opportunityId, SessionSave request) {
        long industryId = requireIndustryScope(actorId, true);
        lockVerifiedIndustry(industryId);
        OpportunityStatus oppStatus = lockIndustryOpportunity(industryId, opportunityId);
        if (oppStatus == OpportunityStatus.ARCHIVED) {
            throw new ResponseStatusException(CONFLICT, "Cannot schedule sessions for an archived opportunity.");
        }
        ValidatedSession valid = validateSession(request, 0);
        jdbc.sql("""
                INSERT INTO exposure_sessions
                    (opportunity_id, industry_id, created_by, title, start_at, end_at,
                     capacity, booked_count, pricing_type, price, currency, state)
                VALUES (?, ?, ?, ?, ?, ?, ?, 0, ?, ?, ?, ?)
                """).params(
                opportunityId, industryId, actorId, valid.title(),
                valid.startAt(), valid.endAt(),
                valid.capacity(), valid.pricingType().name(), valid.price(), valid.currency(),
                valid.state().name()).update();
        long sessionId = lastInsertedId();
        auditIndustry(industryId, actorId, "EXPOSURE_SESSION_CREATED", "SESSION", sessionId, valid.state().name());
        return findIndustrySession(industryId, opportunityId, sessionId);
    }

    @Override
    @Transactional
    public OpportunitySession updateSession(long actorId, long opportunityId, long sessionId, SessionSave request) {
        long industryId = requireIndustryScope(actorId, true);
        lockVerifiedIndustry(industryId);
        lockIndustryOpportunity(industryId, opportunityId);
        int bookedCount = lockSessionBookedCount(industryId, opportunityId, sessionId);
        ValidatedSession valid = validateSession(request, bookedCount);
        jdbc.sql("""
                UPDATE exposure_sessions
                SET title = ?, start_at = ?, end_at = ?, capacity = ?,
                    pricing_type = ?, price = ?, currency = ?, state = ?
                WHERE id = ? AND opportunity_id = ? AND industry_id = ?
                """).params(
                valid.title(), valid.startAt(), valid.endAt(),
                valid.capacity(), valid.pricingType().name(), valid.price(), valid.currency(),
                valid.state().name(), sessionId, opportunityId, industryId).update();
        auditIndustry(industryId, actorId, "EXPOSURE_SESSION_UPDATED", "SESSION", sessionId, valid.state().name());
        return findIndustrySession(industryId, opportunityId, sessionId);
    }

    @Override
    @Transactional
    public OpportunitySession updateSessionStatus(long actorId, long opportunityId, long sessionId, SessionState state) {
        if (state == null) throw new ResponseStatusException(BAD_REQUEST, "Session state is required.");
        long industryId = requireIndustryScope(actorId, true);
        lockVerifiedIndustry(industryId);
        lockIndustryOpportunity(industryId, opportunityId);
        SessionCapacity existing = lockSessionCapacity(industryId, opportunityId, sessionId);
        if ((state == SessionState.SCHEDULED || state == SessionState.OPEN)
                && existing.bookedCount() >= existing.capacity()) {
            throw new ResponseStatusException(CONFLICT, "Session is already at full capacity.");
        }
        jdbc.sql("UPDATE exposure_sessions SET state = ? WHERE id = ? AND opportunity_id = ? AND industry_id = ?")
                .params(state.name(), sessionId, opportunityId, industryId).update();
        auditIndustry(industryId, actorId, "EXPOSURE_SESSION_STATUS_CHANGED", "SESSION", sessionId, state.name());
        return findIndustrySession(industryId, opportunityId, sessionId);
    }

    @Override
    public OpportunityPage listPublishedForStudent(long actorId, DiscoveryFilters filters) {
        long collegeId = requireStudentScope(actorId);
        return listPublished(collegeId, filters);
    }

    @Override
    public OpportunityDetails getPublishedForStudent(long actorId, long opportunityId) {
        long collegeId = requireStudentScope(actorId);
        return publishedDetails(collegeId, opportunityId);
    }

    @Override
    public OpportunityPage listPublishedForCollege(long actorId, DiscoveryFilters filters) {
        long collegeId = requireCollegeScope(actorId);
        return listPublished(collegeId, filters);
    }

    @Override
    public OpportunityDetails getPublishedForCollege(long actorId, long opportunityId) {
        long collegeId = requireCollegeScope(actorId);
        return publishedDetails(collegeId, opportunityId);
    }

    private OpportunityPage listPublished(long collegeId, DiscoveryFilters filters) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 12);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String location = normalizedSearch(filters.location());
        String deliveryMode = parseEnumFilter(filters.deliveryMode(), DeliveryMode.class, "delivery mode");
        String pricingType = parseEnumFilter(filters.pricingType(), PricingType.class, "pricing type");
        String availability = parseSetFilter(filters.availability(), AVAILABILITY_FILTERS, "availability");
        LocalDate startDate = parseDate(filters.startDate(), "start date");
        LocalDate endDate = parseDate(filters.endDate(), "end date");
        if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
            throw new ResponseStatusException(BAD_REQUEST, "End date must be on or after start date.");
        }

        StringBuilder where = new StringBuilder("""
                 WHERE opp.status = 'PUBLISHED'
                   AND (opp.target_college_id IS NULL OR opp.target_college_id = ?)
                   AND o.kind = 'INDUSTRY'
                   AND o.verified_at IS NOT NULL
                   AND o.suspended_at IS NULL
                """);
        List<Object> params = new ArrayList<>();
        params.add(collegeId);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append(" AND (LOWER(opp.title) LIKE LOWER(?) OR LOWER(opp.description) LIKE LOWER(?) OR LOWER(o.name) LIKE LOWER(?))");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND opp.exposure_type = ?");
            params.add(exposureType);
        }
        if (!location.isEmpty()) {
            where.append(" AND LOWER(COALESCE(opp.location, '')) LIKE LOWER(?)");
            params.add("%" + location + "%");
        }
        if (!deliveryMode.isEmpty()) {
            where.append(" AND opp.delivery_mode = ?");
            params.add(deliveryMode);
        }
        if (!pricingType.isEmpty()) {
            where.append(" AND opp.pricing_type = ?");
            params.add(pricingType);
        }
        if (startDate != null || endDate != null) {
            where.append(" AND EXISTS (SELECT 1 FROM exposure_sessions es WHERE es.opportunity_id = opp.id AND es.state <> 'CANCELLED' AND (es.target_college_id IS NULL OR es.target_college_id = ?)");
            params.add(collegeId);
            if (startDate != null) {
                where.append(" AND es.start_at >= ?");
                params.add(startDate.atStartOfDay());
            }
            if (endDate != null) {
                where.append(" AND es.start_at < ?");
                params.add(endDate.plusDays(1).atStartOfDay());
            }
            where.append(")");
        }
        if ("AVAILABLE_ONLY".equals(availability)) {
            where.append("""
                     AND EXISTS (
                         SELECT 1 FROM exposure_sessions es
                         WHERE es.opportunity_id = opp.id
                           AND (es.target_college_id IS NULL OR es.target_college_id = ?)
                           AND es.state IN ('SCHEDULED', 'OPEN')
                           AND es.booked_count < es.capacity
                           AND es.end_at > UTC_TIMESTAMP(6)
                     )
                    """);
            params.add(collegeId);
        } else if ("UPCOMING".equals(availability)) {
            where.append("""
                     AND EXISTS (
                         SELECT 1 FROM exposure_sessions es
                         WHERE es.opportunity_id = opp.id
                           AND (es.target_college_id IS NULL OR es.target_college_id = ?)
                           AND es.state <> 'CANCELLED'
                           AND es.end_at > UTC_TIMESTAMP(6)
                     )
                    """);
            params.add(collegeId);
        }

        long total = jdbc.sql("SELECT COUNT(*) FROM industry_opportunities opp JOIN organizations o ON o.id = opp.industry_id" + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>();
        pageParams.add(collegeId);
        pageParams.add(collegeId);
        pageParams.add(collegeId);
        pageParams.addAll(params);
        pageParams.add(size);
        pageParams.add((long) page * size);
        List<Opportunity> items = jdbc.sql(opportunitySelectForCollege() + where + " ORDER BY opp.updated_at DESC, opp.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(OpportunityService::opportunityRow).list();
        return new OpportunityPage(items, total, page, size);
    }

    private OpportunityDetails publishedDetails(long collegeId, long opportunityId) {
        Opportunity opportunity = jdbc.sql(opportunitySelectForCollege() + """
                 WHERE opp.id = ?
                   AND opp.status = 'PUBLISHED'
                   AND (opp.target_college_id IS NULL OR opp.target_college_id = ?)
                   AND o.kind = 'INDUSTRY'
                   AND o.verified_at IS NOT NULL
                   AND o.suspended_at IS NULL
                """).params(collegeId, collegeId, collegeId, opportunityId, collegeId).query(OpportunityService::opportunityRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Published opportunity not found."));
        List<OpportunitySession> sessions = jdbc.sql(SESSION_SELECT + """
                 WHERE es.opportunity_id = ? AND es.state <> 'CANCELLED'
                   AND (es.target_college_id IS NULL OR es.target_college_id = ?)
                 ORDER BY es.start_at ASC, es.id ASC
                """).params(opportunityId, collegeId).query(OpportunityService::sessionRow).list();
        return new OpportunityDetails(opportunity, sessions);
    }

    private Opportunity findIndustryOpportunity(long industryId, long opportunityId) {
        return jdbc.sql(OPPORTUNITY_SELECT + " WHERE opp.id = ? AND opp.industry_id = ?")
                .params(opportunityId, industryId).query(OpportunityService::opportunityRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Opportunity not found in this industry."));
    }

    private OpportunitySession findIndustrySession(long industryId, long opportunityId, long sessionId) {
        return jdbc.sql(SESSION_SELECT + " WHERE es.id = ? AND es.opportunity_id = ? AND es.industry_id = ?")
                .params(sessionId, opportunityId, industryId).query(OpportunityService::sessionRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Session not found for this opportunity."));
    }

    private OpportunityStatus lockIndustryOpportunity(long industryId, long opportunityId) {
        String status = jdbc.sql("""
                SELECT status FROM industry_opportunities
                WHERE id = ? AND industry_id = ? FOR UPDATE
                """).params(opportunityId, industryId).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Opportunity not found in this industry."));
        return OpportunityStatus.valueOf(status);
    }

    private int lockSessionBookedCount(long industryId, long opportunityId, long sessionId) {
        return lockSessionCapacity(industryId, opportunityId, sessionId).bookedCount();
    }

    private SessionCapacity lockSessionCapacity(long industryId, long opportunityId, long sessionId) {
        return jdbc.sql("""
                SELECT capacity, booked_count FROM exposure_sessions
                WHERE id = ? AND opportunity_id = ? AND industry_id = ? FOR UPDATE
                """).params(sessionId, opportunityId, industryId)
                .query((row, n) -> new SessionCapacity(row.getInt("capacity"), row.getInt("booked_count")))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Session not found for this opportunity."));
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

    private long requireCollegeScope(long actorId) {
        return jdbc.sql("""
                SELECT o.id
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
                LIMIT 1
                """).param(actorId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private void lockVerifiedIndustry(long industryId) {
        jdbc.sql("""
                SELECT id FROM organizations
                WHERE id = ? AND kind = 'INDUSTRY' AND verified_at IS NOT NULL AND suspended_at IS NULL
                FOR UPDATE
                """).param(industryId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN));
    }

    private void auditIndustry(long industryId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(industryId, actorId, action, targetType, targetId, details).update();
    }

    private long lastInsertedId() {
        return jdbc.sql("SELECT LAST_INSERT_ID()").query(Long.class).single();
    }

    private static ValidatedOpportunity validateOpportunity(OpportunitySave request, boolean creating) {
        if (request == null) throw new ResponseStatusException(BAD_REQUEST, "Opportunity details are required.");
        String title = requiredLengthText(request.title(), 3, 160,
                "Opportunity title must be between 3 and 160 characters.");
        if (request.exposureType() == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Exposure type is required.");
        }
        String description = requiredLengthText(request.description(), 10, 2000,
                "Description must be between 10 and 2000 characters.");
        DeliveryMode deliveryMode = request.deliveryMode();
        if (deliveryMode == null) throw new ResponseStatusException(BAD_REQUEST, "Delivery mode is required.");

        String location = clean(request.location());
        if (deliveryMode != DeliveryMode.REMOTE && location == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Location is required for on-site or hybrid opportunities.");
        }
        if (location != null && location.length() > 255) {
            throw new ResponseStatusException(BAD_REQUEST, "Location must be 255 characters or fewer.");
        }

        Pricing pricing = validatePricing(request.pricingType(), request.basePrice(), request.currency());
        String eligibility = optionalMaxText(request.eligibilityCriteria(), 500,
                "Eligibility criteria must be 500 characters or fewer.");
        String safetyNotes = optionalMaxText(request.safetyNotes(), 1000,
                "Safety notes must be 1000 characters or fewer.");

        OpportunityStatus status = request.status() == null ? OpportunityStatus.DRAFT : request.status();
        if (creating && status != OpportunityStatus.DRAFT && status != OpportunityStatus.PUBLISHED) {
            throw new ResponseStatusException(BAD_REQUEST, "New opportunities must start as DRAFT or PUBLISHED.");
        }

        return new ValidatedOpportunity(title, request.exposureType(), description, deliveryMode, location,
                pricing.type(), pricing.amount(), pricing.currency(), eligibility, safetyNotes, status);
    }

    private static ValidatedSession validateSession(SessionSave request, int bookedCount) {
        if (request == null) throw new ResponseStatusException(BAD_REQUEST, "Session details are required.");
        String title = requiredLengthText(request.title(), 2, 120,
                "Session title must be between 2 and 120 characters.");
        LocalDateTime startAt = parseUtcDateTime(request.startAt(), "start time");
        LocalDateTime endAt = parseUtcDateTime(request.endAt(), "end time");
        if (!endAt.isAfter(startAt)) {
            throw new ResponseStatusException(BAD_REQUEST, "Session end time must be after the start time.");
        }
        if (request.capacity() < 1 || request.capacity() > 5000) {
            throw new ResponseStatusException(BAD_REQUEST, "Capacity must be between 1 and 5000.");
        }
        if (request.capacity() < bookedCount) {
            throw new ResponseStatusException(CONFLICT, "Capacity cannot be lower than existing booked seats.");
        }
        Pricing pricing = validatePricing(request.pricingType(), request.price(), request.currency());
        SessionState state = request.state() == null ? SessionState.SCHEDULED : request.state();
        if ((state == SessionState.SCHEDULED || state == SessionState.OPEN) && bookedCount >= request.capacity()) {
            state = SessionState.FULL;
        }
        return new ValidatedSession(title, startAt, endAt, request.capacity(),
                pricing.type(), pricing.amount(), pricing.currency(), state);
    }

    private static Pricing validatePricing(PricingType type, BigDecimal rawAmount, String rawCurrency) {
        if (type == null) throw new ResponseStatusException(BAD_REQUEST, "Pricing type is required.");
        String currency = clean(rawCurrency);
        if (type == PricingType.FREE) {
            String normalizedCurrency = currency == null ? "INR" : validateCurrency(currency);
            return new Pricing(PricingType.FREE, ZERO_PRICE, normalizedCurrency);
        }
        if (rawAmount == null || rawAmount.compareTo(BigDecimal.ZERO) <= 0
                || rawAmount.compareTo(MAX_PRICE) > 0 || rawAmount.stripTrailingZeros().scale() > 2) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Paid programs require a positive fee with up to two decimal places.");
        }
        if (currency == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Currency code is required for paid programs.");
        }
        return new Pricing(PricingType.PAID, rawAmount.setScale(2, RoundingMode.UNNECESSARY), validateCurrency(currency));
    }

    private static String validateCurrency(String currency) {
        String normalized = currency.toUpperCase(Locale.ROOT);
        if (!normalized.matches("^[A-Z]{3}$")) {
            throw new ResponseStatusException(BAD_REQUEST, "Currency must be a 3-letter code.");
        }
        return normalized;
    }

    private static LocalDateTime parseUtcDateTime(String raw, String field) {
        String cleaned = clean(raw);
        if (cleaned == null) throw new ResponseStatusException(BAD_REQUEST, "Session " + field + " is required.");
        try {
            return Instant.parse(cleaned).atOffset(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            try {
                return OffsetDateTime.parse(cleaned).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
            } catch (DateTimeParseException ignoredOffset) {
                try {
                    return LocalDateTime.parse(cleaned);
                } catch (DateTimeParseException invalid) {
                    throw new ResponseStatusException(BAD_REQUEST, "Invalid session " + field + " format.");
                }
            }
        }
    }

    private static LocalDate parseDate(String raw, String field) {
        String cleaned = clean(raw);
        if (cleaned == null) return null;
        try {
            return LocalDate.parse(cleaned);
        } catch (DateTimeParseException invalid) {
            throw new ResponseStatusException(BAD_REQUEST, "Invalid " + field + " format.");
        }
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

    private static String parseSetFilter(String raw, Set<String> supported, String label) {
        String cleaned = clean(raw);
        if (cleaned == null) return "";
        String normalized = cleaned.toUpperCase(Locale.ROOT);
        if (!supported.contains(normalized)) {
            throw new ResponseStatusException(BAD_REQUEST, "Unsupported " + label + " filter.");
        }
        return normalized;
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

    private static Opportunity opportunityRow(ResultSet row, int ignored) throws SQLException {
        return new Opportunity(
                row.getLong("id"),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getString("title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getString("description"),
                DeliveryMode.valueOf(row.getString("delivery_mode")),
                row.getString("location"),
                PricingType.valueOf(row.getString("pricing_type")),
                row.getBigDecimal("base_price"),
                row.getString("currency"),
                row.getString("eligibility_criteria"),
                row.getString("safety_notes"),
                OpportunityStatus.valueOf(row.getString("status")),
                row.getLong("session_count"),
                row.getLong("available_sessions_count"),
                row.getString("next_session_start_at"),
                row.getString("updated_at"));
    }

    private static OpportunitySession sessionRow(ResultSet row, int ignored) throws SQLException {
        return new OpportunitySession(
                row.getLong("id"),
                row.getLong("opportunity_id"),
                row.getString("title"),
                row.getString("start_at"),
                row.getString("end_at"),
                row.getInt("capacity"),
                row.getInt("booked_count"),
                PricingType.valueOf(row.getString("pricing_type")),
                row.getBigDecimal("price"),
                row.getString("currency"),
                SessionState.valueOf(row.getString("state")));
    }

    private record IndustryScope(long industryId, boolean industryAdmin) {}
    private record SessionCapacity(int capacity, int bookedCount) {}
    private record Pricing(PricingType type, BigDecimal amount, String currency) {}
    private record ValidatedOpportunity(
            String title, ExposureType exposureType, String description, DeliveryMode deliveryMode,
            String location, PricingType pricingType, BigDecimal basePrice, String currency,
            String eligibilityCriteria, String safetyNotes, OpportunityStatus status) {}
    private record ValidatedSession(
            String title, LocalDateTime startAt, LocalDateTime endAt, int capacity,
            PricingType pricingType, BigDecimal price, String currency, SessionState state) {}
}

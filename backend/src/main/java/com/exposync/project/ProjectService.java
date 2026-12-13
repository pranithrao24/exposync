package com.exposync.project;

import com.exposync.notification.NotificationEventSink;
import com.exposync.notification.NotificationModels.NotificationType;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import com.exposync.project.ProjectModels.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;

import static org.springframework.http.HttpStatus.*;

@Service
@Profile("mysql & !provision-admin")
public class ProjectService implements ProjectOperations {
    private static final String PROJECT_SELECT = """
            SELECT p.id, p.title, p.description, p.opportunity_id,
                   COALESCE(opp.title, 'Independent Industry Project') AS opportunity_title,
                   p.exposure_type, p.industry_id, ind.name AS industry_name,
                   p.mentor_user_id, mreg.display_name AS mentor_name, muser.email_normalized AS mentor_email,
                   p.mode, p.team_name, p.objectives, p.requirements, p.submission_instructions,
                   p.capacity, p.enrolled_count,
                   DATE_FORMAT(p.start_date, '%Y-%m-%d') AS start_date,
                   DATE_FORMAT(p.deadline, '%Y-%m-%d') AS deadline,
                   p.progress_percent, p.status,
                   DATE_FORMAT(p.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
            FROM industry_projects p
            JOIN organizations ind ON ind.id = p.industry_id
            LEFT JOIN industry_opportunities opp ON opp.id = p.opportunity_id
            LEFT JOIN account_registrations mreg
                ON mreg.organization_id = p.industry_id AND mreg.user_id = p.mentor_user_id
            LEFT JOIN users muser ON muser.id = p.mentor_user_id
            """;

    private static final String PARTICIPATION_REQUEST_SELECT = """
            SELECT pr.id, pr.project_id, p.title AS project_title, p.exposure_type,
                   pr.industry_id, ind.name AS industry_name,
                   pr.college_id, col.name AS college_name,
                   pr.department_id, dept.name AS department_name,
                   pr.student_user_id, reg.display_name AS student_name,
                   stu.email_normalized AS student_email, prof.roll_number,
                   pr.booking_id, pr.motivation, pr.preferred_team_name,
                   pr.status, pr.reviewer_remarks,
                   DATE_FORMAT(pr.reviewed_at, '%Y-%m-%dT%H:%i:%sZ') AS reviewed_at,
                   DATE_FORMAT(pr.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at,
                   DATE_FORMAT(pr.updated_at, '%Y-%m-%dT%H:%i:%sZ') AS updated_at
            FROM project_participation_requests pr
            JOIN industry_projects p ON p.id = pr.project_id
            JOIN organizations ind ON ind.id = pr.industry_id
            JOIN organizations col ON col.id = pr.college_id
            JOIN account_registrations reg ON reg.organization_id = pr.college_id AND reg.user_id = pr.student_user_id
            JOIN users stu ON stu.id = pr.student_user_id
            LEFT JOIN college_student_profiles prof
                ON prof.student_user_id = pr.student_user_id AND prof.college_id = pr.college_id
            LEFT JOIN college_departments dept
                ON dept.id = pr.department_id AND dept.college_id = pr.college_id
            """;

    private static final Set<ProjectStatus> MUTABLE_STATUSES = Set.of(
            ProjectStatus.DRAFT,
            ProjectStatus.ACTIVE,
            ProjectStatus.IN_REVIEW,
            ProjectStatus.REVISION_REQUESTED);

    private static final Set<ProjectStatus> ACTIVE_EXECUTION_STATUSES = Set.of(
            ProjectStatus.ACTIVE,
            ProjectStatus.IN_REVIEW,
            ProjectStatus.REVISION_REQUESTED);

    private final JdbcClient jdbc;
    private final NotificationEventSink notifications;

    public ProjectService(JdbcClient jdbc) {
        this(jdbc, NotificationEventSink.NOOP);
    }

    @Autowired
    public ProjectService(JdbcClient jdbc, NotificationEventSink notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications == null ? NotificationEventSink.NOOP : notifications;
    }

    @Override
    public ProjectPage<Project> listIndustryProjects(long actorId, ProjectFilters filters) {
        IndustryScope scope = requireIndustryScope(actorId);
        StringBuilder base = new StringBuilder("p.industry_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(scope.industryId());
        if (!scope.canManage()) {
            base.append(" AND p.mentor_user_id = ?");
            params.add(actorId);
        }
        return queryProjects(base.toString(), params, filters, true, null, null);
    }

    @Override
    public Project getIndustryProject(long actorId, long projectId) {
        IndustryScope scope = requireIndustryScope(actorId);
        ProjectRow row = findProjectRow(projectId);
        if (row.industryId() != scope.industryId()) {
            throw new ResponseStatusException(NOT_FOUND, "Project not found in this industry.");
        }
        if (!scope.canManage() && !Objects.equals(row.mentorUserId(), actorId)) {
            throw new ResponseStatusException(FORBIDDEN, "Project is not assigned to this mentor.");
        }
        return hydrateProject(row, true, null, null);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project createProject(long actorId, ProjectSave save) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ValidatedProjectData data = validateProjectSave(scope.industryId(), save, null);

        ProjectStatus initialStatus = Boolean.TRUE.equals(save.publish()) ? ProjectStatus.ACTIVE : ProjectStatus.DRAFT;
        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO industry_projects (
                    industry_id, created_by, opportunity_id, exposure_type, title, description,
                    mode, team_name, mentor_user_id, objectives, requirements, submission_instructions,
                    capacity, enrolled_count, start_date, deadline, progress_percent, status, published_at
                ) VALUES (
                    ?, ?, ?, ?, ?, ?,
                    ?, ?, ?, ?, ?, ?,
                    ?, 0, ?, ?, 0, ?, CASE WHEN ? = 'ACTIVE' THEN CURRENT_TIMESTAMP(6) ELSE NULL END
                )
                """).params(
                scope.industryId(), actorId, data.opportunityId(), data.exposureType().name(),
                data.title(), data.description(), data.mode().name(), data.teamName(), data.mentorUserId(),
                data.objectives(), data.requirements(), data.submissionInstructions(),
                data.capacity(), Date.valueOf(data.startDate()), Date.valueOf(data.deadline()),
                initialStatus.name(), initialStatus.name()).update(keys);

        long projectId = requireGeneratedId(keys);
        if (save.milestones() != null && !save.milestones().isEmpty()) {
            int autoSeq = 1;
            for (MilestoneSave milestone : save.milestones()) {
                int seq = milestone.sequenceNo() != null ? milestone.sequenceNo() : autoSeq;
                insertMilestoneInternal(projectId, seq, milestone, data.startDate(), data.deadline());
                autoSeq = Math.max(autoSeq + 1, seq + 1);
            }
        }

        auditProject(scope.industryId(), projectId, actorId, "PROJECT_CREATE",
                "Created project '" + data.title() + "' in status " + initialStatus.name());

        if (initialStatus == ProjectStatus.ACTIVE && data.mentorUserId() != null) {
            notifyMentorAssigned(projectId, data.title(), data.mentorUserId());
        }
        return getIndustryProject(actorId, projectId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project updateProject(long actorId, long projectId, ProjectSave save) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (!MUTABLE_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Completed, archived or cancelled projects cannot be edited.");
        }

        ValidatedProjectData data = validateProjectSave(scope.industryId(), save, lock);
        jdbc.sql("""
                UPDATE industry_projects
                SET opportunity_id = ?, exposure_type = ?, title = ?, description = ?,
                    mode = ?, team_name = ?, mentor_user_id = ?,
                    objectives = ?, requirements = ?, submission_instructions = ?,
                    capacity = ?, start_date = ?, deadline = ?
                WHERE id = ?
                """).params(
                data.opportunityId(), data.exposureType().name(), data.title(), data.description(),
                data.mode().name(), data.teamName(), data.mentorUserId(),
                data.objectives(), data.requirements(), data.submissionInstructions(),
                data.capacity(), Date.valueOf(data.startDate()), Date.valueOf(data.deadline()),
                projectId).update();

        auditProject(scope.industryId(), projectId, actorId, "PROJECT_UPDATE",
                "Updated project '" + data.title() + "'");

        if (lock.status() != ProjectStatus.DRAFT
                && data.mentorUserId() != null
                && !Objects.equals(lock.mentorUserId(), data.mentorUserId())) {
            notifyMentorAssigned(projectId, data.title(), data.mentorUserId());
        }
        return getIndustryProject(actorId, projectId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project publishProject(long actorId, long projectId) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (lock.status() != ProjectStatus.DRAFT) {
            throw new ResponseStatusException(CONFLICT, "Only DRAFT projects can be published.");
        }
        if (lock.mentorUserId() != null) {
            validateEligibleMentor(scope.industryId(), lock.mentorUserId());
        }
        jdbc.sql("""
                UPDATE industry_projects
                SET status = 'ACTIVE', published_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """).param(projectId).update();

        auditProject(scope.industryId(), projectId, actorId, "PROJECT_PUBLISH", "Published project " + projectId);
        if (lock.mentorUserId() != null) {
            notifyMentorAssigned(projectId, lock.title(), lock.mentorUserId());
        }
        return getIndustryProject(actorId, projectId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project assignMentor(long actorId, long projectId, long mentorUserId) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (!MUTABLE_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Cannot reassign mentor on a finished or closed project.");
        }
        validateEligibleMentor(scope.industryId(), mentorUserId);
        jdbc.sql("UPDATE industry_projects SET mentor_user_id = ? WHERE id = ?")
                .params(mentorUserId, projectId).update();

        auditProject(scope.industryId(), projectId, actorId, "PROJECT_MENTOR_ASSIGN",
                "Assigned mentor user " + mentorUserId + " to project " + projectId);
        if (lock.status() != ProjectStatus.DRAFT && !Objects.equals(lock.mentorUserId(), mentorUserId)) {
            notifyMentorAssigned(projectId, lock.title(), mentorUserId);
        }
        return getIndustryProject(actorId, projectId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectMilestone addMilestone(long actorId, long projectId, MilestoneSave save) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (!MUTABLE_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Milestones cannot be added to a finished or closed project.");
        }
        int nextSeq = save.sequenceNo() != null
                ? save.sequenceNo()
                : jdbc.sql("SELECT COALESCE(MAX(sequence_no), 0) + 1 FROM project_milestones WHERE project_id = ?")
                        .param(projectId).query(Integer.class).single();

        long milestoneId = insertMilestoneInternal(projectId, nextSeq, save, lock.startDate(), lock.deadline());
        recalculateProjectStateAndProgress(projectId, lock.status(), true);
        auditProject(scope.industryId(), projectId, actorId, "PROJECT_MILESTONE_CREATE",
                "Added milestone #" + nextSeq + ": " + requireText(save.title(), 3, 160, "milestone title"));

        return jdbc.sql("""
                SELECT id, sequence_no, title, description,
                       DATE_FORMAT(due_date, '%Y-%m-%d') AS due_date, status
                FROM project_milestones
                WHERE id = ?
                """).param(milestoneId).query(ProjectService::milestoneRow).single();
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project assignParticipant(long actorId, long projectId, long studentUserId, Long bookingId, String teamName) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (!ACTIVE_EXECUTION_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Students can only be assigned to active projects.");
        }
        StudentScope student = requireStudentScope(studentUserId);

        if (bookingId != null) {
            validateBookingEligibility(bookingId, scope.industryId(), student.collegeId(), studentUserId, lock.opportunityId());
        } else {
            boolean collegeApproved = jdbc.sql("""
                    SELECT EXISTS(
                        SELECT 1 FROM project_participation_requests
                        WHERE project_id = ? AND student_user_id = ? AND status IN ('NOMINATED', 'APPROVED')
                    )
                    """).params(projectId, studentUserId).query(Boolean.class).single();
            boolean bookingApproved = lock.opportunityId() != null && hasEligibleOpportunityBooking(
                    lock.opportunityId(), scope.industryId(), student.collegeId(), studentUserId);
            if (!collegeApproved && !bookingApproved) {
                throw new ResponseStatusException(CONFLICT,
                        "Student must be approved or nominated by their college (or hold an eligible booking) before assignment.");
            }
        }

        enrollParticipantLocked(lock, student, actorId, null, bookingId, teamName);
        jdbc.sql("""
                UPDATE project_participation_requests
                SET status = 'APPROVED',
                    reviewed_by = COALESCE(reviewed_by, ?),
                    reviewed_at = COALESCE(reviewed_at, CURRENT_TIMESTAMP(6))
                WHERE project_id = ? AND student_user_id = ? AND status IN ('SUBMITTED', 'NOMINATED')
                """).params(actorId, projectId, studentUserId).update();

        auditProject(scope.industryId(), projectId, actorId, "PROJECT_PARTICIPANT_ASSIGN",
                "Assigned student user " + studentUserId + " to project " + projectId);
        return getIndustryProject(actorId, projectId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project removeParticipant(long actorId, long projectId, long studentUserId, String reason) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (!ACTIVE_EXECUTION_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Participants can only be removed from active projects.");
        }
        int updated = jdbc.sql("""
                UPDATE project_participants
                SET assignment_status = 'REMOVED'
                WHERE project_id = ? AND student_user_id = ? AND assignment_status = 'ACTIVE'
                """).params(projectId, studentUserId).update();
        if (updated == 0) {
            throw new ResponseStatusException(NOT_FOUND, "Active participant not found on this project.");
        }
        syncEnrolledCount(projectId);
        recalculateProjectStateAndProgress(projectId, lock.status(), false);
        auditProject(scope.industryId(), projectId, actorId, "PROJECT_PARTICIPANT_REMOVE",
                "Removed student user " + studentUserId + ": " + clean(reason, 200));
        return getIndustryProject(actorId, projectId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSubmission reviewSubmission(long actorId, long projectId, long submissionId,
                                              SubmissionDecision decision, String rawFeedback) {
        IndustryScope scope = requireIndustryScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (!scope.canManage() && !Objects.equals(lock.mentorUserId(), actorId)) {
            throw new ResponseStatusException(FORBIDDEN, "Only an assigned mentor or industry manager can review submissions.");
        }
        if (!ACTIVE_EXECUTION_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Project is not in an active reviewable state.");
        }
        if (decision == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Review decision is required.");
        }
        String comment = requireText(rawFeedback, 3, 2000, "feedback comment");

        SubmissionLock sub = jdbc.sql("""
                SELECT id, milestone_id, submitted_by_user_id, revision, status
                FROM project_submissions
                WHERE id = ? AND project_id = ?
                FOR UPDATE
                """).params(submissionId, projectId)
                .query((row, n) -> new SubmissionLock(
                        row.getLong("id"),
                        row.getObject("milestone_id", Long.class),
                        row.getLong("submitted_by_user_id"),
                        row.getInt("revision"),
                        SubmissionStatus.valueOf(row.getString("status"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Submission not found in this project."));

        if (sub.status() == SubmissionStatus.APPROVED) {
            throw new ResponseStatusException(CONFLICT, "Approved submissions cannot be re-reviewed.");
        }

        SubmissionStatus nextSubStatus = decision == SubmissionDecision.APPROVE
                ? SubmissionStatus.APPROVED
                : SubmissionStatus.REVISION_REQUESTED;
        boolean revisionRequested = decision == SubmissionDecision.REQUEST_REVISION;

        jdbc.sql("""
                UPDATE project_submissions
                SET status = ?, reviewed_by_user_id = ?, reviewed_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """).params(nextSubStatus.name(), actorId, submissionId).update();

        if (sub.milestoneId() != null) {
            MilestoneStatus nextMilestoneStatus = revisionRequested
                    ? MilestoneStatus.REVISION_REQUESTED
                    : MilestoneStatus.APPROVED;
            jdbc.sql("UPDATE project_milestones SET status = ? WHERE id = ?")
                    .params(nextMilestoneStatus.name(), sub.milestoneId()).update();
        }

        String authorRole = scope.primaryRole();
        jdbc.sql("""
                INSERT INTO project_feedback (
                    project_id, submission_id, author_user_id, author_role, comment, revision_requested
                ) VALUES (?, ?, ?, ?, ?, ?)
                """).params(projectId, submissionId, actorId, authorRole, comment, revisionRequested).update();

        recalculateProjectStateAndProgress(projectId, lock.status(), false);

        auditProject(scope.industryId(), projectId, actorId,
                revisionRequested ? "PROJECT_SUBMISSION_REVISION_REQUESTED" : "PROJECT_SUBMISSION_APPROVED",
                "Submission #" + submissionId + " (v" + sub.revision() + "): " + truncate(comment, 200));

        notifications.emit(
                sub.submittedByUserId(),
                "proj-sub-feedback-" + projectId + "-" + submissionId + "-" + nextSubStatus.name(),
                NotificationType.SUBMISSION_FEEDBACK,
                revisionRequested
                        ? "Revision requested on project deliverable"
                        : "Project deliverable approved",
                lock.title() + ": " + truncate(comment, 240),
                "/student",
                "Open Projects");

        return loadSubmissionById(projectId, submissionId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project completeProject(long actorId, long projectId, String reason) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (!ACTIVE_EXECUTION_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Only active or reviewed projects can be marked completed.");
        }
        long activeCount = jdbc.sql("""
                SELECT COUNT(*) FROM project_participants
                WHERE project_id = ? AND assignment_status = 'ACTIVE'
                """).param(projectId).query(Long.class).single();
        if (activeCount == 0) {
            throw new ResponseStatusException(CONFLICT, "Cannot complete a project without assigned participants.");
        }
        long approvedSubmissions = jdbc.sql("""
                SELECT COUNT(*) FROM project_submissions
                WHERE project_id = ? AND status = 'APPROVED'
                """).param(projectId).query(Long.class).single();
        if (approvedSubmissions == 0) {
            throw new ResponseStatusException(CONFLICT, "At least one approved deliverable is required before completion.");
        }
        boolean hasUnapprovedLatest = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM project_submissions ps
                    WHERE ps.project_id = ?
                      AND ps.status IN ('SUBMITTED', 'UNDER_REVIEW', 'REVISION_REQUESTED')
                      AND NOT EXISTS (
                          SELECT 1 FROM project_submissions newer
                          WHERE newer.project_id = ps.project_id
                            AND newer.submitted_by_user_id = ps.submitted_by_user_id
                            AND COALESCE(newer.milestone_id, 0) = COALESCE(ps.milestone_id, 0)
                            AND newer.revision > ps.revision
                      )
                )
                """).param(projectId).query(Boolean.class).single();
        if (hasUnapprovedLatest) {
            throw new ResponseStatusException(CONFLICT,
                    "Resolve all pending or revision-requested submissions before completing the project.");
        }

        long totalMilestones = jdbc.sql("SELECT COUNT(*) FROM project_milestones WHERE project_id = ?")
                .param(projectId).query(Long.class).single();
        if (totalMilestones > 0) {
            boolean hasUnapprovedMilestones = jdbc.sql("""
                    SELECT EXISTS(
                        SELECT 1 FROM project_milestones
                        WHERE project_id = ? AND status <> 'APPROVED'
                    )
                    """).param(projectId).query(Boolean.class).single();
            if (hasUnapprovedMilestones) {
                throw new ResponseStatusException(CONFLICT,
                        "All project milestones must be approved before completing the project.");
            }
            if (lock.mode() == ProjectMode.INDIVIDUAL) {
                boolean missingParticipantMilestone = jdbc.sql("""
                        SELECT EXISTS(
                            SELECT 1 FROM project_participants pp
                            JOIN project_milestones pm ON pm.project_id = pp.project_id
                            WHERE pp.project_id = ? AND pp.assignment_status = 'ACTIVE'
                              AND NOT EXISTS (
                                  SELECT 1 FROM project_submissions ps
                                  WHERE ps.project_id = pp.project_id
                                    AND ps.milestone_id = pm.id
                                    AND ps.submitted_by_user_id = pp.student_user_id
                                    AND ps.status = 'APPROVED'
                              )
                        )
                        """).param(projectId).query(Boolean.class).single();
                if (missingParticipantMilestone) {
                    throw new ResponseStatusException(CONFLICT,
                            "All assigned participants must have approved submissions for every milestone before completion.");
                }
            }
        } else if (lock.mode() == ProjectMode.INDIVIDUAL) {
            boolean missingParticipantApproval = jdbc.sql("""
                    SELECT EXISTS(
                        SELECT 1 FROM project_participants pp
                        WHERE pp.project_id = ? AND pp.assignment_status = 'ACTIVE'
                          AND NOT EXISTS (
                              SELECT 1 FROM project_submissions ps
                              WHERE ps.project_id = pp.project_id
                                AND ps.submitted_by_user_id = pp.student_user_id
                                AND ps.status = 'APPROVED'
                          )
                    )
                    """).param(projectId).query(Boolean.class).single();
            if (missingParticipantApproval) {
                throw new ResponseStatusException(CONFLICT,
                        "Every active participant must have an approved deliverable before completing the project.");
            }
        }

        String safeReason = (reason == null || reason.isBlank())
                ? "Project deliverables verified and completed."
                : requireText(reason, 3, 500, "completion reason");

        jdbc.sql("""
                UPDATE industry_projects
                SET status = 'COMPLETED', progress_percent = 100,
                    completed_at = CURRENT_TIMESTAMP(6), completion_reason = ?
                WHERE id = ?
                """).params(safeReason, projectId).update();

        List<Long> participantUserIds = jdbc.sql("""
                SELECT student_user_id FROM project_participants
                WHERE project_id = ? AND assignment_status = 'ACTIVE'
                """).param(projectId).query(Long.class).list();

        jdbc.sql("""
                UPDATE project_participants
                SET assignment_status = 'COMPLETED'
                WHERE project_id = ? AND assignment_status = 'ACTIVE'
                """).param(projectId).update();

        auditProject(scope.industryId(), projectId, actorId, "PROJECT_COMPLETE", safeReason);
        notifications.emitToUsers(
                participantUserIds,
                "proj-complete-" + projectId,
                NotificationType.SUBMISSION_FEEDBACK,
                "Industry project completed",
                lock.title() + " has been marked completed.",
                "/student",
                "View Projects");
        return getIndustryProject(actorId, projectId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project closeProject(long actorId, long projectId, String reason) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (lock.status() == ProjectStatus.ARCHIVED || lock.status() == ProjectStatus.CANCELLED) {
            throw new ResponseStatusException(CONFLICT, "Project is already closed or cancelled.");
        }
        String safeReason = (reason == null || reason.isBlank())
                ? "Project archived by industry administrator."
                : requireText(reason, 3, 500, "closure reason");

        jdbc.sql("""
                UPDATE industry_projects
                SET status = 'ARCHIVED', closed_at = CURRENT_TIMESTAMP(6), closure_reason = ?
                WHERE id = ?
                """).params(safeReason, projectId).update();

        auditProject(scope.industryId(), projectId, actorId, "PROJECT_ARCHIVE", safeReason);
        return getIndustryProject(actorId, projectId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Project cancelProject(long actorId, long projectId, String reason) {
        IndustryScope scope = requireIndustryManagerScope(actorId);
        ProjectLock lock = lockIndustryProject(scope.industryId(), projectId);
        if (!MUTABLE_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Completed, archived or cancelled projects cannot be cancelled.");
        }
        String safeReason = requireText(reason, 3, 500, "cancellation reason");

        List<Long> affectedStudents = jdbc.sql("""
                SELECT student_user_id FROM project_participants
                WHERE project_id = ? AND assignment_status = 'ACTIVE'
                """).param(projectId).query(Long.class).list();

        jdbc.sql("""
                UPDATE project_participants
                SET assignment_status = 'REMOVED'
                WHERE project_id = ? AND assignment_status = 'ACTIVE'
                """).param(projectId).update();

        jdbc.sql("""
                UPDATE project_participation_requests
                SET status = 'REJECTED',
                    reviewed_by = ?,
                    reviewer_remarks = 'Project cancelled by industry.',
                    reviewed_at = CURRENT_TIMESTAMP(6)
                WHERE project_id = ? AND status IN ('SUBMITTED', 'NOMINATED')
                """).params(actorId, projectId).update();

        jdbc.sql("""
                UPDATE industry_projects
                SET status = 'CANCELLED', enrolled_count = 0,
                    closed_at = CURRENT_TIMESTAMP(6), closure_reason = ?
                WHERE id = ?
                """).params(safeReason, projectId).update();

        auditProject(scope.industryId(), projectId, actorId, "PROJECT_CANCEL", safeReason);
        notifications.emitToUsers(
                affectedStudents,
                "proj-cancel-" + projectId,
                NotificationType.PROJECT_ASSIGNMENT,
                "Industry project cancelled",
                lock.title() + ": " + truncate(safeReason, 220),
                "/student",
                "View Projects");
        return getIndustryProject(actorId, projectId);
    }

    @Override
    public AttachmentDownload downloadIndustryAttachment(long actorId, long projectId, long submissionId) {
        IndustryScope scope = requireIndustryScope(actorId);
        ProjectRow row = findProjectRow(projectId);
        if (row.industryId() != scope.industryId()) {
            throw new ResponseStatusException(NOT_FOUND, "Project not found in this industry.");
        }
        if (!scope.canManage() && !Objects.equals(row.mentorUserId(), actorId)) {
            throw new ResponseStatusException(FORBIDDEN, "Project is not assigned to this mentor.");
        }
        return loadSubmissionAttachment(projectId, submissionId);
    }

    @Override
    public ProjectPage<CollegeProjectMonitorRecord> listCollegeProjectMonitoring(long actorId, ProjectFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 15);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.status(), ProjectStatus.class, "project status");
        Long requestedDept = parsePositiveLongFilter(filters.departmentId(), "departmentId");
        Long opportunityId = parsePositiveLongFilter(filters.opportunityId(), "opportunityId");

        Long effectiveDept = scope.departmentId() != null ? scope.departmentId() : requestedDept;

        StringBuilder where = new StringBuilder("""
                 WHERE pp.college_id = ?
                   AND pp.assignment_status IN ('ACTIVE', 'COMPLETED')
                """);
        List<Object> params = new ArrayList<>();
        params.add(scope.collegeId());
        if (effectiveDept != null) {
            where.append(" AND pp.department_id = ?");
            params.add(effectiveDept);
        }
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append("""
                     AND (LOWER(reg.display_name) LIKE LOWER(?)
                          OR LOWER(stu.email_normalized) LIKE LOWER(?)
                          OR LOWER(COALESCE(prof.roll_number, '')) LIKE LOWER(?)
                          OR LOWER(p.title) LIKE LOWER(?)
                          OR LOWER(COALESCE(opp.title, '')) LIKE LOWER(?))
                    """);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND p.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND p.status = ?");
            params.add(status);
        }
        if (opportunityId != null) {
            where.append(" AND p.opportunity_id = ?");
            params.add(opportunityId);
        }

        String fromClause = """
                FROM project_participants pp
                JOIN industry_projects p ON p.id = pp.project_id
                JOIN organizations ind ON ind.id = p.industry_id
                JOIN account_registrations reg ON reg.organization_id = pp.college_id AND reg.user_id = pp.student_user_id
                JOIN users stu ON stu.id = pp.student_user_id
                LEFT JOIN industry_opportunities opp ON opp.id = p.opportunity_id
                LEFT JOIN college_student_profiles prof
                    ON prof.student_user_id = pp.student_user_id AND prof.college_id = pp.college_id
                LEFT JOIN college_departments dept
                    ON dept.id = COALESCE(pp.department_id, prof.department_id) AND dept.college_id = pp.college_id
                LEFT JOIN account_registrations mreg
                    ON mreg.organization_id = p.industry_id AND mreg.user_id = p.mentor_user_id
                """;

        long total = jdbc.sql("SELECT COUNT(*) " + fromClause + where)
                .params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);

        List<CollegeProjectMonitorRecord> items = jdbc.sql("""
                SELECT pp.id, pp.student_user_id, reg.display_name AS student_name,
                       stu.email_normalized AS student_email, prof.roll_number,
                       dept.id AS department_id, dept.name AS department_name,
                       p.id AS project_id, p.title AS project_title,
                       COALESCE(opp.title, 'Independent Industry Project') AS opportunity_title,
                       p.exposure_type, ind.name AS industry_name, mreg.display_name AS mentor_name,
                       DATE_FORMAT(p.deadline, '%Y-%m-%d') AS deadline,
                       p.progress_percent,
                       COALESCE((
                           SELECT ps.status FROM project_submissions ps
                           WHERE ps.project_id = p.id AND ps.submitted_by_user_id = pp.student_user_id
                           ORDER BY ps.revision DESC, ps.id DESC LIMIT 1
                       ), 'NOT_SUBMITTED') AS submission_status,
                       p.status AS project_status
                """ + fromClause + where + """
                 ORDER BY p.deadline ASC, pp.id DESC
                 LIMIT ? OFFSET ?
                """).params(pageParams.toArray()).query((row, n) -> new CollegeProjectMonitorRecord(
                row.getLong("id"),
                row.getLong("student_user_id"),
                row.getString("student_name"),
                row.getString("student_email"),
                row.getString("roll_number"),
                row.getObject("department_id", Long.class),
                row.getString("department_name"),
                row.getLong("project_id"),
                row.getString("project_title"),
                row.getString("opportunity_title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getString("industry_name"),
                row.getString("mentor_name"),
                row.getString("deadline"),
                row.getObject("progress_percent", Integer.class),
                row.getString("submission_status"),
                ProjectStatus.valueOf(row.getString("project_status")))).list();

        return new ProjectPage<>(items, total, page, size);
    }

    @Override
    public ProjectPage<Project> listCollegeAvailableProjects(long actorId, ProjectFilters filters) {
        requireCollegeScope(actorId);
        return queryProjects("p.status = 'ACTIVE'", List.of(), filters, false, null, null);
    }

    @Override
    public Project getCollegeProject(long actorId, long projectId) {
        CollegeScope scope = requireCollegeScope(actorId);
        ProjectRow row = findProjectRow(projectId);
        boolean hasCollegeParticipants = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM project_participants pp
                    WHERE pp.project_id = ? AND pp.college_id = ?
                      AND pp.assignment_status IN ('ACTIVE', 'COMPLETED')
                """ + (scope.departmentId() == null ? "" : " AND pp.department_id = ?") + ")"
                ).params(scope.departmentId() == null
                        ? new Object[]{projectId, scope.collegeId()}
                        : new Object[]{projectId, scope.collegeId(), scope.departmentId()})
                .query(Boolean.class).single();

        if (!hasCollegeParticipants && row.status() != ProjectStatus.ACTIVE) {
            throw new ResponseStatusException(NOT_FOUND, "Project not found.");
        }
        return hydrateProject(row, true, null, scope);
    }

    @Override
    public ProjectPage<ProjectParticipationRequest> listCollegeParticipationRequests(long actorId, ProjectFilters filters) {
        CollegeScope scope = requireCollegeScope(actorId);
        StringBuilder base = new StringBuilder("pr.college_id = ?");
        List<Object> params = new ArrayList<>();
        params.add(scope.collegeId());
        if (scope.departmentId() != null) {
            base.append(" AND pr.department_id = ?");
            params.add(scope.departmentId());
        }
        return queryParticipationRequests(base.toString(), params, filters);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectParticipationRequest reviewCollegeParticipationRequest(
            long actorId, long requestId, ProjectParticipationStatus decision, String remarks, String teamName) {
        CollegeScope scope = requireCollegeScope(actorId);
        if (decision == null || !Set.of(
                ProjectParticipationStatus.NOMINATED,
                ProjectParticipationStatus.APPROVED,
                ProjectParticipationStatus.REJECTED).contains(decision)) {
            throw new ResponseStatusException(BAD_REQUEST, "Decision must be NOMINATED, APPROVED or REJECTED.");
        }
        String safeRemarks = clean(remarks, 500);

        StringBuilder reqSql = new StringBuilder("""
                SELECT id, project_id, industry_id, college_id, department_id, student_user_id,
                       booking_id, preferred_team_name, status
                FROM project_participation_requests
                WHERE id = ? AND college_id = ?
                """);
        List<Object> reqParams = new ArrayList<>(List.of(requestId, scope.collegeId()));
        if (scope.departmentId() != null) {
            reqSql.append(" AND department_id = ?");
            reqParams.add(scope.departmentId());
        }
        reqSql.append(" FOR UPDATE");

        RequestLock req = jdbc.sql(reqSql.toString()).params(reqParams.toArray())
                .query((row, n) -> new RequestLock(
                        row.getLong("id"),
                        row.getLong("project_id"),
                        row.getLong("industry_id"),
                        row.getLong("college_id"),
                        row.getObject("department_id", Long.class),
                        row.getLong("student_user_id"),
                        row.getObject("booking_id", Long.class),
                        row.getString("preferred_team_name"),
                        ProjectParticipationStatus.valueOf(row.getString("status"))))
                .optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Project participation request not found."));

        if (req.status() == ProjectParticipationStatus.APPROVED
                || req.status() == ProjectParticipationStatus.REJECTED
                || req.status() == ProjectParticipationStatus.WITHDRAWN) {
            throw new ResponseStatusException(CONFLICT, "Participation request has already been finalized.");
        }
        if (decision == ProjectParticipationStatus.NOMINATED && req.status() != ProjectParticipationStatus.SUBMITTED) {
            throw new ResponseStatusException(CONFLICT, "Only submitted requests can be nominated.");
        }
        if (decision == ProjectParticipationStatus.REJECTED && (safeRemarks == null || safeRemarks.length() < 3)) {
            throw new ResponseStatusException(BAD_REQUEST, "Rejection remarks of at least 3 characters are required.");
        }

        if (decision == ProjectParticipationStatus.APPROVED) {
            ProjectLock lock = lockProjectForEnrollment(req.projectId());
            StudentScope student = requireStudentScope(req.studentUserId());
            if (student.collegeId() != scope.collegeId()) {
                throw new ResponseStatusException(FORBIDDEN, "Student does not belong to this college.");
            }
            String effectiveTeam = clean(teamName, 120) != null ? clean(teamName, 120) : req.preferredTeamName();
            enrollParticipantLocked(lock, student, actorId, req.id(), req.bookingId(), effectiveTeam);
        }

        jdbc.sql("""
                UPDATE project_participation_requests
                SET status = ?, reviewed_by = ?, reviewer_remarks = ?, reviewed_at = CURRENT_TIMESTAMP(6)
                WHERE id = ?
                """).params(decision.name(), actorId, safeRemarks, requestId).update();

        auditCollege(scope.collegeId(), actorId, "PROJECT_REQUEST_" + decision.name(),
                "PROJECT_REQUEST", requestId, "Project " + req.projectId() + " student " + req.studentUserId());

        if (decision == ProjectParticipationStatus.REJECTED) {
            notifications.emit(
                    req.studentUserId(),
                    "proj-req-reject-" + requestId,
                    NotificationType.PROJECT_ASSIGNMENT,
                    "Project participation request rejected",
                    safeRemarks,
                    "/student",
                    "View Projects");
        }
        return loadParticipationRequestById(requestId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectParticipationRequest nominateStudent(
            long actorId, long projectId, long studentUserId, Long bookingId, String teamName, String remarks) {
        CollegeScope scope = requireCollegeScope(actorId);
        ProjectLock lock = lockProjectForEnrollment(projectId);
        StudentScope student = requireStudentScope(studentUserId);

        if (student.collegeId() != scope.collegeId()) {
            throw new ResponseStatusException(NOT_FOUND, "Student not found in this college.");
        }
        if (scope.departmentId() != null && !Objects.equals(scope.departmentId(), student.departmentId())) {
            throw new ResponseStatusException(FORBIDDEN, "Faculty coordinator can only nominate students in their department.");
        }
        if (bookingId != null) {
            validateBookingEligibility(bookingId, lock.industryId(), scope.collegeId(), studentUserId, lock.opportunityId());
        }

        boolean alreadyEnrolled = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM project_participants
                    WHERE project_id = ? AND student_user_id = ? AND assignment_status IN ('ACTIVE', 'COMPLETED')
                )
                """).params(projectId, studentUserId).query(Boolean.class).single();
        if (alreadyEnrolled) {
            throw new ResponseStatusException(CONFLICT, "Student is already enrolled in this project.");
        }

        String safeTeam = clean(teamName, 120);
        String safeRemarks = clean(remarks, 500) != null ? clean(remarks, 500) : "Nominated and approved by college.";

        Long existingRequestId = jdbc.sql("""
                SELECT id FROM project_participation_requests
                WHERE project_id = ? AND student_user_id = ? AND status IN ('SUBMITTED', 'NOMINATED')
                FOR UPDATE
                """).params(projectId, studentUserId).query(Long.class).optional().orElse(null);

        long reqId;
        if (existingRequestId != null) {
            jdbc.sql("""
                    UPDATE project_participation_requests
                    SET status = 'APPROVED', reviewed_by = ?, reviewer_remarks = ?,
                        preferred_team_name = COALESCE(?, preferred_team_name),
                        booking_id = COALESCE(?, booking_id),
                        reviewed_at = CURRENT_TIMESTAMP(6)
                    WHERE id = ?
                    """).params(actorId, safeRemarks, safeTeam, bookingId, existingRequestId).update();
            reqId = existingRequestId;
        } else {
            var keys = new GeneratedKeyHolder();
            try {
                jdbc.sql("""
                        INSERT INTO project_participation_requests (
                            project_id, industry_id, college_id, department_id, student_user_id,
                            booking_id, motivation, preferred_team_name, status,
                            reviewed_by, reviewer_remarks, reviewed_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'APPROVED', ?, ?, CURRENT_TIMESTAMP(6))
                        """).params(
                        projectId, lock.industryId(), scope.collegeId(), student.departmentId(), studentUserId,
                        bookingId, safeRemarks, safeTeam, actorId, safeRemarks).update(keys);
            } catch (DuplicateKeyException ex) {
                throw new ResponseStatusException(CONFLICT, "Student already has an active project request.");
            }
            reqId = requireGeneratedId(keys);
        }

        enrollParticipantLocked(lock, student, actorId, reqId, bookingId, safeTeam);
        auditCollege(scope.collegeId(), actorId, "PROJECT_STUDENT_NOMINATE",
                "PROJECT", projectId, "Enrolled student user " + studentUserId);
        return loadParticipationRequestById(reqId);
    }

    @Override
    public AttachmentDownload downloadCollegeAttachment(long actorId, long projectId, long submissionId) {
        CollegeScope scope = requireCollegeScope(actorId);
        boolean authorized = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM project_submissions ps
                    JOIN project_participants pp ON pp.id = ps.participant_id
                    WHERE ps.id = ? AND ps.project_id = ? AND pp.college_id = ?
                """ + (scope.departmentId() == null ? "" : " AND pp.department_id = ?") + ")"
                ).params(scope.departmentId() == null
                        ? new Object[]{submissionId, projectId, scope.collegeId()}
                        : new Object[]{submissionId, projectId, scope.collegeId(), scope.departmentId()})
                .query(Boolean.class).single();
        if (!authorized) {
            throw new ResponseStatusException(FORBIDDEN, "Attachment is outside your college or department scope.");
        }
        return loadSubmissionAttachment(projectId, submissionId);
    }

    @Override
    public ProjectPage<Project> listStudentAvailableProjects(long actorId, ProjectFilters filters) {
        requireStudentScope(actorId);
        return queryProjects("p.status = 'ACTIVE'", List.of(), filters, false, actorId, null);
    }

    @Override
    public ProjectPage<Project> listStudentProjects(long actorId, ProjectFilters filters) {
        requireStudentScope(actorId);
        String base = """
                EXISTS (
                    SELECT 1 FROM project_participants pp
                    WHERE pp.project_id = p.id
                      AND pp.student_user_id = ?
                      AND pp.assignment_status IN ('ACTIVE', 'COMPLETED')
                )
                """;
        return queryProjects(base, List.of(actorId), filters, true, actorId, null);
    }

    @Override
    public Project getStudentProject(long actorId, long projectId) {
        requireStudentScope(actorId);
        ProjectRow row = findProjectRow(projectId);
        boolean assigned = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM project_participants
                    WHERE project_id = ? AND student_user_id = ? AND assignment_status IN ('ACTIVE', 'COMPLETED')
                )
                """).params(projectId, actorId).query(Boolean.class).single();
        if (!assigned && row.status() != ProjectStatus.ACTIVE) {
            throw new ResponseStatusException(NOT_FOUND, "Project not found.");
        }
        return hydrateProject(row, assigned, assigned ? actorId : null, null);
    }

    @Override
    public ProjectPage<ProjectParticipationRequest> listStudentParticipationRequests(long actorId, ProjectFilters filters) {
        requireStudentScope(actorId);
        return queryParticipationRequests("pr.student_user_id = ?", List.of(actorId), filters);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectParticipationRequest applyForProject(
            long actorId, long projectId, String rawMotivation, String preferredTeamName, Long bookingId) {
        StudentScope student = requireStudentScope(actorId);
        ProjectLock lock = lockProjectForEnrollment(projectId);
        String motivation = requireText(rawMotivation, 10, 1000, "motivation");
        String team = clean(preferredTeamName, 120);

        boolean alreadyEnrolled = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM project_participants
                    WHERE project_id = ? AND student_user_id = ? AND assignment_status IN ('ACTIVE', 'COMPLETED')
                )
                """).params(projectId, actorId).query(Boolean.class).single();
        if (alreadyEnrolled) {
            throw new ResponseStatusException(CONFLICT, "You are already enrolled in this project.");
        }
        if (lock.enrolledCount() >= lock.capacity()) {
            throw new ResponseStatusException(CONFLICT, "This project has reached participant capacity.");
        }
        if (bookingId != null) {
            validateBookingEligibility(bookingId, lock.industryId(), student.collegeId(), actorId, lock.opportunityId());
        }

        var keys = new GeneratedKeyHolder();
        try {
            jdbc.sql("""
                    INSERT INTO project_participation_requests (
                        project_id, industry_id, college_id, department_id, student_user_id,
                        booking_id, motivation, preferred_team_name, status
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'SUBMITTED')
                    """).params(
                    projectId, lock.industryId(), student.collegeId(), student.departmentId(), actorId,
                    bookingId, motivation, team).update(keys);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT, "You already have an active request for this project.");
        }
        long reqId = requireGeneratedId(keys);
        auditProject(lock.industryId(), projectId, actorId, "PROJECT_REQUEST_SUBMIT",
                "Student user " + actorId + " submitted participation request " + reqId);
        return loadParticipationRequestById(reqId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectParticipationRequest withdrawParticipationRequest(long actorId, long requestId) {
        requireStudentScope(actorId);
        String statusStr = jdbc.sql("""
                SELECT status FROM project_participation_requests
                WHERE id = ? AND student_user_id = ?
                FOR UPDATE
                """).params(requestId, actorId).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Project participation request not found."));

        ProjectParticipationStatus current = ProjectParticipationStatus.valueOf(statusStr);
        if (current != ProjectParticipationStatus.SUBMITTED && current != ProjectParticipationStatus.NOMINATED) {
            throw new ResponseStatusException(CONFLICT, "Only pending or nominated requests can be withdrawn.");
        }
        jdbc.sql("UPDATE project_participation_requests SET status = 'WITHDRAWN' WHERE id = ?")
                .param(requestId).update();
        return loadParticipationRequestById(requestId);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ProjectSubmission submitDeliverable(long actorId, long projectId, ProjectSubmissionSave save) {
        requireStudentScope(actorId);
        ProjectLock lock = jdbc.sql("""
                SELECT id, industry_id, opportunity_id, mentor_user_id, mode,
                       capacity, enrolled_count, start_date, deadline, status, title
                FROM industry_projects
                WHERE id = ?
                FOR UPDATE
                """).param(projectId).query(ProjectService::projectLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Project not found."));

        if (!ACTIVE_EXECUTION_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Deliverables cannot be submitted for this project state.");
        }

        Long participantId = jdbc.sql("""
                SELECT id FROM project_participants
                WHERE project_id = ? AND student_user_id = ? AND assignment_status = 'ACTIVE'
                """).params(projectId, actorId).query(Long.class).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN, "You are not an active participant on this project."));

        long milestoneCount = jdbc.sql("SELECT COUNT(*) FROM project_milestones WHERE project_id = ?")
                .param(projectId).query(Long.class).single();
        Long milestoneId = save.milestoneId();
        if (milestoneCount > 0 && milestoneId == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Select the task or milestone for this submission.");
        }
        if (milestoneId != null) {
            MilestoneStatus milestoneStatus = jdbc.sql("""
                    SELECT status FROM project_milestones
                    WHERE id = ? AND project_id = ?
                    FOR UPDATE
                    """).params(milestoneId, projectId).query(MilestoneStatus.class).optional()
                    .orElseThrow(() -> new ResponseStatusException(BAD_REQUEST, "Milestone does not belong to this project."));
            if (milestoneStatus == MilestoneStatus.APPROVED) {
                throw new ResponseStatusException(CONFLICT, "Approved milestones cannot receive new submissions.");
            }
        }

        String textContent = clean(save.textContent(), 5000);
        String repoUrl = validateOptionalUrl(save.repositoryUrl(), "repository URL");
        String demoUrl = validateOptionalUrl(save.demonstrationUrl(), "demonstration URL");
        String notes = clean(save.notes(), 1000);
        ValidatedAttachment attachment = save.attachment();

        if (textContent == null && repoUrl == null && demoUrl == null && attachment == null) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Provide a text report, file attachment, repository link, or demonstration link.");
        }
        if (textContent != null && textContent.length() < 10) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Text submission must be at least 10 characters when provided.");
        }

        int nextRevision = jdbc.sql("""
                SELECT COALESCE(MAX(revision), 0) + 1
                FROM project_submissions
                WHERE project_id = ? AND submitted_by_user_id = ?
                """).params(projectId, actorId).query(Integer.class).single();

        var keys = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO project_submissions (
                    project_id, milestone_id, participant_id, submitted_by_user_id, revision,
                    text_content, report_file_name, report_media_type, report_size_bytes,
                    report_sha256, report_content, repository_url, demonstration_url, notes, status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'SUBMITTED')
                """).params(
                projectId,
                milestoneId,
                participantId,
                actorId,
                nextRevision,
                textContent,
                attachment == null ? null : attachment.fileName(),
                attachment == null ? null : attachment.mediaType(),
                attachment == null ? null : attachment.sizeBytes(),
                attachment == null ? null : attachment.sha256Hex(),
                attachment == null ? null : attachment.content(),
                repoUrl,
                demoUrl,
                notes).update(keys);
        long submissionId = requireGeneratedId(keys);

        if (milestoneId != null) {
            jdbc.sql("UPDATE project_milestones SET status = 'SUBMITTED' WHERE id = ?")
                    .param(milestoneId).update();
        }
        jdbc.sql("UPDATE industry_projects SET status = 'IN_REVIEW' WHERE id = ?")
                .param(projectId).update();

        auditProject(lock.industryId(), projectId, actorId, "PROJECT_SUBMISSION_CREATE",
                "Submitted revision v" + nextRevision + " (submission #" + submissionId + ")");

        if (lock.mentorUserId() != null) {
            notifications.emit(
                    lock.mentorUserId(),
                    "proj-sub-created-" + projectId + "-" + submissionId,
                    NotificationType.SUBMISSION_FEEDBACK,
                    "New project deliverable submitted",
                    lock.title() + " received revision v" + nextRevision + ".",
                    "/industry",
                    "Review Deliverable");
        }
        return loadSubmissionById(projectId, submissionId);
    }

    @Override
    public AttachmentDownload downloadStudentAttachment(long actorId, long projectId, long submissionId) {
        requireStudentScope(actorId);
        ProjectRow row = findProjectRow(projectId);
        Optional<String> callerTeam = jdbc.sql("""
                SELECT COALESCE(team_name, '')
                FROM project_participants
                WHERE project_id = ? AND student_user_id = ? AND assignment_status IN ('ACTIVE', 'COMPLETED')
                LIMIT 1
                """).params(projectId, actorId).query(String.class).optional();
        if (callerTeam.isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN, "You are not assigned to this project.");
        }
        if (row.mode() == ProjectMode.INDIVIDUAL) {
            boolean ownsSubmission = jdbc.sql("""
                    SELECT EXISTS(
                        SELECT 1 FROM project_submissions
                        WHERE id = ? AND project_id = ? AND submitted_by_user_id = ?
                    )
                    """).params(submissionId, projectId, actorId).query(Boolean.class).single();
            if (!ownsSubmission) {
                throw new ResponseStatusException(FORBIDDEN, "Attachment belongs to another student.");
            }
        } else {
            String normalizedTeam = callerTeam.get().strip().toLowerCase(Locale.ROOT);
            if (!normalizedTeam.isEmpty()) {
                boolean sameTeamOrOwn = jdbc.sql("""
                        SELECT EXISTS(
                            SELECT 1 FROM project_submissions ps
                            JOIN project_participants pp ON pp.id = ps.participant_id
                            WHERE ps.id = ? AND ps.project_id = ?
                              AND (ps.submitted_by_user_id = ?
                                   OR (pp.team_name IS NOT NULL AND LOWER(TRIM(pp.team_name)) = ?))
                        )
                        """).params(submissionId, projectId, actorId, normalizedTeam).query(Boolean.class).single();
                if (!sameTeamOrOwn) {
                    throw new ResponseStatusException(FORBIDDEN, "Attachment belongs to another team.");
                }
            }
        }
        return loadSubmissionAttachment(projectId, submissionId);
    }

    @Override
    public ProjectPage<Project> listAdminProjects(long actorId, ProjectFilters filters) {
        requireAdminScope(actorId);
        Long industryId = parsePositiveLongFilter(filters.industryId(), "industryId");
        if (industryId != null) {
            return queryProjects("p.industry_id = ?", List.of(industryId), filters, true, null, null);
        }
        return queryProjects("1 = 1", List.of(), filters, true, null, null);
    }

    @Override
    public Project getAdminProject(long actorId, long projectId) {
        requireAdminScope(actorId);
        return hydrateProject(findProjectRow(projectId), true, null, null);
    }

    private ProjectPage<Project> queryProjects(
            String basePredicate, List<Object> baseParams, ProjectFilters filters,
            boolean hydrateDetails, Long studentOnlyUserId, CollegeScope collegeScope) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");
        String status = parseEnumFilter(filters.status(), ProjectStatus.class, "project status");
        Long opportunityId = parsePositiveLongFilter(filters.opportunityId(), "opportunityId");

        StringBuilder where = new StringBuilder(" WHERE ").append(basePredicate);
        List<Object> params = new ArrayList<>(baseParams);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append("""
                     AND (LOWER(p.title) LIKE LOWER(?)
                          OR LOWER(p.description) LIKE LOWER(?)
                          OR LOWER(ind.name) LIKE LOWER(?)
                          OR LOWER(COALESCE(opp.title, '')) LIKE LOWER(?))
                    """);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND p.exposure_type = ?");
            params.add(exposureType);
        }
        if (!status.isEmpty()) {
            where.append(" AND p.status = ?");
            params.add(status);
        }
        if (opportunityId != null) {
            where.append(" AND p.opportunity_id = ?");
            params.add(opportunityId);
        }

        long total = jdbc.sql("""
                SELECT COUNT(*)
                FROM industry_projects p
                JOIN organizations ind ON ind.id = p.industry_id
                LEFT JOIN industry_opportunities opp ON opp.id = p.opportunity_id
                """ + where).params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);

        List<ProjectRow> rows = jdbc.sql(PROJECT_SELECT + where + " ORDER BY p.deadline ASC, p.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(ProjectService::projectRow).list();
        List<Project> items = rows.stream()
                .map(row -> hydrateProject(row, hydrateDetails, studentOnlyUserId, collegeScope))
                .toList();
        return new ProjectPage<>(items, total, page, size);
    }

    private ProjectPage<ProjectParticipationRequest> queryParticipationRequests(
            String basePredicate, List<Object> baseParams, ProjectFilters filters) {
        int page = clampPage(filters.page());
        int size = clampSize(filters.size(), 10);
        String search = normalizedSearch(filters.search());
        String status = parseEnumFilter(filters.status(), ProjectParticipationStatus.class, "request status");
        String exposureType = parseEnumFilter(filters.exposureType(), ExposureType.class, "exposure type");

        StringBuilder where = new StringBuilder(" WHERE ").append(basePredicate);
        List<Object> params = new ArrayList<>(baseParams);
        if (!search.isEmpty()) {
            String pattern = "%" + search + "%";
            where.append("""
                     AND (LOWER(p.title) LIKE LOWER(?)
                          OR LOWER(reg.display_name) LIKE LOWER(?)
                          OR LOWER(COALESCE(prof.roll_number, '')) LIKE LOWER(?))
                    """);
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (!status.isEmpty()) {
            where.append(" AND pr.status = ?");
            params.add(status);
        }
        if (!exposureType.isEmpty()) {
            where.append(" AND p.exposure_type = ?");
            params.add(exposureType);
        }

        long total = jdbc.sql("""
                SELECT COUNT(*)
                FROM project_participation_requests pr
                JOIN industry_projects p ON p.id = pr.project_id
                JOIN account_registrations reg ON reg.organization_id = pr.college_id AND reg.user_id = pr.student_user_id
                LEFT JOIN college_student_profiles prof
                    ON prof.student_user_id = pr.student_user_id AND prof.college_id = pr.college_id
                """ + where).params(params.toArray()).query(Long.class).single();

        List<Object> pageParams = new ArrayList<>(params);
        pageParams.add(size);
        pageParams.add((long) page * size);

        List<ProjectParticipationRequest> items = jdbc.sql(
                PARTICIPATION_REQUEST_SELECT + where + " ORDER BY pr.created_at DESC, pr.id DESC LIMIT ? OFFSET ?")
                .params(pageParams.toArray()).query(ProjectService::participationRequestRow).list();
        return new ProjectPage<>(items, total, page, size);
    }

    private Project hydrateProject(
            ProjectRow row, boolean includeAssignedDetails, Long studentOnlyUserId, CollegeScope collegeScope) {
        List<ProjectMilestone> milestones = jdbc.sql("""
                SELECT id, sequence_no, title, description,
                       DATE_FORMAT(due_date, '%Y-%m-%d') AS due_date, status
                FROM project_milestones
                WHERE project_id = ?
                ORDER BY sequence_no ASC, id ASC
                """).param(row.id()).query(ProjectService::milestoneRow).list();

        if (!includeAssignedDetails) {
            return new Project(
                    row.id(), row.title(), row.description(), row.opportunityId(), row.opportunityTitle(),
                    row.exposureType(), row.industryId(), row.industryName(), row.mentorUserId(),
                    row.mentorName(), row.mentorEmail(), row.mode(), row.teamName(), row.objectives(),
                    row.requirements(), row.submissionInstructions(), row.capacity(), row.enrolledCount(),
                    row.startDate(), row.deadline(), row.progressPercent(), row.status(),
                    List.of(), milestones, List.of(), List.of(), row.updatedAt());
        }

        StringBuilder partSql = new StringBuilder("""
                SELECT pp.student_user_id AS user_id, reg.display_name AS name, stu.email_normalized AS email,
                       prof.roll_number, col.name AS college_name, dept.name AS department_name, pp.team_name
                FROM project_participants pp
                JOIN account_registrations reg ON reg.organization_id = pp.college_id AND reg.user_id = pp.student_user_id
                JOIN users stu ON stu.id = pp.student_user_id
                JOIN organizations col ON col.id = pp.college_id
                LEFT JOIN college_student_profiles prof
                    ON prof.student_user_id = pp.student_user_id AND prof.college_id = pp.college_id
                LEFT JOIN college_departments dept
                    ON dept.id = COALESCE(pp.department_id, prof.department_id) AND dept.college_id = pp.college_id
                WHERE pp.project_id = ? AND pp.assignment_status IN ('ACTIVE', 'COMPLETED')
                """);
        List<Object> partParams = new ArrayList<>();
        partParams.add(row.id());
        if (studentOnlyUserId != null && row.mode() == ProjectMode.INDIVIDUAL) {
            partSql.append(" AND pp.student_user_id = ?");
            partParams.add(studentOnlyUserId);
        }
        if (collegeScope != null) {
            partSql.append(" AND pp.college_id = ?");
            partParams.add(collegeScope.collegeId());
            if (collegeScope.departmentId() != null) {
                partSql.append(" AND pp.department_id = ?");
                partParams.add(collegeScope.departmentId());
            }
        }
        partSql.append(" ORDER BY reg.display_name ASC, pp.student_user_id ASC");
        List<ProjectParticipant> participants = jdbc.sql(partSql.toString())
                .params(partParams.toArray()).query(ProjectParticipant.class).list();

        StringBuilder subSql = new StringBuilder("""
                SELECT ps.id, ps.project_id, ps.milestone_id, pm.title AS milestone_title,
                       ps.revision, ps.text_content, ps.report_file_name,
                       ps.repository_url, ps.demonstration_url, ps.notes, ps.status,
                       COALESCE(sreg.display_name, su.email_normalized) AS submitted_by_name,
                       DATE_FORMAT(ps.submitted_at, '%Y-%m-%dT%H:%i:%sZ') AS submitted_at
                FROM project_submissions ps
                JOIN project_participants pp ON pp.id = ps.participant_id
                JOIN users su ON su.id = ps.submitted_by_user_id
                LEFT JOIN account_registrations sreg
                    ON sreg.organization_id = pp.college_id AND sreg.user_id = ps.submitted_by_user_id
                LEFT JOIN project_milestones pm ON pm.id = ps.milestone_id
                WHERE ps.project_id = ?
                """);
        List<Object> subParams = new ArrayList<>();
        subParams.add(row.id());
        if (studentOnlyUserId != null && row.mode() == ProjectMode.INDIVIDUAL) {
            subSql.append(" AND ps.submitted_by_user_id = ?");
            subParams.add(studentOnlyUserId);
        }
        if (collegeScope != null) {
            subSql.append(" AND pp.college_id = ?");
            subParams.add(collegeScope.collegeId());
            if (collegeScope.departmentId() != null) {
                subSql.append(" AND pp.department_id = ?");
                subParams.add(collegeScope.departmentId());
            }
        }
        subSql.append(" ORDER BY ps.submitted_at DESC, ps.revision DESC, ps.id DESC");
        List<SubmissionRow> subRows = jdbc.sql(subSql.toString())
                .params(subParams.toArray()).query(ProjectService::submissionRow).list();

        Map<Long, List<ProjectFeedback>> feedbackBySub = new LinkedHashMap<>();
        List<ProjectFeedback> visibleFeedback = new ArrayList<>();
        if (!subRows.isEmpty()) {
            List<Long> subIds = subRows.stream().map(SubmissionRow::id).toList();
            String placeholders = String.join(",", Collections.nCopies(subIds.size(), "?"));
            List<FeedbackRow> fbRows = jdbc.sql("""
                    SELECT pf.id, pf.submission_id,
                           COALESCE(freg.display_name, fu.email_normalized) AS author_name,
                           pf.author_role, pf.comment, pf.revision_requested,
                           DATE_FORMAT(pf.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at
                    FROM project_feedback pf
                    JOIN users fu ON fu.id = pf.author_user_id
                    LEFT JOIN account_registrations freg ON freg.user_id = pf.author_user_id
                    WHERE pf.submission_id IN (""" + placeholders + """
                    )
                    ORDER BY pf.created_at DESC, pf.id DESC
                    """).params(subIds.toArray()).query(ProjectService::feedbackRow).list();
            for (FeedbackRow fbRow : fbRows) {
                ProjectFeedback fb = new ProjectFeedback(
                        fbRow.id(), fbRow.authorName(), fbRow.authorRole(),
                        fbRow.comment(), fbRow.revisionRequested(), fbRow.createdAt());
                feedbackBySub.computeIfAbsent(fbRow.submissionId(), k -> new ArrayList<>()).add(fb);
                visibleFeedback.add(fb);
            }
        }

        List<ProjectSubmission> submissions = subRows.stream()
                .map(s -> new ProjectSubmission(
                        s.id(), s.projectId(), s.milestoneId(), s.milestoneTitle(),
                        s.revision(), s.textContent(), s.reportFileName(), s.repositoryUrl(),
                        s.demonstrationUrl(), s.notes(), s.status(), s.submittedByName(),
                        s.submittedAt(), List.copyOf(feedbackBySub.getOrDefault(s.id(), List.of()))))
                .toList();

        return new Project(
                row.id(), row.title(), row.description(), row.opportunityId(), row.opportunityTitle(),
                row.exposureType(), row.industryId(), row.industryName(), row.mentorUserId(),
                row.mentorName(), row.mentorEmail(), row.mode(), row.teamName(), row.objectives(),
                row.requirements(), row.submissionInstructions(), row.capacity(), row.enrolledCount(),
                row.startDate(), row.deadline(), row.progressPercent(), row.status(),
                participants, milestones, submissions, List.copyOf(visibleFeedback), row.updatedAt());
    }

    private ProjectSubmission loadSubmissionById(long projectId, long submissionId) {
        SubmissionRow s = jdbc.sql("""
                SELECT ps.id, ps.project_id, ps.milestone_id, pm.title AS milestone_title,
                       ps.revision, ps.text_content, ps.report_file_name,
                       ps.repository_url, ps.demonstration_url, ps.notes, ps.status,
                       COALESCE(sreg.display_name, su.email_normalized) AS submitted_by_name,
                       DATE_FORMAT(ps.submitted_at, '%Y-%m-%dT%H:%i:%sZ') AS submitted_at
                FROM project_submissions ps
                JOIN project_participants pp ON pp.id = ps.participant_id
                JOIN users su ON su.id = ps.submitted_by_user_id
                LEFT JOIN account_registrations sreg
                    ON sreg.organization_id = pp.college_id AND sreg.user_id = ps.submitted_by_user_id
                LEFT JOIN project_milestones pm ON pm.id = ps.milestone_id
                WHERE ps.id = ? AND ps.project_id = ?
                """).params(submissionId, projectId).query(ProjectService::submissionRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Submission not found."));

        List<ProjectFeedback> feedback = jdbc.sql("""
                SELECT pf.id,
                       COALESCE(freg.display_name, fu.email_normalized) AS author_name,
                       pf.author_role, pf.comment, pf.revision_requested,
                       DATE_FORMAT(pf.created_at, '%Y-%m-%dT%H:%i:%sZ') AS created_at
                FROM project_feedback pf
                JOIN users fu ON fu.id = pf.author_user_id
                LEFT JOIN account_registrations freg ON freg.user_id = pf.author_user_id
                WHERE pf.submission_id = ?
                ORDER BY pf.created_at DESC, pf.id DESC
                """).param(submissionId).query((row, n) -> new ProjectFeedback(
                row.getLong("id"), row.getString("author_name"), row.getString("author_role"),
                row.getString("comment"), row.getBoolean("revision_requested"), row.getString("created_at")))
                .list();

        return new ProjectSubmission(
                s.id(), s.projectId(), s.milestoneId(), s.milestoneTitle(),
                s.revision(), s.textContent(), s.reportFileName(), s.repositoryUrl(),
                s.demonstrationUrl(), s.notes(), s.status(), s.submittedByName(),
                s.submittedAt(), feedback);
    }

    private AttachmentDownload loadSubmissionAttachment(long projectId, long submissionId) {
        return jdbc.sql("""
                SELECT report_file_name, report_media_type, report_content
                FROM project_submissions
                WHERE id = ? AND project_id = ?
                """).params(submissionId, projectId).query((row, n) -> {
            byte[] bytes = row.getBytes("report_content");
            String fileName = row.getString("report_file_name");
            String mediaType = row.getString("report_media_type");
            if (bytes == null || bytes.length == 0 || fileName == null || mediaType == null) {
                throw new ResponseStatusException(NOT_FOUND, "No attachment recorded for this submission.");
            }
            return new AttachmentDownload(fileName, mediaType, bytes);
        }).optional().orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Submission not found."));
    }

    private ProjectParticipationRequest loadParticipationRequestById(long requestId) {
        return jdbc.sql(PARTICIPATION_REQUEST_SELECT + " WHERE pr.id = ?")
                .param(requestId).query(ProjectService::participationRequestRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Participation request not found."));
    }

    private ValidatedProjectData validateProjectSave(long industryId, ProjectSave save, ProjectLock existing) {
        if (save == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Project payload is required.");
        }
        String title = requireText(save.title(), 3, 160, "project title");
        String description = requireText(save.description(), 10, 2000, "description");
        ProjectMode mode = save.mode() == null ? ProjectMode.INDIVIDUAL : save.mode();
        String teamName = mode == ProjectMode.TEAM
                ? requireText(save.teamName(), 2, 120, "team name")
                : clean(save.teamName(), 120);
        String objectives = requireText(save.objectives(), 10, 1500, "objectives");
        String requirements = clean(save.requirements(), 1500);
        String instructions = clean(save.submissionInstructions(), 1000);

        LocalDate startDate = parseIsoDate(save.startDate(), "start date");
        LocalDate deadline = parseIsoDate(save.deadline(), "deadline");
        if (deadline.isBefore(startDate)) {
            throw new ResponseStatusException(BAD_REQUEST, "Project deadline must be on or after the start date.");
        }

        int defaultCap = mode == ProjectMode.TEAM ? 5 : 1;
        int capacity = save.capacity() != null
                ? save.capacity()
                : (existing != null ? existing.capacity() : defaultCap);
        if (capacity < 1 || capacity > 500) {
            throw new ResponseStatusException(BAD_REQUEST, "Project capacity must be between 1 and 500.");
        }
        if (existing != null && capacity < existing.enrolledCount()) {
            throw new ResponseStatusException(CONFLICT,
                    "Project capacity cannot be reduced below current enrolled participants (" + existing.enrolledCount() + ").");
        }

        Long opportunityId = save.opportunityId();
        ExposureType exposureType = save.exposureType() != null ? save.exposureType() : ExposureType.LIVE_INDUSTRY_PROJECT;
        if (opportunityId != null) {
            ExposureType oppType = jdbc.sql("""
                    SELECT exposure_type FROM industry_opportunities
                    WHERE id = ? AND industry_id = ? AND status <> 'ARCHIVED'
                    """).params(opportunityId, industryId).query(ExposureType.class).optional()
                    .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Opportunity not found in this industry."));
            if (save.exposureType() != null && save.exposureType() != oppType) {
                throw new ResponseStatusException(BAD_REQUEST, "Project exposure type must match linked opportunity.");
            }
            exposureType = oppType;
        }

        Long mentorUserId = save.mentorUserId();
        if (mentorUserId != null) {
            validateEligibleMentor(industryId, mentorUserId);
        }

        return new ValidatedProjectData(
                title, description, opportunityId, exposureType, mode, teamName,
                mentorUserId, objectives, requirements, instructions, capacity, startDate, deadline);
    }

    private long insertMilestoneInternal(
            long projectId, int sequenceNo, MilestoneSave save, LocalDate projectStart, LocalDate projectDeadline) {
        if (save == null) {
            throw new ResponseStatusException(BAD_REQUEST, "Milestone payload is required.");
        }
        if (sequenceNo < 1 || sequenceNo > 100) {
            throw new ResponseStatusException(BAD_REQUEST, "Milestone sequence number must be between 1 and 100.");
        }
        String title = requireText(save.title(), 3, 160, "milestone title");
        String description = clean(save.description(), 1000);
        LocalDate dueDate = save.dueDate() == null || save.dueDate().isBlank()
                ? null
                : parseIsoDate(save.dueDate(), "milestone due date");
        if (dueDate != null && (dueDate.isBefore(projectStart) || dueDate.isAfter(projectDeadline))) {
            throw new ResponseStatusException(BAD_REQUEST, "Milestone due date must fall between project start and deadline.");
        }

        var keys = new GeneratedKeyHolder();
        try {
            jdbc.sql("""
                    INSERT INTO project_milestones (project_id, sequence_no, title, description, due_date, status)
                    VALUES (?, ?, ?, ?, ?, 'PENDING')
                    """).params(
                    projectId, sequenceNo, title, description,
                    dueDate == null ? null : Date.valueOf(dueDate)).update(keys);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT, "Milestone sequence number " + sequenceNo + " already exists.");
        }
        return requireGeneratedId(keys);
    }

    private void enrollParticipantLocked(
            ProjectLock lock, StudentScope student, long actorId,
            Long requestId, Long bookingId, String teamName) {
        if (lock.enrolledCount() >= lock.capacity()) {
            throw new ResponseStatusException(CONFLICT, "Project participant capacity reached.");
        }
        String resolvedTeam = clean(teamName, 120);
        try {
            jdbc.sql("""
                    INSERT INTO project_participants (
                        project_id, industry_id, college_id, department_id, student_user_id,
                        participation_request_id, booking_id, team_name, assignment_status, assigned_by
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'ACTIVE', ?)
                    """).params(
                    lock.id(), lock.industryId(), student.collegeId(), student.departmentId(), student.studentUserId(),
                    requestId, bookingId, resolvedTeam, actorId).update();
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT, "Student is already enrolled in this project.");
        }
        syncEnrolledCount(lock.id());

        notifications.emit(
                student.studentUserId(),
                "proj-assign-stu-" + lock.id() + "-" + student.studentUserId(),
                NotificationType.PROJECT_ASSIGNMENT,
                "Assigned to industry project",
                lock.title(),
                "/student",
                "Open Project");
        if (lock.mentorUserId() != null) {
            notifications.emit(
                    lock.mentorUserId(),
                    "proj-assign-mentor-stu-" + lock.id() + "-" + student.studentUserId(),
                    NotificationType.PROJECT_ASSIGNMENT,
                    "Student assigned to your project",
                    student.fullName() + " assigned to " + lock.title() + ".",
                    "/industry",
                    "View Project");
        }
    }

    private void syncEnrolledCount(long projectId) {
        jdbc.sql("""
                UPDATE industry_projects
                SET enrolled_count = (
                    SELECT COUNT(*) FROM project_participants
                    WHERE project_id = ? AND assignment_status IN ('ACTIVE', 'COMPLETED')
                )
                WHERE id = ?
                """).params(projectId, projectId).update();
    }

    private void recalculateProjectStateAndProgress(long projectId, ProjectStatus currentStatus, boolean milestoneOnly) {
        long totalMilestones = jdbc.sql("SELECT COUNT(*) FROM project_milestones WHERE project_id = ?")
                .param(projectId).query(Long.class).single();
        int progress;
        if (totalMilestones > 0) {
            long approvedMilestones = jdbc.sql("""
                    SELECT COUNT(*) FROM project_milestones
                    WHERE project_id = ? AND status = 'APPROVED'
                    """).param(projectId).query(Long.class).single();
            progress = (int) Math.min(100, Math.round((approvedMilestones * 100.0) / totalMilestones));
        } else {
            long activeParticipants = jdbc.sql("""
                    SELECT COUNT(*) FROM project_participants
                    WHERE project_id = ? AND assignment_status IN ('ACTIVE', 'COMPLETED')
                    """).param(projectId).query(Long.class).single();
            if (activeParticipants == 0) {
                progress = 0;
            } else {
                long participantsApproved = jdbc.sql("""
                        SELECT COUNT(DISTINCT submitted_by_user_id) FROM project_submissions
                        WHERE project_id = ? AND status = 'APPROVED'
                        """).param(projectId).query(Long.class).single();
                progress = (int) Math.min(100, Math.round((participantsApproved * 100.0) / activeParticipants));
            }
        }

        if (milestoneOnly || currentStatus == ProjectStatus.DRAFT) {
            jdbc.sql("UPDATE industry_projects SET progress_percent = ? WHERE id = ?")
                    .params(progress, projectId).update();
            return;
        }

        boolean hasSubmitted = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM project_submissions
                    WHERE project_id = ? AND status IN ('SUBMITTED', 'UNDER_REVIEW')
                )
                """).param(projectId).query(Boolean.class).single();
        boolean hasRevisionRequested = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM project_submissions ps
                    WHERE ps.project_id = ? AND ps.status = 'REVISION_REQUESTED'
                      AND NOT EXISTS (
                          SELECT 1 FROM project_submissions newer
                          WHERE newer.project_id = ps.project_id
                            AND newer.submitted_by_user_id = ps.submitted_by_user_id
                            AND COALESCE(newer.milestone_id, 0) = COALESCE(ps.milestone_id, 0)
                            AND newer.revision > ps.revision
                            AND newer.status IN ('SUBMITTED', 'UNDER_REVIEW', 'APPROVED')
                      )
                )
                """).param(projectId).query(Boolean.class).single();

        ProjectStatus nextStatus = hasSubmitted
                ? ProjectStatus.IN_REVIEW
                : (hasRevisionRequested ? ProjectStatus.REVISION_REQUESTED : ProjectStatus.ACTIVE);

        jdbc.sql("UPDATE industry_projects SET progress_percent = ?, status = ? WHERE id = ?")
                .params(progress, nextStatus.name(), projectId).update();
    }

    private void validateEligibleMentor(long industryId, long mentorUserId) {
        boolean valid = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM users u
                    JOIN account_registrations a ON a.user_id = u.id
                        AND a.organization_id = ? AND a.verified_at IS NOT NULL
                    JOIN industry_staff s ON s.industry_id = ? AND s.user_id = u.id
                        AND s.is_active = TRUE AND s.role_code IN ('INDUSTRY_MENTOR', 'INDUSTRY_SUPERVISOR')
                    WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                )
                """).params(industryId, industryId, mentorUserId).query(Boolean.class).single();
        if (!valid) {
            throw new ResponseStatusException(BAD_REQUEST,
                    "Mentor must be an active verified staff member of this industry.");
        }
    }

    private void validateBookingEligibility(
            long bookingId, long industryId, long collegeId, long studentUserId, Long opportunityId) {
        String oppPredicate = opportunityId == null ? "" : " AND b.opportunity_id = ?";
        List<Object> params = new ArrayList<>(List.of(bookingId, industryId, collegeId, studentUserId));
        if (opportunityId != null) params.add(opportunityId);

        boolean valid = jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM bookings b
                    JOIN booking_participants bp ON bp.booking_id = b.id
                        AND bp.student_user_id = ? AND bp.is_active = TRUE
                    WHERE b.id = ? AND b.industry_id = ? AND b.college_id = ?
                      AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                """ + oppPredicate + ")").params(
                opportunityId == null
                        ? new Object[]{studentUserId, bookingId, industryId, collegeId}
                        : new Object[]{studentUserId, bookingId, industryId, collegeId, opportunityId})
                .query(Boolean.class).single();
        if (!valid) {
            throw new ResponseStatusException(CONFLICT,
                    "Booking must be confirmed or completed with this student as an active participant.");
        }
    }

    private boolean hasEligibleOpportunityBooking(
            long opportunityId, long industryId, long collegeId, long studentUserId) {
        return jdbc.sql("""
                SELECT EXISTS(
                    SELECT 1 FROM bookings b
                    JOIN booking_participants bp ON bp.booking_id = b.id
                        AND bp.student_user_id = ? AND bp.is_active = TRUE
                    WHERE b.opportunity_id = ? AND b.industry_id = ? AND b.college_id = ?
                      AND b.booking_status IN ('CONFIRMED', 'COMPLETED')
                )
                """).params(studentUserId, opportunityId, industryId, collegeId).query(Boolean.class).single();
    }

    private ProjectLock lockIndustryProject(long industryId, long projectId) {
        return jdbc.sql("""
                SELECT id, industry_id, opportunity_id, mentor_user_id, mode,
                       capacity, enrolled_count, start_date, deadline, status, title
                FROM industry_projects
                WHERE id = ? AND industry_id = ?
                FOR UPDATE
                """).params(projectId, industryId).query(ProjectService::projectLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Project not found in this industry."));
    }

    private ProjectLock lockProjectForEnrollment(long projectId) {
        ProjectLock lock = jdbc.sql("""
                SELECT id, industry_id, opportunity_id, mentor_user_id, mode,
                       capacity, enrolled_count, start_date, deadline, status, title
                FROM industry_projects
                WHERE id = ?
                FOR UPDATE
                """).param(projectId).query(ProjectService::projectLockRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Project not found."));
        if (!ACTIVE_EXECUTION_STATUSES.contains(lock.status())) {
            throw new ResponseStatusException(CONFLICT, "Project is not open for enrollment.");
        }
        return lock;
    }

    private ProjectRow findProjectRow(long projectId) {
        return jdbc.sql(PROJECT_SELECT + " WHERE p.id = ?").param(projectId)
                .query(ProjectService::projectRow).optional()
                .orElseThrow(() -> new ResponseStatusException(NOT_FOUND, "Project not found."));
    }

    private IndustryScope requireIndustryScope(long actorId) {
        List<IndustryRoleRow> rows = jdbc.sql("""
                SELECT a.organization_id AS industry_id, r.code, s.role_code AS staff_role, s.is_active AS staff_active
                FROM users u
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'INDUSTRY'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id
                LEFT JOIN industry_staff s ON s.industry_id = o.id AND s.user_id = u.id AND s.role_code = r.code
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                """).param(actorId).query((row, n) -> new IndustryRoleRow(
                row.getLong("industry_id"),
                row.getString("code"),
                row.getBoolean("staff_active"))).list();
        if (rows.isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN);
        }
        long industryId = rows.getFirst().industryId();
        boolean admin = rows.stream().anyMatch(r -> "INDUSTRY_ADMIN".equals(r.code()));
        boolean supervisor = rows.stream().anyMatch(r -> "INDUSTRY_SUPERVISOR".equals(r.code()) && r.staffActive());
        boolean mentor = rows.stream().anyMatch(r -> "INDUSTRY_MENTOR".equals(r.code()) && r.staffActive());
        if (!admin && !supervisor && !mentor) {
            throw new ResponseStatusException(FORBIDDEN);
        }
        return new IndustryScope(industryId, admin, supervisor, mentor);
    }

    private IndustryScope requireIndustryManagerScope(long actorId) {
        IndustryScope scope = requireIndustryScope(actorId);
        if (!scope.canManage()) {
            throw new ResponseStatusException(FORBIDDEN,
                    "Industry administrator or supervisor authority is required.");
        }
        return scope;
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
        if (rows.isEmpty()) {
            throw new ResponseStatusException(FORBIDDEN);
        }
        long collegeId = rows.getFirst().collegeId();
        boolean collegeAdmin = rows.stream().anyMatch(r -> "COLLEGE_ADMIN".equals(r.code()));
        Long departmentId = collegeAdmin ? null : rows.stream()
                .filter(r -> "FACULTY_COORDINATOR".equals(r.code()))
                .map(CollegeRoleRow::departmentId)
                .filter(Objects::nonNull)
                .findFirst().orElse(null);
        boolean faculty = rows.stream().anyMatch(r -> "FACULTY_COORDINATOR".equals(r.code()));
        if (!collegeAdmin && (!faculty || departmentId == null)) {
            throw new ResponseStatusException(FORBIDDEN);
        }
        return new CollegeScope(collegeId, departmentId);
    }

    private StudentScope requireStudentScope(long actorId) {
        return jdbc.sql("""
                SELECT u.id AS student_user_id, a.organization_id AS college_id,
                       p.department_id, a.display_name AS full_name,
                       u.email_normalized AS email, p.roll_number
                FROM users u
                JOIN user_roles ur ON ur.user_id = u.id
                JOIN roles r ON r.id = ur.role_id AND r.code = 'STUDENT'
                JOIN account_registrations a ON a.user_id = u.id AND a.verified_at IS NOT NULL
                JOIN organizations o ON o.id = a.organization_id AND o.kind = 'COLLEGE'
                    AND o.verified_at IS NOT NULL AND o.suspended_at IS NULL
                LEFT JOIN college_student_profiles p
                    ON p.student_user_id = u.id AND p.college_id = o.id
                WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified_at IS NOT NULL
                """).param(actorId).query((row, n) -> new StudentScope(
                row.getLong("student_user_id"),
                row.getLong("college_id"),
                row.getObject("department_id", Long.class),
                row.getString("full_name"),
                row.getString("email"),
                row.getString("roll_number"))).optional()
                .orElseThrow(() -> new ResponseStatusException(FORBIDDEN,
                        "Active college-verified student account is required."));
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
        if (!isAdmin) {
            throw new ResponseStatusException(FORBIDDEN);
        }
    }

    private void notifyMentorAssigned(long projectId, String title, long mentorUserId) {
        notifications.emit(
                mentorUserId,
                "proj-mentor-" + projectId + "-" + mentorUserId,
                NotificationType.PROJECT_ASSIGNMENT,
                "Assigned as project mentor",
                "You were assigned to mentor industry project '" + truncate(title, 120) + "'.",
                "/industry",
                "View Project");
    }

    private void auditProject(long industryId, long projectId, long actorId, String action, String details) {
        String safeDetails = clean(details, 500);
        jdbc.sql("INSERT INTO project_audit_events (project_id, actor_id, action, details) VALUES (?, ?, ?, ?)")
                .params(projectId, actorId, action, safeDetails).update();
        jdbc.sql("""
                INSERT INTO industry_audit_events (industry_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, 'PROJECT', ?, ?)
                """).params(industryId, actorId, action, projectId, safeDetails).update();
    }

    private void auditCollege(long collegeId, long actorId, String action, String targetType, long targetId, String details) {
        jdbc.sql("""
                INSERT INTO college_audit_events (college_id, actor_id, action, target_type, target_id, details)
                VALUES (?, ?, ?, ?, ?, ?)
                """).params(collegeId, actorId, action, targetType, targetId, clean(details, 500)).update();
    }

    private static ProjectRow projectRow(ResultSet row, int n) throws SQLException {
        return new ProjectRow(
                row.getLong("id"),
                row.getString("title"),
                row.getString("description"),
                row.getObject("opportunity_id", Long.class),
                row.getString("opportunity_title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getObject("mentor_user_id", Long.class),
                row.getString("mentor_name"),
                row.getString("mentor_email"),
                ProjectMode.valueOf(row.getString("mode")),
                row.getString("team_name"),
                row.getString("objectives"),
                row.getString("requirements"),
                row.getString("submission_instructions"),
                row.getInt("capacity"),
                row.getInt("enrolled_count"),
                row.getString("start_date"),
                row.getString("deadline"),
                row.getObject("progress_percent", Integer.class),
                ProjectStatus.valueOf(row.getString("status")),
                row.getString("updated_at"));
    }

    private static ProjectLock projectLockRow(ResultSet row, int n) throws SQLException {
        return new ProjectLock(
                row.getLong("id"),
                row.getLong("industry_id"),
                row.getObject("opportunity_id", Long.class),
                row.getObject("mentor_user_id", Long.class),
                ProjectMode.valueOf(row.getString("mode")),
                row.getInt("capacity"),
                row.getInt("enrolled_count"),
                row.getDate("start_date").toLocalDate(),
                row.getDate("deadline").toLocalDate(),
                ProjectStatus.valueOf(row.getString("status")),
                row.getString("title"));
    }

    private static ProjectMilestone milestoneRow(ResultSet row, int n) throws SQLException {
        return new ProjectMilestone(
                row.getLong("id"),
                row.getInt("sequence_no"),
                row.getString("title"),
                row.getString("description"),
                row.getString("due_date"),
                MilestoneStatus.valueOf(row.getString("status")));
    }

    private static SubmissionRow submissionRow(ResultSet row, int n) throws SQLException {
        return new SubmissionRow(
                row.getLong("id"),
                row.getLong("project_id"),
                row.getObject("milestone_id", Long.class),
                row.getString("milestone_title"),
                row.getInt("revision"),
                row.getString("text_content"),
                row.getString("report_file_name"),
                row.getString("repository_url"),
                row.getString("demonstration_url"),
                row.getString("notes"),
                SubmissionStatus.valueOf(row.getString("status")),
                row.getString("submitted_by_name"),
                row.getString("submitted_at"));
    }

    private static FeedbackRow feedbackRow(ResultSet row, int n) throws SQLException {
        return new FeedbackRow(
                row.getLong("id"),
                row.getLong("submission_id"),
                row.getString("author_name"),
                row.getString("author_role"),
                row.getString("comment"),
                row.getBoolean("revision_requested"),
                row.getString("created_at"));
    }

    private static ProjectParticipationRequest participationRequestRow(ResultSet row, int n) throws SQLException {
        return new ProjectParticipationRequest(
                row.getLong("id"),
                row.getLong("project_id"),
                row.getString("project_title"),
                ExposureType.valueOf(row.getString("exposure_type")),
                row.getLong("industry_id"),
                row.getString("industry_name"),
                row.getLong("college_id"),
                row.getString("college_name"),
                row.getObject("department_id", Long.class),
                row.getString("department_name"),
                row.getLong("student_user_id"),
                row.getString("student_name"),
                row.getString("student_email"),
                row.getString("roll_number"),
                row.getObject("booking_id", Long.class),
                row.getString("motivation"),
                row.getString("preferred_team_name"),
                ProjectParticipationStatus.valueOf(row.getString("status")),
                row.getString("reviewer_remarks"),
                row.getString("reviewed_at"),
                row.getString("created_at"),
                row.getString("updated_at"));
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

    private static String validateOptionalUrl(String raw, String label) {
        String trimmed = clean(raw, 500);
        if (trimmed == null) return null;
        try {
            URI uri = URI.create(trimmed);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((!"http".equals(scheme) && !"https".equals(scheme)) || uri.getHost() == null) {
                throw new ResponseStatusException(BAD_REQUEST, "Enter a valid http:// or https:// " + label + ".");
            }
            return trimmed;
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(BAD_REQUEST, "Enter a valid http:// or https:// " + label + ".");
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

    private static String normalizedSearch(String raw) {
        return raw == null ? "" : raw.strip();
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
        if (key == null) {
            throw new IllegalStateException("Expected generated primary key.");
        }
        return key.longValue();
    }

    private static String truncate(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    private record IndustryRoleRow(long industryId, String code, boolean staffActive) {}

    private record IndustryScope(long industryId, boolean admin, boolean supervisor, boolean mentor) {
        boolean canManage() {
            return admin || supervisor;
        }

        String primaryRole() {
            if (admin) return "INDUSTRY_ADMIN";
            if (supervisor) return "INDUSTRY_SUPERVISOR";
            return "INDUSTRY_MENTOR";
        }
    }

    private record CollegeRoleRow(long collegeId, String code, Long departmentId) {}

    private record CollegeScope(long collegeId, Long departmentId) {}

    private record StudentScope(
            long studentUserId,
            long collegeId,
            Long departmentId,
            String fullName,
            String email,
            String rollNumber) {}

    private record ProjectLock(
            long id,
            long industryId,
            Long opportunityId,
            Long mentorUserId,
            ProjectMode mode,
            int capacity,
            int enrolledCount,
            LocalDate startDate,
            LocalDate deadline,
            ProjectStatus status,
            String title) {}

    private record RequestLock(
            long id,
            long projectId,
            long industryId,
            long collegeId,
            Long departmentId,
            long studentUserId,
            Long bookingId,
            String preferredTeamName,
            ProjectParticipationStatus status) {}

    private record SubmissionLock(
            long id,
            Long milestoneId,
            long submittedByUserId,
            int revision,
            SubmissionStatus status) {}

    private record ValidatedProjectData(
            String title,
            String description,
            Long opportunityId,
            ExposureType exposureType,
            ProjectMode mode,
            String teamName,
            Long mentorUserId,
            String objectives,
            String requirements,
            String submissionInstructions,
            int capacity,
            LocalDate startDate,
            LocalDate deadline) {}

    private record ProjectRow(
            long id,
            String title,
            String description,
            Long opportunityId,
            String opportunityTitle,
            ExposureType exposureType,
            long industryId,
            String industryName,
            Long mentorUserId,
            String mentorName,
            String mentorEmail,
            ProjectMode mode,
            String teamName,
            String objectives,
            String requirements,
            String submissionInstructions,
            int capacity,
            int enrolledCount,
            String startDate,
            String deadline,
            Integer progressPercent,
            ProjectStatus status,
            String updatedAt) {}

    private record SubmissionRow(
            long id,
            long projectId,
            Long milestoneId,
            String milestoneTitle,
            int revision,
            String textContent,
            String reportFileName,
            String repositoryUrl,
            String demonstrationUrl,
            String notes,
            SubmissionStatus status,
            String submittedByName,
            String submittedAt) {}

    private record FeedbackRow(
            long id,
            long submissionId,
            String authorName,
            String authorRole,
            String comment,
            boolean revisionRequested,
            String createdAt) {}
}

package com.exposync.project;

import com.exposync.project.ProjectModels.*;

public interface ProjectOperations {
    ProjectPage<Project> listIndustryProjects(long actorId, ProjectFilters filters);

    Project getIndustryProject(long actorId, long projectId);

    Project createProject(long actorId, ProjectSave save);

    Project updateProject(long actorId, long projectId, ProjectSave save);

    Project publishProject(long actorId, long projectId);

    Project assignMentor(long actorId, long projectId, long mentorUserId);

    ProjectMilestone addMilestone(long actorId, long projectId, MilestoneSave save);

    Project assignParticipant(long actorId, long projectId, long studentUserId, Long bookingId, String teamName);

    Project removeParticipant(long actorId, long projectId, long studentUserId, String reason);

    ProjectSubmission reviewSubmission(long actorId, long projectId, long submissionId,
                                       SubmissionDecision decision, String feedback);

    Project completeProject(long actorId, long projectId, String reason);

    Project closeProject(long actorId, long projectId, String reason);

    Project cancelProject(long actorId, long projectId, String reason);

    AttachmentDownload downloadIndustryAttachment(long actorId, long projectId, long submissionId);

    ProjectPage<CollegeProjectMonitorRecord> listCollegeProjectMonitoring(long actorId, ProjectFilters filters);

    ProjectPage<Project> listCollegeAvailableProjects(long actorId, ProjectFilters filters);

    Project getCollegeProject(long actorId, long projectId);

    ProjectPage<ProjectParticipationRequest> listCollegeParticipationRequests(long actorId, ProjectFilters filters);

    ProjectParticipationRequest reviewCollegeParticipationRequest(long actorId, long requestId,
                                                                   ProjectParticipationStatus decision,
                                                                   String remarks, String teamName);

    ProjectParticipationRequest nominateStudent(long actorId, long projectId, long studentUserId,
                                              Long bookingId, String teamName, String remarks);

    AttachmentDownload downloadCollegeAttachment(long actorId, long projectId, long submissionId);

    ProjectPage<Project> listStudentAvailableProjects(long actorId, ProjectFilters filters);

    ProjectPage<Project> listStudentProjects(long actorId, ProjectFilters filters);

    Project getStudentProject(long actorId, long projectId);

    ProjectPage<ProjectParticipationRequest> listStudentParticipationRequests(long actorId, ProjectFilters filters);

    ProjectParticipationRequest applyForProject(long actorId, long projectId, String motivation,
                                                String preferredTeamName, Long bookingId);

    ProjectParticipationRequest withdrawParticipationRequest(long actorId, long requestId);

    ProjectSubmission submitDeliverable(long actorId, long projectId, ProjectSubmissionSave save);

    AttachmentDownload downloadStudentAttachment(long actorId, long projectId, long submissionId);

    ProjectPage<Project> listAdminProjects(long actorId, ProjectFilters filters);

    Project getAdminProject(long actorId, long projectId);
}

package com.exposync.assessment;

import com.exposync.assessment.AssessmentModels.*;

import java.util.List;

public interface AssessmentOperations {
    // Industry operations
    AssessmentPage<AssessmentCandidate> listIndustryCandidates(long actorId, AssessmentFilters filters);

    AssessmentPage<IndustryAssessmentItem> listIndustryAssessments(long actorId, AssessmentFilters filters);

    IndustryAssessmentDetail getIndustryAssessment(long actorId, long assessmentId);

    SessionAssessmentSummary getIndustrySessionSummary(long actorId, long sessionId);

    MentorAssignmentView assignSessionMentor(long actorId, long sessionId, long mentorUserId);

    void removeSessionMentor(long actorId, long sessionId, long mentorUserId);

    List<MentorAssignmentView> listSessionMentors(long actorId, long sessionId);

    IndustryAssessmentDetail createAssessment(
            long actorId,
            long bookingParticipantId,
            List<CriterionInput> criterionScores,
            List<SkillRatingInput> skillRatings,
            String mentorFeedback,
            String improvementRecommendations,
            String internalNotes);

    IndustryAssessmentDetail updateDraftAssessment(
            long actorId,
            long assessmentId,
            List<CriterionInput> criterionScores,
            List<SkillRatingInput> skillRatings,
            String mentorFeedback,
            String improvementRecommendations,
            String internalNotes);

    IndustryAssessmentDetail submitAssessment(long actorId, long assessmentId);

    IndustryAssessmentDetail reviseReturnedAssessment(long actorId, long assessmentId);

    IndustryAssessmentDetail publishAssessment(long actorId, long assessmentId, String reason);

    // College operations
    CollegeAssessmentResponse listCollegeAssessments(long actorId, AssessmentFilters filters);

    CollegeAssessmentRecord getCollegeAssessment(long actorId, long assessmentId);

    CollegeAssessmentResponse listCollegeBookingAssessments(long actorId, long bookingId, AssessmentFilters filters);

    SessionAssessmentSummary getCollegeSessionSummary(long actorId, long sessionId);

    CollegeAssessmentRecord reviewAssessment(
            long actorId,
            long assessmentId,
            AssessmentReviewDecision decision,
            String rationale);

    // Student operations (finalized/published personal records only)
    AssessmentPage<StudentAssessmentResult> listStudentAssessments(long actorId, AssessmentFilters filters);

    StudentAssessmentResult getStudentAssessment(long actorId, long assessmentId);

    List<StudentVerifiedSkill> listStudentVerifiedSkills(long actorId);
}

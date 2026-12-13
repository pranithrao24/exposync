package com.exposync.customrequest;

import com.exposync.customrequest.CustomRequestModels.*;

import java.util.List;

public interface CustomRequestOperations {
    List<IndustryOption> listVerifiedIndustries(long actorId);

    CustomRequestPage listCollegeRequests(long actorId, CustomRequestFilters filters);

    CustomExposureRequest getCollegeRequest(long actorId, long requestId);

    CustomExposureRequest createCollegeRequest(long actorId, CustomRequestSave save);

    CustomExposureRequest updateCollegeRequest(long actorId, long requestId, CustomRequestSave save);

    CustomExposureRequest submitCollegeRequest(long actorId, long requestId);

    CustomExposureRequest respondToScheduleProposal(long actorId, long requestId,
                                                    CollegeScheduleResponseAction decision, String remarks);

    CustomExposureRequest cancelCollegeRequest(long actorId, long requestId, String reason, boolean withdraw);

    CustomRequestPage listIndustryRequests(long actorId, CustomRequestFilters filters);

    CustomExposureRequest getIndustryRequest(long actorId, long requestId);

    CustomExposureRequest decideIndustryRequest(long actorId, long requestId,
                                                CustomRequestDecisionAction action, String remarks);

    CustomExposureRequest proposeSchedule(long actorId, long requestId, ScheduleProposalSave proposal);

    CustomExposureRequest scheduleApprovedRequest(long actorId, long requestId, ScheduleConfirmSave schedule);

    CustomRequestPage listAdminRequests(long actorId, CustomRequestFilters filters);

    CustomExposureRequest getAdminRequest(long actorId, long requestId);
}

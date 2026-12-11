package com.exposync.opportunity;

import com.exposync.opportunity.OpportunityModels.*;

import java.util.List;

public interface OpportunityOperations {
    OpportunityPage listIndustryOpportunities(long actorId, IndustryFilters filters);
    Opportunity getIndustryOpportunity(long actorId, long opportunityId);
    Opportunity createOpportunity(long actorId, OpportunitySave request);
    Opportunity updateOpportunity(long actorId, long opportunityId, OpportunitySave request);
    Opportunity updateOpportunityStatus(long actorId, long opportunityId, OpportunityStatus status);

    List<OpportunitySession> listIndustrySessions(long actorId, Long opportunityId);
    OpportunitySession createSession(long actorId, long opportunityId, SessionSave request);
    OpportunitySession updateSession(long actorId, long opportunityId, long sessionId, SessionSave request);
    OpportunitySession updateSessionStatus(long actorId, long opportunityId, long sessionId, SessionState state);

    OpportunityPage listPublishedForStudent(long actorId, DiscoveryFilters filters);
    OpportunityDetails getPublishedForStudent(long actorId, long opportunityId);

    OpportunityPage listPublishedForCollege(long actorId, DiscoveryFilters filters);
    OpportunityDetails getPublishedForCollege(long actorId, long opportunityId);
}

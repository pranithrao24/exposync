package com.exposync.industry;

import com.exposync.industry.IndustryModels.*;

import java.util.List;

public interface IndustryOperations {
    Overview overview(long actorId);
    IndustryProfile profile(long actorId);
    IndustryProfile updateProfile(long actorId, IndustryService.ProfileUpdate update);
    List<StaffMember> staff(long actorId, String search, String role, String status);
    void inviteStaff(long actorId, IndustryService.StaffInvite invite);
    void setStaffActive(long actorId, long userId, String role, boolean active);
    void revokeInvitation(long actorId, long invitationId);
    void acceptInvitation(String token, String password, Long existingUserId);
}

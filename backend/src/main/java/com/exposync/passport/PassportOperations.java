package com.exposync.passport;

import com.exposync.passport.PassportModels.*;

public interface PassportOperations {
    StudentPassportResponse getStudentPassport(long actorId, PassportFilters filters);

    PassportPage<PassportExposureEntry> listStudentExposures(long actorId, PassportFilters filters);

    PassportStudentIdentity updateStudentPreferences(long actorId, boolean publicRecipientNameConsent);

    CollegeCredentialOverviewResponse listCollegeCredentials(long actorId, PassportFilters filters);

    CollegeCredentialSummary getCollegeCredentialSummary(long actorId);
}

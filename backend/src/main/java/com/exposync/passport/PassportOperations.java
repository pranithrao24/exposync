package com.exposync.passport;

import com.exposync.passport.PassportModels.*;

import java.util.List;

public interface PassportOperations {
    StudentPassportResponse getStudentPassport(long actorId, PassportFilters filters);

    PassportPage<PassportExposureEntry> listStudentExposures(long actorId, PassportFilters filters);

    PassportStudentIdentity updateStudentPreferences(long actorId, boolean publicRecipientNameConsent);

    PassportPdfPayload downloadStudentPassportPdf(long actorId);

    PassportShareCreatedResponse createShareLink(long actorId, CreatePassportShareRequest request);

    List<PassportShareSummary> listShareLinks(long actorId);

    PassportShareSummary revokeShareLink(long actorId, long shareId, String reason);

    PublicPassportResponse viewPublicPassport(String shareToken, String clientKey);

    PassportPdfPayload downloadPublicPassportPdf(String shareToken, String clientKey);

    CollegeCredentialOverviewResponse listCollegeCredentials(long actorId, PassportFilters filters);

    CollegeCredentialSummary getCollegeCredentialSummary(long actorId);
}

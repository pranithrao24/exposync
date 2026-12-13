package com.exposync.student;

import com.exposync.student.StudentModels.EmergencyContact;
import com.exposync.student.StudentModels.SafetyConsent;
import com.exposync.student.StudentModels.StudentOverview;
import com.exposync.student.StudentModels.StudentProfile;
import com.exposync.student.StudentModels.SubmitSafetyConsentRequest;
import com.exposync.student.StudentModels.UpdateEmergencyContactRequest;

public interface StudentOperations {
    StudentOverview overview(long actorId);
    StudentProfile profile(long actorId);
    EmergencyContact updateEmergencyContact(long actorId, UpdateEmergencyContactRequest request);
    SafetyConsent submitSafetyConsent(long actorId, SubmitSafetyConsentRequest request);
}

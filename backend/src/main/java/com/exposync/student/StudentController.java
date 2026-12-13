package com.exposync.student;

import com.exposync.student.StudentModels.EmergencyContact;
import com.exposync.student.StudentModels.SafetyConsent;
import com.exposync.student.StudentModels.StudentOverview;
import com.exposync.student.StudentModels.StudentProfile;
import com.exposync.student.StudentModels.SubmitSafetyConsentRequest;
import com.exposync.student.StudentModels.UpdateEmergencyContactRequest;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/student")
@Profile("mysql & !provision-admin")
@Validated
public class StudentController {
    private final StudentOperations student;

    public StudentController(StudentOperations student) {
        this.student = student;
    }

    @GetMapping("/overview")
    ResponseEntity<StudentOverview> overview(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(student.overview(actor(principal)));
    }

    @GetMapping("/profile")
    ResponseEntity<StudentProfile> profile(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(student.profile(actor(principal)));
    }

    @PutMapping("/emergency-contact")
    ResponseEntity<EmergencyContact> updateEmergencyContact(
            @Valid @RequestBody UpdateEmergencyContactRequest request,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(student.updateEmergencyContact(actor(principal), request));
    }

    @RequestMapping(value = "/safety-consent", method = {RequestMethod.POST, RequestMethod.PUT})
    ResponseEntity<SafetyConsent> submitSafetyConsent(
            @Valid @RequestBody SubmitSafetyConsentRequest request,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(student.submitSafetyConsent(actor(principal), request));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}

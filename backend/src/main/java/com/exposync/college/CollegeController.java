package com.exposync.college;

import com.exposync.college.CollegeModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/college")
@Profile("mysql & !provision-admin")
public class CollegeController {
    private final CollegeOperations college;

    public CollegeController(CollegeOperations college) {
        this.college = college;
    }

    @GetMapping("/overview")
    ResponseEntity<Overview> overview(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(college.overview(actor(principal)));
    }

    @GetMapping("/profile")
    ResponseEntity<CollegeProfile> profile(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(college.profile(actor(principal)));
    }

    @PutMapping("/profile")
    ResponseEntity<CollegeProfile> updateProfile(@Valid @RequestBody ProfileRequest body, JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(college.updateProfile(actor(principal),
                new CollegeService.ProfileUpdate(body.address(), body.contactEmail(), body.contactPhone(), body.website())));
    }

    @GetMapping("/departments")
    List<Department> departments(@RequestParam(defaultValue = "") @Size(max = 160) String search,
                                 JwtAuthenticationToken principal) {
        return college.departments(actor(principal), search);
    }

    @PostMapping("/departments")
    ResponseEntity<Department> createDepartment(@Valid @RequestBody DepartmentRequest body,
                                               JwtAuthenticationToken principal) {
        return ResponseEntity.status(201).body(college.createDepartment(actor(principal), body.name()));
    }

    @PutMapping("/departments/{id}")
    Department renameDepartment(@PathVariable @Positive long id, @Valid @RequestBody DepartmentRequest body,
                                JwtAuthenticationToken principal) {
        return college.renameDepartment(actor(principal), id, body.name());
    }

    @PatchMapping("/departments/{id}/status")
    Department departmentStatus(@PathVariable @Positive long id, @Valid @RequestBody ActiveRequest body,
                                JwtAuthenticationToken principal) {
        return college.setDepartmentActive(actor(principal), id, body.active());
    }

    @GetMapping("/students")
    StudentPage students(@RequestParam(defaultValue = "") @Size(max = 160) String search,
                         @RequestParam(defaultValue = "") @Size(max = 24) String verificationStatus,
                         @RequestParam(required = false) @Positive Long departmentId,
                         @RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "20") int size,
                         JwtAuthenticationToken principal) {
        return college.students(actor(principal), search, verificationStatus, departmentId, page, size);
    }

    @GetMapping("/students/{id}")
    StudentDetails student(@PathVariable @Positive long id, JwtAuthenticationToken principal) {
        return college.student(actor(principal), id);
    }

    @PatchMapping("/students/{id}")
    Student updateStudent(@PathVariable @Positive long id, @Valid @RequestBody StudentRequest body,
                          JwtAuthenticationToken principal) {
        return college.updateStudent(actor(principal), id,
                new CollegeService.StudentUpdate(body.rollNumber(), body.departmentId()));
    }

    @GetMapping("/coordinators")
    List<Coordinator> coordinators(@RequestParam(defaultValue = "") @Size(max = 160) String search,
                                   JwtAuthenticationToken principal) {
        return college.coordinators(actor(principal), search);
    }

    @PostMapping("/coordinators")
    ResponseEntity<Void> inviteCoordinator(@Valid @RequestBody CoordinatorInvite body,
                                           JwtAuthenticationToken principal) {
        college.inviteCoordinator(actor(principal),
                new CollegeService.CoordinatorInvite(body.email(), body.displayName(), body.departmentId()));
        return ResponseEntity.accepted().cacheControl(CacheControl.noStore()).build();
    }

    @PutMapping("/coordinators/{id}/department")
    ResponseEntity<Void> coordinatorDepartment(@PathVariable @Positive long id,
                                               @Valid @RequestBody DepartmentAssignment body,
                                               JwtAuthenticationToken principal) {
        college.moveCoordinator(actor(principal), id, body.departmentId());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/coordinators/{id}/status")
    ResponseEntity<Void> coordinatorStatus(@PathVariable @Positive long id, @Valid @RequestBody ActiveRequest body,
                                           JwtAuthenticationToken principal) {
        college.setCoordinatorActive(actor(principal), id, body.active());
        return ResponseEntity.noContent().build();
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record ProfileRequest(@Size(max = 500) String address,
                                 @Email @Size(max = 254) String contactEmail,
                                 @Size(max = 40) String contactPhone,
                                 @Size(max = 255) String website) {}
    public record DepartmentRequest(@NotBlank @Size(max = 120) String name) {}
    public record ActiveRequest(@NotNull Boolean active) {}
    public record StudentRequest(@Size(max = 80) String rollNumber,
                                 @Positive Long departmentId) {}
    public record CoordinatorInvite(@NotBlank @Email @Size(max = 254) String email,
                                    @NotBlank @Size(max = 120) String displayName,
                                    @Positive long departmentId) {}
    public record DepartmentAssignment(@Positive long departmentId) {}
}

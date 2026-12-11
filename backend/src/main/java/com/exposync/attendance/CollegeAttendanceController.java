package com.exposync.attendance;

import com.exposync.attendance.AttendanceModels.AttendanceFilters;
import com.exposync.attendance.AttendanceModels.CollegeAttendanceResponse;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@Validated
@RequestMapping("/api/v1/college")
@Profile("mysql & !provision-admin")
public class CollegeAttendanceController {
    private final AttendanceOperations attendance;

    public CollegeAttendanceController(AttendanceOperations attendance) {
        this.attendance = attendance;
    }

    @GetMapping("/attendance")
    ResponseEntity<CollegeAttendanceResponse> listAttendance(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String attendanceStatus,
            @RequestParam(required = false) @Positive Long departmentId,
            @RequestParam(required = false) @Positive Long opportunityId,
            @RequestParam(required = false) @Positive Long sessionId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.listCollegeAttendance(actor(principal), new AttendanceFilters(
                        search, exposureType, attendanceStatus, departmentId, opportunityId, sessionId, page, size)));
    }

    @GetMapping("/bookings/{bookingId}/attendance")
    ResponseEntity<CollegeAttendanceResponse> listBookingAttendance(
            @PathVariable @Positive long bookingId,
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 24) String attendanceStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(attendance.listCollegeBookingAttendance(actor(principal), bookingId, new AttendanceFilters(
                        search, "", attendanceStatus, null, null, null, page, size)));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }
}

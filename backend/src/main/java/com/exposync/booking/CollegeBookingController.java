package com.exposync.booking;

import com.exposync.booking.BookingModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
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
public class CollegeBookingController {
    private final BookingOperations bookings;

    public CollegeBookingController(BookingOperations bookings) {
        this.bookings = bookings;
    }

    @GetMapping("/participation-requests")
    ResponseEntity<ParticipationRequestPage> listParticipationRequests(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.listCollegeParticipationRequests(actor(principal),
                        new ParticipationFilters(search, exposureType, status, page, size)));
    }

    @PostMapping("/participation-requests/{id}/decision")
    ResponseEntity<ParticipationRequest> decideParticipationRequest(
            @PathVariable @Positive long id,
            @Valid @RequestBody ParticipationDecisionRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.decideCollegeParticipationRequest(
                        actor(principal), id, body.action(), body.remarks()));
    }

    @PostMapping("/bookings")
    ResponseEntity<Booking> createBooking(
            @Valid @RequestBody BookingCreateRequest body,
            JwtAuthenticationToken principal) {
        var created = bookings.createCollegeBooking(actor(principal), new CollegeBookingCreate(
                body.opportunityId(), body.sessionId(), body.departmentId(), body.departmentName(),
                body.participantCount(), body.selectedStudentIds(), body.additionalRequirements(),
                body.approvedParticipationRequestId(), body.submitImmediately()));
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(created);
    }

    @GetMapping("/bookings")
    ResponseEntity<BookingPage> listBookings(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String bookingStatus,
            @RequestParam(defaultValue = "") @Size(max = 24) String paymentStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.listCollegeBookings(actor(principal),
                        new BookingFilters(search, exposureType, bookingStatus, paymentStatus, page, size)));
    }

    @GetMapping("/bookings/{id}")
    ResponseEntity<Booking> getBooking(@PathVariable @Positive long id, JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.getCollegeBooking(actor(principal), id));
    }

    @PostMapping("/bookings/{id}/submit")
    ResponseEntity<Booking> submitDraftBooking(@PathVariable @Positive long id, JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.submitCollegeBookingDraft(actor(principal), id));
    }

    @PutMapping("/bookings/{id}/participants")
    ResponseEntity<Booking> updateParticipants(
            @PathVariable @Positive long id,
            @Valid @RequestBody ParticipantsUpdateRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.updateCollegeBookingParticipants(actor(principal), id, body.selectedStudentIds()));
    }

    @PostMapping("/bookings/{id}/cancel")
    ResponseEntity<Booking> cancelBooking(
            @PathVariable @Positive long id,
            @Valid @RequestBody CancelRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.cancelCollegeBooking(actor(principal), id, body.reason()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record ParticipationDecisionRequest(
            @NotNull ParticipationDecisionAction action,
            @Size(max = 500) String remarks) {}

    public record BookingCreateRequest(
            @NotNull @Positive Long opportunityId,
            @NotNull @Positive Long sessionId,
            @Positive Long departmentId,
            @Size(max = 120) String departmentName,
            @Min(1) @Max(500) int participantCount,
            List<Long> selectedStudentIds,
            @Size(max = 1000) String additionalRequirements,
            @Positive Long approvedParticipationRequestId,
            Boolean submitImmediately) {}

    public record ParticipantsUpdateRequest(@NotNull List<Long> selectedStudentIds) {}

    public record CancelRequest(@NotBlank @Size(max = 500) String reason) {}
}

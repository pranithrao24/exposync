package com.exposync.booking;

import com.exposync.booking.BookingModels.*;
import jakarta.validation.Valid;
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
@RequestMapping("/api/v1/student")
@Profile("mysql & !provision-admin")
public class StudentBookingController {
    private final BookingOperations bookings;

    public StudentBookingController(BookingOperations bookings) {
        this.bookings = bookings;
    }

    @PostMapping("/participation-requests")
    ResponseEntity<ParticipationRequest> submitRequest(
            @Valid @RequestBody ParticipationSubmitRequest body,
            JwtAuthenticationToken principal) {
        var created = bookings.submitParticipationRequest(actor(principal), new ParticipationSubmit(
                body.opportunityId(), body.sessionId(), body.reason(), body.learningObjectives(),
                body.additionalNotes(), body.eligibilityConfirmed(), body.safetyAcknowledged()));
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(created);
    }

    @GetMapping("/participation-requests")
    ResponseEntity<ParticipationRequestPage> listRequests(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 32) String exposureType,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.listStudentParticipationRequests(actor(principal),
                        new ParticipationFilters(search, exposureType, status, page, size)));
    }

    @GetMapping("/participation-requests/approved")
    ResponseEntity<List<ParticipationRequest>> approvedRequests(JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.listApprovedStudentParticipationRequests(actor(principal)));
    }

    @PostMapping("/participation-requests/{id}/withdraw")
    ResponseEntity<ParticipationRequest> withdrawRequest(
            @PathVariable @Positive long id,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.withdrawParticipationRequest(actor(principal), id));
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
                .body(bookings.listStudentBookings(actor(principal),
                        new BookingFilters(search, exposureType, bookingStatus, paymentStatus, page, size)));
    }

    @GetMapping("/bookings/{id}")
    ResponseEntity<Booking> getBooking(@PathVariable @Positive long id, JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.getStudentBooking(actor(principal), id));
    }

    @PostMapping("/bookings/{id}/cancel")
    ResponseEntity<Booking> cancelBooking(
            @PathVariable @Positive long id,
            @Valid @RequestBody CancelRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.cancelStudentBooking(actor(principal), id, body.reason()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record ParticipationSubmitRequest(
            @NotNull @Positive Long opportunityId,
            @Positive Long sessionId,
            @NotBlank @Size(max = 1000) String reason,
            @NotBlank @Size(max = 1500) String learningObjectives,
            @Size(max = 1000) String additionalNotes,
            boolean eligibilityConfirmed,
            boolean safetyAcknowledged) {}

    public record CancelRequest(@NotBlank @Size(max = 500) String reason) {}
}

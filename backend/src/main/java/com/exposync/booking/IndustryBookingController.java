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
@RequestMapping("/api/v1/industry")
@Profile("mysql & !provision-admin")
public class IndustryBookingController {
    private final BookingOperations bookings;

    public IndustryBookingController(BookingOperations bookings) {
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
                .body(bookings.listIndustryParticipationRequests(actor(principal),
                        new ParticipationFilters(search, exposureType, status, page, size)));
    }

    @PostMapping("/participation-requests/{id}/decision")
    ResponseEntity<ParticipationRequest> decideParticipationRequest(
            @PathVariable @Positive long id,
            @Valid @RequestBody ParticipationDecisionRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.decideIndustryParticipationRequest(
                        actor(principal), id, body.action(), body.remarks()));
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
                .body(bookings.listIndustryBookings(actor(principal),
                        new BookingFilters(search, exposureType, bookingStatus, paymentStatus, page, size)));
    }

    @GetMapping("/bookings/{id}")
    ResponseEntity<Booking> getBooking(@PathVariable @Positive long id, JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.getIndustryBooking(actor(principal), id));
    }

    @GetMapping("/sessions/{sessionId}/bookings")
    ResponseEntity<List<Booking>> listSessionBookings(
            @PathVariable @Positive long sessionId,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.listIndustrySessionBookings(actor(principal), sessionId));
    }

    @PostMapping("/bookings/{id}/confirm")
    ResponseEntity<Booking> confirmBooking(
            @PathVariable @Positive long id,
            @Valid @RequestBody(required = false) ConfirmRequest body,
            JwtAuthenticationToken principal) {
        String remarks = body == null ? null : body.remarks();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.decideIndustryBooking(actor(principal), id, BookingDecisionAction.CONFIRM, remarks));
    }

    @PostMapping("/bookings/{id}/decision")
    ResponseEntity<Booking> decideBooking(
            @PathVariable @Positive long id,
            @Valid @RequestBody BookingDecisionRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.decideIndustryBooking(actor(principal), id, body.action(), body.remarks()));
    }

    @PostMapping("/bookings/{id}/cancel")
    ResponseEntity<Booking> cancelBooking(
            @PathVariable @Positive long id,
            @Valid @RequestBody CancelRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bookings.cancelIndustryBooking(actor(principal), id, body.reason()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record ParticipationDecisionRequest(
            @NotNull ParticipationDecisionAction action,
            @Size(max = 500) String remarks) {}

    public record ConfirmRequest(@Size(max = 500) String remarks) {}

    public record BookingDecisionRequest(
            @NotNull BookingDecisionAction action,
            @Size(max = 500) String remarks) {}

    public record CancelRequest(@NotBlank @Size(max = 500) String reason) {}
}

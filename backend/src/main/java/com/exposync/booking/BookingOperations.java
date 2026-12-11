package com.exposync.booking;

import com.exposync.booking.BookingModels.*;

import java.util.List;

public interface BookingOperations {
    // Student participation requests
    ParticipationRequest submitParticipationRequest(long actorId, ParticipationSubmit request);
    ParticipationRequestPage listStudentParticipationRequests(long actorId, ParticipationFilters filters);
    List<ParticipationRequest> listApprovedStudentParticipationRequests(long actorId);
    ParticipationRequest withdrawParticipationRequest(long actorId, long requestId);

    // College participation request review
    ParticipationRequestPage listCollegeParticipationRequests(long actorId, ParticipationFilters filters);
    ParticipationRequest decideCollegeParticipationRequest(
            long actorId, long requestId, ParticipationDecisionAction action, String remarks);

    // Industry participation request review
    ParticipationRequestPage listIndustryParticipationRequests(long actorId, ParticipationFilters filters);
    ParticipationRequest decideIndustryParticipationRequest(
            long actorId, long requestId, ParticipationDecisionAction action, String remarks);

    // Student bookings
    BookingPage listStudentBookings(long actorId, BookingFilters filters);
    Booking getStudentBooking(long actorId, long bookingId);
    Booking cancelStudentBooking(long actorId, long bookingId, String reason);

    // College bookings
    Booking createCollegeBooking(long actorId, CollegeBookingCreate request);
    BookingPage listCollegeBookings(long actorId, BookingFilters filters);
    Booking getCollegeBooking(long actorId, long bookingId);
    Booking submitCollegeBookingDraft(long actorId, long bookingId);
    Booking updateCollegeBookingParticipants(long actorId, long bookingId, List<Long> selectedStudentIds);
    Booking cancelCollegeBooking(long actorId, long bookingId, String reason);

    // Industry bookings
    BookingPage listIndustryBookings(long actorId, BookingFilters filters);
    Booking getIndustryBooking(long actorId, long bookingId);
    List<Booking> listIndustrySessionBookings(long actorId, long sessionId);
    Booking decideIndustryBooking(long actorId, long bookingId, BookingDecisionAction action, String remarks);
    Booking cancelIndustryBooking(long actorId, long bookingId, String reason);
}

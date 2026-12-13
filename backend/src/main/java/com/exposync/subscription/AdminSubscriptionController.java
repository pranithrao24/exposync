package com.exposync.subscription;

import com.exposync.subscription.SubscriptionModels.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@Validated
@RequestMapping("/api/v1/admin")
@Profile("mysql & !provision-admin")
public class AdminSubscriptionController {
    private final SubscriptionOperations subscriptions;

    public AdminSubscriptionController(SubscriptionOperations subscriptions) {
        this.subscriptions = subscriptions;
    }

    @GetMapping("/subscription-plans")
    ResponseEntity<List<SubscriptionPlanRecord>> listPlans(
            @RequestParam(required = false) @Size(max = 16) String audience,
            @RequestParam(required = false) Boolean activeOnly) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.listAdminPlans(audience, activeOnly));
    }

    @PostMapping("/subscription-plans")
    ResponseEntity<SubscriptionPlanRecord> createPlan(
            @Valid @RequestBody CreatePlanRequest body,
            JwtAuthenticationToken principal) {
        SubscriptionPlanRecord created = subscriptions.createAdminPlan(
                actor(principal),
                new CreatePlanInput(
                        body.code(), body.name(), body.description(), body.audience(),
                        body.priceAmount(), body.currency(), body.billingInterval(),
                        body.durationMonths(), Boolean.TRUE.equals(body.freeTier()),
                        body.trialDays(), body.maxOpportunities(),
                        body.maxBookingsPerMonth(), body.maxStaffSeats(), body.features()));
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(created);
    }

    @PutMapping("/subscription-plans/{planId}")
    ResponseEntity<SubscriptionPlanRecord> updatePlan(
            @PathVariable @Positive long planId,
            @Valid @RequestBody UpdatePlanRequest body,
            JwtAuthenticationToken principal) {
        SubscriptionPlanRecord updated = subscriptions.updateAdminPlan(
                actor(principal),
                planId,
                new UpdatePlanInput(
                        body.name(), body.description(), body.audience(),
                        body.priceAmount(), body.currency(), body.billingInterval(),
                        body.durationMonths(), Boolean.TRUE.equals(body.freeTier()),
                        body.trialDays(), body.maxOpportunities(),
                        body.maxBookingsPerMonth(), body.maxStaffSeats(), body.features()));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(updated);
    }

    @PatchMapping("/subscription-plans/{planId}/status")
    ResponseEntity<SubscriptionPlanRecord> setPlanStatus(
            @PathVariable @Positive long planId,
            @Valid @RequestBody PlanStatusRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.setAdminPlanActive(actor(principal), planId, body.active(), body.reason()));
    }

    @GetMapping("/subscriptions")
    ResponseEntity<SubscriptionPage<OrganizationSubscriptionRecord>> listSubscriptions(
            @RequestParam(defaultValue = "") @Size(max = 160) String search,
            @RequestParam(defaultValue = "") @Size(max = 16) String organizationKind,
            @RequestParam(defaultValue = "") @Size(max = 24) String status,
            @RequestParam(defaultValue = "") @Size(max = 48) String planCode,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.listAdminSubscriptions(
                        new AdminSubscriptionFilters(search, organizationKind, status, planCode, page, size)));
    }

    @GetMapping("/subscriptions/summary")
    ResponseEntity<SubscriptionAdminSummary> summary() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.getAdminSummary());
    }

    @GetMapping("/subscriptions/{subscriptionId}")
    ResponseEntity<SubscriptionAdminDetail> detail(@PathVariable @Positive long subscriptionId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.getAdminSubscriptionDetail(subscriptionId));
    }

    @PostMapping("/subscriptions/{subscriptionId}/action")
    ResponseEntity<OrganizationSubscriptionRecord> administer(
            @PathVariable @Positive long subscriptionId,
            @Valid @RequestBody AdminActionRequest body,
            JwtAuthenticationToken principal) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(subscriptions.administerSubscription(actor(principal), subscriptionId, body.action(), body.reason()));
    }

    private static long actor(JwtAuthenticationToken principal) {
        return Long.parseLong(principal.getName());
    }

    public record CreatePlanRequest(
            @NotBlank @Size(min = 3, max = 48) String code,
            @NotBlank @Size(min = 2, max = 120) String name,
            @Size(max = 500) String description,
            @NotNull PlanAudience audience,
            BigDecimal priceAmount,
            @Size(max = 3) String currency,
            @NotNull BillingInterval billingInterval,
            Integer durationMonths,
            @NotNull Boolean freeTier,
            Integer trialDays,
            Integer maxOpportunities,
            Integer maxBookingsPerMonth,
            Integer maxStaffSeats,
            List<@NotBlank @Size(max = 200) String> features) {}

    public record UpdatePlanRequest(
            @NotBlank @Size(min = 2, max = 120) String name,
            @Size(max = 500) String description,
            @NotNull PlanAudience audience,
            BigDecimal priceAmount,
            @Size(max = 3) String currency,
            @NotNull BillingInterval billingInterval,
            Integer durationMonths,
            @NotNull Boolean freeTier,
            Integer trialDays,
            Integer maxOpportunities,
            Integer maxBookingsPerMonth,
            Integer maxStaffSeats,
            List<@NotBlank @Size(max = 200) String> features) {}

    public record PlanStatusRequest(
            @NotNull Boolean active,
            @Size(max = 500) String reason) {}

    public record AdminActionRequest(
            @NotNull AdminSubscriptionAction action,
            @NotBlank @Size(max = 500) String reason) {}
}

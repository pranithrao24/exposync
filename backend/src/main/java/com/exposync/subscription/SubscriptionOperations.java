package com.exposync.subscription;

import com.exposync.subscription.SubscriptionModels.*;

import java.util.List;

public interface SubscriptionOperations {
    // Platform Admin operations
    List<SubscriptionPlanRecord> listAdminPlans(String audience, Boolean activeOnly);

    SubscriptionPlanRecord createAdminPlan(long actorId, CreatePlanInput input);

    SubscriptionPlanRecord updateAdminPlan(long actorId, long planId, UpdatePlanInput input);

    SubscriptionPlanRecord setAdminPlanActive(long actorId, long planId, boolean active, String reason);

    SubscriptionPage<OrganizationSubscriptionRecord> listAdminSubscriptions(AdminSubscriptionFilters filters);

    SubscriptionAdminSummary getAdminSummary();

    SubscriptionAdminDetail getAdminSubscriptionDetail(long subscriptionId);

    OrganizationSubscriptionRecord administerSubscription(
            long actorId, long subscriptionId, AdminSubscriptionAction action, String reason);

    // College portal operations
    List<SubscriptionPlanRecord> listCollegePlans(long actorId);

    OrganizationSubscriptionOverview getCollegeSubscription(long actorId);

    SubscriptionEntitlementSummary getCollegeEntitlements(long actorId);

    OrganizationSubscriptionRecord changeCollegeSubscription(long actorId, SubscriptionChangeAction action, long planId);

    OrganizationSubscriptionRecord cancelCollegeSubscription(long actorId, String reason);

    SubscriptionPage<SubscriptionTransactionRecord> listCollegePayments(long actorId, int page, int size);

    SubscriptionTransactionRecord initiateCollegePayment(long actorId, long subscriptionId);

    SubscriptionTransactionRecord verifyCollegePayment(long actorId, long paymentId, SubscriptionPaymentVerifyInput input);

    SubscriptionTransactionRecord markCollegePaymentFailed(long actorId, long paymentId, String failureReason);

    SubscriptionTransactionRecord retryCollegePayment(long actorId, long paymentId);

    // Industry portal operations
    List<SubscriptionPlanRecord> listIndustryPlans(long actorId);

    OrganizationSubscriptionOverview getIndustrySubscription(long actorId);

    SubscriptionEntitlementSummary getIndustryEntitlements(long actorId);

    OrganizationSubscriptionRecord changeIndustrySubscription(long actorId, SubscriptionChangeAction action, long planId);

    OrganizationSubscriptionRecord cancelIndustrySubscription(long actorId, String reason);

    SubscriptionPage<SubscriptionTransactionRecord> listIndustryPayments(long actorId, int page, int size);

    SubscriptionTransactionRecord initiateIndustryPayment(long actorId, long subscriptionId);

    SubscriptionTransactionRecord verifyIndustryPayment(long actorId, long paymentId, SubscriptionPaymentVerifyInput input);

    SubscriptionTransactionRecord markIndustryPaymentFailed(long actorId, long paymentId, String failureReason);

    SubscriptionTransactionRecord retryIndustryPayment(long actorId, long paymentId);
}

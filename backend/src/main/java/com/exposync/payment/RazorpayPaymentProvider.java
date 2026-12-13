package com.exposync.payment;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;

import static org.springframework.http.HttpStatus.BAD_GATEWAY;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

@Component
@Profile("mysql & !provision-admin")
public class RazorpayPaymentProvider implements PaymentProvider {
    public static final String PROVIDER_CODE = "RAZORPAY_TEST";
    private static final ParameterizedTypeReference<Map<String, Object>> MAP_TYPE =
            new ParameterizedTypeReference<>() {};

    private final RazorpayProperties properties;
    private final RestClient client;

    @Autowired
    public RazorpayPaymentProvider(RazorpayProperties properties) {
        this(properties, buildRestClient(properties));
    }

    RazorpayPaymentProvider(RazorpayProperties properties, RestClient client) {
        this.properties = properties;
        this.client = client;
    }

    private static RestClient buildRestClient(RazorpayProperties properties) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(5));
        factory.setReadTimeout(Duration.ofSeconds(10));
        return RestClient.builder()
                .baseUrl(properties.apiBaseUrl())
                .requestFactory(factory)
                .build();
    }

    @Override
    public boolean isConfigured() {
        return properties.enabled();
    }

    @Override
    public boolean isWebhookConfigured() {
        return properties.webhookEnabled();
    }

    @Override
    public String providerCode() {
        return PROVIDER_CODE;
    }

    @Override
    public String publicKeyId() {
        return properties.keyId();
    }

    @Override
    public ProviderOrder createOrder(long amountMinor, String currency, String receipt, String bookingReference) {
        return createOrderWithNotes(amountMinor, currency, receipt, Map.of("bookingReference", bookingReference));
    }

    @Override
    public ProviderOrder createOrderWithNotes(long amountMinor, String currency, String receipt, Map<String, String> notes) {
        requireConfigured();
        Map<String, Object> requestBody = Map.of(
                "amount", amountMinor,
                "currency", currency,
                "receipt", receipt,
                "notes", notes == null ? Map.of() : notes);
        Map<String, Object> response;
        try {
            response = client.post()
                    .uri("/orders")
                    .header(HttpHeaders.AUTHORIZATION, basicAuth())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(requestBody)
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (RestClientException error) {
            throw new ResponseStatusException(BAD_GATEWAY, "Unable to create payment order with payment provider.");
        }
        return parseOrder(response);
    }

    @Override
    public ProviderOrder fetchOrder(String orderId) {
        requireConfigured();
        if (orderId == null || orderId.isBlank() || !orderId.strip().matches("[A-Za-z0-9_.-]{4,120}")) {
            throw new ResponseStatusException(BAD_GATEWAY, "Invalid provider order identifier.");
        }
        Map<String, Object> response;
        try {
            response = client.get()
                    .uri("/orders/{id}", orderId.strip())
                    .header(HttpHeaders.AUTHORIZATION, basicAuth())
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (RestClientException error) {
            throw new ResponseStatusException(BAD_GATEWAY, "Unable to verify order status with payment provider.");
        }
        return parseOrder(response);
    }

    @Override
    @SuppressWarnings("unchecked")
    public List<ProviderPayment> fetchOrderPayments(String orderId) {
        requireConfigured();
        if (orderId == null || orderId.isBlank() || !orderId.strip().matches("[A-Za-z0-9_.-]{4,120}")) {
            throw new ResponseStatusException(BAD_GATEWAY, "Invalid provider order identifier.");
        }
        Map<String, Object> response;
        try {
            response = client.get()
                    .uri("/orders/{id}/payments", orderId.strip())
                    .header(HttpHeaders.AUTHORIZATION, basicAuth())
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (RestClientException error) {
            throw new ResponseStatusException(BAD_GATEWAY, "Unable to verify order payments with payment provider.");
        }
        if (response == null) {
            throw new ResponseStatusException(BAD_GATEWAY, "Payment provider returned an empty order payments payload.");
        }
        Object itemsObj = response.get("items");
        if (!(itemsObj instanceof List<?> rawList)) {
            return List.of();
        }
        List<ProviderPayment> payments = new ArrayList<>();
        for (Object item : rawList) {
            if (item instanceof Map<?, ?> map) {
                payments.add(parsePayment((Map<String, Object>) map));
            }
        }
        return payments;
    }

    @Override
    public boolean verifyCheckoutSignature(String orderId, String paymentId, String signature) {
        requireConfigured();
        if (orderId == null || orderId.isBlank() || paymentId == null || paymentId.isBlank()
                || signature == null || signature.isBlank()) {
            return false;
        }
        byte[] payload = (orderId.strip() + "|" + paymentId.strip()).getBytes(StandardCharsets.UTF_8);
        return constantTimeHmacMatches(payload, properties.keySecret(), signature.strip());
    }

    @Override
    public ProviderPayment fetchPayment(String paymentId) {
        requireConfigured();
        if (paymentId == null || paymentId.isBlank() || !paymentId.strip().matches("[A-Za-z0-9_.-]{4,120}")) {
            throw new ResponseStatusException(BAD_GATEWAY, "Invalid provider payment identifier.");
        }
        Map<String, Object> response;
        try {
            response = client.get()
                    .uri("/payments/{id}", paymentId.strip())
                    .header(HttpHeaders.AUTHORIZATION, basicAuth())
                    .retrieve()
                    .body(MAP_TYPE);
        } catch (RestClientException error) {
            throw new ResponseStatusException(BAD_GATEWAY, "Unable to verify payment status with payment provider.");
        }
        return parsePayment(response);
    }

    @Override
    public boolean verifyWebhookSignature(byte[] rawBody, String signatureHeader) {
        if (!properties.webhookEnabled()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE, "Payment webhook verification secret is not configured.");
        }
        if (rawBody == null || rawBody.length == 0 || signatureHeader == null || signatureHeader.isBlank()) {
            return false;
        }
        return constantTimeHmacMatches(rawBody, properties.webhookSecret(), signatureHeader.strip());
    }

    static String hmacSha256Hex(String payload, String secret) {
        return hmacSha256Hex(payload.getBytes(StandardCharsets.UTF_8), secret);
    }

    static String hmacSha256Hex(byte[] payload, String secret) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] digest = mac.doFinal(payload);
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HmacSHA256 algorithm is unavailable.", error);
        }
    }

    private static boolean constantTimeHmacMatches(byte[] payload, String secret, String providedSignature) {
        String expectedHex = hmacSha256Hex(payload, secret);
        String normalizedProvided = providedSignature.toLowerCase(Locale.ROOT);
        return MessageDigest.isEqual(
                expectedHex.getBytes(StandardCharsets.US_ASCII),
                normalizedProvided.getBytes(StandardCharsets.US_ASCII));
    }

    private static ProviderOrder parseOrder(Map<String, Object> response) {
        if (response == null) {
            throw new ResponseStatusException(BAD_GATEWAY, "Payment provider returned an empty order response.");
        }
        String orderId = textField(response.get("id"));
        Long responseAmount = longField(response.get("amount"));
        String responseCurrency = textField(response.get("currency"));
        String responseReceipt = textField(response.get("receipt"));
        String status = textField(response.get("status"));
        if (orderId == null || responseAmount == null || responseCurrency == null) {
            throw new ResponseStatusException(BAD_GATEWAY, "Payment provider returned an incomplete order payload.");
        }
        return new ProviderOrder(orderId, responseAmount, responseCurrency, responseReceipt, status);
    }

    private static ProviderPayment parsePayment(Map<String, Object> response) {
        if (response == null) {
            throw new ResponseStatusException(BAD_GATEWAY, "Payment provider returned an empty payment response.");
        }
        String id = textField(response.get("id"));
        String orderId = textField(response.get("order_id"));
        Long amountMinor = longField(response.get("amount"));
        String currency = textField(response.get("currency"));
        String status = textField(response.get("status"));
        String method = textField(response.get("method"));
        String errorDescription = textField(response.get("error_description"));
        if (id == null || orderId == null || amountMinor == null || currency == null || status == null) {
            throw new ResponseStatusException(BAD_GATEWAY, "Payment provider returned an incomplete payment payload.");
        }
        return new ProviderPayment(id, orderId, amountMinor, currency, status, method, errorDescription);
    }

    private void requireConfigured() {
        if (!properties.enabled()) {
            throw new ResponseStatusException(SERVICE_UNAVAILABLE,
                    "Razorpay Test Mode credentials are not configured.");
        }
    }

    private String basicAuth() {
        String raw = properties.keyId() + ":" + properties.keySecret();
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    private static String textField(Object value) {
        if (value == null) return null;
        String text = String.valueOf(value).strip();
        return text.isEmpty() ? null : text;
    }

    private static Long longField(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value instanceof String text && !text.isBlank()) {
            try {
                return Long.parseLong(text.strip());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }
}

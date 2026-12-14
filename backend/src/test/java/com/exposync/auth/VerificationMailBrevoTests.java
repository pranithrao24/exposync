package com.exposync.auth;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class VerificationMailBrevoTests {
    private static final String FAKE_API_KEY = "fake-brevo-key-for-isolated-tests";
    private HttpServer server;
    private URI endpoint;
    private final AtomicInteger statusToReturn = new AtomicInteger(201);
    private final AtomicLong delayMillis = new AtomicLong(0);
    private final List<CapturedRequest> captured = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v3/smtp/email", exchange -> {
            long delay = delayMillis.get();
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            captured.add(new CapturedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestHeaders().getFirst("api-key"),
                    exchange.getRequestHeaders().getFirst("Content-Type"),
                    exchange.getRequestHeaders().getFirst("Accept"),
                    body
            ));
            byte[] response = "{\"messageId\":\"<stub-id>\"}".getBytes(StandardCharsets.UTF_8);
            if (statusToReturn.get() >= 400) {
                response = "{\"message\":\"sensitive-provider-detail-do-not-leak\"}".getBytes(StandardCharsets.UTF_8);
            }
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(statusToReturn.get(), response.length);
            try (var out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v3/smtp/email");
    }

    @AfterEach
    void stopStub() {
        if (server != null) server.stop(0);
    }

    @Test
    void sendsStudentAndOrganizationVerificationEmailsWithExpectedHeadersAndPayload() {
        var mail = newMail(Duration.ofSeconds(2));
        try {
            mail.afterCommit(new VerificationMail.Link("student.demo@example.test", "raw-student-token-123", 30));
            mail.afterCommit(new VerificationMail.Link("org.rep@example.test", "raw-org-token-456", 30));
            waitForCapturedCount(2);

            assertThat(captured).hasSize(2);
            assertThat(captured).allSatisfy(req -> {
                assertThat(req.method()).isEqualTo("POST");
                assertThat(req.apiKey()).isEqualTo(FAKE_API_KEY);
                assertThat(req.contentType()).isEqualTo("application/json");
                assertThat(req.accept()).isEqualTo("application/json");
                assertThat(req.body())
                        .contains("\"sender\":{\"name\":\"ExpoSync\",\"email\":\"sender@example.test\"}")
                        .contains("\"subject\":\"Verify your ExpoSync email\"");
            });
            assertThat(captured).anySatisfy(req -> assertThat(req.body())
                    .contains("\"to\":[{\"email\":\"student.demo@example.test\"}]")
                    .contains("https://exposync.vercel.app/verify-email#token=raw-student-token-123"));
            assertThat(captured).anySatisfy(req -> assertThat(req.body())
                    .contains("\"to\":[{\"email\":\"org.rep@example.test\"}]")
                    .contains("https://exposync.vercel.app/verify-email#token=raw-org-token-456"));
        } finally {
            mail.close();
        }
    }

    @Test
    void sendsFacultySupervisorAndMentorInvitations() {
        var mail = newMail(Duration.ofSeconds(2));
        try {
            mail.afterCommit(new VerificationMail.Invitation("faculty@example.test", "faculty-token-1", 24));
            mail.afterCommit(new VerificationMail.IndustryInvitation("supervisor@example.test", "sup-token-2", 24, "INDUSTRY_SUPERVISOR"));
            mail.afterCommit(new VerificationMail.IndustryInvitation("mentor@example.test", "mentor-token-3", 24, "INDUSTRY_MENTOR"));
            waitForCapturedCount(3);

            assertThat(captured).hasSize(3);
            assertThat(captured).anySatisfy(req -> assertThat(req.body())
                    .contains("\"subject\":\"Accept your ExpoSync faculty coordinator invitation\"")
                    .contains("https://exposync.vercel.app/faculty-invite#token=faculty-token-1"));
            assertThat(captured).anySatisfy(req -> assertThat(req.body())
                    .contains("\"subject\":\"Accept your ExpoSync industry staff invitation\"")
                    .contains("industry supervisor")
                    .contains("https://exposync.vercel.app/industry-invite#token=sup-token-2"));
            assertThat(captured).anySatisfy(req -> assertThat(req.body())
                    .contains("\"subject\":\"Accept your ExpoSync industry staff invitation\"")
                    .contains("industry mentor")
                    .contains("https://exposync.vercel.app/industry-invite#token=mentor-token-3"));
        } finally {
            mail.close();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 429, 500})
    void nonSuccessResponsesThrowWithoutLeakingSecretsOrProviderBody(int code) {
        statusToReturn.set(code);
        var mail = newMail(Duration.ofSeconds(2));
        try {
            assertThatIllegalStateException()
                    .isThrownBy(() -> mail.dispatch("user@example.test", "Verify your ExpoSync email", "token=raw-secret-token"))
                    .withMessageContaining(String.valueOf(code))
                    .withMessageNotContaining(FAKE_API_KEY)
                    .withMessageNotContaining("raw-secret-token")
                    .withMessageNotContaining("sensitive-provider-detail-do-not-leak");
            assertThat(captured).hasSize(1);
        } finally {
            mail.close();
        }
    }

    @Test
    void networkTimeoutFailsSafelyWithoutRetriesOrSecretLeakage() {
        delayMillis.set(500);
        var mail = newMail(Duration.ofMillis(120));
        try {
            assertThatIllegalStateException()
                    .isThrownBy(() -> mail.dispatch("user@example.test", "Verify your ExpoSync email", "token=raw-secret-token"))
                    .withMessageContaining("network or timeout")
                    .withMessageNotContaining(FAKE_API_KEY)
                    .withMessageNotContaining("raw-secret-token");
        } finally {
            mail.close();
        }
    }

    @Test
    void eventToStringMethodsNeverExposeTokensOrEmails() {
        var link = new VerificationMail.Link("user@example.test", "raw-secret-token", 30);
        var faculty = new VerificationMail.Invitation("fac@example.test", "raw-faculty-token", 24);
        var industry = new VerificationMail.IndustryInvitation("ind@example.test", "raw-ind-token", 24, "INDUSTRY_MENTOR");

        assertThat(link.toString()).doesNotContain("raw-secret-token").doesNotContain("user@example.test");
        assertThat(faculty.toString()).doesNotContain("raw-faculty-token").doesNotContain("fac@example.test");
        assertThat(industry.toString()).doesNotContain("raw-ind-token").doesNotContain("ind@example.test");
    }

    private VerificationMail newMail(Duration timeout) {
        var env = new MockEnvironment()
                .withProperty("EXPOSYNC_EMAIL_MODE", "brevo")
                .withProperty("EXPOSYNC_BREVO_API_KEY", FAKE_API_KEY)
                .withProperty("EXPOSYNC_EMAIL_FROM", "sender@example.test")
                .withProperty("EXPOSYNC_EMAIL_FROM_NAME", "ExpoSync")
                .withProperty("EXPOSYNC_EMAIL_VERIFY_URL", "https://exposync.vercel.app/verify-email");
        env.setActiveProfiles("mysql");
        return new VerificationMail(env, endpoint, timeout);
    }

    private void waitForCapturedCount(int expected) {
        long deadline = System.currentTimeMillis() + 5000;
        while (captured.size() < expected && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private record CapturedRequest(String method, String apiKey, String contentType, String accept, String body) {}
}

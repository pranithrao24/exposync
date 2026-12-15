package com.exposync.auth;

import jakarta.annotation.PreDestroy;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Component
@Profile("mysql")
public class VerificationMail {
    private static final Logger LOG = LoggerFactory.getLogger(VerificationMail.class);
    private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "::1", "[::1]");
    private static final URI LOCAL_DEVELOPMENT_PAGE = URI.create("http://localhost:5173/verify-email");
    private static final URI BREVO_ENDPOINT = URI.create("https://api.brevo.com/v3/smtp/email");
    private static final Duration DEFAULT_HTTP_TIMEOUT = Duration.ofSeconds(5);

    private final JavaMailSenderImpl sender;
    private final HttpClient httpClient;
    private final URI brevoEndpoint;
    private final Duration brevoTimeout;
    private final String brevoApiKey;
    private final String from;
    private final String fromName;
    private final URI verificationPage;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(128), work -> {
                Thread thread = new Thread(work, "exposync-verification");
                thread.setDaemon(true);
                return thread;
            });

    @Autowired
    public VerificationMail(Environment env) {
        this(env, BREVO_ENDPOINT, DEFAULT_HTTP_TIMEOUT);
    }

    VerificationMail(Environment env, URI brevoEndpointOverride, Duration brevoTimeoutOverride) {
        String mode = env.getProperty("EXPOSYNC_EMAIL_MODE", "disabled");
        if ("disabled".equals(mode)) {
            sender = null;
            httpClient = null;
            brevoEndpoint = null;
            brevoTimeout = null;
            brevoApiKey = null;
            from = null;
            fromName = null;
            verificationPage = null;
            return;
        }

        boolean brevo = "brevo".equals(mode);
        boolean local = "development".equals(mode);
        if (!local && !"smtp".equals(mode) && !brevo) {
            throw new IllegalArgumentException("Email delivery mode must be disabled, development, smtp or brevo.");
        }
        boolean developmentProfile = env.acceptsProfiles(Profiles.of("dev"));
        if (local && !developmentProfile) {
            throw new IllegalArgumentException("The development email sink requires the dev profile.");
        }

        if (brevo) {
            brevoApiKey = required(env, "EXPOSYNC_BREVO_API_KEY").trim();
            if (brevoApiKey.isEmpty()) {
                throw new IllegalArgumentException("Missing email setting: EXPOSYNC_BREVO_API_KEY");
            }
            String configuredFrom = env.getProperty("EXPOSYNC_EMAIL_FROM");
            if (configuredFrom == null || configuredFrom.isBlank()) {
                configuredFrom = env.getProperty("EXPOSYNC_SMTP_FROM");
            }
            if (configuredFrom == null || configuredFrom.isBlank()) {
                throw new IllegalArgumentException("Missing email setting: EXPOSYNC_EMAIL_FROM");
            }
            from = configuredFrom.trim();
            validateSender(from);
            String configuredName = env.getProperty("EXPOSYNC_EMAIL_FROM_NAME", "ExpoSync").trim();
            fromName = configuredName.isEmpty() ? "ExpoSync" : configuredName;
            String page = developmentProfile
                    ? env.getProperty("EXPOSYNC_EMAIL_VERIFY_URL", "http://localhost:5173/verify-email")
                    : required(env, "EXPOSYNC_EMAIL_VERIFY_URL");
            verificationPage = verificationUri(page, false, developmentProfile);
            sender = null;
            brevoEndpoint = brevoEndpointOverride == null ? BREVO_ENDPOINT : brevoEndpointOverride;
            brevoTimeout = brevoTimeoutOverride == null ? DEFAULT_HTTP_TIMEOUT : brevoTimeoutOverride;
            httpClient = HttpClient.newBuilder()
                    .connectTimeout(brevoTimeout)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            return;
        }

        httpClient = null;
        brevoEndpoint = null;
        brevoTimeout = null;
        brevoApiKey = null;
        fromName = null;

        String host = local ? env.getProperty("EXPOSYNC_SMTP_HOST", "127.0.0.1")
                : required(env, "EXPOSYNC_SMTP_HOST");
        if (local && !LOOPBACK.contains(host)) {
            throw new IllegalArgumentException("Development email delivery requires a loopback SMTP sink.");
        }
        from = local ? env.getProperty("EXPOSYNC_SMTP_FROM", "verification@exposync.test")
                : required(env, "EXPOSYNC_SMTP_FROM");
        validateSender(from);
        String page = local ? env.getProperty("EXPOSYNC_EMAIL_VERIFY_URL", "http://localhost:5173/verify-email")
                : required(env, "EXPOSYNC_EMAIL_VERIFY_URL");
        verificationPage = verificationUri(page, local, developmentProfile);
        sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(env.getProperty("EXPOSYNC_SMTP_PORT", Integer.class, local ? 1025 : 587));
        sender.setDefaultEncoding("UTF-8");
        var smtp = sender.getJavaMailProperties();
        smtp.setProperty("mail.debug", "false");
        smtp.setProperty("mail.smtp.connectiontimeout", "5000");
        smtp.setProperty("mail.smtp.timeout", "5000");
        smtp.setProperty("mail.smtp.writetimeout", "5000");
        if (!local) {
            sender.setUsername(required(env, "EXPOSYNC_SMTP_USERNAME"));
            sender.setPassword(required(env, "EXPOSYNC_SMTP_PASSWORD"));
            smtp.setProperty("mail.smtp.auth", "true");
            smtp.setProperty("mail.smtp.starttls.enable", "true");
            smtp.setProperty("mail.smtp.starttls.required", "true");
            smtp.setProperty("mail.smtp.ssl.checkserveridentity", "true");
        }
    }

    public boolean enabled() {
        return sender != null || httpClient != null;
    }

    void enqueue(Runnable task) {
        try {
            worker.execute(() -> {
                try {
                    task.run();
                } catch (RuntimeException failure) {
                    LOG.warn("An email verification operation failed. It can be retried from ExpoSync.");
                }
            });
        } catch (RejectedExecutionException busy) {
            LOG.warn("The email verification queue could not accept work.");
        }
    }

    @TransactionalEventListener
    public void afterCommit(Link link) {
        if (enabled()) enqueue(() -> send(link));
    }

    @TransactionalEventListener
    public void afterCommit(Invitation invitation) {
        if (enabled()) enqueue(() -> send(invitation));
    }

    @TransactionalEventListener
    public void afterCommit(IndustryInvitation invitation) {
        if (enabled()) enqueue(() -> send(invitation));
    }

    private void send(Link link) {
        dispatch(
                link.email(),
                "Verify your ExpoSync email",
                "Open this link and confirm your email address:\n\n"
                        + verificationPage + "#token=" + link.token()
                        + "\n\nThe link expires in " + link.minutes() + " minutes. Account approval is a separate step."
                        + "\nIf you did not request this email, you can ignore it."
        );
    }

    private void send(Invitation invitation) {
        dispatch(
                invitation.email(),
                "Accept your ExpoSync faculty coordinator invitation",
                "Your college invited you to join ExpoSync as a faculty coordinator.\n\n"
                        + "Choose a password and accept the invitation here:\n\n"
                        + verificationPage.resolve("/faculty-invite") + "#token=" + invitation.token()
                        + "\n\nThe link expires in " + invitation.hours() + " hours and can be used once."
                        + "\nIf you did not expect this invitation, you can ignore this email."
        );
    }

    private void send(IndustryInvitation invitation) {
        dispatch(
                invitation.email(),
                "Accept your ExpoSync industry staff invitation",
                "Your industry invited you to join ExpoSync as an "
                        + (invitation.role().equals("INDUSTRY_MENTOR") ? "industry mentor" : "industry supervisor")
                        + ".\n\nIf you are new to ExpoSync, choose a password and accept the invitation here:\n\n"
                        + verificationPage.resolve("/industry-invite") + "#token=" + invitation.token()
                        + "\n\nIf you already have an ExpoSync account, sign in with that account first, then reopen this link."
                        + "\nThe link expires in " + invitation.hours() + " hours and can be used once."
                        + "\nIf you did not expect this invitation, you can ignore this email."
        );
    }

    void dispatch(String recipient, String subject, String textContent) {
        if (httpClient != null) {
            sendViaBrevo(recipient, subject, textContent);
            return;
        }
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject(subject);
        message.setText(textContent);
        sender.send(message);
    }

    private void sendViaBrevo(String recipient, String subject, String textContent) {
        String payload = brevoPayloadJson(fromName, from, recipient, subject, textContent);
        HttpRequest request = HttpRequest.newBuilder(brevoEndpoint)
                .timeout(brevoTimeout)
                .header("api-key", brevoApiKey)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8))
                .build();
        try {
            HttpResponse<Void> response = httpClient.send(request, HttpResponse.BodyHandlers.discarding());
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                LOG.warn("Brevo email delivery failed with HTTP status {}.", status);
                throw new IllegalStateException("Brevo email delivery failed with HTTP status " + status + ".");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            LOG.warn("Brevo email delivery was interrupted.");
            throw new IllegalStateException("Brevo email delivery was interrupted.", interrupted);
        } catch (IOException failure) {
            LOG.warn("Brevo email delivery failed due to a network or timeout error.");
            throw new IllegalStateException("Brevo email delivery failed due to a network or timeout error.", failure);
        }
    }

    private static String brevoPayloadJson(String senderName, String senderEmail, String recipientEmail,
                                           String subject, String textContent) {
        return "{\"sender\":{\"name\":" + jsonString(senderName)
                + ",\"email\":" + jsonString(senderEmail) + "}"
                + ",\"to\":[{\"email\":" + jsonString(recipientEmail) + "}]"
                + ",\"subject\":" + jsonString(subject)
                + ",\"textContent\":" + jsonString(textContent) + "}";
    }

    private static String jsonString(String value) {
        StringBuilder out = new StringBuilder(value.length() + 16);
        out.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    @PreDestroy
    void close() {
        worker.shutdown();
    }

    private static String required(Environment env, String name) {
        String value = env.getProperty(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing email setting: " + name);
        return value;
    }

    private static void validateSender(String from) {
        try {
            var address = new InternetAddress(from, true);
            address.validate();
            if (address.getPersonal() != null || !from.equals(address.getAddress())) throw new AddressException();
        } catch (AddressException invalid) {
            throw new IllegalArgumentException("The SMTP sender must be a single mailbox.");
        }
    }

    private static URI verificationUri(String value, boolean local, boolean developmentProfile) {
        URI uri;
        try {
            uri = URI.create(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("The frontend verification URL is invalid.");
        }
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || !"/verify-email".equals(uri.getRawPath())
                || !(local ? LOOPBACK.contains(uri.getHost()) && "http".equals(uri.getScheme())
                           : "https".equals(uri.getScheme()) || (developmentProfile && LOCAL_DEVELOPMENT_PAGE.equals(uri)))) {
            throw new IllegalArgumentException("Use the configured frontend /verify-email URL for this delivery mode.");
        }
        return uri;
    }

    record Link(String email, String token, int minutes) {
        @Override
        public String toString() {
            return "ExpoSync verification email";
        }
    }

    public record Invitation(String email, String token, int hours) {
        @Override
        public String toString() {
            return "ExpoSync faculty invitation";
        }
    }

    public record IndustryInvitation(String email, String token, int hours, String role) {
        @Override
        public String toString() {
            return "ExpoSync industry staff invitation";
        }
    }
}

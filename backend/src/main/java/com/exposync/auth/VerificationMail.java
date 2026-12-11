package com.exposync.auth;

import jakarta.annotation.PreDestroy;
import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

import java.net.URI;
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
    private final JavaMailSenderImpl sender;
    private final String from;
    private final URI verificationPage;
    private final ThreadPoolExecutor worker = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(128), work -> {
                Thread thread = new Thread(work, "exposync-verification");
                thread.setDaemon(true);
                return thread;
            });

    public VerificationMail(Environment env) {
        String mode = env.getProperty("EXPOSYNC_EMAIL_MODE", "disabled");
        if ("disabled".equals(mode)) {
            sender = null;
            from = null;
            verificationPage = null;
            return;
        }

        boolean local = "development".equals(mode);
        if (!local && !"smtp".equals(mode)) {
            throw new IllegalArgumentException("Email delivery mode must be disabled, development or smtp.");
        }
        boolean developmentProfile = env.acceptsProfiles(Profiles.of("dev"));
        if (local && !developmentProfile) {
            throw new IllegalArgumentException("The development email sink requires the dev profile.");
        }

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
        return sender != null;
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
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(link.email());
        message.setSubject("Verify your ExpoSync email");
        message.setText("Open this link and confirm your email address:\n\n"
                + verificationPage + "#token=" + link.token()
                + "\n\nThe link expires in " + link.minutes() + " minutes. Account approval is a separate step."
                + "\nIf you did not request this email, you can ignore it.");
        sender.send(message);
    }

    private void send(Invitation invitation) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(invitation.email());
        message.setSubject("Accept your ExpoSync faculty coordinator invitation");
        message.setText("Your college invited you to join ExpoSync as a faculty coordinator.\n\n"
                + "Choose a password and accept the invitation here:\n\n"
                + verificationPage.resolve("/faculty-invite") + "#token=" + invitation.token()
                + "\n\nThe link expires in " + invitation.hours() + " hours and can be used once."
                + "\nIf you did not expect this invitation, you can ignore this email.");
        sender.send(message);
    }

    private void send(IndustryInvitation invitation) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(invitation.email());
        message.setSubject("Accept your ExpoSync industry staff invitation");
        message.setText("Your industry invited you to join ExpoSync as an "
                + (invitation.role().equals("INDUSTRY_MENTOR") ? "industry mentor" : "industry supervisor")
                + ".\n\nIf you are new to ExpoSync, choose a password and accept the invitation here:\n\n"
                + verificationPage.resolve("/industry-invite") + "#token=" + invitation.token()
                + "\n\nIf you already have an ExpoSync account, sign in with that account first, then reopen this link."
                + "\nThe link expires in " + invitation.hours() + " hours and can be used once."
                + "\nIf you did not expect this invitation, you can ignore this email.");
        sender.send(message);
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

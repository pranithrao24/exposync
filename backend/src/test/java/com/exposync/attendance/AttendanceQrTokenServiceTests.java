package com.exposync.attendance;

import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttendanceQrTokenServiceTests {

    @Test
    void validatesTtlBoundsAndGeneratesUniqueOpaqueTokensWithSha256Digests() {
        var defaultService = new AttendanceQrTokenService(new MockEnvironment());
        assertThat(defaultService.ttlSeconds()).isEqualTo(300);

        var customService = new AttendanceQrTokenService(
                new MockEnvironment().withProperty("EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS", "180"));
        assertThat(customService.ttlSeconds()).isEqualTo(180);

        String tokenA = customService.generateOpaqueToken();
        String tokenB = customService.generateOpaqueToken();
        assertThat(tokenA).isNotEqualTo(tokenB);
        assertThat(tokenA.length()).isGreaterThanOrEqualTo(32);

        String digestA = customService.digestHex(tokenA);
        assertThat(digestA).hasSize(64).matches("[0-9a-f]{64}");
        assertThat(digestA).isNotEqualTo(tokenA);
        assertThat(customService.digestHex(tokenA)).isEqualTo(digestA);

        assertThatThrownBy(() -> new AttendanceQrTokenService(
                new MockEnvironment().withProperty("EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS", "30")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AttendanceQrTokenService(
                new MockEnvironment().withProperty("EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS", "3601")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new AttendanceQrTokenService(
                new MockEnvironment().withProperty("EXPOSYNC_ATTENDANCE_QR_TTL_SECONDS", "not-a-number")))
                .isInstanceOf(IllegalStateException.class);
    }
}

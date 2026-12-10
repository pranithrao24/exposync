package com.exposync.admin;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

import static org.assertj.core.api.Assertions.*;

class VerificationEvidenceTests {
    @Test
    void validatesAndNormalizesCollegeAndIndustryImages() throws Exception {
        var source = new BufferedImage(16, 16, BufferedImage.TYPE_INT_RGB);
        var bytes = new ByteArrayOutputStream();
        ImageIO.write(source, "jpg", bytes);
        var file = new MockMultipartFile("institution", "fixture.jpg", "image/jpeg", bytes.toByteArray());
        var college = VerificationEvidence.read("college", file, file, file);
        assertThat(college).extracting(VerificationEvidence.Document::category)
                .containsExactly("RECOGNITION", "AFFILIATION", "REPRESENTATIVE");
        assertThat(college.getFirst().content()).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');
        assertThat(VerificationEvidence.read("industry", file, null, file))
                .extracting(VerificationEvidence.Document::category)
                .containsExactly("BUSINESS_REGISTRATION", "REPRESENTATIVE");
    }

    @Test
    void rejectsFakeOversizedAndMissingEvidence() {
        var fake = new MockMultipartFile("institution", "forged.png", "image/png", "<html>".getBytes());
        var large = new MockMultipartFile("institution", "large.png", "image/png", new byte[2 * 1024 * 1024 + 1]);
        assertThatThrownBy(() -> VerificationEvidence.read("industry", fake, null, fake))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> VerificationEvidence.read("industry", large, null, large))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> VerificationEvidence.read("college", null, null, null))
                .isInstanceOf(ResponseStatusException.class);
    }
}

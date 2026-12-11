package com.exposync.admin;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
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

    @Test
    void acceptsStaticPdfAndRejectsMimeExtensionContentMismatches() throws Exception {
        byte[] bytes = pdf(false, false);
        var valid = file("identity.PDF", "application/pdf", bytes);
        var document = VerificationEvidence.read("industry", valid, null, valid).getFirst();
        assertThat(document.mediaType()).isEqualTo("application/pdf");
        try (var reopened = Loader.loadPDF(document.content())) {
            assertThat(reopened.getNumberOfPages()).isEqualTo(1);
        }
        reject(file("identity.png", "application/pdf", bytes));
        reject(file("identity.pdf", "image/png", bytes));
        reject(file("identity.png", "image/png", bytes));
        reject(file("../identity.pdf", "application/pdf", bytes));
        reject(file("identity.exe", "application/pdf", bytes));
    }

    @Test
    void rejectsMalformedEncryptedAndInteractivePdfs() throws Exception {
        reject(file("broken.pdf", "application/pdf", "%PDF-1.7\ninvalid\n%%EOF".getBytes()));
        reject(file("encrypted.pdf", "application/pdf", pdf(true, false)));
        reject(file("interactive.pdf", "application/pdf", pdf(false, true)));
    }

    private static MockMultipartFile file(String name, String type, byte[] bytes) {
        return new MockMultipartFile("institution", name, type, bytes);
    }

    private static void reject(MockMultipartFile upload) {
        assertThatThrownBy(() -> VerificationEvidence.read("industry", upload, null, upload))
                .isInstanceOf(ResponseStatusException.class);
    }

    private static byte[] pdf(boolean encrypted, boolean interactive) throws Exception {
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            if (interactive) pdf.getDocumentCatalog().setOpenAction(new PDActionJavaScript("void(0)"));
            if (encrypted) pdf.protect(new StandardProtectionPolicy("owner", "reader", new AccessPermission()));
            pdf.save(output);
            return output.toByteArray();
        }
    }
}

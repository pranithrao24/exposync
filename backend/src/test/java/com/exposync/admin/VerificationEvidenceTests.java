package com.exposync.admin;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionJavaScript;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionLaunch;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import org.apache.pdfbox.text.PDFTextStripper;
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
        reject(file("launch.pdf", "application/pdf", launchPdf()));
        reject(file("embedded.pdf", "application/pdf", embeddedFilePdf()));
        reject(file("js-uri.pdf", "application/pdf", hyperlinkPdf("javascript:alert(1)")));
        reject(file("hidden-ap-js.pdf", "application/pdf", linkWithHiddenAppearanceJsPdf()));
        reject(file("oversize.pdf", "application/pdf", new byte[2 * 1024 * 1024 + 1]));
    }

    @Test
    void sanitizesOrdinaryHyperlinksAndSafeInternalNavigationWhilePreservingContent() throws Exception {
        var linked = file("recognition.pdf", "application/pdf", hyperlinkPdf("https://exposync.vercel.app"));
        var mailto = file("affiliation.pdf", "application/pdf", hyperlinkPdf("mailto:registrar@college.edu"));
        var nav = file("representative.pdf", "application/pdf", internalNavigationPdf());

        var documents = VerificationEvidence.read("college", linked, mailto, nav);
        assertThat(documents).hasSize(3);
        for (var doc : documents) {
            assertThat(doc.mediaType()).isEqualTo("application/pdf");
            try (var reopened = Loader.loadPDF(doc.content())) {
                assertThat(reopened.getNumberOfPages()).isEqualTo(1);
                assertThat(reopened.getDocumentCatalog().getCOSObject().containsKey(COSName.OPEN_ACTION)).isFalse();
                assertThat(reopened.getPage(0).getCOSObject().containsKey(COSName.ANNOTS)).isFalse();
                String text = new PDFTextStripper().getText(reopened);
                assertThat(text).contains("ExpoSync Institutional Verification");
            }
        }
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

    private static byte[] hyperlinkPdf(String uri) throws Exception {
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var page = new PDPage();
            pdf.addPage(page);
            writeSampleText(pdf, page);
            var link = new PDAnnotationLink();
            link.setRectangle(new PDRectangle(50, 700, 200, 20));
            var action = new PDActionURI();
            action.setURI(uri);
            link.setAction(action);
            page.getAnnotations().add(link);
            pdf.save(output);
            return output.toByteArray();
        }
    }

    private static byte[] internalNavigationPdf() throws Exception {
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var page = new PDPage();
            pdf.addPage(page);
            writeSampleText(pdf, page);
            var dest = new PDPageFitDestination();
            dest.setPage(page);
            var goTo = new PDActionGoTo();
            goTo.setDestination(dest);
            pdf.getDocumentCatalog().setOpenAction(goTo);
            pdf.save(output);
            return output.toByteArray();
        }
    }

    private static byte[] launchPdf() throws Exception {
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            var launch = new PDActionLaunch();
            launch.getCOSObject().setString(COSName.F, "cmd.exe");
            pdf.getDocumentCatalog().setOpenAction(launch);
            pdf.save(output);
            return output.toByteArray();
        }
    }

    private static byte[] embeddedFilePdf() throws Exception {
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            var ef = new COSDictionary();
            ef.setItem(COSName.TYPE, COSName.getPDFName("Filespec"));
            var names = new COSDictionary();
            names.setItem(COSName.EMBEDDED_FILES, new COSArray());
            pdf.getDocumentCatalog().getCOSObject().setItem(COSName.NAMES, names);
            pdf.getDocumentCatalog().getCOSObject().setItem(COSName.getPDFName("AF"), ef);
            pdf.save(output);
            return output.toByteArray();
        }
    }

    private static byte[] linkWithHiddenAppearanceJsPdf() throws Exception {
        try (var pdf = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var page = new PDPage();
            pdf.addPage(page);
            var link = new PDAnnotationLink();
            link.setRectangle(new PDRectangle(50, 700, 200, 20));
            var hidden = new COSDictionary();
            hidden.setItem(COSName.JS, new org.apache.pdfbox.cos.COSString("alert(1)"));
            link.getCOSObject().setItem(COSName.AP, hidden);
            page.getAnnotations().add(link);
            pdf.save(output);
            return output.toByteArray();
        }
    }

    private static void writeSampleText(PDDocument pdf, PDPage page) throws Exception {
        try (var stream = new PDPageContentStream(pdf, page)) {
            stream.beginText();
            stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            stream.newLineAtOffset(50, 720);
            stream.showText("ExpoSync Institutional Verification");
            stream.endText();
        }
    }
}

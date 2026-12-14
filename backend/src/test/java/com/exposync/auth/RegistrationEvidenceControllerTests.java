package com.exposync.auth;

import com.exposync.admin.VerificationEvidence.Document;
import com.exposync.user.RoleCode;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class RegistrationEvidenceControllerTests {
    @Test
    void collegeMultipartRegistrationAcceptsThreeValidDocumentsAndPreservesPendingApproval() throws Exception {
        var identity = mock(IdentityAccounts.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AuthController(
                mock(AuthService.class), identity, mock(JdbcClient.class), new MockEnvironment())).build();

        byte[] linkedPdf = pdfWithLink();
        var registration = jsonPart("""
                {"displayName":"College Registrar","organizationName":"Demo Institute of Technology",
                 "email":"registrar@demo-college.edu","password":"secure-passphrase-123"}
                """);
        var institution = new MockMultipartFile("institution", "recognition.pdf", "application/pdf", linkedPdf);
        var affiliation = new MockMultipartFile("affiliation", "affiliation.pdf", "application/pdf", linkedPdf);
        var representative = new MockMultipartFile("representative", "representative.pdf", "application/pdf", linkedPdf);

        mvc.perform(multipart("/api/v1/auth/register/college")
                        .file(registration).file(institution).file(affiliation).file(representative))
                .andExpect(status().isAccepted());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Document>> docsCaptor = ArgumentCaptor.forClass(List.class);
        verify(identity).register(eq(RoleCode.COLLEGE_ADMIN), eq("registrar@demo-college.edu"),
                eq("secure-passphrase-123"), eq("College Registrar"), isNull(),
                eq("Demo Institute of Technology"), docsCaptor.capture());
        assertThat(docsCaptor.getValue()).extracting(Document::category)
                .containsExactly("RECOGNITION", "AFFILIATION", "REPRESENTATIVE");
    }

    @Test
    void industryMultipartRegistrationAcceptsTwoValidDocuments() throws Exception {
        var identity = mock(IdentityAccounts.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AuthController(
                mock(AuthService.class), identity, mock(JdbcClient.class), new MockEnvironment())).build();

        byte[] cleanPdf = cleanPdf();
        var registration = jsonPart("""
                {"displayName":"Industry Lead","organizationName":"Demo Manufacturing Ltd",
                 "email":"lead@demo-industry.com","password":"secure-passphrase-123"}
                """);
        var institution = new MockMultipartFile("institution", "registration.pdf", "application/pdf", cleanPdf);
        var representative = new MockMultipartFile("representative", "representative.pdf", "application/pdf", cleanPdf);

        mvc.perform(multipart("/api/v1/auth/register/industry")
                        .file(registration).file(institution).file(representative))
                .andExpect(status().isAccepted());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Document>> docsCaptor = ArgumentCaptor.forClass(List.class);
        verify(identity).register(eq(RoleCode.INDUSTRY_ADMIN), eq("lead@demo-industry.com"),
                eq("secure-passphrase-123"), eq("Industry Lead"), isNull(),
                eq("Demo Manufacturing Ltd"), docsCaptor.capture());
        assertThat(docsCaptor.getValue()).extracting(Document::category)
                .containsExactly("BUSINESS_REGISTRATION", "REPRESENTATIVE");
    }

    @Test
    void invalidDocumentReturnsHttp400AndCreatesNoRecords() throws Exception {
        var identity = mock(IdentityAccounts.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AuthController(
                mock(AuthService.class), identity, mock(JdbcClient.class), new MockEnvironment())).build();

        byte[] cleanPdf = cleanPdf();
        byte[] embeddedPdf = embeddedFilePdf();
        var registration = jsonPart("""
                {"displayName":"College Registrar","organizationName":"Demo Institute of Technology",
                 "email":"registrar@demo-college.edu","password":"secure-passphrase-123"}
                """);
        var badInstitution = new MockMultipartFile("institution", "recognition.pdf", "application/pdf", embeddedPdf);
        var affiliation = new MockMultipartFile("affiliation", "affiliation.pdf", "application/pdf", cleanPdf);
        var representative = new MockMultipartFile("representative", "representative.pdf", "application/pdf", cleanPdf);

        mvc.perform(multipart("/api/v1/auth/register/college")
                        .file(registration).file(badInstitution).file(affiliation).file(representative))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(identity);
    }

    private static MockMultipartFile jsonPart(String json) {
        return new MockMultipartFile("registration", "", MediaType.APPLICATION_JSON_VALUE,
                json.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] cleanPdf() throws Exception {
        try (var pdf = new PDDocument(); var out = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            pdf.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] pdfWithLink() throws Exception {
        try (var pdf = new PDDocument(); var out = new ByteArrayOutputStream()) {
            var page = new PDPage();
            pdf.addPage(page);
            var link = new PDAnnotationLink();
            link.setRectangle(new PDRectangle(50, 700, 200, 20));
            var action = new PDActionURI();
            action.setURI("https://exposync.vercel.app");
            link.setAction(action);
            page.getAnnotations().add(link);
            pdf.save(out);
            return out.toByteArray();
        }
    }

    private static byte[] embeddedFilePdf() throws Exception {
        try (var pdf = new PDDocument(); var out = new ByteArrayOutputStream()) {
            pdf.addPage(new PDPage());
            var ef = new COSDictionary();
            ef.setItem(COSName.TYPE, COSName.getPDFName("Filespec"));
            var names = new COSDictionary();
            names.setItem(COSName.EMBEDDED_FILES, new COSArray());
            pdf.getDocumentCatalog().getCOSObject().setItem(COSName.NAMES, names);
            pdf.getDocumentCatalog().getCOSObject().setItem(COSName.getPDFName("AF"), ef);
            pdf.save(out);
            return out.toByteArray();
        }
    }
}

package com.exposync.certificate;

import com.exposync.certificate.CertificateModels.*;
import com.exposync.opportunity.OpportunityModels.ExposureType;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CertificatePdfAndQrTests {

    @Test
    void encodesAndIndependentlyDecodesQrPngImagesAcrossVersionsAndLengths() throws Exception {
        String longV7Payload = "https://exposync.example.org/verify-certificate?token="
                + "A1b2C3d4E5f6G7h8I9j0K1l2M3n4O5p6Q7r8S9t0U1v2W3x4Y5z6_extra_v7_len_check_0123456789";
        String longV10Payload = "https://exposync.example.org/verify-certificate?token="
                + "V10ByteLengthSixteenBitsCheck_0123456789_ABCDEFGHIJKLMNOPQRSTUVWXYZ_0123456789_"
                + "abcdefghijklmnopqrstuvwxyz_0123456789_END_MARKER_OK";
        for (String payload : List.of(
                "http://localhost:5173?t=1",
                "http://localhost:5173/verify-certificate?token=abc1234567890XYZ",
                "https://exposync.example.org/verify-certificate?token=longer-unicode-check-José-Núñez-0123456789ABCDEF",
                longV7Payload,
                longV10Payload)) {
            boolean[][] matrix = QrCodeEncoder.encode(payload);
            String dataUrl = QrCodeEncoder.toPngDataUrl(matrix, 6, 4);
            assertThat(dataUrl).startsWith("data:image/png;base64,");
            byte[] pngBytes = Base64.getDecoder().decode(dataUrl.substring("data:image/png;base64,".length()));
            String decoded = decodeQrPngPixelByPixel(pngBytes);
            assertThat(decoded).isEqualTo(payload);
        }
    }

    @Test
    void rendersValidA4LandscapePdfWithWrappedLongTitlesUnicodeAndRevocationBanner() throws Exception {
        MockEnvironment env = new MockEnvironment()
                .withProperty("EXPOSYNC_PUBLIC_VERIFY_BASE_URL", "http://localhost:5173/verify-certificate");
        CertificatePdfService service = new CertificatePdfService(env);

        CertificateRecord active = sampleCertificate(
                "EXP-CERT-2026-ABCDEF123456",
                "José María Núñez — LongParticipantNameForWrappingVerificationInLandscapeCertificateLayout",
                "Extremely Comprehensive Industrial Automation, CNC Precision Calibration & Robotics Safety Program",
                CertificateStatus.ISSUED,
                null, null);

        byte[] activePdf = service.renderCertificatePdf(active);
        assertThat(new String(activePdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");

        try (PDDocument doc = Loader.loadPDF(activePdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            PDPage page = doc.getPage(0);
            float pageW = page.getMediaBox().getWidth();
            float pageH = page.getMediaBox().getHeight();
            assertThat(pageW).isGreaterThan(pageH);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text)
                    .contains("ExpoSync")
                    .contains("CERTIFICATE OF INDUSTRIAL EXPOSURE")
                    .contains("EXP-CERT-2026-ABCDEF123456")
                    .contains("Edunet Private Limited")
                    .contains("VNR Engineering College")
                    .contains("2026-12-10")
                    .contains("HighEntropyVerificationTok_123456")
                    .doesNotContain("REVOKED - INVALID CREDENTIAL")
                    .doesNotContain("22ME001")
                    .doesNotContain("student1@college.edu");

            BufferedImage renderedPage = new PDFRenderer(doc).renderImageWithDPI(0, 300f);
            float scale = 300f / 72f;
            BufferedImage qrCrop = renderedPage.getSubimage(
                    Math.round((pageW - 54f - 114f - 2f) * scale),
                    Math.round((pageH - 82f - 114f - 2f) * scale),
                    Math.round(118f * scale),
                    Math.round(118f * scale));
            assertThat(decodeQrBufferedImage(qrCrop))
                    .isEqualTo("http://localhost:5173/verify-certificate?token=HighEntropyVerificationTok_123456");
        }

        // Stress test: maximum 160-character Student/College/Industry/Opportunity + long Skills + REVOKED banner + non-Latin script
        String longName = "Aarav ".repeat(26).strip();
        String longOrg = "Very Long Institute & Industrial Automation Consortium of Engineering Excellence ".repeat(2).strip();
        String longOpp = "Comprehensive Industrial Robotics, PLC Control, Precision Metrology & Automated Inspection ".repeat(2).strip();
        String longSkills = "CNC Tooling (5/5), Industrial Safety (5/5), PLC Diagnostics (4/5), Quality Assurance (4/5), CAD Modeling (5/5), Calibration (4/5), Teamwork (5/5)";
        CertificateRecord stressed = new CertificateRecord(
                11L, "EXP-CERT-2026-STRESS123456", longOpp.substring(0, 160),
                102L, 42L, 6L, longOpp.substring(0, 160), ExposureType.LIVE_INDUSTRY_PROJECT,
                2L, longOrg.substring(0, 160), 11L, longName,
                "student1@college.edu", "22ME001", 1L, longOrg.substring(0, 160),
                10L, "Mechanical & Manufacturing Engineering Department", 9L, "Batch B",
                "2026-12-10T09:00:00Z", "2026-12-10T12:00:00Z",
                180, 175, 2, new BigDecimal("4.80"), new BigDecimal("96.00"),
                "EXCELLENT", longSkills,
                CertificateSource.GENERATED, "2026-12-10T12:05:00Z", "2026-12-11T09:00:00Z",
                null, CertificateStatus.REVOKED, "2026-12-11T10:15:00Z",
                "Attendance record invalidated.", null, "Edunet Admin", null, true,
                "HighEntropyVerificationTok_123456",
                "http://localhost:5173/verify-certificate?token=HighEntropyVerificationTok_123456",
                "data:image/png;base64,...", true, "Verified", true, true);

        byte[] stressedPdf = service.renderCertificatePdf(stressed);
        try (PDDocument doc = Loader.loadPDF(stressedPdf)) {
            assertThat(doc.getNumberOfPages()).isEqualTo(1);
            String text = new PDFTextStripper().getText(doc);
            assertThat(text)
                    .contains("REVOKED - INVALID CREDENTIAL")
                    .contains("EXP-CERT-2026-STRESS123456")
                    .contains("Verification URL:")
                    .contains("HighEntropyVerificationTok_123456")
                    .contains("Verified Skills:");
        }
    }

    @Test
    void rejectsUnsafePublicVerifyBaseUrlConfiguration() {
        assertThatThrownBy(() -> new CertificatePdfService(
                new MockEnvironment().withProperty("EXPOSYNC_PUBLIC_VERIFY_BASE_URL", "javascript:alert(1)")))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new CertificatePdfService(
                new MockEnvironment().withProperty("EXPOSYNC_PUBLIC_VERIFY_BASE_URL", "https://user:pass@example.com/verify")))
                .isInstanceOf(IllegalStateException.class);
    }

    private static CertificateRecord sampleCertificate(
            String serial, String studentName, String oppTitle,
            CertificateStatus status, String revokedAt, String revocationReason) {
        return new CertificateRecord(
                10L, serial, "Certificate of Industrial Exposure",
                101L, 41L, 5L, oppTitle, ExposureType.PRACTICAL_TRAINING,
                2L, "Edunet Private Limited", 10L, studentName,
                "student1@college.edu", "22ME001", 1L, "VNR Engineering College",
                10L, "Mechanical Engineering", 9L, "Batch A",
                "2026-12-10T09:00:00Z", "2026-12-10T12:00:00Z",
                180, 172, 1, new BigDecimal("4.67"), new BigDecimal("93.33"),
                "EXCELLENT", "Industrial Safety Compliance (5/5), CNC Setup (4/5)",
                CertificateSource.GENERATED, "2026-12-10T12:05:00Z", "2026-12-11T09:00:00Z",
                null, status, revokedAt, revocationReason, null,
                "Edunet Admin", null, true, "HighEntropyVerificationTok_123456",
                "http://localhost:5173/verify-certificate?token=HighEntropyVerificationTok_123456",
                "data:image/png;base64,...", true, "Verified", true, true);
    }

    // Independent ISO/IEC 18004 pixel decoder with format BCH, unmask, de-interleaving & GF(256) syndrome check
    private static String decodeQrPngPixelByPixel(byte[] pngBytes) throws Exception {
        return decodeQrBufferedImage(ImageIO.read(new ByteArrayInputStream(pngBytes)));
    }

    private static String decodeQrBufferedImage(BufferedImage img) {
        int w = img.getWidth();
        int h = img.getHeight();
        int minX = w, minY = h, maxX = -1, maxY = -1;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                if ((img.getRGB(x, y) & 0xFF) < 128) {
                    if (x < minX) minX = x;
                    if (y < minY) minY = y;
                    if (x > maxX) maxX = x;
                    if (y > maxY) maxY = y;
                }
            }
        }
        assertThat(maxX).isGreaterThan(minX);
        int boxW = maxX - minX + 1;
        int boxH = maxY - minY + 1;
        assertThat(Math.abs(boxW - boxH)).isLessThanOrEqualTo(Math.max(4, (int) (boxW * 0.04)));

        int finderBarPx = 0;
        while (minX + finderBarPx <= maxX && (img.getRGB(minX + finderBarPx, minY + 1) & 0xFF) < 128) {
            finderBarPx++;
        }
        assertThat(finderBarPx).isGreaterThanOrEqualTo(7);
        double modPx = finderBarPx / 7.0;
        int rawSize = (int) Math.round(boxW / modPx);
        int verEstimate = Math.max(1, Math.min(10, Math.round((rawSize - 17) / 4f)));
        int size = 17 + 4 * verEstimate;

        boolean[][] grid = new boolean[size][size];
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                int px = Math.min(w - 1, (int) (minX + (c + 0.5) * boxW / size));
                int py = Math.min(h - 1, (int) (minY + (r + 0.5) * boxH / size));
                grid[r][c] = (img.getRGB(px, py) & 0xFF) < 128;
            }
        }

        // Read Copy 1 format info MSB at (8,0) -> LSB at (0,8)
        int fmt1 = 0;
        for (int i = 14; i >= 9; i--) fmt1 = (fmt1 << 1) | (grid[8][14 - i] ? 1 : 0);
        fmt1 = (fmt1 << 1) | (grid[8][7] ? 1 : 0);
        fmt1 = (fmt1 << 1) | (grid[8][8] ? 1 : 0);
        fmt1 = (fmt1 << 1) | (grid[7][8] ? 1 : 0);
        for (int i = 5; i >= 0; i--) fmt1 = (fmt1 << 1) | (grid[i][8] ? 1 : 0);

        // Read Copy 2 format info MSB at (size-1,8) -> LSB at (8,size-1)
        int fmt2 = 0;
        for (int i = 14; i >= 8; i--) fmt2 = (fmt2 << 1) | (grid[size - 15 + i][8] ? 1 : 0);
        for (int i = 7; i >= 0; i--) fmt2 = (fmt2 << 1) | (grid[8][size - 1 - i] ? 1 : 0);

        assertThat(fmt1).isEqualTo(fmt2);
        int unmaskedFmt = fmt1 ^ 0x5412;
        int fmtRem = unmaskedFmt;
        for (int b = 14; b >= 10; b--) {
            if (((fmtRem >>> b) & 1) != 0) {
                fmtRem ^= (0x537 << (b - 10));
            }
        }
        assertThat(fmtRem).isZero();
        int ecLevel = (unmaskedFmt >>> 13) & 0x3;
        int mask = (unmaskedFmt >>> 10) & 0x7;
        assertThat(ecLevel).isEqualTo(0); // Level M

        int version = (size - 17) / 4;
        boolean[][] reserved = reservedPatternMask(version, size);
        int[] eccTable = versionEccSpecM(version); // totalCw, eccPerBlock, g1Blocks, g1Data, g2Blocks, g2Data

        List<Integer> rawBits = new ArrayList<>();
        boolean upward = true;
        for (int rightCol = size - 1; rightCol >= 1; rightCol -= 2) {
            if (rightCol == 6) rightCol = 5;
            for (int step = 0; step < size; step++) {
                int r = upward ? (size - 1 - step) : step;
                for (int dx = 0; dx < 2; dx++) {
                    int c = rightCol - dx;
                    if (!reserved[r][c]) {
                        boolean masked = grid[r][c];
                        boolean flip = switch (mask) {
                            case 0 -> (r + c) % 2 == 0;
                            case 1 -> r % 2 == 0;
                            case 2 -> c % 3 == 0;
                            case 3 -> (r + c) % 3 == 0;
                            case 4 -> (r / 2 + c / 3) % 2 == 0;
                            case 5 -> ((r * c) % 2 + (r * c) % 3) == 0;
                            case 6 -> (((r * c) % 2 + (r * c) % 3) % 2) == 0;
                            case 7 -> (((r + c) % 2 + (r * c) % 3) % 2) == 0;
                            default -> false;
                        };
                        rawBits.add((masked ^ flip) ? 1 : 0);
                    }
                }
            }
            upward = !upward;
        }

        int totalCw = eccTable[0];
        byte[] allCw = new byte[totalCw];
        for (int i = 0; i < totalCw * 8; i++) {
            allCw[i >>> 3] = (byte) ((allCw[i >>> 3] << 1) | rawBits.get(i));
        }

        int ecPer = eccTable[1], g1B = eccTable[2], g1D = eccTable[3], g2B = eccTable[4], g2D = eccTable[5];
        int numBlocks = g1B + g2B;
        byte[][] dBlocks = new byte[numBlocks][];
        byte[][] eBlocks = new byte[numBlocks][];
        for (int b = 0; b < numBlocks; b++) {
            dBlocks[b] = new byte[b < g1B ? g1D : g2D];
            eBlocks[b] = new byte[ecPer];
        }
        int pos = 0;
        for (int col = 0; col < Math.max(g1D, g2D); col++) {
            for (int b = 0; b < numBlocks; b++) {
                if (col < dBlocks[b].length) dBlocks[b][col] = allCw[pos++];
            }
        }
        for (int col = 0; col < ecPer; col++) {
            for (int b = 0; b < numBlocks; b++) {
                eBlocks[b][col] = allCw[pos++];
            }
        }

        // Verify GF(256) Reed-Solomon syndromes == 0 for every block
        for (int b = 0; b < numBlocks; b++) {
            byte[] fullBlock = new byte[dBlocks[b].length + ecPer];
            System.arraycopy(dBlocks[b], 0, fullBlock, 0, dBlocks[b].length);
            System.arraycopy(eBlocks[b], 0, fullBlock, dBlocks[b].length, ecPer);
            for (int j = 0; j < ecPer; j++) {
                int root = gfPow(2, j);
                int eval = 0;
                for (byte sym : fullBlock) {
                    eval = gfMul(eval, root) ^ (sym & 0xFF);
                }
                assertThat(eval).isZero();
            }
        }

        byte[] dataStream = new byte[g1B * g1D + g2B * g2D];
        int p = 0;
        for (byte[] block : dBlocks) {
            System.arraycopy(block, 0, dataStream, p, block.length);
            p += block.length;
        }
        int mode = (dataStream[0] >>> 4) & 0xF;
        assertThat(mode).isEqualTo(4); // Byte mode
        int len;
        int dataStartByte;
        if (version >= 10) {
            len = ((dataStream[0] & 0xF) << 12) | ((dataStream[1] & 0xFF) << 4) | ((dataStream[2] >>> 4) & 0xF);
            dataStartByte = 2;
        } else {
            len = ((dataStream[0] & 0xF) << 4) | ((dataStream[1] >>> 4) & 0xF);
            dataStartByte = 1;
        }
        byte[] decoded = new byte[len];
        for (int i = 0; i < len; i++) {
            decoded[i] = (byte) (((dataStream[dataStartByte + i] & 0xF) << 4)
                    | ((dataStream[dataStartByte + i + 1] >>> 4) & 0xF));
        }
        return new String(decoded, StandardCharsets.UTF_8);
    }

    private static boolean[][] reservedPatternMask(int version, int size) {
        boolean[][] res = new boolean[size][size];
        for (int r = 0; r < 9; r++) {
            for (int c = 0; c < 9; c++) res[r][c] = true;
        }
        for (int r = 0; r < 9; r++) {
            for (int c = size - 8; c < size; c++) res[r][c] = true;
        }
        for (int r = size - 8; r < size; r++) {
            for (int c = 0; c < 9; c++) res[r][c] = true;
        }
        for (int i = 8; i < size - 8; i++) {
            res[6][i] = true;
            res[i][6] = true;
        }
        int[][] centers = {
                {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34}, {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}
        };
        for (int r : centers[version]) {
            for (int c : centers[version]) {
                if ((r <= 8 && c <= 8) || (r <= 8 && c >= size - 9) || (r >= size - 9 && c <= 8)) continue;
                for (int dr = -2; dr <= 2; dr++) {
                    for (int dc = -2; dc <= 2; dc++) res[r + dr][c + dc] = true;
                }
            }
        }
        if (version >= 7) {
            for (int r = 0; r < 6; r++) {
                for (int c = 0; c < 3; c++) {
                    res[r][size - 11 + c] = true;
                    res[size - 11 + c][r] = true;
                }
            }
        }
        return res;
    }

    private static int[] versionEccSpecM(int version) {
        return switch (version) {
            case 1 -> new int[]{26, 10, 1, 16, 0, 0};
            case 2 -> new int[]{44, 16, 1, 28, 0, 0};
            case 3 -> new int[]{70, 26, 1, 44, 0, 0};
            case 4 -> new int[]{100, 18, 2, 32, 0, 0};
            case 5 -> new int[]{134, 24, 2, 43, 0, 0};
            case 6 -> new int[]{172, 16, 4, 27, 0, 0};
            case 7 -> new int[]{196, 18, 4, 31, 0, 0};
            case 8 -> new int[]{242, 22, 2, 38, 2, 39};
            case 9 -> new int[]{292, 22, 3, 36, 2, 37};
            case 10 -> new int[]{346, 26, 4, 43, 1, 44};
            default -> throw new IllegalArgumentException();
        };
    }

    private static int gfPow(int base, int exp) {
        int res = 1;
        for (int i = 0; i < exp; i++) res = gfMul(res, base);
        return res;
    }

    private static int gfMul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }
}

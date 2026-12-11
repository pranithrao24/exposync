package com.exposync.certificate;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * Pure-Java ISO/IEC 18004 Byte-mode QR Code encoder (Error Correction Level M, Versions 1..10).
 * Keeps offline builds self-contained without extra third-party runtime dependencies.
 */
public final class QrCodeEncoder {
    private static final int ECC_FORMAT_M = 0b00; // ISO 18004: M = 00
    private static final int GF_POLY = 0x11D;

    private record VersionSpec(
            int version,
            int size,
            int totalCodewords,
            int eccPerBlock,
            int g1Blocks,
            int g1DataCw,
            int g2Blocks,
            int g2DataCw,
            int remainderBits,
            int[] alignmentCenters) {
        int totalDataCodewords() {
            return g1Blocks * g1DataCw + g2Blocks * g2DataCw;
        }
    }

    private static final VersionSpec[] VERSIONS_M = {
            null,
            new VersionSpec(1, 21, 26, 10, 1, 16, 0, 0, 0, new int[]{}),
            new VersionSpec(2, 25, 44, 16, 1, 28, 0, 0, 7, new int[]{6, 18}),
            new VersionSpec(3, 29, 70, 26, 1, 44, 0, 0, 7, new int[]{6, 22}),
            new VersionSpec(4, 33, 100, 18, 2, 32, 0, 0, 7, new int[]{6, 26}),
            new VersionSpec(5, 37, 134, 24, 2, 43, 0, 0, 7, new int[]{6, 30}),
            new VersionSpec(6, 41, 172, 16, 4, 27, 0, 0, 7, new int[]{6, 34}),
            new VersionSpec(7, 45, 196, 18, 4, 31, 0, 0, 0, new int[]{6, 22, 38}),
            new VersionSpec(8, 49, 242, 22, 2, 38, 2, 39, 0, new int[]{6, 24, 42}),
            new VersionSpec(9, 53, 292, 22, 3, 36, 2, 37, 0, new int[]{6, 26, 46}),
            new VersionSpec(10, 57, 346, 26, 4, 43, 1, 44, 0, new int[]{6, 28, 50})
    };

    private QrCodeEncoder() {}

    public static boolean[][] encode(String text) {
        Objects.requireNonNull(text, "QR payload must not be null");
        byte[] payload = text.getBytes(StandardCharsets.UTF_8);
        if (payload.length == 0) {
            throw new IllegalArgumentException("QR payload must not be empty");
        }
        VersionSpec spec = selectVersion(payload.length);
        byte[] allCodewords = buildInterleavedCodewords(payload, spec);

        int size = spec.size();
        boolean[][] modules = new boolean[size][size];
        boolean[][] reserved = new boolean[size][size];

        drawFunctionPatterns(spec, modules, reserved);
        placeDataCodewords(allCodewords, modules, reserved, spec.remainderBits());

        int bestMask = 0;
        int bestPenalty = Integer.MAX_VALUE;
        boolean[][] bestMatrix = null;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] candidate = copyMatrix(modules);
            applyMask(candidate, reserved, mask);
            drawFormatBits(candidate, ECC_FORMAT_M, mask);
            if (spec.version() >= 7) {
                drawVersionBits(candidate, spec.version());
            }
            int penalty = computePenalty(candidate);
            if (penalty < bestPenalty) {
                bestPenalty = penalty;
                bestMask = mask;
                bestMatrix = candidate;
            }
        }
        return Objects.requireNonNull(bestMatrix);
    }

    public static String toPngDataUrl(boolean[][] matrix, int modulePixels, int quietModules) {
        int size = matrix.length;
        int dim = (size + quietModules * 2) * modulePixels;
        BufferedImage image = new BufferedImage(dim, dim, BufferedImage.TYPE_BYTE_BINARY);
        int white = 0xFFFFFF;
        int black = 0x000000;
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                int mr = y / modulePixels - quietModules;
                int mc = x / modulePixels - quietModules;
                boolean dark = mr >= 0 && mr < size && mc >= 0 && mc < size && matrix[mr][mc];
                image.setRGB(x, y, dark ? black : white);
            }
        }
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(image, "png", out);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to render QR PNG", ex);
        }
    }

    private static VersionSpec selectVersion(int byteLength) {
        for (int v = 1; v <= 10; v++) {
            VersionSpec spec = VERSIONS_M[v];
            int countBits = v >= 10 ? 16 : 8;
            int headerBits = 4 + countBits;
            int capacityBits = spec.totalDataCodewords() * 8;
            if (headerBits + byteLength * 8 <= capacityBits) {
                return spec;
            }
        }
        throw new IllegalArgumentException("Payload exceeds Version 10-M QR capacity (" + byteLength + " bytes).");
    }

    private static byte[] buildInterleavedCodewords(byte[] payload, VersionSpec spec) {
        BitBuffer bits = new BitBuffer();
        bits.appendBits(0b0100, 4); // Byte mode
        bits.appendBits(payload.length, spec.version() >= 10 ? 16 : 8);
        for (byte b : payload) {
            bits.appendBits(b & 0xFF, 8);
        }

        int dataCapBits = spec.totalDataCodewords() * 8;
        int terminator = Math.min(4, dataCapBits - bits.bitLength());
        bits.appendBits(0, terminator);
        bits.appendBits(0, (8 - (bits.bitLength() % 8)) % 8);

        boolean altPad = true;
        while (bits.bitLength() < dataCapBits) {
            bits.appendBits(altPad ? 0xEC : 0x11, 8);
            altPad = !altPad;
        }
        byte[] dataBytes = bits.toByteArray();

        int numBlocks = spec.g1Blocks() + spec.g2Blocks();
        byte[][] dataBlocks = new byte[numBlocks][];
        byte[][] eccBlocks = new byte[numBlocks][];
        byte[] divisor = rsDivisor(spec.eccPerBlock());

        int offset = 0;
        for (int i = 0; i < numBlocks; i++) {
            int len = i < spec.g1Blocks() ? spec.g1DataCw() : spec.g2DataCw();
            byte[] block = new byte[len];
            System.arraycopy(dataBytes, offset, block, 0, len);
            offset += len;
            dataBlocks[i] = block;
            eccBlocks[i] = rsRemainder(block, divisor);
        }

        byte[] out = new byte[spec.totalCodewords()];
        int pos = 0;
        int maxDataLen = Math.max(spec.g1DataCw(), spec.g2DataCw());
        for (int col = 0; col < maxDataLen; col++) {
            for (int b = 0; b < numBlocks; b++) {
                if (col < dataBlocks[b].length) {
                    out[pos++] = dataBlocks[b][col];
                }
            }
        }
        for (int col = 0; col < spec.eccPerBlock(); col++) {
            for (int b = 0; b < numBlocks; b++) {
                out[pos++] = eccBlocks[b][col];
            }
        }
        return out;
    }

    private static void drawFunctionPatterns(VersionSpec spec, boolean[][] modules, boolean[][] reserved) {
        int size = spec.size();
        drawFinderPattern(0, 0, modules, reserved);
        drawFinderPattern(size - 7, 0, modules, reserved);
        drawFinderPattern(0, size - 7, modules, reserved);

        // Separators and reserved format areas
        for (int i = 0; i < 8; i++) {
            setReserved(7, i, false, modules, reserved);
            setReserved(i, 7, false, modules, reserved);
            setReserved(size - 8, i, false, modules, reserved);
            setReserved(size - 1 - i, 7, false, modules, reserved);
            setReserved(7, size - 1 - i, false, modules, reserved);
            setReserved(i, size - 8, false, modules, reserved);
        }
        for (int i = 0; i < 9; i++) {
            reserved[8][i] = true;
            reserved[i][8] = true;
        }
        for (int i = 0; i < 8; i++) {
            reserved[8][size - 1 - i] = true;
            reserved[size - 1 - i][8] = true;
        }

        // Alignment patterns
        int[] centers = spec.alignmentCenters();
        for (int r : centers) {
            for (int c : centers) {
                boolean nearTopLeft = r <= 8 && c <= 8;
                boolean nearTopRight = r <= 8 && c >= size - 9;
                boolean nearBottomLeft = r >= size - 9 && c <= 8;
                if (!nearTopLeft && !nearTopRight && !nearBottomLeft) {
                    drawAlignmentPattern(r, c, modules, reserved);
                }
            }
        }

        // Timing patterns
        for (int i = 8; i < size - 8; i++) {
            boolean dark = (i % 2) == 0;
            if (!reserved[6][i]) {
                setReserved(6, i, dark, modules, reserved);
            }
            if (!reserved[i][6]) {
                setReserved(i, 6, dark, modules, reserved);
            }
        }

        // Dark module
        setReserved(size - 8, 8, true, modules, reserved);

        // Reserve version info bits for v7+
        if (spec.version() >= 7) {
            for (int r = 0; r < 6; r++) {
                for (int c = 0; c < 3; c++) {
                    reserved[r][size - 11 + c] = true;
                    reserved[size - 11 + c][r] = true;
                }
            }
        }
    }

    private static void drawFinderPattern(int topRow, int leftCol, boolean[][] modules, boolean[][] reserved) {
        for (int dr = 0; dr < 7; dr++) {
            for (int dc = 0; dc < 7; dc++) {
                boolean outer = dr == 0 || dr == 6 || dc == 0 || dc == 6;
                boolean inner = dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4;
                setReserved(topRow + dr, leftCol + dc, outer || inner, modules, reserved);
            }
        }
    }

    private static void drawAlignmentPattern(int centerRow, int centerCol, boolean[][] modules, boolean[][] reserved) {
        for (int dr = -2; dr <= 2; dr++) {
            for (int dc = -2; dc <= 2; dc++) {
                int dist = Math.max(Math.abs(dr), Math.abs(dc));
                setReserved(centerRow + dr, centerCol + dc, dist != 1, modules, reserved);
            }
        }
    }

    private static void setReserved(int row, int col, boolean dark, boolean[][] modules, boolean[][] reserved) {
        modules[row][col] = dark;
        reserved[row][col] = true;
    }

    private static void placeDataCodewords(byte[] codewords, boolean[][] modules, boolean[][] reserved, int remainder) {
        int size = modules.length;
        int bitIdx = 0;
        int totalDataBits = codewords.length * 8;
        boolean upward = true;

        for (int rightCol = size - 1; rightCol >= 1; rightCol -= 2) {
            if (rightCol == 6) {
                rightCol = 5;
            }
            for (int step = 0; step < size; step++) {
                int row = upward ? (size - 1 - step) : step;
                for (int dx = 0; dx < 2; dx++) {
                    int col = rightCol - dx;
                    if (!reserved[row][col]) {
                        boolean dark = false;
                        if (bitIdx < totalDataBits) {
                            dark = ((codewords[bitIdx >>> 3] >>> (7 - (bitIdx & 7))) & 1) != 0;
                            bitIdx++;
                        } else if (bitIdx < totalDataBits + remainder) {
                            bitIdx++;
                        }
                        modules[row][col] = dark;
                    }
                }
            }
            upward = !upward;
        }
    }

    private static void applyMask(boolean[][] modules, boolean[][] reserved, int mask) {
        int size = modules.length;
        for (int r = 0; r < size; r++) {
            for (int c = 0; c < size; c++) {
                if (reserved[r][c]) continue;
                boolean invert = switch (mask) {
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
                if (invert) {
                    modules[r][c] = !modules[r][c];
                }
            }
        }
    }

    private static void drawFormatBits(boolean[][] modules, int eccLevelBits, int mask) {
        int size = modules.length;
        int data = (eccLevelBits << 3) | mask;
        int rem = data;
        for (int i = 0; i < 10; i++) {
            rem = (rem << 1) ^ (((rem >>> 9) & 1) * 0x537);
        }
        int bits = ((data << 10) | rem) ^ 0x5412;

        // Copy 1: MSB (bit 14) at (8, 0) through LSB (bit 0) at (0, 8)
        for (int i = 9; i < 15; i++) {
            modules[8][14 - i] = bitAt(bits, i);
        }
        modules[8][7] = bitAt(bits, 8);
        modules[8][8] = bitAt(bits, 7);
        modules[7][8] = bitAt(bits, 6);
        for (int i = 0; i < 6; i++) {
            modules[i][8] = bitAt(bits, i);
        }

        // Copy 2: LSB (bit 0) at (8, size - 1) through MSB (bit 14) at (size - 1, 8)
        for (int i = 0; i < 8; i++) {
            modules[8][size - 1 - i] = bitAt(bits, i);
        }
        for (int i = 8; i < 15; i++) {
            modules[size - 15 + i][8] = bitAt(bits, i);
        }
    }

    private static void drawVersionBits(boolean[][] modules, int version) {
        int size = modules.length;
        int rem = version;
        for (int i = 0; i < 12; i++) {
            rem = (rem << 1) ^ (((rem >>> 11) & 1) * 0x1F25);
        }
        int bits = (version << 12) | rem;
        for (int i = 0; i < 18; i++) {
            boolean dark = bitAt(bits, i);
            int r = i / 3;
            int c = size - 11 + (i % 3);
            modules[r][c] = dark;
            modules[c][r] = dark;
        }
    }

    private static boolean bitAt(int value, int bitIndex) {
        return ((value >>> bitIndex) & 1) != 0;
    }

    private static int computePenalty(boolean[][] modules) {
        int size = modules.length;
        int penalty = 0;

        // Rule 1: 5+ consecutive same color in row or col
        for (int r = 0; r < size; r++) {
            int rowRun = 0;
            boolean rowColor = false;
            int colRun = 0;
            boolean colColor = false;
            for (int c = 0; c < size; c++) {
                if (c == 0 || modules[r][c] != rowColor) {
                    if (rowRun >= 5) penalty += 3 + (rowRun - 5);
                    rowColor = modules[r][c];
                    rowRun = 1;
                } else {
                    rowRun++;
                }
                if (c == 0 || modules[c][r] != colColor) {
                    if (colRun >= 5) penalty += 3 + (colRun - 5);
                    colColor = modules[c][r];
                    colRun = 1;
                } else {
                    colRun++;
                }
            }
            if (rowRun >= 5) penalty += 3 + (rowRun - 5);
            if (colRun >= 5) penalty += 3 + (colRun - 5);
        }

        // Rule 2: 2x2 same color blocks
        for (int r = 0; r < size - 1; r++) {
            for (int c = 0; c < size - 1; c++) {
                boolean b = modules[r][c];
                if (b == modules[r][c + 1] && b == modules[r + 1][c] && b == modules[r + 1][c + 1]) {
                    penalty += 3;
                }
            }
        }

        // Rule 3: 1:1:3:1:1 patterns
        for (int r = 0; r < size; r++) {
            for (int c = 0; c <= size - 11; c++) {
                if (matchesFinderLike(modules, r, c, true) || matchesFinderLike(modules, c, r, false)) {
                    penalty += 40;
                }
            }
        }

        // Rule 4: dark ratio balance
        int darkCount = 0;
        for (boolean[] row : modules) {
            for (boolean cell : row) {
                if (cell) darkCount++;
            }
        }
        int total = size * size;
        int k = Math.abs(darkCount * 20 - total * 10) / total;
        penalty += k * 10;
        return penalty;
    }

    private static boolean matchesFinderLike(boolean[][] m, int r, int c, boolean horizontal) {
        boolean[] pat1 = {true, false, true, true, true, false, true, false, false, false, false};
        boolean[] pat2 = {false, false, false, false, true, false, true, true, true, false, true};
        boolean match1 = true;
        boolean match2 = true;
        for (int i = 0; i < 11; i++) {
            boolean val = horizontal ? m[r][c + i] : m[r + i][c];
            if (val != pat1[i]) match1 = false;
            if (val != pat2[i]) match2 = false;
        }
        return match1 || match2;
    }

    private static byte[] rsDivisor(int degree) {
        byte[] result = new byte[degree];
        result[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < result.length; j++) {
                result[j] = (byte) gfMul(result[j] & 0xFF, root);
                if (j + 1 < result.length) {
                    result[j] ^= result[j + 1];
                }
            }
            root = gfMul(root, 2);
        }
        return result;
    }

    private static byte[] rsRemainder(byte[] data, byte[] divisor) {
        byte[] result = new byte[divisor.length];
        for (byte b : data) {
            int factor = (b ^ result[0]) & 0xFF;
            System.arraycopy(result, 1, result, 0, result.length - 1);
            result[result.length - 1] = 0;
            for (int i = 0; i < divisor.length; i++) {
                result[i] ^= (byte) gfMul(divisor[i] & 0xFF, factor);
            }
        }
        return result;
    }

    private static int gfMul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * GF_POLY);
            z ^= ((y >>> i) & 1) * x;
        }
        return z;
    }

    private static boolean[][] copyMatrix(boolean[][] src) {
        boolean[][] copy = new boolean[src.length][];
        for (int i = 0; i < src.length; i++) {
            copy[i] = src[i].clone();
        }
        return copy;
    }

    private static final class BitBuffer {
        private int[] words = new int[64];
        private int bitLen = 0;

        int bitLength() {
            return bitLen;
        }

        void appendBits(int value, int count) {
            for (int i = count - 1; i >= 0; i--) {
                int wordIdx = bitLen >>> 5;
                if (wordIdx >= words.length) {
                    int[] grown = new int[words.length * 2];
                    System.arraycopy(words, 0, grown, 0, words.length);
                    words = grown;
                }
                if (((value >>> i) & 1) != 0) {
                    words[wordIdx] |= (1 << (31 - (bitLen & 31)));
                }
                bitLen++;
            }
        }

        byte[] toByteArray() {
            byte[] out = new byte[(bitLen + 7) / 8];
            for (int i = 0; i < bitLen; i++) {
                if ((words[i >>> 5] & (1 << (31 - (i & 31)))) != 0) {
                    out[i >>> 3] |= (1 << (7 - (i & 7)));
                }
            }
            return out;
        }
    }
}

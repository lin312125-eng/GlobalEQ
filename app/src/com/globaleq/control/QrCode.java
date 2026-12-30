package com.globaleq.control;

import android.graphics.Bitmap;
import android.graphics.Color;

/**
 * 自研纯 Java QR 编码器（字节模式，纠错等级 M，版本 1..10，最多约 213 字节）。
 * 不依赖任何第三方库；仅实现本项目分享码所需的范围。
 */
public class QrCode {
    private static final int[] TOTAL_DATA = {0, 16, 28, 44, 64, 86, 108, 124, 154, 182, 216};
    private static final int[] EC_PER_BLOCK = {0, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26};
    private static final int[] BLOCKS = {0, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5};
    private static final int[] REMAINDER = {0, 0, 7, 7, 7, 7, 7, 0, 0, 0, 0};
    private static final int[][] ALIGN = {
            {}, {}, {6, 18}, {6, 22}, {6, 26}, {6, 30}, {6, 34},
            {6, 22, 38}, {6, 24, 42}, {6, 26, 46}, {6, 28, 50}
    };

    private static final int[] EXP = new int[512];
    private static final int[] LOG = new int[256];

    static {
        int x = 1;
        for (int i = 0; i < 255; i++) {
            EXP[i] = x;
            LOG[x] = i;
            x <<= 1;
            if ((x & 0x100) != 0) x ^= 0x11D;
        }
        for (int i = 255; i < 512; i++) EXP[i] = EXP[i - 255];
    }

    private static int gfMul(int a, int b) {
        if (a == 0 || b == 0) return 0;
        return EXP[LOG[a] + LOG[b]];
    }

    private static int[] rsGenerator(int n) {
        int[] g = {1};
        for (int i = 0; i < n; i++) {
            int[] ng = new int[g.length + 1];
            for (int j = 0; j < g.length; j++) {
                ng[j] ^= gfMul(g[j], EXP[i]);
                ng[j + 1] ^= g[j];
            }
            g = ng;
        }
        return g;
    }

    private static int[] rsRemainder(int[] data, int n) {
        int[] gen = rsGenerator(n);
        int[] poly = new int[data.length + n];
        System.arraycopy(data, 0, poly, 0, data.length);
        for (int i = 0; i < data.length; i++) {
            int f = poly[i];
            if (f == 0) continue;
            for (int j = 0; j < gen.length; j++) {
                poly[i + j] ^= gfMul(gen[j], f);
            }
        }
        int[] ec = new int[n];
        System.arraycopy(poly, data.length, ec, 0, n);
        return ec;
    }

    /** 生成 0/1 方阵（true = 深色），失败返回 null */
    public static boolean[][] encodeMatrix(String text) {
        byte[] bytes;
        try {
            bytes = text.getBytes("UTF-8");
        } catch (Exception e) {
            bytes = text.getBytes();
        }
        int ver = -1;
        for (int v = 1; v <= 10; v++) {
            int countBits = v <= 9 ? 8 : 16;
            int needBits = 4 + countBits + bytes.length * 8;
            if (needBits <= TOTAL_DATA[v] * 8) {
                ver = v;
                break;
            }
        }
        if (ver < 0) return null;

        // ---- build data bit stream
        int dataCW = TOTAL_DATA[ver];
        int capBits = dataCW * 8;
        int[] bits = new int[capBits];
        int bp = 0;
        int countBits = ver <= 9 ? 8 : 16;
        for (int i = 0; i < 4; i++) bits[bp++] = (4 >> (3 - i)) & 1; // mode 0100
        for (int i = countBits - 1; i >= 0; i--) bits[bp++] = (bytes.length >> i) & 1;
        for (byte b : bytes) {
            for (int i = 7; i >= 0; i--) bits[bp++] = (b >> i) & 1;
        }
        int term = Math.min(4, capBits - bp);
        bp += term;
        while (bp % 8 != 0) bp++;
        int pad = 0xEC;
        while (bp < capBits) {
            for (int i = 7; i >= 0; i--) bits[bp++] = (pad >> i) & 1;
            pad = pad == 0xEC ? 0x11 : 0xEC;
        }
        int[] dataBytes = new int[dataCW];
        for (int i = 0; i < dataCW; i++) {
            int v = 0;
            for (int j = 0; j < 8; j++) v = (v << 1) | bits[i * 8 + j];
            dataBytes[i] = v;
        }

        // ---- split blocks, add EC, interleave
        int nb = BLOCKS[ver];
        int ecLen = EC_PER_BLOCK[ver];
        int shortLen = dataCW / nb;
        int numLong = dataCW % nb;
        int[][] blocksData = new int[nb][];
        int[][] blocksEc = new int[nb][];
        int off = 0;
        for (int i = 0; i < nb; i++) {
            int len = shortLen + (i >= nb - numLong ? 1 : 0);
            blocksData[i] = new int[len];
            System.arraycopy(dataBytes, off, blocksData[i], 0, len);
            off += len;
            blocksEc[i] = rsRemainder(blocksData[i], ecLen);
        }
        int totalBits = (dataCW + nb * ecLen) * 8 + REMAINDER[ver];
        int[] stream = new int[totalBits];
        int sp = 0;
        int maxLen = shortLen + (numLong > 0 ? 1 : 0);
        for (int i = 0; i < maxLen; i++) {
            for (int b = 0; b < nb; b++) {
                if (i < blocksData[b].length) {
                    int v = blocksData[b][i];
                    for (int k = 7; k >= 0; k--) stream[sp++] = (v >> k) & 1;
                }
            }
        }
        for (int i = 0; i < ecLen; i++) {
            for (int b = 0; b < nb; b++) {
                int v = blocksEc[b][i];
                for (int k = 7; k >= 0; k--) stream[sp++] = (v >> k) & 1;
            }
        }
        // remaining bits stay 0

        int size = 17 + 4 * ver;
        boolean[][] base = new boolean[size][size];
        boolean[][] func = new boolean[size][size];

        // timing
        for (int i = 0; i < size; i++) {
            set(base, func, 6, i, i % 2 == 0);
            set(base, func, i, 6, i % 2 == 0);
        }
        // finders + separators
        drawFinder(base, func, 0, 0);
        drawFinder(base, func, size - 7, 0);
        drawFinder(base, func, 0, size - 7);
        // alignment
        int[] ac = ALIGN[ver];
        for (int i = 0; i < ac.length; i++) {
            for (int j = 0; j < ac.length; j++) {
                boolean corner = (i == 0 && j == 0) || (i == 0 && j == ac.length - 1) || (i == ac.length - 1 && j == 0);
                if (!corner) drawAlignment(base, func, ac[i], ac[j]);
            }
        }
        // reserve format info
        for (int i = 0; i <= 8; i++) {
            if (i != 6) {
                markFunc(base, func, 8, i);
                markFunc(base, func, i, 8);
            }
        }
        for (int i = 0; i < 8; i++) {
            markFunc(base, func, size - 1 - i, 8);
            markFunc(base, func, 8, size - 1 - i);
        }
        // version info
        if (ver >= 7) {
            int rem = ver;
            for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
            int vbits = (ver << 12) | rem;
            for (int i = 0; i < 18; i++) {
                boolean bit = ((vbits >> i) & 1) != 0;
                int a = size - 11 + i % 3;
                int b = i / 3;
                set(base, func, a, b, bit);
                set(base, func, b, a, bit);
            }
        }
        // dark module
        set(base, func, 8, size - 8, true);

        // place data bits zigzag
        int di = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            boolean upward = (((size - 1 - right) / 2) % 2) == 0;
            for (int vert = 0; vert < size; vert++) {
                int y = upward ? size - 1 - vert : vert;
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    if (!func[y][x]) {
                        base[y][x] = di < stream.length && stream[di] == 1;
                        di++;
                    }
                }
            }
        }

        // try masks 0..7
        boolean[][] best = null;
        int bestPenalty = Integer.MAX_VALUE;
        for (int mask = 0; mask < 8; mask++) {
            boolean[][] m = new boolean[size][size];
            boolean[][] f = new boolean[size][size];
            for (int y = 0; y < size; y++) {
                System.arraycopy(base[y], 0, m[y], 0, size);
                System.arraycopy(func[y], 0, f[y], 0, size);
            }
            drawFormat(m, f, size, mask);
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    if (!f[y][x] && maskBit(mask, x, y)) m[y][x] = !m[y][x];
                }
            }
            int p = penalty(m, size);
            if (p < bestPenalty) {
                bestPenalty = p;
                best = m;
            }
        }
        return best;
    }

    private static boolean maskBit(int mask, int x, int y) {
        switch (mask) {
            case 0: return (x + y) % 2 == 0;
            case 1: return y % 2 == 0;
            case 2: return x % 3 == 0;
            case 3: return (x + y) % 3 == 0;
            case 4: return (x / 3 + y / 2) % 2 == 0;
            case 5: return (x * y) % 2 + (x * y) % 3 == 0;
            case 6: return ((x * y) % 2 + (x * y) % 3) % 2 == 0;
            default: return ((x + y) % 2 + (x * y) % 3) % 2 == 0;
        }
    }

    private static void set(boolean[][] m, boolean[][] f, int x, int y, boolean dark) {
        m[y][x] = dark;
        f[y][x] = true;
    }

    private static void markFunc(boolean[][] m, boolean[][] f, int x, int y) {
        f[y][x] = true;
        m[y][x] = false;
    }

    private static void drawFinder(boolean[][] m, boolean[][] f, int ox, int oy) {
        int size = m.length;
        for (int dy = -1; dy <= 7; dy++) {
            for (int dx = -1; dx <= 7; dx++) {
                int x = ox + dx, y = oy + dy;
                if (x < 0 || y < 0 || x >= size || y >= size) continue;
                boolean in = dx >= 0 && dx < 7 && dy >= 0 && dy < 7;
                boolean dark = in && (dx == 0 || dx == 6 || dy == 0 || dy == 6 || (dx >= 2 && dx <= 4 && dy >= 2 && dy <= 4));
                set(m, f, x, y, dark);
            }
        }
    }

    private static void drawAlignment(boolean[][] m, boolean[][] f, int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                boolean dark = Math.max(Math.abs(dx), Math.abs(dy)) != 1;
                set(m, f, cx + dx, cy + dy, dark);
            }
        }
    }

    private static void drawFormat(boolean[][] m, boolean[][] f, int size, int mask) {
        int data = mask; // EC level M format bits = 0
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = ((data << 10) | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) set(m, f, 8, i, ((bits >> i) & 1) != 0);
        set(m, f, 8, 7, ((bits >> 6) & 1) != 0);
        set(m, f, 8, 8, ((bits >> 7) & 1) != 0);
        set(m, f, 7, 8, ((bits >> 8) & 1) != 0);
        for (int i = 9; i < 15; i++) set(m, f, 14 - i, 8, ((bits >> i) & 1) != 0);
        for (int i = 0; i < 8; i++) set(m, f, size - 1 - i, 8, ((bits >> i) & 1) != 0);
        for (int i = 8; i < 15; i++) set(m, f, 8, size - 15 + i, ((bits >> i) & 1) != 0);
        set(m, f, 8, size - 8, true);
    }

    private static int penalty(boolean[][] m, int size) {
        int score = 0;
        // rule 1: runs
        for (int y = 0; y < size; y++) {
            int run = 1;
            for (int x = 1; x < size; x++) {
                if (m[y][x] == m[y][x - 1]) run++;
                else {
                    if (run >= 5) score += 3 + (run - 5);
                    run = 1;
                }
            }
            if (run >= 5) score += 3 + (run - 5);
        }
        for (int x = 0; x < size; x++) {
            int run = 1;
            for (int y = 1; y < size; y++) {
                if (m[y][x] == m[y - 1][x]) run++;
                else {
                    if (run >= 5) score += 3 + (run - 5);
                    run = 1;
                }
            }
            if (run >= 5) score += 3 + (run - 5);
        }
        // rule 2: 2x2 blocks
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = m[y][x];
                if (c == m[y][x + 1] && c == m[y + 1][x] && c == m[y + 1][x + 1]) score += 3;
            }
        }
        // rule 3: finder-like patterns
        for (int y = 0; y < size; y++) {
            for (int x = 0; x <= size - 11; x++) {
                if (matchPattern(m, x, y, true)) score += 40;
                if (matchPattern(m, x, y, false)) score += 40;
            }
        }
        for (int x = 0; x < size; x++) {
            for (int y = 0; y <= size - 11; y++) {
                if (matchPatternV(m, x, y, true)) score += 40;
                if (matchPatternV(m, x, y, false)) score += 40;
            }
        }
        // rule 4: balance
        int dark = 0;
        for (int y = 0; y < size; y++) for (int x = 0; x < size; x++) if (m[y][x]) dark++;
        int total = size * size;
        int k = Math.abs(dark * 100 / total - 50) / 5;
        score += k * 10;
        return score;
    }

    private static final boolean[] PAT_A = {true, false, true, true, true, false, true, false, false, false, false};
    private static final boolean[] PAT_B = {false, false, false, false, true, false, true, true, true, false, true};

    private static boolean matchPattern(boolean[][] m, int x, int y, boolean a) {
        boolean[] p = a ? PAT_A : PAT_B;
        for (int i = 0; i < 11; i++) if (m[y][x + i] != p[i]) return false;
        return true;
    }

    private static boolean matchPatternV(boolean[][] m, int x, int y, boolean a) {
        boolean[] p = a ? PAT_A : PAT_B;
        for (int i = 0; i < 11; i++) if (m[y + i][x] != p[i]) return false;
        return true;
    }

    /** 渲染为 Bitmap（含 4 模块静区），失败返回 null */
    public static Bitmap render(String text, int sizePx, int fg, int bg) {
        boolean[][] m = encodeMatrix(text);
        if (m == null) return null;
        int n = m.length + 8;
        Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(bmp);
        cv.drawColor(bg);
        android.graphics.Paint p = new android.graphics.Paint();
        p.setColor(fg);
        p.setAntiAlias(false);
        float cell = sizePx / (float) n;
        for (int y = 0; y < m.length; y++) {
            for (int x = 0; x < m.length; x++) {
                if (m[y][x]) {
                    float l = (x + 4) * cell, t = (y + 4) * cell;
                    cv.drawRect(l, t, l + cell + 0.5f, t + cell + 0.5f, p);
                }
            }
        }
        return bmp;
    }
}
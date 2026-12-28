package com.example.ui.theme;

import java.util.Random;

/**
 * Pure, deterministic, seamless-torus physical paper synthesis.
 * Zero Android, I/O, or frame-time work; peak heap bounded strictly to two side*side arrays
 * by packing signed chromatic (R, G, B) fiber/fleck pigment deltas into the output buffer
 * prior to the final raking-light compositing pass.
 */
public final class PaperGrain {
    private PaperGrain() {}

    public enum Material {
        // seed, reliefGain, microGrain, darkFibers, lightFibers, flecks, minLen, maxLen, maxDelta
        IVORY   (606, 18.0f, 3.9f,  800,  700,  150,  7, 18, 30),
        SEPIA   (101, 15.0f, 4.5f, 1750,  950,  460,  9, 24, 40),
        BOOK    (202, 12.0f, 4.3f, 1150,  900,  180,  6, 16, 26),
        KRAFT   (303, 16.5f, 5.8f, 3700, 2300, 1050, 12, 38, 58),
        LAID    (404, 13.5f, 3.7f,  950,  650,  160,  7, 18, 34),
        CHARCOAL(505, 16.5f, 4.4f, 1400, 1650,  380,  8, 22, 28),
        MINERAL (707, 13.5f, 4.2f,  750,  600,  360, 14, 42, 34),
        RECYCLED(808, 15.5f, 5.4f, 2700, 1700, 2200,  8, 28, 62);

        final int seed;
        final float relief;
        final float microGrain;
        final int darkFibers;
        final int lightFibers;
        final int flecks;
        final int minLength;
        final int maxLength;
        final int maxDelta;

        Material(
                int seed,
                float relief,
                float microGrain,
                int darkFibers,
                int lightFibers,
                int flecks,
                int minLength,
                int maxLength,
                int maxDelta
        ) {
            this.seed = seed;
            this.relief = relief;
            this.microGrain = microGrain;
            this.darkFibers = darkFibers;
            this.lightFibers = lightFibers;
            this.flecks = flecks;
            this.minLength = minLength;
            this.maxLength = maxLength;
            this.maxDelta = maxDelta;
        }
    }

    private static final int BIAS = 512;
    private static final int MASK_10 = 0x3FF;

    /**
     * Synthesizes a seamless {@code side x side} ARGB_8888 tile.
     * Cancellation is checked once per row and periodically during fiber/inclusion stamping.
     */
    public static int[] render(
            Material material,
            int side,
            int baseArgb,
            int variant,
            boolean card,
            Runnable checkActive
    ) {
        if (side < 128 || side > 1024) throw new IllegalArgumentException("paper side");
        final int seed = material.seed + variant * 7919;
        final Random random = new Random(seed);
        final int total = side * side;
        final float[] height = new float[total];
        final int[] pixels = new int[total];

        final int neutralPacked = BIAS | (BIAS << 10) | (BIAS << 20);
        for (int i = 0; i < total; i++) {
            pixels[i] = neutralPacked;
        }

        final float[] laid = material == Material.LAID ? laidWires(side, 6, random) : null;
        final float[] chain = material == Material.LAID ? chainWires(side, 64, random) : null;

        final int cFine = Math.max(16, side / 2);
        final int cPore = Math.max(12, side / 4);
        final int cDimple = Math.max(8, side / 7);
        final int cSheet = Math.max(4, side / 22);
        final int cVein = Math.max(6, side / 18);
        final int cFissure = Math.max(4, side / 44);

        // Pass 1: Continuous seamless micro-topography heightmap
        for (int y = 0; y < side; y++) {
            checkActive.run();
            int row = y * side;
            for (int x = 0; x < side; x++) {
                float tooth = noise(x, y, side, cFine, seed + 11) * 0.46f
                        + noise(x, y, side, cPore, seed + 23) * 0.34f;
                float floc;
                if (material == Material.IVORY) {
                    float d1 = noise(x, y, side, cDimple, seed + 37);
                    float d2 = noise(x, y, side, Math.max(6, side / 11), seed + 41);
                    floc = d1 * 0.65f + d2 * 0.44f;
                } else if (material == Material.CHARCOAL) {
                    floc = noise(x, y, side, cDimple, seed + 37) * 0.52f
                            + noise(x, y, side, Math.max(6, side / 12), seed + 43) * 0.30f;
                } else if (material == Material.BOOK) {
                    floc = noise(x, y, side, cPore, seed + 37) * 0.32f
                            + noise(x, y, side, cDimple, seed + 47) * 0.20f;
                } else {
                    floc = noise(x, y, side, cDimple, seed + 37) * 0.38f
                            + noise(x, y, side, cSheet, seed + 53) * 0.20f;
                }

                float h = tooth + floc + hash(x, y, seed + 59) * 0.22f;

                if (laid != null) {
                    float warp = noise(x, y, side, Math.max(4, side / 36), seed + 71) * 0.85f;
                    h += sample(laid, y + warp) * 0.54f + sample(chain, x + warp * 0.7f) * 0.38f;
                } else if (material == Material.MINERAL) {
                    float wx = noise(x, y, side, cVein, seed + 73) * 3.6f;
                    float wy = noise(x, y, side, cVein, seed + 79) * 3.6f;
                    float r1 = 1f - Math.abs(noiseFloat(x + y + wx, y - x + wy, side, cVein, seed + 83));
                    float r2 = 1f - Math.abs(noiseFloat(x + y * 2f + wx * 1.4f, y - x + wy * 1.4f, side, cFissure, seed + 89));
                    h += (r1 * r1 * r1 - 0.35f) * 0.52f + (r2 * r2 * r2 * r2 * r2 - 0.20f) * 0.45f;
                }
                height[row + x] = h;
            }
        }

        final float area = (side / 512f) * (side / 512f);

        // Pass 2A: Dark cellulose, roasted lignin & botanical fibers
        final int nDark = Math.max(4, Math.round(material.darkFibers * area));
        for (int i = 0; i < nDark; i++) {
            if ((i & 63) == 0) checkActive.run();
            stampFiber(height, pixels, side, material, random, true);
        }

        // Pass 2B: Light straw, cotton & oat highlight fibers
        final int nLight = Math.max(4, Math.round(material.lightFibers * area));
        for (int i = 0; i < nLight; i++) {
            if ((i & 63) == 0) checkActive.run();
            stampFiber(height, pixels, side, material, random, false);
        }

        // Pass 2C: Botanical husks, bark shives, mica pores & aged flecks
        final int nFlecks = Math.max(2, Math.round(material.flecks * area));
        for (int i = 0; i < nFlecks; i++) {
            if ((i & 63) == 0) checkActive.run();
            stampFleck(height, pixels, side, material, random);
        }

        // Pass 3: Directional raking-light relief + chromatic pigment compositing
        final float strength = card ? 0.90f : 1.0f;
        final int baseR = (baseArgb >>> 16) & 255;
        final int baseG = (baseArgb >>> 8) & 255;
        final int baseB = baseArgb & 255;
        final int maxDelta = material.maxDelta;

        for (int y = 0; y < side; y++) {
            checkActive.run();
            int row = y * side;
            int up = wrap(y - 1, side) * side;
            int down = wrap(y + 1, side) * side;
            for (int x = 0; x < side; x++) {
                int index = row + x;
                int left = wrap(x - 1, side);
                int right = wrap(x + 1, side);

                float gradY = height[up + x] - height[down + x];
                float gradX = height[row + left] - height[row + right];
                float relief = (gradY * 0.62f + gradX * 0.48f) * material.relief;

                float formation = noise(x, y, side, cSheet, seed + 97) * (
                        material == Material.SEPIA ? 5.5f :
                        material == Material.KRAFT || material == Material.RECYCLED ? 4.5f : 2.6f
                );

                float laidTone = 0f;
                if (laid != null) {
                    float warp = noise(x, y, side, Math.max(4, side / 36), seed + 71) * 0.85f;
                    laidTone = (sample(laid, y + warp) - 0.28f) * 12.0f
                            + (sample(chain, x + warp * 0.7f) - 0.12f) * 9.0f;
                }

                float veinTone = 0f;
                if (material == Material.MINERAL) {
                    float wx = noise(x, y, side, cVein, seed + 73) * 3.6f;
                    float wy = noise(x, y, side, cVein, seed + 79) * 3.6f;
                    float r1 = 1f - Math.abs(noiseFloat(x + y + wx, y - x + wy, side, cVein, seed + 83));
                    float r2 = 1f - Math.abs(noiseFloat(x + y * 2f + wx * 1.4f, y - x + wy * 1.4f, side, cFissure, seed + 89));
                    float v1 = r1 * r1 * r1 * r1;
                    float v2 = r2 * r2 * r2 * r2 * r2 * r2;
                    veinTone = -v1 * 8.5f - v2 * 13.5f;
                }

                int packed = pixels[index];
                int pigR = (packed & MASK_10) - BIAS;
                int pigG = ((packed >>> 10) & MASK_10) - BIAS;
                int pigB = ((packed >>> 20) & MASK_10) - BIAS;

                float micro = hash(x, y, seed + 113) * material.microGrain;

                float common = relief + formation + laidTone + veinTone + micro;
                float fR = (common + pigR) * strength;
                float fG = (common + pigG) * strength;
                float fB = (common + pigB) * strength;

                if (material == Material.SEPIA || material == Material.KRAFT || material == Material.IVORY) {
                    if (common < 0f) {
                        fG += common * 0.08f * strength;
                        fB += common * 0.20f * strength;
                    }
                } else if (material == Material.MINERAL && veinTone < -2f) {
                    fR += veinTone * 0.14f * strength;
                    fB -= veinTone * 0.08f * strength;
                }

                int dR = clampDelta(Math.round(fR), maxDelta);
                int dG = clampDelta(Math.round(fG), maxDelta);
                int dB = clampDelta(Math.round(fB), maxDelta);

                pixels[index] = 0xFF000000
                        | (clampByte(baseR + dR) << 16)
                        | (clampByte(baseG + dG) << 8)
                        | clampByte(baseB + dB);
            }
        }
        return pixels;
    }

    private static void stampFiber(
            float[] height,
            int[] pixels,
            int side,
            Material material,
            Random random,
            boolean dark
    ) {
        float x = random.nextFloat() * side;
        float y = random.nextFloat() * side;
        double angle = random.nextDouble() * Math.PI * 2.0;
        if (material == Material.MINERAL) {
            angle = -Math.PI * 0.24 + (random.nextDouble() - 0.5) * 0.50;
        }
        int length = material.minLength + random.nextInt(material.maxLength - material.minLength + 1);
        float curvature = material == Material.MINERAL ? 0.15f : 0.36f;

        float hDepth;
        float cR, cG, cB;
        if (dark) {
            hDepth = switch (material) {
                case KRAFT -> -0.55f;
                case RECYCLED -> -0.52f;
                case SEPIA -> -0.36f;
                case CHARCOAL -> -0.44f;
                default -> -0.30f;
            };
            switch (material) {
                case KRAFT -> {
                    float v = 0.75f + random.nextFloat() * 0.55f;
                    cR = -19f * v; cG = -23f * v; cB = -28f * v;
                }
                case RECYCLED -> {
                    if (random.nextFloat() < 0.40f) {
                        cR = -19f; cG = -16f; cB = -25f;
                    } else {
                        cR = -18f; cG = -21f; cB = -26f;
                    }
                }
                case SEPIA -> { cR = -11.5f; cG = -15.5f; cB = -20.5f; }
                case BOOK -> { cR = -7.5f; cG = -8.0f; cB = -9.0f; }
                case IVORY -> { cR = -6.5f; cG = -7.0f; cB = -8.5f; }
                case LAID -> { cR = -7.5f; cG = -8.0f; cB = -9.5f; }
                case MINERAL -> { cR = -10.5f; cG = -9.5f; cB = -8.0f; }
                case CHARCOAL -> { cR = -8.5f; cG = -8.5f; cB = -8.0f; }
                default -> { cR = -8f; cG = -8f; cB = -8f; }
            }
        } else {
            hDepth = switch (material) {
                case KRAFT, RECYCLED -> 0.48f;
                case IVORY, CHARCOAL -> 0.44f;
                default -> 0.32f;
            };
            switch (material) {
                case KRAFT -> {
                    float v = 0.80f + random.nextFloat() * 0.50f;
                    cR = 15f * v; cG = 13f * v; cB = 7.5f * v;
                }
                case RECYCLED -> { cR = 14f; cG = 13f; cB = 8.5f; }
                case SEPIA -> { cR = 10f; cG = 8.5f; cB = 5f; }
                case CHARCOAL -> {
                    if (random.nextFloat() < 0.32f) {
                        cR = 12.5f; cG = 10.5f; cB = 7.2f;
                    } else {
                        cR = 9.0f; cG = 9.0f; cB = 9.0f;
                    }
                }
                case MINERAL -> { cR = 8.5f; cG = 9.0f; cB = 10.0f; }
                default -> { cR = 7.5f; cG = 7.2f; cB = 6.0f; }
            }
        }

        for (int step = 0; step < length; step++) {
            float norm = length <= 1 ? 0.5f : (float) step / (length - 1);
            float taper = (float) Math.sin(norm * Math.PI);
            stampHeight(height, side, x, y, hDepth * taper);
            addChromaticPigment(pixels, side, x, y, cR * taper, cG * taper, cB * taper);
            angle += (random.nextDouble() - 0.5) * curvature;
            x += (float) Math.cos(angle) * 0.88f;
            y += (float) Math.sin(angle) * 0.88f;
        }
    }

    private static void stampFleck(
            float[] height,
            int[] pixels,
            int side,
            Material material,
            Random random
    ) {
        float x = random.nextFloat() * side;
        float y = random.nextFloat() * side;

        float depth;
        float cR, cG, cB;
        int clusterSteps = 1;
        switch (material) {
            case RECYCLED -> {
                depth = -0.92f;
                float pick = random.nextFloat();
                if (pick < 0.42f) {
                    cR = -36f; cG = -41f; cB = -48f; // dark botanical husk speck
                    clusterSteps = 2 + random.nextInt(5);
                } else if (pick < 0.78f) {
                    cR = -25f; cG = -23f; cB = -34f; // dry olive-brown leaf chip
                    clusterSteps = 1 + random.nextInt(4);
                } else {
                    cR = 18f; cG = 16f; cB = 10f;    // pale raw oat husk
                    depth = 0.48f;
                    clusterSteps = 1 + random.nextInt(3);
                }
            }
            case KRAFT -> {
                depth = -0.80f;
                if (random.nextFloat() < 0.80f) {
                    cR = -30f; cG = -35f; cB = -41f;
                } else {
                    cR = 17f; cG = 14f; cB = 8f;
                    depth = 0.40f;
                }
                clusterSteps = 1 + random.nextInt(3);
            }
            case SEPIA -> {
                depth = -0.52f;
                cR = -16f; cG = -21f; cB = -27f;
                clusterSteps = 1 + random.nextInt(2);
            }
            case MINERAL -> {
                if (random.nextFloat() < 0.55f) {
                    depth = -0.45f; cR = -14f; cG = -13f; cB = -11f;
                } else {
                    depth = 0.35f; cR = 11f; cG = 12f; cB = 13f;
                }
            }
            case CHARCOAL -> {
                depth = -0.45f;
                if (random.nextFloat() < 0.65f) {
                    cR = -7f; cG = -7f; cB = -7f;
                } else {
                    cR = 11.5f; cG = 10f; cB = 7f;
                    depth = 0.35f;
                }
            }
            default -> {
                depth = -0.40f;
                cR = -9f; cG = -10f; cB = -12f;
            }
        }

        for (int c = 0; c < clusterSteps; c++) {
            float scale = c == 0 ? 1f : 0.72f;
            stampHeight(height, side, x, y, depth * scale);
            addChromaticPigment(pixels, side, x, y, cR * scale, cG * scale, cB * scale);
            x += (random.nextFloat() - 0.5f) * 1.35f;
            y += (random.nextFloat() - 0.5f) * 1.35f;
        }
    }

    private static int clampByte(int value) {
        return Math.max(0, Math.min(255, value));
    }

    private static int clampDelta(int value, int limit) {
        return Math.max(-limit, Math.min(limit, value));
    }

    private static int wrap(int x, int side) {
        int r = x % side;
        return r < 0 ? r + side : r;
    }

    private static float hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0x00ffffff) / 8388607.5f - 1f;
    }

    private static float smooth(float t) {
        return t * t * t * (t * (t * 6f - 15f) + 10f);
    }

    private static float noise(int x, int y, int side, int cells, int seed) {
        return noiseFloat(x, y, side, cells, seed);
    }

    private static float noiseFloat(float x, float y, int side, int cells, int seed) {
        float fx = x * (cells / (float) side);
        float fy = y * (cells / (float) side);
        int ix = (int) Math.floor(fx);
        int iy = (int) Math.floor(fy);
        float tx = smooth(fx - ix);
        float ty = smooth(fy - iy);
        int rx = ix % cells;
        if (rx < 0) rx += cells;
        int ry = iy % cells;
        if (ry < 0) ry += cells;
        int nx = (rx + 1) % cells;
        int ny = (ry + 1) % cells;
        float a = hash(rx, ry, seed);
        float b = hash(nx, ry, seed);
        float c = hash(rx, ny, seed);
        float d = hash(nx, ny, seed);
        return (a + (b - a) * tx) * (1f - ty) + (c + (d - c) * tx) * ty;
    }

    private static void stampHeight(float[] map, int side, float x, float y, float depth) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        float fx = x - ix;
        float fy = y - iy;
        for (int dy = 0; dy <= 1; dy++) {
            int wy = wrap(iy + dy, side) * side;
            float wyWeight = dy == 0 ? 1f - fy : fy;
            for (int dx = 0; dx <= 1; dx++) {
                float w = (dx == 0 ? 1f - fx : fx) * wyWeight;
                map[wy + wrap(ix + dx, side)] += depth * w;
            }
        }
    }

    private static void addChromaticPigment(
            int[] packedBuf,
            int side,
            float x,
            float y,
            float dR,
            float dG,
            float dB
    ) {
        int ix = (int) Math.floor(x);
        int iy = (int) Math.floor(y);
        float fx = x - ix;
        float fy = y - iy;
        for (int dy = 0; dy <= 1; dy++) {
            int wy = wrap(iy + dy, side) * side;
            float wyWeight = dy == 0 ? 1f - fy : fy;
            for (int dx = 0; dx <= 1; dx++) {
                float w = (dx == 0 ? 1f - fx : fx) * wyWeight;
                int idx = wy + wrap(ix + dx, side);
                int cur = packedBuf[idx];
                int r = (cur & MASK_10) - BIAS + Math.round(dR * w);
                int g = ((cur >>> 10) & MASK_10) - BIAS + Math.round(dG * w);
                int b = ((cur >>> 20) & MASK_10) - BIAS + Math.round(dB * w);
                r = Math.max(-64, Math.min(64, r)) + BIAS;
                g = Math.max(-64, Math.min(64, g)) + BIAS;
                b = Math.max(-64, Math.min(64, b)) + BIAS;
                packedBuf[idx] = (r & MASK_10) | ((g & MASK_10) << 10) | ((b & MASK_10) << 20);
            }
        }
    }

    private static float[] laidWires(int side, int spacing, Random random) {
        float[] result = new float[side];
        int count = Math.max(4, Math.round(side / (float) spacing));
        for (int i = 0; i < count; i++) {
            float center = i * side / (float) count + (random.nextFloat() - 0.5f) * 0.85f;
            float gain = 0.72f + random.nextFloat() * 0.28f;
            int ic = Math.round(center);
            result[wrap(ic - 1, side)] += gain * 0.32f;
            result[wrap(ic, side)] += gain;
            result[wrap(ic + 1, side)] += gain * 0.32f;
        }
        return result;
    }

    private static float[] chainWires(int side, int spacing, Random random) {
        float[] result = new float[side];
        int count = Math.max(2, Math.round(side / (float) spacing));
        for (int i = 0; i < count; i++) {
            int ic = Math.round(i * side / (float) count + (random.nextFloat() - 0.5f) * 2.5f);
            float gain = 0.65f + random.nextFloat() * 0.35f;
            for (int j = -1; j <= 1; j++) {
                result[wrap(ic + j, side)] += gain * (j == 0 ? 1f : 0.45f);
            }
        }
        return result;
    }

    private static float sample(float[] map, float position) {
        int i = (int) Math.floor(position);
        float t = position - i;
        return map[wrap(i, map.length)] * (1f - t) + map[wrap(i + 1, map.length)] * t;
    }
}

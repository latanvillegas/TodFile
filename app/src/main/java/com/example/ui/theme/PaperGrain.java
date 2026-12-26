package com.example.ui.theme;

import java.util.Random;

/** Pure, deterministic, bounded paper synthesis. No Android, I/O or frame-time work. */
public final class PaperGrain {
    private PaperGrain() {}

    public enum Material {
        IVORY(606, 10, 5, 220, 65, 7, 18),
        SEPIA(101, 8, 13, 330, 100, 9, 19),
        BOOK(202, 6, 4, 190, 30, 6, 16),
        KRAFT(303, 12, 8, 780, 210, 16, 35),
        LAID(404, 8, 4, 190, 35, 6, 16),
        CHARCOAL(505, 12, 4, 310, 100, 8, 18),
        MINERAL(707, 7, 8, 85, 180, 24, 72),
        RECYCLED(808, 10, 7, 650, 350, 9, 25);

        final int seed, relief, cloud, fibers, pores, minLength, maxLength;
        Material(int seed, int relief, int cloud, int fibers, int pores, int minLength, int maxLength) {
            this.seed = seed; this.relief = relief; this.cloud = cloud; this.fibers = fibers;
            this.pores = pores; this.minLength = minLength; this.maxLength = maxLength;
        }
    }

    /** Two bounded work arrays: height and ARGB. Cancellation is checked each row and inclusion. */
    public static int[] render(Material material, int side, int baseArgb, int variant, boolean card,
                               Runnable checkActive) {
        if (side < 128 || side > 1024) throw new IllegalArgumentException("paper side");
        int seed = material.seed + variant * 7919;
        Random random = new Random(seed);
        float[] height = new float[side * side];
        int[] pixels = new int[height.length];
        float[] laid = material == Material.LAID ? ridges(side, 5, random) : null;
        float[] chain = material == Material.LAID ? ridges(side, 70, random) : null;
        for (int y = 0; y < side; y++) {
            checkActive.run();
            for (int x = 0; x < side; x++) {
                float h = noise(x, y, side, Math.max(2, side / 42), seed + 11) * .45f
                        + noise(x, y, side, Math.max(3, side / 13), seed + 23) * .31f
                        + noise(x, y, side, side / 4, seed + 37) * .21f
                        + hash(x, y, seed + 53) * .13f;
                if (laid != null) {
                    float warp = noise(x, y, side, Math.max(3, side / 55), seed + 71) * 1.5f;
                    h += sample(laid, y + warp) * .34f + sample(chain, x + warp) * .25f;
                }
                height[y * side + x] = h;
            }
        }
        float area = (side / 512f) * (side / 512f);
        float fiberPigment = switch (material) {
            case KRAFT, RECYCLED -> 10f;
            case MINERAL -> 7.5f;
            case CHARCOAL -> 4f;
            default -> 2.5f;
        };
        for (int i = 0; i < Math.max(1, Math.round(material.fibers * area)); i++) {
            checkActive.run();
            float x = random.nextFloat() * side, y = random.nextFloat() * side;
            double angle = random.nextDouble() * Math.PI * 2;
            int length = material.minLength + random.nextInt(material.maxLength - material.minLength + 1);
            float depth = (random.nextBoolean() ? -.45f : .32f) *
                    (material == Material.KRAFT || material == Material.RECYCLED ? 1.5f : 1f);
            for (int step = 0; step < length; step++) {
                float taper = 1f - Math.abs(2f * step / (length - 1) - 1f);
                stamp(height, side, x, y, depth * taper);
                // Reuse the output array as a temporary pigment mask, so the fiber is not
                // merely an embossing highlight. Preserve two-array peak allocation.
                if (depth < 0f || material == Material.MINERAL) {
                    stampPigment(pixels, side, x, y, fiberPigment * taper);
                }
                angle += (random.nextDouble() - .5) * (material == Material.MINERAL ? .22 : .48);
                x += (float) Math.cos(angle); y += (float) Math.sin(angle);
            }
        }
        for (int i = 0; i < Math.max(1, Math.round(material.pores * area)); i++) {
            checkActive.run();
            float x = random.nextFloat() * side, y = random.nextFloat() * side;
            float depth = material == Material.RECYCLED || material == Material.KRAFT ? -.9f : -.5f;
            stamp(height, side, x, y, depth);
            float fleck = material == Material.RECYCLED ? 18f :
                    material == Material.KRAFT ? 12f : material == Material.CHARCOAL ? 6f : 4f;
            stampPigment(pixels, side, x, y, fleck);
            if (random.nextFloat() < (material == Material.RECYCLED ? .56f : .22f)) {
                stamp(height, side, x + 1f, y + .6f, depth * .55f);
                stampPigment(pixels, side, x + 1f, y + .6f, fleck * .72f);
            }
        }
        float strength = card ? .70f : 1f;
        int red = (baseArgb >>> 16) & 255, green = (baseArgb >>> 8) & 255, blue = baseArgb & 255;
        int limit = material == Material.CHARCOAL ? 10 : 17;
        for (int y = 0; y < side; y++) {
            checkActive.run();
            int row = y * side, up = wrap(y - 1, side) * side;
            for (int x = 0; x < side; x++) {
                int index = row + x;
                float h = height[index];
                float relief = ((height[up + x] - h) * .72f + (height[row + wrap(x - 1, side)] - h) * .48f) * material.relief;
                float cloud = noise(x, y, side, Math.max(2, side / 110), seed + 97) * material.cloud;
                // Dark inclusions remain visible rather than becoming only bright embossed edges.
                float laidTone = 0f;
                if (laid != null) {
                    float warp = noise(x, y, side, Math.max(3, side / 55), seed + 71) * 1.5f;
                    laidTone = sample(laid, y + warp) * 5f + sample(chain, x + warp) * 3.5f;
                }
                float shift = (relief + cloud + h * 4f + laidTone - pixels[index]
                        + hash(x, y, seed + 113) * 1.8f) * strength;
                int d = Math.max(-limit, Math.min(limit, Math.round(shift)));
                int dr = d, dg = d, db = d;
                if (material == Material.SEPIA && d < 0) { dg = Math.round(d * 1.04f); db = Math.round(d * 1.16f); }
                pixels[index] = 0xff000000 | (clamp(red + dr) << 16) | (clamp(green + dg) << 8) | clamp(blue + db);
            }
        }
        return pixels;
    }

    private static int clamp(int value) { return Math.max(0, Math.min(255, value)); }
    private static int wrap(int x, int side) { int r = x % side; return r < 0 ? r + side : r; }
    private static float hash(int x, int y, int seed) {
        int h = x * 374761393 + y * 668265263 + seed * 1442695041;
        h = (h ^ (h >>> 13)) * 1274126177;
        h ^= h >>> 16;
        return (h & 0x00ffffff) / 8388607.5f - 1f;
    }
    private static float smooth(float t) { return t * t * t * (t * (t * 6f - 15f) + 10f); }
    private static float noise(int x, int y, int side, int cells, int seed) {
        float fx = x * (cells / (float) side), fy = y * (cells / (float) side);
        int ix = (int) fx, iy = (int) fy;
        float tx = smooth(fx - ix), ty = smooth(fy - iy);
        int nx = (ix + 1) % cells, ny = (iy + 1) % cells;
        float a = hash(ix, iy, seed), b = hash(nx, iy, seed);
        float c = hash(ix, ny, seed), d = hash(nx, ny, seed);
        return (a + (b - a) * tx) * (1f - ty) + (c + (d - c) * tx) * ty;
    }
    private static void stamp(float[] map, int side, float x, float y, float depth) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = x - ix, fy = y - iy;
        for (int dy = 0; dy <= 1; dy++) for (int dx = 0; dx <= 1; dx++) {
            map[wrap(iy + dy, side) * side + wrap(ix + dx, side)] += depth *
                    (dx == 0 ? 1f - fx : fx) * (dy == 0 ? 1f - fy : fy);
        }
    }
    private static void stampPigment(int[] mask, int side, float x, float y, float strength) {
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y);
        float fx = x - ix, fy = y - iy;
        for (int dy = 0; dy <= 1; dy++) for (int dx = 0; dx <= 1; dx++) {
            int index = wrap(iy + dy, side) * side + wrap(ix + dx, side);
            int amount = Math.round(strength * (dx == 0 ? 1f - fx : fx) * (dy == 0 ? 1f - fy : fy));
            mask[index] = Math.min(24, mask[index] + amount);
        }
    }
    /** Unequally spaced, softly pressed lines: no fixed digital checkerboard. */
    private static float[] ridges(int side, int spacing, Random random) {
        float[] result = new float[side];
        int count = Math.max(1, Math.round(side / (float) spacing));
        for (int i = 0; i < count; i++) {
            int center = Math.round(i * side / (float) count + (random.nextFloat() - .5f) * spacing * .35f);
            float gain = .55f + random.nextFloat() * .45f;
            for (int j = -2; j <= 2; j++) result[wrap(center + j, side)] += gain * (1f - Math.abs(j) / 3f);
        }
        return result;
    }
    private static float sample(float[] map, float position) {
        int i = (int) Math.floor(position);
        float t = position - i;
        return map[wrap(i, map.length)] * (1f - t) + map[wrap(i + 1, map.length)] * t;
    }
}

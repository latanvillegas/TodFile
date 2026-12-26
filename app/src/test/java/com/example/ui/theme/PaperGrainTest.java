package com.example.ui.theme;

import org.junit.Test;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CancellationException;
import static org.junit.Assert.*;

public class PaperGrainTest {
    @Test public void deterministicDistinctMaterialsAndVariants() {
        int base = 0xffded5bf;
        Set<Integer> hashes = new HashSet<>();
        for (PaperGrain.Material material : PaperGrain.Material.values()) {
            int[] first = PaperGrain.render(material, 128, base, 0, false, () -> {});
            assertArrayEquals(first, PaperGrain.render(material, 128, base, 0, false, () -> {}));
            assertFalse(Arrays.equals(first, PaperGrain.render(material, 128, base, 1, true, () -> {})));
            assertTrue(Arrays.stream(first).distinct().count() > 8);
            assertTrue(hashes.add(Arrays.hashCode(first)));
        }
    }

    @Test public void boundedOpaqueGrainWithNoSeamJump() {
        for (PaperGrain.Material material : PaperGrain.Material.values()) {
            int base = material == PaperGrain.Material.CHARCOAL ? 0xff181716 : 0xffded5bf;
            int side = 384;
            int[] pixels = PaperGrain.render(material, side, base, 0, false, () -> {});
            assertEquals(side * side, pixels.length);
            double edge = 0, interior = 0;
            int limit = material == PaperGrain.Material.CHARCOAL ? 10 : 20;
            for (int y = 0; y < side; y++) {
                for (int x = 0; x < side; x++) {
                    int p = pixels[y * side + x];
                    assertEquals(255, p >>> 24);
                    for (int shift : new int[]{0, 8, 16}) {
                        assertTrue(Math.abs(((p >>> shift) & 255) - ((base >>> shift) & 255)) <= limit);
                    }
                    if (x > 0) interior += Math.abs((p & 255) - (pixels[y * side + x - 1] & 255));
                    if (y > 0) interior += Math.abs((p & 255) - (pixels[(y - 1) * side + x] & 255));
                }
                edge += Math.abs((pixels[y * side] & 255) - (pixels[y * side + side - 1] & 255));
                edge += Math.abs((pixels[y] & 255) - (pixels[(side - 1) * side + y] & 255));
            }
            assertTrue(edge / (2 * side) <= interior / (2 * side * (side - 1)) * 2.0 + 1.0);
        }
    }

    @Test public void noLegacy128PixelRepeat() {
        for (PaperGrain.Material material : PaperGrain.Material.values()) {
            int side = 512;
            int[] pixels = PaperGrain.render(material, side, 0xffded5bf, 0, false, () -> {});
            int different = 0;
            for (int y = 0; y < side; y++) for (int x = 0; x < side - 128; x++) {
                if (pixels[y * side + x] != pixels[y * side + x + 128]) different++;
            }
            assertTrue(different > side * (side - 128) / 2);
        }
    }

    @Test public void cancellationAndSizeBounds() {
        int[] checks = {0};
        try {
            PaperGrain.render(PaperGrain.Material.IVORY, 1024, 0xffeeeeee, 0, false, () -> {
                if (++checks[0] == 3) throw new CancellationException();
            });
            fail("Expected cancellation");
        } catch (CancellationException expected) {
            assertEquals(3, checks[0]);
        }
        try {
            PaperGrain.render(PaperGrain.Material.IVORY, 1025, 0xffeeeeee, 0, false, () -> {});
            fail("Expected size guard");
        } catch (IllegalArgumentException expected) { }
    }
}

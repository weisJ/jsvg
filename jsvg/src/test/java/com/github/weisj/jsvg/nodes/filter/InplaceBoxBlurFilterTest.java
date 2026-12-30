/*
 * MIT License
 *
 * Copyright (c) 2023-2026 Jannis Weis
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of this software and
 * associated documentation files (the "Software"), to deal in the Software without restriction,
 * including without limitation the rights to use, copy, modify, merge, publish, distribute,
 * sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all copies or
 * substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
 * NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
 * NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM,
 * DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 *
 */
package com.github.weisj.jsvg.nodes.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.image.BufferedImage;
import java.awt.image.WritableRaster;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

class InplaceBoxBlurFilterTest {
    @Test
    void repeatedPassesPreserveConstantPremultipliedColors() {
        for (int color : new int[] {0xff204060, 0x80204060}) {
            WritableRaster raster = new BufferedImage(180, 180, BufferedImage.TYPE_INT_ARGB_PRE).getRaster();
            int[] pixels = new int[180 * 180];
            Arrays.fill(pixels, color);
            raster.setDataElements(0, 0, 180, 180, pixels);
            for (int pass = 0; pass < 3; pass++) {
                InplaceBoxBlurFilter.horizontalPass(raster, raster, 0, 0, 47, 23);
                InplaceBoxBlurFilter.verticalPass(raster, raster, 0, 0, 141, 70);
            }
            assertEquals(color, ((int[]) raster.getDataElements(90, 90, null))[0]);
        }
    }

    @Test
    void oddAndEvenPassesMatchIndependentRoundedMeans() {
        int[] pixels = {0x00000000, 0xff715341, 0x80402311, 0x01010000, 0xffc0a080, 0x80604122, 0x80604122};
        for (int width : new int[] {1, 2, 3, 4, 7}) {
            int center = width / 2;
            WritableRaster row = new BufferedImage(pixels.length, 1, BufferedImage.TYPE_INT_ARGB_PRE).getRaster();
            WritableRaster column = new BufferedImage(1, pixels.length, BufferedImage.TYPE_INT_ARGB_PRE).getRaster();
            row.setDataElements(0, 0, pixels.length, 1, pixels);
            column.setDataElements(0, 0, 1, pixels.length, pixels);
            InplaceBoxBlurFilter.horizontalPass(row, row, 0, 0, width, center);
            InplaceBoxBlurFilter.verticalPass(column, column, 0, 0, width, center);

            for (int start = 0; start + width <= pixels.length; start++) {
                int expected = 0;
                for (int shift = 0; shift < 32; shift += 8) {
                    int sum = 0;
                    for (int sample = start; sample < start + width; sample++) {
                        sum += (pixels[sample] >>> shift) & 0xff;
                    }
                    expected |= (int) Math.round((double) sum / width) << shift;
                }
                assertEquals(expected, ((int[]) row.getDataElements(start + center, 0, null))[0]);
                assertEquals(expected, ((int[]) column.getDataElements(0, start + center, null))[0]);
            }
        }
    }
}

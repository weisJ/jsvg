/*
 * MIT License
 *
 * Copyright (c) 2026 Jannis Weis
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
package com.github.weisj.jsvg.filter;

import static com.github.weisj.jsvg.ImageComparison.*;
import static com.github.weisj.jsvg.ImageComparison.ImageInfo.actual;
import static com.github.weisj.jsvg.ImageComparison.ImageInfo.expected;
import static com.github.weisj.jsvg.ImageComparison.ReferenceTestResult.SUCCESS;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import com.github.weisj.jsvg.ImageComparison.ImageSource.MemoryImageSource;
import com.github.weisj.jsvg.ImageComparison.ImageSource.PathImageSource;

class GaussianBlurTest {
    @TestFactory
    Stream<DynamicTest> referenceImages() {
        return Stream.of("boundingBox", "disabled", "defaultEdgeMode")
                .map(name -> DynamicTest.dynamicTest(name, () -> assertEquals(SUCCESS,
                        compareImages(new CompareInfo(
                                expected(new PathImageSource("filter/gaussianBlur/" + name + "_ref.svg"),
                                        RenderType.JSVG),
                                actual(new PathImageSource("filter/gaussianBlur/" + name + ".svg"), RenderType.JSVG),
                                0, 0)))));
    }

    @TestFactory
    Stream<DynamicTest> selectedColorSpaceMatchesReferenceRenderer() {
        return Stream.of("colorSmall", "colorMixedAlpha")
                .map(name -> DynamicTest.dynamicTest(name, () -> assertEquals(SUCCESS,
                        // Batik and AWT round convolution and premultiplication separately.
                        compareImages("filter/gaussianBlur/" + name + ".svg", 0, 2 / 255.0))));
    }

    @Test
    void largeBlurPreservesOpaqueColorsAndIsLighterInLinearRgb() throws IOException {
        BufferedImage image = actual(new PathImageSource("filter/gaussianBlur/colorLarge.svg"), RenderType.JSVG)
                .render(null);
        int middle = image.getHeight() / 2;
        int panelWidth = image.getWidth() / 2;
        int transition = panelWidth / 2;
        assertEquals(0xff000000, image.getRGB(8, middle));
        assertEquals(0xffffffff, image.getRGB(panelWidth - 8, middle));
        assertEquals(0xff000000, image.getRGB(panelWidth + 8, middle));
        assertEquals(0xffffffff, image.getRGB(image.getWidth() - 8, middle));

        int linear = image.getRGB(transition, middle);
        int srgb = image.getRGB(panelWidth + transition, middle);
        assertEquals(255, linear >>> 24);
        assertEquals(255, srgb >>> 24);
        assertTrue((linear & 0xff) > (srgb & 0xff));
        assertTrue((srgb & 0xff) > 0 && (linear & 0xff) < 255);
    }

    @Test
    void transparentColorsDoNotLeakThroughBlur() {
        assertEquals(SUCCESS, compareImages(new CompareInfo(
                expected(new PathImageSource("filter/gaussianBlur/transparentColor_ref.svg"), RenderType.JSVG),
                actual(new PathImageSource("filter/gaussianBlur/transparentColor.svg"), RenderType.JSVG), 0, 0)));
    }

    @Test
    void scaledRepaintRetainsBlurSamples() throws IOException {
        Rectangle clip = new Rectangle(28, 72, 12, 12);
        BufferedImage full = expected(new PathImageSource("filter/gaussianBlur/scaledRepaint_ref.svg"),
                RenderType.JSVG).render(null);
        BufferedImage partial = actual(new PathImageSource("filter/gaussianBlur/scaledRepaint.svg"),
                RenderType.JSVG, graphics -> graphics.setClip(clip)).render(null);
        assertEquals(SUCCESS, compareImageRasterization(
                full.getSubimage(clip.x, clip.y, clip.width, clip.height),
                partial.getSubimage(clip.x, clip.y, clip.width, clip.height),
                "scaled-blur-repaint", 0, 0));
    }

    @Test
    void hugeDeviationRendersSuccessfully() {
        String svg = """
                <svg viewBox="0 0 200 200" xmlns="http://www.w3.org/2000/svg">
                    <filter id="blur">
                        <feGaussianBlur stdDeviation="1000"/>
                    </filter>
                    <rect x="20" y="20" width="160" height="160" fill="seagreen" filter="url(#blur)"/>
                </svg>
                """;
        BufferedImage sizeHint = new BufferedImage(500, 500, BufferedImage.TYPE_INT_ARGB);

        BufferedImage result = assertDoesNotThrow(
                () -> actual(new MemoryImageSource("huge-gaussian-blur", svg), RenderType.JSVG).render(sizeHint));
        assertEquals(500, result.getWidth());
        assertEquals(500, result.getHeight());
    }
}

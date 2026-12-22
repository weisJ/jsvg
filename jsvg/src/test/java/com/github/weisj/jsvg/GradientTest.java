/*
 * MIT License
 *
 * Copyright (c) 2021-2026 Jannis Weis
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
package com.github.weisj.jsvg;

import static com.github.weisj.jsvg.ImageComparison.ReferenceTestResult.SUCCESS;
import static com.github.weisj.jsvg.ImageComparison.compareImages;
import static com.github.weisj.jsvg.ImageComparison.renderJsvg;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.github.weisj.jsvg.parser.LoaderContext;
import com.github.weisj.jsvg.parser.SVGLoader;
import com.github.weisj.jsvg.view.ViewBox;

class GradientTest {

    @Test
    void linearGradientRefTest() {
        assertEquals(SUCCESS, compareImages("gradient/linearGradient.svg"));
        assertEquals(SUCCESS, compareImages("gradient/stripes.svg"));
    }

    @Test
    void radialGradientRefTest() {
        assertEquals(SUCCESS, compareImages("gradient/radialGradient.svg"));
        assertEquals(SUCCESS, compareImages("gradient/radialGradient2.svg"));
        assertEquals(SUCCESS, compareImages("gradient/radialGradient3.svg"));
    }

    @Test
    void radialGradientOutOfMemory() {
        assertDoesNotThrow(() -> renderJsvg("gradient/bad_gradient_stop_issue_51.svg"));
    }

    @Test
    void currentColorStopAndQuotedPaintUrl() {
        String svg = """
                <svg xmlns="http://www.w3.org/2000/svg" width="200" height="100" viewBox="0 0 200 100">
                  <defs>
                    <linearGradient id="current" color="green">
                      <stop offset="0" stop-color="yellow"/>
                      <stop offset="1" stop-color="currentColor"/>
                    </linearGradient>
                    <linearGradient id="quoted">
                      <stop offset="0" stop-color="white"/>
                      <stop offset="1" stop-color="black"/>
                    </linearGradient>
                  </defs>
                  <rect width="100" height="100" fill="url(#current)"/>
                  <rect x="100" width="100" height="100" fill="url('#quoted')"/>
                </svg>
                """;
        SVGDocument document = new SVGLoader().load(
                new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)),
                null, LoaderContext.builder().build());
        assertNotNull(document);

        BufferedImage image = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            document.render(null, graphics, new ViewBox(200, 100));
        } finally {
            graphics.dispose();
        }

        Color current = new Color(image.getRGB(90, 50), true);
        assertTrue(current.getGreen() > current.getRed());
        assertEquals(0, current.getBlue());

        Color quoted = new Color(image.getRGB(150, 50), true);
        assertTrue(quoted.getRed() > 0);
        assertEquals(quoted.getRed(), quoted.getGreen());
        assertEquals(quoted.getRed(), quoted.getBlue());
    }
}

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

import static com.github.weisj.jsvg.ImageComparison.ImageInfo.actual;
import static com.github.weisj.jsvg.ImageComparison.ImageInfo.expected;
import static com.github.weisj.jsvg.ImageComparison.ReferenceTestResult.SUCCESS;
import static com.github.weisj.jsvg.ImageComparison.compareImages;
import static com.github.weisj.jsvg.Utils.wrapTag;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.github.weisj.jsvg.ImageComparison.CompareInfo;
import com.github.weisj.jsvg.ImageComparison.ImageSource.MemoryImageSource;
import com.github.weisj.jsvg.ImageComparison.RenderType;

class StrokeTest {

    @Test
    void zeroStrokeWidth() {
        String shapes = "<rect x='5' y='5' width='40' height='50' fill='blue'/>" +
                "<path d='M50 5 V55'/>";
        String thinLine = "<path d='M75 5 V55' stroke-width='0.1'/>";
        String reference = wrapTag(100, 60, shapes + "<g stroke='red'>" + thinLine + "</g>");
        String svg = wrapTag(100, 60, "<g stroke='red' stroke-width='0'>" + shapes + thinLine + "</g>");
        assertEquals(SUCCESS, compareImages(new CompareInfo(
                expected(new MemoryImageSource("noStroke", reference), RenderType.JSVG),
                actual(new MemoryImageSource("zeroStrokeWidth", svg), RenderType.JSVG))));
    }

    @Test
    void strokeRefTest() {
        assertEquals(SUCCESS, compareImages("stroke/stroke1.svg"));
        assertEquals(SUCCESS, compareImages("stroke/stroke2.svg"));
        assertEquals(SUCCESS, compareImages("stroke/stroke3.svg"));
        assertEquals(SUCCESS, compareImages("stroke/stroke4.svg"));
        assertEquals(SUCCESS, compareImages("stroke/stroke5.svg"));
    }

    @Test
    void invalidMiterlimitTest() {
        assertEquals(SUCCESS, compareImages("stroke/stroke_miterlimit_invalid.svg"));
    }
}

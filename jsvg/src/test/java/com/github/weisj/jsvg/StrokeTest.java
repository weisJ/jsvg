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
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

import com.github.weisj.jsvg.ImageComparison.CompareInfo;
import com.github.weisj.jsvg.ImageComparison.ImageSource.PathImageSource;
import com.github.weisj.jsvg.ImageComparison.RenderType;

class StrokeTest {

    @Test
    void strokeRefTest() {
        assertEquals(SUCCESS, compareImages("stroke/stroke1.svg"));
        assertEquals(SUCCESS, compareImages("stroke/stroke2.svg"));
        assertEquals(SUCCESS, compareImages("stroke/stroke3.svg"));
        assertEquals(SUCCESS, compareImages("stroke/stroke4.svg"));
        assertEquals(SUCCESS, compareImages("stroke/stroke5.svg"));
    }

    @Test
    void zeroStrokeWidthPaintsNothing() {
        // zero tolerance: a black hairline on transparent only differs in alpha
        assertEquals(SUCCESS, compareImages("stroke/stroke_width_zero.svg", 0, 0));
    }

    @Test
    void invalidMiterlimitTest() {
        assertEquals(SUCCESS, compareImages("stroke/stroke_miterlimit_invalid.svg"));
    }

    @Test
    void invalidDashArraysAndPathLengths() {
        assertEquals(SUCCESS, compareImages(new CompareInfo(
                expected(new PathImageSource("stroke/dashValidation_ref.svg"), RenderType.JSVG),
                actual(new PathImageSource("stroke/dashValidation.svg"), RenderType.JSVG), 0, 0)));
    }

    @Test
    void zeroPathLengthExtendsTheFirstNonzeroDashOrGap() {
        assertEquals(SUCCESS, compareImages(new CompareInfo(
                expected(new PathImageSource("stroke/zeroPathLength_ref.svg"), RenderType.JSVG),
                actual(new PathImageSource("stroke/zeroPathLength.svg"), RenderType.JSVG), 0, 0)));
    }

    @Test
    void oddDashPatternOffsetUsesTheDoubledPeriod() {
        assertEquals(SUCCESS, compareImages(new CompareInfo(
                expected(new PathImageSource("stroke/oddDashOffset_ref.svg"), RenderType.JSVG),
                actual(new PathImageSource("stroke/oddDashOffset.svg"), RenderType.JSVG), 0, 0)));
    }

    @Test
    void percentageDashoffset() {
        // In a 280 x 40 viewport, 20% of the normalized diagonal is 40 user units.
        assertEquals(SUCCESS, compareImages(new CompareInfo(
                expected(new PathImageSource("stroke/percentageDashoffset_ref.svg"), RenderType.JSVG),
                actual(new PathImageSource("stroke/percentageDashoffset.svg"), RenderType.JSVG), 0, 0)));
    }
}

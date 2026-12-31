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

import java.util.stream.Stream;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import com.github.weisj.jsvg.ImageComparison.CompareInfo;
import com.github.weisj.jsvg.ImageComparison.ImageSource.PathImageSource;
import com.github.weisj.jsvg.ImageComparison.RenderType;

class MarkerTest {

    @Test
    void markerRefTest() {
        assertEquals(SUCCESS, compareImages("marker/marker3.svg"));
        assertEquals(SUCCESS, compareImages("marker/marker3_flattened.svg"));
    }

    @Test
    void testMarkerReferencePointWithViewportTransform() {
        assertEquals(SUCCESS, compareImages("marker/marker_bug157.svg"));
    }

    @TestFactory
    Stream<DynamicTest> automaticOrientationMatchesReferenceArtwork() {
        // Skip arcs.svg because arc subdivision adds extra mid markers.
        return Stream.of("lines", "quadratic", "cubic", "closed", "closedEnd")
                .map(name -> DynamicTest.dynamicTest(name, () -> {
                    String path = "marker/orientation/" + name;
                    assertEquals(SUCCESS, compareImages(new CompareInfo(
                            expected(new PathImageSource(path + "_ref.svg"), RenderType.JSVG),
                            actual(new PathImageSource(path + ".svg"), RenderType.JSVG), 0, 0)));
                }));
    }

    @TestFactory
    Stream<DynamicTest> markerAnchorsMatchReferenceArtwork() {
        return Stream.of("omittedReferences", "explicitZero", "onlyRefX", "onlyRefY", "alignedClip")
                .flatMap(name -> Stream.of(RenderType.JSVG, RenderType.Batik)
                        .map(renderer -> DynamicTest.dynamicTest(
                                name + (renderer.equals(RenderType.Batik) ? " Batik" : " JSVG"),
                                () -> assertEquals(SUCCESS, compareImages(new CompareInfo(
                                        expected(new PathImageSource("marker/anchors/" + name + "_ref.svg"),
                                                RenderType.JSVG),
                                        actual(new PathImageSource("marker/anchors/" + name + ".svg"), renderer), 0,
                                        0))))));
    }

}

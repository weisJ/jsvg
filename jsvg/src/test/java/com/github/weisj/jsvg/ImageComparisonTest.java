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
package com.github.weisj.jsvg;

import static com.github.weisj.jsvg.ImageComparison.ImageInfo.actual;
import static com.github.weisj.jsvg.ImageComparison.ImageInfo.expected;
import static com.github.weisj.jsvg.ImageComparison.ReferenceTestResult.FAILURE;
import static com.github.weisj.jsvg.ImageComparison.ReferenceTestResult.SUCCESS;
import static com.github.weisj.jsvg.ImageComparison.compareImageRasterization;
import static com.github.weisj.jsvg.ImageComparison.compareImages;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import com.github.weisj.jsvg.ImageComparison.ChannelTolerance;
import com.github.weisj.jsvg.ImageComparison.CompareInfo;
import com.github.weisj.jsvg.ImageComparison.ImageSource.MemoryImageSource;
import com.github.weisj.jsvg.ImageComparison.ImageSource.PathImageSource;
import com.github.weisj.jsvg.ImageComparison.RenderType;
import com.github.weisj.jsvg.renderer.animation.AnimationState;

class ImageComparisonTest {
    @TempDir
    Path directory;

    @Test
    void numericToleranceSetsAnIndependentLimitForEachChannel() {
        var reference = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        var actual = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        reference.setRGB(0, 0, 0xff000000);
        actual.setRGB(0, 0, 0xff020202);
        assertEquals(SUCCESS, compareImageRasterization(reference, actual, "uniform-channel-pass", 0, 2 / 255.0));
        actual.setRGB(0, 0, 0xff030000);
        assertEquals(FAILURE, compareImageRasterization(reference, actual, "uniform-channel-fail", 0, 2 / 255.0));
    }

    @Test
    void channelToleranceUsesPremultipliedRgbAndCountsPixelsExceedingEitherLimit() {
        var reference = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        var actual = new BufferedImage(2, 1, BufferedImage.TYPE_INT_ARGB);
        reference.setRGB(0, 0, 0x80000000);
        actual.setRGB(0, 0, 0x80040000);
        reference.setRGB(1, 0, 0xff000000);
        actual.setRGB(1, 0, 0xfd000000);
        var channels = new ChannelTolerance(2, 1);
        assertEquals(FAILURE, compareImageRasterization(reference, actual, "channel-count-fail", 49.9, channels));
        assertEquals(SUCCESS, compareImageRasterization(reference, actual, "channel-count-pass", 50, channels));
    }

    @Test
    void diffArtifactOutlinesOnlyPixelsOutsideTheChannelTolerance() throws Exception {
        var reference = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        var actual = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        var graphics = actual.createGraphics();
        graphics.setColor(Color.BLUE);
        graphics.fillRect(6, 6, 10, 10);
        graphics.dispose();
        actual.setRGB(24, 24, 0xff020000);
        String name = "channel_rectangle_artifact";
        Path diffFile = Path.of(name + "_diff.png");

        try {
            var result = compareImageRasterization(reference, actual, name, 0, new ChannelTolerance(2, 0));
            assertEquals(FAILURE, result);
            result.toString();
            BufferedImage diff = ImageIO.read(diffFile.toFile());
            assertEquals(Color.RED.getRGB(), diff.getRGB(6, 6));
            assertEquals(Color.BLUE.getRGB(), diff.getRGB(11, 11));
            assertEquals(actual.getRGB(24, 24), diff.getRGB(24, 24));
        } finally {
            Files.deleteIfExists(diffFile);
            Files.deleteIfExists(Path.of(name + "_expected.png"));
            Files.deleteIfExists(Path.of(name + "_actual.png"));
        }
    }

    @TestFactory
    Stream<DynamicTest> batikSamplesAnimationFrames() {
        var source = new MemoryImageSource("animated-width", """
                <svg xmlns="http://www.w3.org/2000/svg" width="16" height="8">
                  <rect width="4" height="8" fill="blue">
                    <animate attributeName="width" from="4" to="16" dur="1s" fill="freeze"/>
                  </rect>
                </svg>
                """);
        return Stream.of(0L, 500L, 1500L).map(timestamp -> {
            int width = timestamp == 0 ? 4 : timestamp == 500 ? 10 : 16;
            var reference = new MemoryImageSource("width-" + width, """
                    <svg xmlns="http://www.w3.org/2000/svg" width="16" height="8">
                      <rect width="%d" height="8" fill="blue"/>
                    </svg>
                    """.formatted(width));
            return DynamicTest.dynamicTest(timestamp + " ms", () -> assertEquals(SUCCESS,
                    compareImages(new CompareInfo(expected(reference, RenderType.JSVG),
                            actual(source,
                                    RenderType.Batik.withAnimationState(new AnimationState(3000, 3000 + timestamp))),
                            0, 0))));
        });
    }

    @TestFactory
    Stream<DynamicTest> inMemorySvgResolvesRelativeImages() throws Exception {
        Files.writeString(directory.resolve("tile.svg"), """
                <svg xmlns="http://www.w3.org/2000/svg" width="12" height="12">
                  <rect width="12" height="12" fill="blue"/>
                </svg>
                """);
        var source = new MemoryImageSource("relative-image", """
                <svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink"
                     width="24" height="12">
                  <rect width="12" height="12" fill="lime"/>
                  <image x="12" width="12" height="12" xlink:href="tile.svg"/>
                </svg>
                """, directory.resolve("document.svg").toUri().toURL());
        var reference = new MemoryImageSource("two-colored-rectangles", """
                <svg xmlns="http://www.w3.org/2000/svg" width="24" height="12">
                  <rect width="12" height="12" fill="lime"/>
                  <rect x="12" width="12" height="12" fill="blue"/>
                </svg>
                """);
        // document.svg does not exist: render the supplied XML and use its URI only as a base.
        return Stream.of(RenderType.Batik, RenderType.JSVG)
                .map(renderer -> DynamicTest.dynamicTest(renderer.getClass().getSimpleName(),
                        () -> assertEquals(SUCCESS, compareImages(new CompareInfo(
                                expected(reference, RenderType.Batik), actual(source, renderer), 0, 0)))));
    }

    @TestFactory
    Stream<DynamicTest> svgImageFragmentsSelectViewsAndUseRootFallback() throws Exception {
        Files.writeString(directory.resolve("views.svg"), """
                <svg xmlns="http://www.w3.org/2000/svg" width="20" height="10" viewBox="0 0 20 10"
                     preserveAspectRatio="none">
                  <view id="right" viewBox="10 0 10 10" preserveAspectRatio="none"/>
                  <view id="right&amp;encoded" viewBox="10 0 10 10" preserveAspectRatio="none"/>
                  <view id="right=encoded" viewBox="10 0 10 10" preserveAspectRatio="none"/>
                  <rect width="10" height="10" fill="red"/>
                  <rect id="blue" x="10" width="10" height="10" fill="blue"/>
                </svg>
                """);
        var source = new MemoryImageSource("image-views", """
                <svg xmlns="http://www.w3.org/2000/svg" width="90" height="10">
                  <image width="10" height="10" preserveAspectRatio="none" href="views.svg#right"/>
                  <image x="10" width="20" height="10" href="views.svg#blue"/>
                  <image x="30" width="10" height="10" preserveAspectRatio="none"
                         href="views.svg#svgView(viewBox(10,0,10,10)%3BpreserveAspectRatio(none))&amp;t=5"/>
                  <image x="40" width="10" height="10" preserveAspectRatio="none"
                         href="views.svg#xywh=10,0,10,10"/>
                  <image x="50" width="10" height="10" preserveAspectRatio="none"
                         href="views.svg#xywh=percent:50,0,50,100"/>
                  <image x="60" width="10" height="10" preserveAspectRatio="none"
                         href="views.svg#%74=5&amp;xywh=pixel:10,0,10,10"/>
                  <image x="70" width="10" height="10" preserveAspectRatio="none"
                         href="views.svg#right%26encoded"/>
                  <image x="80" width="10" height="10" preserveAspectRatio="none"
                         href="views.svg#right%3Dencoded"/>
                </svg>
                """, directory.resolve("document.svg").toUri().toURL());
        var reference = new MemoryImageSource("image-views-reference", """
                <svg xmlns="http://www.w3.org/2000/svg" width="90" height="10">
                  <rect width="10" height="10" fill="blue"/>
                  <rect x="10" width="10" height="10" fill="red"/>
                  <rect x="20" width="10" height="10" fill="blue"/>
                  <rect x="30" width="60" height="10" fill="blue"/>
                </svg>
                """);
        return Stream.of(RenderType.JSVG)
                .map(renderer -> DynamicTest.dynamicTest(renderer.getClass().getSimpleName(),
                        () -> assertEquals(SUCCESS, compareImages(new CompareInfo(
                                expected(reference, RenderType.JSVG), actual(source, renderer), 0, 0)))));
    }

    @TestFactory
    Stream<DynamicTest> grayscaleReferencesPreserveColorAndAlpha() {
        return Stream.of("gray", "grayAlpha").flatMap(name -> Stream.of(8, 16).map(depth -> DynamicTest
                .dynamicTest(name + depth, () -> assertEquals(SUCCESS, compareImages(new CompareInfo(
                        expected(new PathImageSource("imageComparison/" + name + "_ref.png"), RenderType.DiskImage),
                        actual(new PathImageSource("imageComparison/" + name + depth + ".png"), RenderType.DiskImage),
                        0, 0))))));
    }
}

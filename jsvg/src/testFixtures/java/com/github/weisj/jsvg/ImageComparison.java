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
import static com.github.weisj.jsvg.ImageComparison.RenderType.*;
import static com.github.weisj.jsvg.ImageComparison.RenderType.Batik;

import java.awt.*;
import java.awt.color.ColorSpace;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.imageio.ImageIO;

import org.apache.batik.anim.dom.SVGDOMImplementation;
import org.apache.batik.transcoder.TranscoderException;
import org.apache.batik.transcoder.TranscoderInput;
import org.apache.batik.transcoder.TranscoderOutput;
import org.apache.batik.transcoder.TranscodingHints;
import org.apache.batik.transcoder.image.ImageTranscoder;
import org.apache.batik.util.SVGConstants;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assertions;

import com.github.romankh3.image.comparison.ImageComparisonUtil;
import com.github.romankh3.image.comparison.model.ImageComparisonState;
import com.github.weisj.jsvg.ImageComparison.ImageSource.PathImageSource;
import com.github.weisj.jsvg.parser.LoaderContext;
import com.github.weisj.jsvg.parser.SVGLoader;
import com.github.weisj.jsvg.parser.resources.ResourcePolicy;
import com.github.weisj.jsvg.renderer.FontLoader;
import com.github.weisj.jsvg.renderer.PlatformSupport;
import com.github.weisj.jsvg.renderer.RenderConfig;
import com.github.weisj.jsvg.renderer.SVGRenderingHints;
import com.github.weisj.jsvg.renderer.animation.AnimationState;
import com.github.weisj.jsvg.renderer.output.Output;
import com.github.weisj.jsvg.util.ColorUtil;
import com.github.weisj.jsvg.view.FloatSize;
import com.github.weisj.jsvg.view.ViewBox;
import com.google.errorprone.annotations.CheckReturnValue;

@CheckReturnValue
public final class ImageComparison {

    private static final double DEFAULT_TOLERANCE = 0.3;
    private static final double DEFAULT_PIXEL_TOLERANCE = 0.1;
    public static Object softClippingValue = SVGRenderingHints.VALUE_SOFT_CLIPPING_OFF;

    public sealed interface RenderType {
        BatikType Batik = new BatikType();
        JSVGType JSVG = new JSVGType(LoaderContext.builder()
                .externalResourcePolicy(ResourcePolicy.ALLOW_ALL)
                .build());
        DiskImageType DiskImage = new DiskImageType();

        record BatikType(@Nullable AnimationState animationState,
                @Nullable Dimension viewportSize) implements RenderType {
            public BatikType() {
                this(null, null);
            }

            public BatikType withAnimationState(@NotNull AnimationState state) {
                return new BatikType(state, viewportSize);
            }

            public BatikType withViewportSize(int width, int height) {
                return new BatikType(animationState, new Dimension(width, height));
            }
        }
        record JSVGType(@NotNull LoaderContext loaderContext, @NotNull RenderConfig renderConfig)
                implements
                    RenderType {
            JSVGType(@NotNull LoaderContext loaderContext, @NotNull PlatformSupport platformSupport) {
                this(loaderContext, RenderConfig.builder().platformSupport(platformSupport).build());
            }

            JSVGType(@NotNull LoaderContext loaderContext, @NotNull FontLoader fontLoader) {
                this(loaderContext, RenderConfig.builder().fontLoader(fontLoader).build());
            }

            JSVGType(@NotNull LoaderContext loaderContext) {
                this(loaderContext, RenderConfig.builder().build());
            }

            public JSVGType withAnimationState(@NotNull AnimationState state) {
                return new JSVGType(loaderContext, RenderConfig.builder()
                        .platformSupport(renderConfig.platformSupport())
                        .fontLoader(renderConfig.fontLoader())
                        .fontSize(renderConfig.fontSize())
                        .defaultFontFamily(renderConfig.defaultFontFamily())
                        .animationState(state)
                        .build());
            }
        }

        record DiskImageType() implements RenderType {
        }
    }

    public sealed interface ImageSource {
        @NotNull
        String name();

        @NotNull
        InputStream openStream() throws IOException;

        @Nullable
        URL url();

        record UrlImageSource(@NotNull URL url) implements ImageSource {

            @Override
            public @NotNull String name() {
                try {
                    return Path.of(url.toURI()).getFileName().toString();
                } catch (URISyntaxException e) {
                    return url.toString();
                }
            }

            @Override
            public @NotNull InputStream openStream() throws IOException {
                return url.openStream();
            }
        }

        record PathImageSource(@NotNull String path) implements ImageSource {

            @Override
            public @NotNull String name() {
                return path;
            }

            @Override
            public @Nullable URL url() {
                return ImageComparison.class.getResource(path);
            }

            @Override
            public @NotNull InputStream openStream() throws IOException {
                return Objects.requireNonNull(url()).openStream();
            }
        }

        record MemoryImageSource(@NotNull String name, @NotNull String data, @Nullable URL url) implements ImageSource {

            public MemoryImageSource(@NotNull String name, @NotNull String data) {
                this(name, data, null);
            }

            @Override
            public @NotNull String name() {
                return name;
            }

            @Override
            public @NotNull InputStream openStream() {
                return new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    public static sealed class ImageInfo permits ImageInfo.Expected, ImageInfo.Actual {

        public static final class Expected extends ImageInfo {
            public Expected(@NotNull ImageSource source, @NotNull RenderType renderType) {
                super(source, renderType);
            }

            public Expected(@NotNull ImageSource source, @NotNull RenderType renderType,
                    @Nullable Consumer<Graphics2D> graphicsMutator) {
                super(source, renderType, graphicsMutator);
            }
        }

        public static final class Actual extends ImageInfo {
            public Actual(@NotNull ImageSource source, @NotNull RenderType renderType) {
                super(source, renderType);
            }

            public Actual(@NotNull ImageSource source, @NotNull RenderType renderType,
                    @Nullable Consumer<Graphics2D> graphicsMutator) {
                super(source, renderType, graphicsMutator);
            }
        }

        final @NotNull ImageSource source;
        private final @NotNull RenderType renderType;
        private final @Nullable Consumer<Graphics2D> graphicsMutator;

        public ImageInfo(@NotNull ImageSource source, @NotNull RenderType renderType) {
            this(source, renderType, null);
        }

        public static @NotNull Expected expected(@NotNull ImageSource source, @NotNull RenderType renderType) {
            return new Expected(source, renderType);
        }

        public static @NotNull Expected expected(@NotNull ImageSource source, @NotNull RenderType renderType,
                @Nullable Consumer<Graphics2D> graphicsMutator) {
            return new Expected(source, renderType, graphicsMutator);
        }

        public static @NotNull Actual actual(@NotNull ImageSource source, @NotNull RenderType renderType) {
            return new Actual(source, renderType);
        }

        public static @NotNull Actual actual(@NotNull ImageSource source, @NotNull RenderType renderType,
                @Nullable Consumer<Graphics2D> graphicsMutator) {
            return new Actual(source, renderType, graphicsMutator);
        }

        public ImageInfo(@NotNull ImageSource source, @NotNull RenderType renderType,
                @Nullable Consumer<Graphics2D> graphicsMutator) {
            this.source = source;
            this.renderType = renderType;
            this.graphicsMutator = graphicsMutator;
        }

        @NotNull
        public BufferedImage render(@Nullable BufferedImage expectedHint) throws IOException {
            return switch (renderType) {
                case BatikType(AnimationState state, Dimension viewportSize) ->
                    renderBatik(source, state, viewportSize);
                case JSVGType(LoaderContext loaderContext, RenderConfig renderConfig) -> {
                    Dimension size = null;
                    if (expectedHint != null) {
                        size = new Dimension(expectedHint.getWidth(), expectedHint.getHeight());
                    }
                    yield renderJsvg(source, graphicsMutator, loaderContext, renderConfig, size);
                }
                case DiskImageType() -> {
                    var img = readReferenceImage(source);
                    var refImg = new ReferenceImage(img.getWidth(), img.getHeight());
                    var g = refImg.createGraphics();
                    g.drawImage(img, 0, 0, null);
                    g.dispose();
                    yield refImg;
                }
            };
        }
    }

    public record ChannelTolerance(int rgb, int alpha) {
        public ChannelTolerance {
            if (rgb < 0 || rgb > 255 || alpha < 0 || alpha > 255) {
                throw new IllegalArgumentException("Channel limits must be between 0 and 255");
            }
        }

        static ChannelTolerance uniform(double normalizedLimit) {
            if (!(normalizedLimit >= 0 && normalizedLimit <= 1)) {
                throw new IllegalArgumentException("Pixel tolerance must be between 0 and 1");
            }
            int limit = (int) (normalizedLimit * 255);
            return new ChannelTolerance(limit, limit);
        }

        boolean matches(int expected, int actual) {
            if (expected == actual) return true;
            int expectedAlpha = expected >>> 24;
            int actualAlpha = actual >>> 24;
            if (Math.abs(expectedAlpha - actualAlpha) > alpha) return false;
            for (int shift = 0; shift < 24; shift += 8) {
                if (Math.abs(premultipliedChannel(expected, shift, expectedAlpha)
                        - premultipliedChannel(actual, shift, actualAlpha)) > rgb)
                    return false;
            }
            return true;
        }

        private static int premultipliedChannel(int argb, int shift, int alpha) {
            return (((argb >>> shift) & 0xff) * alpha + 127) / 255;
        }
    }

    public record CompareInfo(@NotNull ImageInfo.Expected expected, @NotNull ImageInfo.Actual actual, double tolerance,
            @NotNull ChannelTolerance channelTolerance, boolean allowMeanDifference) {

        public CompareInfo(@NotNull ImageInfo.Expected expected, @NotNull ImageInfo.Actual actual) {
            this(expected, actual, DEFAULT_TOLERANCE, DEFAULT_PIXEL_TOLERANCE);
        }

        public CompareInfo(@NotNull ImageInfo.Expected expected, @NotNull ImageInfo.Actual actual, double tolerance,
                double pixelTolerance) {
            this(expected, actual, tolerance, ChannelTolerance.uniform(pixelTolerance), true);
        }

        public CompareInfo(@NotNull ImageInfo.Expected expected, @NotNull ImageInfo.Actual actual, double tolerance,
                @NotNull ChannelTolerance channelTolerance) {
            this(expected, actual, tolerance, channelTolerance, false);
        }

        public CompareInfo withImageTolerance(double tolerance) {
            return new CompareInfo(expected, actual, tolerance, channelTolerance, allowMeanDifference);
        }

        @NotNull
        String name() {
            String aName = expected.source.name();
            String bName = actual.source.name();
            return aName.equals(bName) ? aName : aName + " vs " + bName;
        }
    }

    public static @NotNull ImageComparison.ReferenceTestResult compareImages(@NotNull String fileName) {
        return compareImages(fileName, DEFAULT_TOLERANCE);
    }

    public static @NotNull ImageComparison.ReferenceTestResult compareImages(@NotNull String fileName,
            double tolerance) {
        return compareImages(fileName, tolerance, DEFAULT_PIXEL_TOLERANCE);
    }

    public static @NotNull ImageComparison.ReferenceTestResult compareImages(@NotNull String fileName, double tolerance,
            double pixelTolerance) {
        return compareImages(new CompareInfo(
                expected(new PathImageSource(fileName), Batik),
                actual(new PathImageSource(fileName), JSVG),
                tolerance, pixelTolerance));
    }

    static @NotNull ImageComparison.ReferenceTestResult compareImages(@NotNull String name,
            @NotNull String svgContent) {
        return compareImages(name, svgContent, DEFAULT_TOLERANCE);
    }

    public static @NotNull ImageComparison.ReferenceTestResult compareImages(@NotNull CompareInfo compareInfo) {
        try {
            BufferedImage expected = compareInfo.expected.render(null);
            BufferedImage actual = compareInfo.actual.render(expected);
            return compareImageRasterization(expected, actual, compareInfo);
        } catch (Exception e) {
            Assertions.fail(compareInfo.name(), e);
            return ReferenceTestResult.FAILURE;
        }
    }

    static @NotNull ImageComparison.ReferenceTestResult compareImages(@NotNull String name, @NotNull String svgContent,
            double tolerance) {
        return compareImages(new CompareInfo(
                expected(new ImageSource.MemoryImageSource(name, svgContent), Batik),
                actual(new ImageSource.MemoryImageSource(name, svgContent), JSVG),
                tolerance, DEFAULT_PIXEL_TOLERANCE));
    }

    public static @NotNull ImageComparison.ReferenceTestResult compareImageRasterization(
            @NotNull BufferedImage expected, @NotNull BufferedImage actual,
            @NotNull String name, double tolerance, double pixelTolerance) {
        return compareImageRasterization(expected, actual, name, tolerance, ChannelTolerance.uniform(pixelTolerance),
                true);
    }

    static @NotNull ReferenceTestResult compareImageRasterization(
            @NotNull BufferedImage expected, @NotNull BufferedImage actual, @NotNull CompareInfo info) {
        return compareImageRasterization(expected, actual, info, info.name());
    }

    static @NotNull ReferenceTestResult compareImageRasterization(
            @NotNull BufferedImage expected, @NotNull BufferedImage actual, @NotNull CompareInfo info,
            @NotNull String name) {
        return compareImageRasterization(expected, actual, name, info.tolerance(), info.channelTolerance(),
                info.allowMeanDifference());
    }

    public static @NotNull ReferenceTestResult compareImageRasterization(
            @NotNull BufferedImage expected, @NotNull BufferedImage actual,
            @NotNull String name, double tolerance, @NotNull ChannelTolerance channelTolerance) {
        return compareImageRasterization(expected, actual, name, tolerance, channelTolerance, false);
    }

    static void deleteStaleResultImages(@NotNull String name, long runStartMillis) {
        new ResultImages(name).deleteBefore(runStartMillis);
    }

    private record ResultImages(String name, File diff, File expected, File actual) {
        private ResultImages(String name) {
            this(name, name.replaceAll("[- /]", "_"));
        }

        private ResultImages(String name, String baseName) {
            this(name, new File(baseName + "_diff.png"), new File(baseName + "_expected.png"),
                    new File(baseName + "_actual.png"));
        }

        private void deleteBefore(long cutoffMillis) {
            try {
                for (File file : new File[] {diff, expected, actual}) {
                    if (file.lastModified() < cutoffMillis) Files.deleteIfExists(file.toPath());
                }
            } catch (IOException e) {
                throw new UncheckedIOException("Unable to remove previous comparison images for " + name, e);
            }
        }
    }

    private static @NotNull ReferenceTestResult compareImageRasterization(
            @NotNull BufferedImage expected, @NotNull BufferedImage actual,
            @NotNull String name, double tolerance, @NotNull ChannelTolerance channelTolerance,
            boolean allowMeanDifference) {
        var resultImages = new ResultImages(name);
        resultImages.deleteBefore(Long.MAX_VALUE);

        int width = expected.getWidth();
        int height = expected.getHeight();
        String description = "Image: " + name + "\nExpected size: " + width + "x" + height
                + "\nActual size: " + actual.getWidth() + "x" + actual.getHeight() + "\n";
        if (width != actual.getWidth() || height != actual.getHeight()) {
            return new ReferenceTestResult(ImageComparisonState.MISMATCH, () -> description);
        }

        BitSet mismatches = new BitSet();
        int[] expectedRow = new int[width];
        int[] actualRow = new int[width];
        for (int y = 0; y < height; y++) {
            expected.getRGB(0, y, width, 1, expectedRow, 0, width);
            actual.getRGB(0, y, width, 1, actualRow, 0, width);
            for (int x = 0; x < width; x++) {
                if (!channelTolerance.matches(expectedRow[x], actualRow[x])) {
                    mismatches.set(y * width + x);
                }
            }
        }

        double difference = 100.0 * mismatches.cardinality() / ((long) width * height);
        if (difference <= tolerance) return ReferenceTestResult.SUCCESS;
        // Keep the reference suites' existing mean RGBA error allowance for nonzero image tolerances.
        if (allowMeanDifference && tolerance > 0
                && ImageComparisonUtil.getDifferencePercent(expected, actual) <= tolerance) {
            return ReferenceTestResult.SUCCESS;
        }

        return new ReferenceTestResult(ImageComparisonState.MISMATCH, () -> {
            // Feed the mismatch mask to the existing rectangle grouping and drawing code.
            BufferedImage comparisonMask = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            int[] pixels = actual.getRGB(0, 0, width, height, null, 0, width);
            for (int index = mismatches.nextSetBit(0); index >= 0; index = mismatches.nextSetBit(index + 1)) {
                pixels[index] = ~pixels[index];
            }
            comparisonMask.setRGB(0, 0, width, height, pixels, 0, width);
            var comparison = new com.github.romankh3.image.comparison.ImageComparison(comparisonMask, actual)
                    .setPixelToleranceLevel(0)
                    .compareImages();
            ImageComparisonUtil.saveImage(resultImages.diff(), comparison.getResult());
            ImageComparisonUtil.saveImage(resultImages.expected(), expected);
            ImageComparisonUtil.saveImage(resultImages.actual(), actual);
            int first = mismatches.nextSetBit(0);
            int x = first % width;
            int y = first / width;
            return description + "Difference: " + difference + "% > " + tolerance + "% (" + channelTolerance + ")"
                    + String.format("%nFirst mismatch at (%d, %d): expected #%08x, actual #%08x",
                            x, y, expected.getRGB(x, y), actual.getRGB(x, y));
        });
    }

    public static @NotNull BufferedImage renderJsvg(@NotNull String path) {
        try {
            return renderJsvg(new PathImageSource(path), null, JSVG.loaderContext(), JSVG.renderConfig(), null);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public static @NotNull RenderingHints referenceHintSet() {
        return new RenderingHints(Map.of(
                RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON,
                RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_NORMALIZE,
                RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON,
                RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY,
                SVGRenderingHints.KEY_SOFT_CLIPPING, softClippingValue));
    }

    private static BufferedImage renderJsvg(@NotNull ImageSource imageSource,
            @Nullable Consumer<Graphics2D> graphicsMutator, LoaderContext loaderContext,
            @NotNull RenderConfig baseConfig, @Nullable Dimension sizeHint) throws IOException {
        SVGDocument document;

        try (InputStream input = imageSource.openStream()) {
            URL url = imageSource.url();
            document = Objects
                    .requireNonNull(new SVGLoader().load(input, url != null ? url.toURI() : null, loaderContext));
        } catch (URISyntaxException e) {
            throw new IOException("Invalid document URI: " + imageSource.url(), e);
        }

        FloatSize size = document.size();
        if (sizeHint != null) {
            size = new FloatSize(sizeHint.width, sizeHint.height);
        }

        BufferedImage image = new ReferenceImage((int) size.width, (int) size.height);
        Graphics2D g = image.createGraphics();
        g.setColor(ColorUtil.withAlpha(Color.WHITE, 0));
        g.fillRect(0, 0, image.getWidth(), image.getHeight());
        if (graphicsMutator != null) graphicsMutator.accept(g);
        Output output = Output.createForGraphics(g);
        document.render(output, RenderConfig.builder()
                .platformSupport(baseConfig.platformSupport())
                .fontLoader(baseConfig.fontLoader())
                .fontSize(baseConfig.fontSize())
                .defaultFontFamily(baseConfig.defaultFontFamily())
                .viewport(new ViewBox(size))
                .view(baseConfig.view())
                .animationState(baseConfig.animationState())
                .build());
        output.dispose();
        g.dispose();
        return image;
    }

    private static @NotNull BufferedImage readReferenceImage(@NotNull ImageSource source) throws IOException {
        BufferedImage image;
        try (InputStream stream = source.openStream()) {
            image = ImageIO.read(stream);
        }
        if (image == null) throw new IOException("Unable to decode reference image: " + source.name());

        var colorModel = image.getColorModel();
        if (colorModel.getColorSpace().equals(ColorSpace.getInstance(ColorSpace.CS_GRAY))) {
            // Reference PNGs contain sRGB samples, but ImageIO's default gray color space is linear.
            // Expose gray as R, G and B without converting the samples or copying the backing data.
            int[] bands = colorModel.hasAlpha() ? new int[] {0, 0, 0, 1} : new int[] {0, 0, 0};
            var raster = image.getRaster().createWritableChild(
                    0, 0, image.getWidth(), image.getHeight(), 0, 0, bands);
            var rgbModel = new ComponentColorModel(ColorSpace.getInstance(ColorSpace.CS_sRGB),
                    colorModel.hasAlpha(), colorModel.isAlphaPremultiplied(), colorModel.getTransparency(),
                    raster.getTransferType());
            image = new BufferedImage(rgbModel, raster, colorModel.isAlphaPremultiplied(), null);
        }
        return image;
    }

    private static BufferedImage renderBatik(@NotNull ImageSource source, @Nullable AnimationState state,
            @Nullable Dimension viewportSize) throws IOException {
        final BufferedImage[] imagePointer = new BufferedImage[1];

        TranscodingHints transcoderHints = new TranscodingHints();
        transcoderHints.put(ImageTranscoder.KEY_XML_PARSER_VALIDATING, Boolean.FALSE);
        transcoderHints.put(ImageTranscoder.KEY_DOM_IMPLEMENTATION, SVGDOMImplementation.getDOMImplementation());
        transcoderHints.put(ImageTranscoder.KEY_DOCUMENT_ELEMENT_NAMESPACE_URI, SVGConstants.SVG_NAMESPACE_URI);
        transcoderHints.put(ImageTranscoder.KEY_DOCUMENT_ELEMENT, "svg");
        if (viewportSize != null) {
            transcoderHints.put(ImageTranscoder.KEY_WIDTH, (float) viewportSize.width);
            transcoderHints.put(ImageTranscoder.KEY_HEIGHT, (float) viewportSize.height);
        }
        if (state != null) {
            // Batik requires dynamic mode to sample declarative animations, and uses seconds.
            transcoderHints.put(ImageTranscoder.KEY_EXECUTE_ONLOAD, Boolean.TRUE);
            transcoderHints.put(ImageTranscoder.KEY_SNAPSHOT_TIME, state.timestamp() / 1000f);
        }

        try (InputStream inputStream = source.openStream()) {
            TranscoderInput input = new TranscoderInput(inputStream);
            if (source.url() != null) input.setURI(source.url().toExternalForm());
            ImageTranscoder t = new ImageTranscoder() {

                @Override
                public BufferedImage createImage(int w, int h) {
                    return new ReferenceImage(w, h);
                }

                @Override
                public void writeImage(BufferedImage image, TranscoderOutput out) {
                    imagePointer[0] = image;
                }
            };
            t.setTranscodingHints(transcoderHints);
            t.transcode(input, null);
        } catch (TranscoderException ex) {
            throw new IOException("Couldn't convert image", ex);
        }
        return imagePointer[0];
    }

    private static class ReferenceImage extends BufferedImage {

        public ReferenceImage(int width, int height) {
            super(width, height, TYPE_INT_ARGB);
        }

        @Override
        public Graphics2D createGraphics() {
            Graphics2D g = super.createGraphics();
            g.setRenderingHints(referenceHintSet());
            return g;
        }
    }

    public static final class ReferenceTestResult {
        public static final @NotNull ImageComparison.ReferenceTestResult SUCCESS =
                new ReferenceTestResult(ImageComparisonState.MATCH, () -> "SUCCESS");
        public static final @NotNull ImageComparison.ReferenceTestResult FAILURE =
                new ReferenceTestResult(ImageComparisonState.MISMATCH, () -> "FAILURE");

        private final @NotNull ImageComparisonState comparisonState;
        private final @NotNull Supplier<@NotNull String> failureLogSupplier;
        private String failureMessage;

        ReferenceTestResult(
                @NotNull ImageComparisonState comparisonState,
                @NotNull Supplier<@NotNull String> failureLogSupplier) {
            this.comparisonState = comparisonState;
            this.failureLogSupplier = failureLogSupplier;
        }

        @Override
        public String toString() {
            if (failureMessage == null) {
                failureMessage = failureLogSupplier.get();
            }
            return failureMessage;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ReferenceTestResult that)) return false;
            return comparisonState == that.comparisonState;
        }

        @Override
        public int hashCode() {
            return comparisonState.hashCode();
        }
    }
}

/*
 * MIT License
 *
 * Copyright (c) 2024-2026 Jannis Weis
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
import static com.github.weisj.jsvg.ImageComparison.ImageSource.*;
import static com.github.weisj.jsvg.ImageComparison.ReferenceTestResult.SUCCESS;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.TextAttribute;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.function.Executable;
import org.opentest4j.TestAbortedException;

import com.github.weisj.jsvg.ImageComparison.RenderType;
import com.github.weisj.jsvg.attributes.font.FontStretch;
import com.github.weisj.jsvg.parser.DomElement;
import com.github.weisj.jsvg.parser.DomProcessor;
import com.github.weisj.jsvg.parser.LoaderContext;
import com.github.weisj.jsvg.renderer.FontLoader;
import com.github.weisj.jsvg.renderer.RenderConfig;

class ReSvgTestSuite {

    private static final Logger LOGGER = Logging.getLogger(ReSvgTestSuite.class);
    private static final String RESVG_TEST_SUITE_PATH = System.getenv("RESVG_TEST_SUITE_PATH");
    private static final long RUN_START_MILLIS = System.currentTimeMillis();

    // JSVG render type carrying the fonts bundled with the suite (set up in @BeforeAll).
    private static @NotNull RenderType.JSVGType jsvgRenderType = RenderType.JSVG;

    static Collection<DynamicTest> checkDirectory(@NotNull String name) {
        return checkDirectory(name, Collections.emptySet());
    }

    static Collection<DynamicTest> checkDirectory(@NotNull String name, Collection<String> exclude) {
        Path basePath = Path.of(RESVG_TEST_SUITE_PATH);
        Path tests = basePath.resolve(name);
        try (var files = Files.walk(tests)) {
            return files
                    .filter(p -> p.toString().endsWith(".svg"))
                    .map(p -> {
                        String testName = basePath.relativize(p).toString();
                        return DynamicTest.dynamicTest(testName,
                                new ReSVGRefTest(p, exclude.contains(p.getFileName().toString())));
                    })
                    .toList();
        } catch (IOException e) {
            Assertions.fail(e);
        }
        return Collections.emptyList();
    }

    @BeforeAll
    static void checkForReSVGRepositoryAndRegisterFonts() {
        var exists = RESVG_TEST_SUITE_PATH != null && !RESVG_TEST_SUITE_PATH.isBlank()
                && Files.exists(Path.of(RESVG_TEST_SUITE_PATH));
        var message = """
                The resvg submodule was not found. Skipping ReSVG test suite.
                Please run `git submodule update --init resvg-test-suite` to fetch the submodule.
                """.stripIndent();
        if (!exists) {
            LOGGER.warn(message);
        }
        assumeTrue(exists, message);

        jsvgRenderType = new RenderType.JSVGType(RenderType.JSVG.loaderContext(), RenderConfig.builder()
                .fontLoader(loadBundledFonts())
                // The reference images are rendered with resvg, whose default font size is 12.
                .fontSize(12f)
                .build());
    }

    private static @NotNull FontLoader loadBundledFonts() {
        Map<String, Font> fonts = new HashMap<>();
        Map<String, Font> extraCondensedFonts = new HashMap<>();
        NavigableMap<Integer, Font> notoSansWeights = new TreeMap<>();
        Map<String, Integer> notoSansFiles = Map.of(
                "NotoSans-Thin.ttf", 100,
                "NotoSans-Light.ttf", 300,
                "NotoSans-Regular.ttf", 400,
                "NotoSans-Bold.ttf", 700,
                "NotoSans-Black.ttf", 900);
        Path fontDir = Path.of(RESVG_TEST_SUITE_PATH).getParent().resolve("fonts");
        try (var files = Files.walk(fontDir)) {
            files.filter(p -> p.toString().endsWith(".ttf")).forEach(p -> {
                try {
                    Font font = Font.createFont(Font.TRUETYPE_FONT, p.toFile());
                    String fileName = p.getFileName().toString();
                    // FontResolver looks up the CSS-canonicalized (lower-cased) family name.
                    String family = font.getFamily().toLowerCase(Locale.US);
                    // A family may span multiple files; prefer the regular variant.
                    if (fileName.contains("Regular") || !fonts.containsKey(family)) {
                        fonts.put(family, font);
                    }
                    if (fileName.contains("ExtraCondensed")) {
                        extraCondensedFonts.put("noto sans", font);
                    }
                    Integer weight = notoSansFiles.get(fileName);
                    if (weight != null) notoSansWeights.put(weight, font);
                } catch (IOException | FontFormatException e) {
                    LOGGER.warn("Failed to load font " + p, e);
                }
            });
        } catch (IOException e) {
            LOGGER.warn("Failed to walk font directory " + fontDir, e);
        }
        // Match the generic-family configuration used to render the ReSVG regression suite.
        // FontParser canonicalizes the first three CSS generic names to Java logical names.
        Map.of(
                Font.SERIF, "noto serif",
                Font.SANS_SERIF, "noto sans",
                Font.MONOSPACED, "noto mono",
                "cursive", "yellowtail",
                "fantasy", "sedgwick ave display")
                .forEach((generic, family) -> fonts.put(generic.toLowerCase(Locale.ROOT),
                        Objects.requireNonNull(fonts.get(family), "Missing bundled font: " + family)));
        return new BundledFontSupport(fonts, extraCondensedFonts, notoSansWeights);
    }

    private static @NotNull RenderType.JSVGType renderTypeWithPreProcessor(@NotNull DomProcessor preProcessor) {
        LoaderContext base = jsvgRenderType.loaderContext();
        DomProcessor basePreProcessor = base.preProcessor();
        LoaderContext loaderContext = LoaderContext.builder()
                .preProcessor(root -> {
                    if (basePreProcessor != null) basePreProcessor.process(root);
                    preProcessor.process(root);
                })
                .resourceLoader(base.resourceLoader())
                .elementLoader(base.elementLoader())
                .externalResourcePolicy(base.externalResourcePolicy())
                .documentLimits(base.documentLimits())
                .cssHints(base.cssHints())
                .build();
        return new RenderType.JSVGType(loaderContext, jsvgRenderType.renderConfig());
    }

    private static final class UndefinedBehaviorDetector implements DomProcessor {
        private boolean undefinedBehavior;

        @Override
        public void process(@NotNull DomElement root) {
            for (DomElement child : root.children()) {
                if (!"title".equals(child.tagName())) continue;

                StringBuilder title = new StringBuilder();
                child.textContent().contentAfterChildIndex(-1)
                        .forEach(segment -> title.append(segment.text()));
                if (title.toString().stripTrailing().endsWith("(UB)")) {
                    undefinedBehavior = true;
                    return;
                }
            }
        }

        boolean isUndefinedBehavior() {
            return undefinedBehavior;
        }
    }

    private static class BundledFontSupport implements FontLoader {
        private final @NotNull Map<String, Font> fonts;
        private final @NotNull Map<String, Font> extraCondensedFonts;
        private final @NotNull NavigableMap<Integer, Font> notoSansWeights;

        private BundledFontSupport(@NotNull Map<String, Font> fonts,
                @NotNull Map<String, Font> extraCondensedFonts, @NotNull NavigableMap<Integer, Font> notoSansWeights) {
            this.fonts = fonts;
            this.extraCondensedFonts = extraCondensedFonts;
            this.notoSansWeights = notoSansWeights;
        }

        private @NotNull Font matchNotoSansWeight(int cssWeight) {
            var lighter = notoSansWeights.floorEntry(cssWeight);
            var heavier = notoSansWeights.ceilingEntry(cssWeight);
            // CSS searches toward 500 first for requests between 400 and 500.
            if (cssWeight >= 400 && cssWeight <= 500 && heavier != null && heavier.getKey() <= 500) {
                return heavier.getValue();
            }
            if (cssWeight > 500) return heavier != null ? heavier.getValue() : lighter.getValue();
            return lighter != null ? lighter.getValue() : heavier.getValue();
        }

        @Override
        public @Nullable Font customFont(@NotNull String family,
                @NotNull Map<@NotNull Object, Object> attributes) {
            Font font = fonts.get(family.toLowerCase(Locale.US));
            if (font == null) return null;

            // noinspection unchecked
            Map<TextAttribute, Object> awt = (Map<TextAttribute, Object>) (Object) attributes;
            Object width = attributes.get(TextAttribute.WIDTH);
            boolean isNotoSans = font.equals(fonts.get("noto sans"));
            if (isNotoSans && Objects.equals(width, FontStretch.ExtraCondensed.percentage().value())) {
                font = extraCondensedFonts.get("noto sans");
                if (font == null) return null;
                awt.remove(TextAttribute.WIDTH);
                return font.deriveFont(awt);
            }
            if (isNotoSans && !notoSansWeights.isEmpty()
                    && TextAttribute.WIDTH_REGULAR.equals(width)
                    && TextAttribute.POSTURE_REGULAR.equals(attributes.get(TextAttribute.POSTURE))
                    && attributes.get(FontLoader.Attribute.CSS_WEIGHT) instanceof Integer cssWeight) {
                font = matchNotoSansWeight(cssWeight);
                awt.remove(TextAttribute.WEIGHT);
            }
            return font.deriveFont(awt);
        }
    }


    @TestFactory
    Collection<DynamicTest> filters_enable_background() {
        return checkDirectory("filters/enable-background", Set.of(
                "accumulate-with-new.svg",
                "filter-on-shape.svg",
                "inherit.svg",
                "new-with-region.svg",
                "new.svg",
                "shapes-after-filter.svg",
                "stop-on-the-first-new-1.svg",
                "stop-on-the-first-new-2.svg",
                "with-clip-path.svg",
                "with-filter-on-the-same-element.svg",
                "with-filter.svg",
                "with-opacity-1.svg",
                "with-opacity-2.svg",
                "with-opacity-3.svg",
                "with-opacity-4.svg",
                "with-transform.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feBlend() {
        return checkDirectory("filters/feBlend");
    }

    @TestFactory
    Collection<DynamicTest> filters_feColorMatrix() {
        return checkDirectory("filters/feColorMatrix", Set.of(
                "invalid-type.svg",
                "type=matrix-with-non-normalized-values.svg",
                "type=matrix.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feComponentTransfer() {
        return checkDirectory("filters/feComponentTransfer", Set.of(
                "mixed-types.svg",
                "type=table-and-tableValues=1px.svg",
                "type=table-on-alpha.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feComposite() {
        return checkDirectory("filters/feComposite");
    }

    @TestFactory
    Collection<DynamicTest> filters_feConvolveMatrix() {
        return checkDirectory("filters/feConvolveMatrix", Set.of(
                // These references expect invalid primitives to produce transparent output. JSVG
                // instead follows the draft's explicit pass-through/default-divisor behavior where
                // defined; the remaining invalid constraints do not specify replacement pixels.
                "divisor=0.svg",
                "empty-kernelMatrix.svg",
                "kernelMatrix-with-not-enough-values.svg",
                "kernelMatrix-with-too-many-values.svg",
                "no-kernelMatrix.svg",
                "order-with-a-negative-value-1.svg",
                "order-with-a-negative-value-2.svg",
                "order=0.svg",
                "targetX=-1.svg",
                "targetX=3.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feDiffuseLighting() {
        return checkDirectory("filters/feDiffuseLighting", Set.of(
                "complex-transform.svg",
                "diffuseConstant=-1.svg",
                "lighting-color=inherit.svg",
                "linearRGB-color-interpolation.svg",
                "multiple-light-sources.svg",
                "single-light-source-with-comment.svg",
                "single-light-source-with-desc.svg",
                "single-light-source-with-invalid-child.svg",
                "single-light-source-with-title-and-desc.svg",
                "single-light-source-with-title.svg",
                "single-light-source.svg",
                "surfaceScale=-10.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feDisplacementMap() {
        return checkDirectory("filters/feDisplacementMap");
    }

    @TestFactory
    Collection<DynamicTest> filters_feDistantLight() {
        return checkDirectory("filters/feDistantLight");
    }

    @TestFactory
    Collection<DynamicTest> filters_feDropShadow() {
        return checkDirectory("filters/feDropShadow", Set.of(
                "hsla-color.svg",
                "with-flood-color.svg",
                "with-flood-opacity.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feFlood() {
        return checkDirectory("filters/feFlood", Set.of(
                "complex-transform.svg",
                "partial-subregion.svg",
                "with-opacity-on-target-element.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feGaussianBlur() {
        return checkDirectory("filters/feGaussianBlur", Set.of(
                // This is a crash-only fixture. Its PNG is specific to resvg's blur approximation.
                "huge-stdDeviation.svg",
                "complex-transform.svg",
                "simple-case.svg",
                "small-stdDeviation.svg",
                "stdDeviation-with-multiple-values.svg",
                "stdDeviation-with-two-different-values.svg",
                "stdDeviation-with-two-values.svg",
                "stdDeviation=0-5.svg",
                "stdDeviation=5-0.svg"));
    }

    @Disabled("feImage is not supported.")
    @TestFactory
    Collection<DynamicTest> filters_feImage() {
        return checkDirectory("filters/feImage");
    }

    @TestFactory
    Collection<DynamicTest> filters_feMerge() {
        return checkDirectory("filters/feMerge", Set.of(
                "color-interpolation-filters=linearRGB.svg",
                "color-interpolation-filters=sRGB.svg",
                "complex-transform.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feMorphology() {
        return checkDirectory("filters/feMorphology", Set.of(
                "empty-radius.svg",
                "huge-radius.svg",
                "negative-radius.svg",
                "no-radius.svg",
                "operator=dilate.svg",
                "radius-with-too-many-values.svg",
                "radius=0.5-with-objectBoundingBox.svg",
                "radius=0.5.svg",
                "radius=1-10.svg",
                "radius=10-0.svg",
                "radius=10-1.svg",
                "simple-case.svg",
                "source-with-opacity.svg",
                "zero-radius.svg",
                "centered-kernel.svg",
                "fractional-radius.svg",
                "radius-larger-than-region.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feOffset() {
        return checkDirectory("filters/feOffset", Set.of(
                "complex-transform.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_fePointLight() {
        return checkDirectory("filters/fePointLight", Set.of(
                "complex-transform.svg",
                "primitiveUnits=objectBoundingBox.svg"));
    }

    @Disabled("feSpecularLighting is not supported.")
    @TestFactory
    Collection<DynamicTest> filters_feSpecularLighting() {
        return checkDirectory("filters/feSpecularLighting");
    }

    @TestFactory
    Collection<DynamicTest> filters_feSpotLight() {
        return checkDirectory("filters/feSpotLight", Set.of(
                "complex-transform.svg",
                "limitingConeAngle=-30.svg",
                "primitiveUnits=objectBoundingBox.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feTile() {
        return checkDirectory("filters/feTile", Set.of(
                "simple-case.svg",
                "with-subregion-2.svg",
                // The resvg references round fractional-pixel tile and clip edges differently.
                "with-region.svg",
                "with-subregion-1.svg",
                "with-subregion-3.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_feTurbulence() {
        return checkDirectory("filters/feTurbulence", Set.of(
                "baseFrequency=-0.05.svg",
                "baseFrequency=0.01.svg",
                "baseFrequency=0.05--0.01.svg",
                "baseFrequency=0.05-0.01.svg",
                "baseFrequency=0.05-0.05.svg",
                "baseFrequency=0.05-0.svg",
                "color-interpolation-filters=sRGB.svg",
                "complex-transform.svg",
                "no-attributes.svg",
                "numOctaves=-1.svg",
                "numOctaves=0.svg",
                "numOctaves=5.svg",
                "primitiveUnits=objectBoundingBox.svg",
                "seed=-20.svg",
                "seed=1.5.svg",
                "seed=20.svg",
                "type=invalid.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_filter() {
        return checkDirectory("filters/filter", Set.of(
                "color-interpolation-filters=sRGB.svg",
                "complex-order-and-xlink-href.svg",
                "content-outside-the-canvas.svg",
                "default-color-interpolation-filters.svg",
                "everything-via-xlink-href.svg",
                "global-transform.svg",
                "huge-region.svg",
                "in-to-invalid-1.svg",
                "in-to-invalid-2.svg",
                "in=BackgroundAlpha-with-enable-background.svg",
                "in=BackgroundAlpha.svg",
                "in=BackgroundImage-with-enable-background.svg",
                "in=BackgroundImage.svg",
                "initial-transform.svg",
                "invalid-FuncIRI.svg",
                "invalid-filterUnits.svg",
                "invalid-primitive-1.svg",
                "invalid-xlink-href.svg",
                "multiple-primitives-1.svg",
                "multiple-primitives-2.svg",
                "multiple-primitives-3.svg",
                "multiple-primitives-4.svg",
                "negative-subregion.svg",
                "no-children.svg",
                "on-group-with-child-outside-of-canvas.svg",
                "primitiveUnits=objectBoundingBox.svg",
                "recursive-xlink-href.svg",
                "region-with-stroke.svg",
                "self-recursive-xlink-href.svg",
                "simple-case.svg",
                "some-attributes-via-xlink-href.svg",
                "subregion-and-primitiveUnits=objectBoundingBox-1.svg",
                "subregion-and-primitiveUnits=objectBoundingBox-2.svg",
                "transform-on-filter.svg",
                "transform-on-shape-with-filter-region.svg",
                "transform-on-shape.svg",
                "unresolved-xlink-href.svg",
                "with-clip-path-and-mask.svg",
                "with-clip-path.svg",
                "with-mask.svg",
                "with-multiple-transforms-1.svg",
                "with-multiple-transforms-2.svg",
                "with-region.svg",
                "with-region-and-filterUnits=userSpaceOnUse.svg",
                "with-region-and-subregion.svg",
                "with-region-outside-the-canvas.svg",
                "with-subregion-1.svg",
                "with-subregion-2.svg",
                "with-subregion-3.svg",
                "with-transform-outside-of-canvas.svg",
                "without-region-and-filterUnits=userSpaceOnUse.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_filter_functions() {
        return checkDirectory("filters/filter-functions", Set.of(
                "blur-function-mm-value.svg",
                "blur-function.svg",
                "color-adjust-functions-0percent.svg",
                "color-adjust-functions-100percent.svg",
                "color-adjust-functions-2.svg",
                "color-adjust-functions-200percent.svg",
                "color-adjust-functions-50percent.svg",
                "color-adjust-functions-default-value.svg",
                "drop-shadow-function-color-as-attribute.svg",
                "drop-shadow-function-color-last.svg",
                "drop-shadow-function-currentColor.svg",
                "drop-shadow-function-em-values.svg",
                "drop-shadow-function-filter-region.svg",
                "drop-shadow-function-mm-values.svg",
                "drop-shadow-function-no-color.svg",
                "drop-shadow-function-only-offset.svg",
                "drop-shadow-function.svg",
                "grayscale-and-opacity.svg",
                "hue-rotate-function-0.25turn.svg",
                "hue-rotate-function-45deg.svg",
                "hue-rotate-function-45grad.svg",
                "hue-rotate-function-45rad.svg",
                "hue-rotate-function-999deg.svg",
                "nested-filters.svg",
                "one-invalid-url-in-list.svg",
                "two-urls.svg",
                "url-and-grayscale.svg",
                "two-urls-with-different-regions.svg"));
    }

    @TestFactory
    Collection<DynamicTest> filters_flood_color() {
        return checkDirectory("filters/flood-color");
    }

    @TestFactory
    Collection<DynamicTest> filters_flood_opacity() {
        return checkDirectory("filters/flood-opacity");
    }

    @Disabled("The clip property is not supported.")
    @TestFactory
    Collection<DynamicTest> masking_clip() {
        return checkDirectory("masking/clip");
    }

    @Disabled("The clip-rule property is not supported.")
    @TestFactory
    Collection<DynamicTest> masking_clip_rule() {
        return checkDirectory("masking/clip-rule");
    }

    @TestFactory
    Collection<DynamicTest> masking_clipPath() {
        return checkDirectory("masking/clipPath", Set.of(
                "circle-shorthand-with-stroke-box.svg",
                "circle-shorthand-with-view-box.svg",
                "circle-shorthand.svg",
                "clip-path-on-child-with-transform.svg",
                "clip-path-on-child.svg",
                "clip-path-on-children.svg",
                "clip-path-on-self-2.svg",
                "clip-path-on-self.svg",
                "clip-path-with-transform-on-text.svg",
                "clip-rule-from-parent-node.svg",
                "clip-rule=evenodd.svg",
                "clipping-with-complex-text-1.svg",
                "g-is-not-a-valid-child.svg",
                "invalid-clip-path-on-child.svg",
                "invalid-clip-path-on-self.svg",
                "invalid-transform-on-clipPath.svg",
                "invisible-child-1.svg",
                "invisible-child-2.svg",
                "mixed-clip-rule.svg",
                "multiple-children.svg",
                "nested-clip-path.svg",
                "recursive-on-child.svg",
                "recursive-on-self.svg",
                "transform-on-clipPath.svg",
                "clip-path-on-children-referencing-a-non-clipPath-element.svg",
                "clip-path-on-overlapping-child.svg",
                "clip-path-on-self-referencing-a-non-clipPath-element.svg",
                "recursive-indirect-on-child.svg",
                "recursive-indirect-on-self.svg",
                "same-clip-path-on-multiple-children.svg"));
    }

    @TestFactory
    Collection<DynamicTest> masking_mask() {
        return checkDirectory("masking/mask", Set.of(
                "color-interpolation=linearRGB.svg",
                "half-width-region-with-rotation.svg",
                "mask-on-child.svg",
                "mask-on-self-with-mixed-mask-type.svg",
                "mask-type=invalid.svg",
                "mask-type=luminance.svg",
                "maskUnits=userSpaceOnUse-without-rect.svg",
                "on-a-horizontal-line.svg",
                "recursive-on-self.svg",
                "recursive.svg",
                "self-recursive.svg",
                "simple-case.svg",
                "transform-has-no-effect.svg",
                "with-opacity-1.svg",
                "with-opacity-2.svg",
                "with-opacity-3.svg",
                "mask-mode-on-mask-with-mask.svg",
                "mask-mode-on-shared-mask.svg",
                "mask-mode-with-multiple-values.svg",
                "mask-mode=alpha.svg",
                "mask-mode=luminance.svg",
                "recursive-on-inherited-marker.svg"));
    }

    @TestFactory
    Collection<DynamicTest> paint_servers_linearGradient() {
        return checkDirectory("paint-servers/linearGradient", Set.of(
                "invalid-child-1.svg",
                "invalid-child-2.svg",
                "no-stops.svg",
                "recursive-xlink-href-2.svg",
                "single-stop-with-opacity-used-by-fill-and-stroke.svg",
                "stops-via-xlink-href-from-rect.svg",
                "color-interpolation=linearRGB-on-parent.svg",
                "color-interpolation=linearRGB-with-stop-opacity.svg",
                "color-interpolation=linearRGB.svg"));
    }

    @TestFactory
    Collection<DynamicTest> paint_servers_pattern() {
        return checkDirectory("paint-servers/pattern", Set.of(
                "attributes-via-xlink-href.svg",
                "child-with-invalid-FuncIRI.svg",
                "children-via-xlink-href.svg",
                "display=none-on-child.svg",
                "everything-via-xlink-href.svg",
                "invalid-patternUnits-and-patternContentUnits.svg",
                "missing-height.svg",
                "missing-width.svg",
                "nested-objectBoundingBox.svg",
                "no-children.svg",
                "out-of-order-referencing.svg",
                "pattern-on-child.svg",
                "patternContentUnits-with-viewBox.svg",
                "patternContentUnits=objectBoundingBox.svg",
                "patternUnits=objectBoundingBox-with-percent.svg",
                "patternUnits=objectBoundingBox.svg",
                "patternUnits=userSpaceOnUse-with-percent.svg",
                "preserveAspectRatio.svg",
                "recursive-on-child.svg",
                "self-recursive-on-child.svg",
                "self-recursive.svg",
                "simple-case.svg",
                "text-child.svg",
                "tiny-pattern-upscaled.svg",
                "transform-and-patternTransform.svg",
                "viewBox-via-xlink-href.svg",
                "with-viewBox.svg",
                "with-patternTransform.svg",
                "with-x-and-y.svg",
                "fractional-tile-size.svg",
                "invalid-patternTransform-via-href.svg",
                "nested-pattern-inheriting-recursive-fill.svg",
                "recursive-indirect-on-child.svg",
                "recursive-on-inherited-fill.svg"));
    }

    @TestFactory
    Collection<DynamicTest> paint_servers_radialGradient() {
        return checkDirectory("paint-servers/radialGradient", Set.of(
                "focal-point-correction.svg",
                "fr=0.7.svg",
                "no-stops.svg",
                "spreadMethod=repeat.svg",
                "stops-via-xlink-href-from-rect.svg"));
    }

    @TestFactory
    Collection<DynamicTest> paint_servers_stop() {
        return checkDirectory("paint-servers/stop");
    }

    @TestFactory
    Collection<DynamicTest> paint_servers_stop_color() {
        return checkDirectory("paint-servers/stop-color");
    }

    @TestFactory
    Collection<DynamicTest> paint_servers_stop_opacity() {
        return checkDirectory("paint-servers/stop-opacity");
    }

    @TestFactory
    Collection<DynamicTest> painting_color() {
        return checkDirectory("painting/color", Set.of(
                "recursive-nested-context.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_context() {
        return checkDirectory("painting/context", Set.of(
                "in-marker.svg",
                "in-nested-use-and-marker.svg",
                "in-nested-use.svg",
                "in-use.svg",
                "in-nested-marker.svg",
                "with-viewbox.svg",
                "with-gradient-and-gradient-transform.svg",
                "with-gradient-in-use.svg",
                "with-gradient-on-marker.svg",
                "with-pattern-and-transform-in-use.svg",
                "with-pattern-in-use.svg",
                "with-pattern-objectBoundingBox-in-use.svg",
                "with-pattern-on-marker.svg",
                "with-text.svg",
                "with-gradient-on-text-decoration-in-use.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_display() {
        return checkDirectory("painting/display", Set.of(
                "bBox-impact.svg",
                "none-on-tref.svg",
                "none-on-tspan-2.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_fill() {
        return checkDirectory("painting/fill", Set.of(
                "currentColor-without-parent.svg",
                "invalid-FuncIRI-with-a-currentColor-fallback.svg",
                "invalid-FuncIRI-with-a-fallback-color.svg",
                "none.svg",
                "pattern-on-text.svg",
                "radial-gradient-on-text.svg",
                "rgba-0-127-0-50percent.svg",
                "rgba-0-50percent-0-0.5.svg",
                "transparent.svg",
                "valid-FuncIRI-with-a-fallback-ICC-color.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_fill_opacity() {
        return checkDirectory("painting/fill-opacity", Set.of(
                // Needs investigation
                "with-linearGradient.svg",
                "with-opacity.svg",
                "with-pattern.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_fill_rule() {
        return checkDirectory("painting/fill-rule");
    }

    @Disabled("The image-rendering property is not supported.")
    @TestFactory
    Collection<DynamicTest> painting_image_rendering() {
        return checkDirectory("painting/image-rendering");
    }

    @TestFactory
    Collection<DynamicTest> painting_isolation() {
        return checkDirectory("painting/isolation", Set.of(
                "as-property.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_marker() {
        return checkDirectory("painting/marker", Set.of(
                "inheritance-1.svg",
                "inheritance-2.svg",
                "marker-on-rect.svg",
                "marker-on-rounded-rect.svg",
                "on-ArcTo.svg",
                "orient=auto-on-M-C-C-8.svg",
                "orient=auto-on-M-C-C-6.svg",
                "orient=auto-on-M-C-C-7.svg",
                "percent-values.svg",
                "recursive-3.svg",
                "recursive-5.svg",
                "the-marker-property.svg",
                "with-a-large-stroke.svg",
                "with-an-image-child.svg",
                "recursive-via-pattern.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_mix_blend_mode() {
        return checkDirectory("painting/mix-blend-mode", Set.of(
                "color-burn.svg",
                "color-dodge.svg",
                "color.svg",
                "darken.svg",
                "difference.svg",
                "exclusion.svg",
                "hard-light.svg",
                "hue.svg",
                "lighten.svg",
                "luminosity.svg",
                "multiply.svg",
                "opacity-on-element.svg",
                "overlay.svg",
                "saturation.svg",
                "screen.svg",
                "soft-light.svg",
                "plus-lighter.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_opacity() {
        return checkDirectory("painting/opacity", Set.of(
                "bBox-impact.svg",
                "group-opacity.svg",
                "mixed-group-opacity.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_overflow() {
        return checkDirectory("painting/overflow", Set.of(
                "inherit-on-marker-without-parent.svg",
                "inherit-on-marker.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_paint_order() {
        return checkDirectory("painting/paint-order", Set.of(
                "duplicates.svg",
                "fill-markers-stroke.svg",
                "fill.svg",
                "invalid.svg",
                "markers.svg",
                "normal.svg",
                "on-tspan.svg",
                "stroke-invalid.svg",
                "trailing-data.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_shape_rendering() {
        // Unsupported: shape-rendering.
        return checkDirectory("painting/shape-rendering", Set.of(
                "on-horizontal-line.svg",
                "optimizeSpeed-on-text.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_stroke() {
        return checkDirectory("painting/stroke", Set.of(
                "control-points-clamping-1.svg",
                "currentColor-without-a-parent.svg",
                "gradient-with-objectBoundingBox-and-fallback-on-lines.svg",
                "gradient-with-objectBoundingBox-on-path-without-a-bbox-1.svg",
                "gradient-with-objectBoundingBox-on-path-without-a-bbox-2.svg",
                "gradient-with-objectBoundingBox-on-shape-without-a-bbox.svg",
                "line-as-curve-1.svg",
                "linear-gradient.svg",
                "named-color.svg",
                "pattern-on-text.svg",
                "pattern-with-objectBoundingBox-fallback-on-zero-bbox-shape.svg",
                "radial-gradient-on-text.svg",
                "radial-gradient.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_stroke_dasharray() {
        return checkDirectory("painting/stroke-dasharray", Set.of(
                "0-n-with-square-caps.svg",
                "n-0.svg",
                "negative-sum.svg",
                "negative-values.svg",
                "none.svg",
                "zero-sum.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_stroke_dashoffset() {
        return checkDirectory("painting/stroke-dashoffset");
    }

    @TestFactory
    Collection<DynamicTest> painting_stroke_linecap() {
        return checkDirectory("painting/stroke-linecap");
    }

    @TestFactory
    Collection<DynamicTest> painting_stroke_linejoin() {
        return checkDirectory("painting/stroke-linejoin");
    }

    @TestFactory
    Collection<DynamicTest> painting_stroke_miterlimit() {
        return checkDirectory("painting/stroke-miterlimit");
    }

    @TestFactory
    Collection<DynamicTest> painting_stroke_opacity() {
        return checkDirectory("painting/stroke-opacity", Set.of(
                "with-opacity.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_stroke_width() {
        return checkDirectory("painting/stroke-width", Set.of(
                "bold.svg",
                "default.svg",
                "percentage.svg"));
    }

    @TestFactory
    Collection<DynamicTest> painting_visibility() {
        return checkDirectory("painting/visibility", Set.of(
                "bbox-impact-1.svg",
                "bbox-impact-2.svg",
                // Too close to the tolerance cutoff.
                "bbox-impact-3.svg",
                "hidden-on-group.svg"));
    }

    @TestFactory
    Collection<DynamicTest> shapes_circle() {
        return checkDirectory("shapes/circle");
    }

    @TestFactory
    Collection<DynamicTest> shapes_ellipse() {
        return checkDirectory("shapes/ellipse");
    }

    @TestFactory
    Collection<DynamicTest> shapes_line() {
        return checkDirectory("shapes/line", Set.of(
                "with-transform.svg"));
    }

    @TestFactory
    Collection<DynamicTest> shapes_path() {
        return checkDirectory("shapes/path");
    }

    @TestFactory
    Collection<DynamicTest> shapes_polygon() {
        return checkDirectory("shapes/polygon");
    }

    @TestFactory
    Collection<DynamicTest> shapes_polyline() {
        return checkDirectory("shapes/polyline");
    }

    @TestFactory
    Collection<DynamicTest> shapes_rect() {
        // cap/ic/lh/rlh match frame-only PNGs marked UNKNOWN in the upstream results.
        // Keep them excluded: these comparisons do not establish support for the units.
        return checkDirectory("shapes/rect", Set.of(
                "ch-values.svg",
                "q-values.svg",
                "rem-values.svg",
                "vi-and-vb-values.svg",
                "vmin-and-vmax-values.svg",
                "vw-and-vh-values.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_a() {
        return checkDirectory("structure/a", Set.of(
                "inside-text.svg",
                "inside-tspan.svg",
                "on-tspan.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_defs() {
        return checkDirectory("structure/defs");
    }

    @TestFactory
    Collection<DynamicTest> structure_g() {
        return checkDirectory("structure/g", Set.of(
                "recursive-inheritance.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_image() {
        return checkDirectory("structure/image", Set.of(
                "embedded-16bit-png.svg",
                "embedded-gif.svg",
                "embedded-jpeg-as-image-jpeg.svg",
                "embedded-jpeg-as-image-jpg.svg",
                "embedded-jpeg-luma.svg",
                "embedded-jpeg-without-mime.svg",
                "embedded-png.svg",
                "embedded-png-luma.svg",
                "embedded-svg-with-text.svg",
                "embedded-svg-without-mime.svg",
                "embedded-svg.svg",
                "embedded-svgz.svg",
                "embedded-webp.svg",
                "external-gif.svg",
                "external-jpeg.svg",
                "external-png.svg",
                "external-svg.svg",
                "external-svg-with-transform.svg",
                "external-svgz.svg",
                "external-webp.svg",
                "image-with-float-size-scaling.svg",
                "nested-embedded-png.svg",
                "nested-external-png.svg",
                "no-height-non-square.svg",
                "no-height.svg",
                "no-width-and-height.svg",
                "no-width.svg",
                "objectBoundingBox-clip-on-sliced-image.svg",
                "preserveAspectRatio=none-on-svg.svg",
                "preserveAspectRatio=none.svg",
                "preserveAspectRatio=xMaxYMax-meet-on-svg.svg",
                "preserveAspectRatio=xMaxYMax-meet.svg",
                "preserveAspectRatio=xMaxYMax-slice-on-svg.svg",
                "preserveAspectRatio=xMaxYMax-slice.svg",
                "preserveAspectRatio=xMidYMid-meet-on-svg.svg",
                "preserveAspectRatio=xMidYMid-meet.svg",
                "preserveAspectRatio=xMidYMid-slice-on-svg.svg",
                "preserveAspectRatio=xMidYMid-slice.svg",
                "preserveAspectRatio=xMinYMin-meet-on-svg.svg",
                "preserveAspectRatio=xMinYMin-meet.svg",
                "preserveAspectRatio=xMinYMin-slice-on-svg.svg",
                "preserveAspectRatio=xMinYMin-slice.svg",
                "raster-image-and-size-with-odd-numbers.svg",
                "recursive-2.svg",
                "url-to-png.svg",
                "url-to-svg.svg",
                "width-and-height-set-to-auto.svg",
                "with-transform.svg",
                "percent-encoded-href.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_style() {
        return checkDirectory("structure/style", Set.of(
                "current-color-stroke-before-color.svg",
                "external-CSS.svg",
                "non-presentational-attribute.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_style_attribute() {
        return checkDirectory("structure/style-attribute", Set.of(
                "non-presentational-attribute.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_svg() {
        return checkDirectory("structure/svg", Set.of(
                "attribute-value-via-ENTITY-reference.svg",
                "background-color-with-viewbox.svg",
                "background-color.svg",
                "elements-via-ENTITY-reference-1.svg",
                "elements-via-ENTITY-reference-2.svg",
                "elements-via-ENTITY-reference-3.svg",
                "invalid-id-attribute-1.svg",
                "invalid-id-attribute-2.svg",
                "mixed-namespaces.svg",
                "no-size.svg",
                "not-UTF-8-encoding.svg",
                "root-transform-origin-with-viewbox.svg",
                "root-transform-with-viewbox.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_switch() {
        return checkDirectory("structure/switch", Set.of(
                "comment-as-first-child.svg",
                "non-SVG-child.svg",
                "requiredFeatures.svg",
                "simple-case.svg",
                "single-child.svg",
                "systemLanguage.svg",
                "systemLanguage=en-GB.svg",
                "systemLanguage=en-US.svg",
                "systemLanguage=en.svg",
                "systemLanguage=ru-Ru.svg",
                "systemLanguage=ru-en.svg",
                "with-attributes.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_symbol() {
        return checkDirectory("structure/symbol", Set.of(
                "with-transform.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_systemLanguage() {
        return checkDirectory("structure/systemLanguage", Set.of(
                "on-svg.svg",
                "on-tspan.svg",
                "ru-Ru.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_transform() {
        return checkDirectory("structure/transform", Set.of(
                "extra-spaces.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_transform_origin() {
        return checkDirectory("structure/transform-origin", Set.of(
                "on-clippath-objectBoundingBox.svg",
                "on-clippath.svg",
                "on-gradient-object-bounding-box.svg",
                "on-gradient-user-space-on-use.svg",
                "on-image.svg",
                "on-pattern-object-bounding-box.svg",
                "on-pattern-user-space-on-use.svg",
                "on-text-path.svg"));
    }

    @TestFactory
    Collection<DynamicTest> structure_use() {
        return checkDirectory("structure/use", Set.of(
                "xlink-to-an-external-file.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_alignment_baseline() {
        return checkDirectory("text/alignment-baseline", Set.of(
                "before-edge.svg",
                "central.svg",
                "hanging-and-baseline-shift-eq-20-on-tspan.svg",
                "hanging-on-tspan.svg",
                "hanging-on-vertical.svg",
                "hanging-with-underline.svg",
                "hanging.svg",
                "inherit.svg",
                "mathematical.svg",
                "middle-on-textPath.svg",
                "text-before-edge.svg",
                "two-textPath-with-middle-on-first.svg"));
    }

    @Disabled("baseline-shift is not supported; passing fixtures only exercise no-op values.")
    @TestFactory
    Collection<DynamicTest> text_baseline_shift() {
        return checkDirectory("text/baseline-shift");
    }

    @Disabled("Color fonts are not supported.")
    @TestFactory
    Collection<DynamicTest> text_color_font() {
        return checkDirectory("text/color-font");
    }

    @Disabled("The direction property is not supported.")
    @TestFactory
    Collection<DynamicTest> text_direction() {
        return checkDirectory("text/direction");
    }

    @TestFactory
    Collection<DynamicTest> text_dominant_baseline() {
        return checkDirectory("text/dominant-baseline", Set.of(
                "alignment-baseline-and-baseline-shift-on-tspans.svg",
                "central.svg",
                "complex.svg",
                "different-alignment-baseline-on-tspan.svg",
                "equal-alignment-baseline-on-tspan.svg",
                "hanging.svg",
                "ideographic.svg",
                "inherit.svg",
                "mathematical.svg",
                "nested.svg",
                "sequential.svg",
                "text-after-edge.svg",
                "text-before-edge.svg",
                "inherited-through-nested-tspan.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_font() {
        return checkDirectory("text/font", Set.of(
                "simple-case.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_font_family() {
        return checkDirectory("text/font-family", Set.of(
                "fallback-1.svg",
                "noto-sans-malayalam-1.svg",
                "fallback-does-not-depend-on-earlier-text.svg",
                "fallback-for-a-combining-sequence.svg",
                "fallback-for-the-second-missing-character.svg",
                "fallback-keeps-supported-characters.svg",
                "fallback-skips-last-resort-font.svg"));
    }

    @Disabled("font-kerning is not supported; the passing fixture expects its declaration to be ignored.")
    @TestFactory
    Collection<DynamicTest> text_font_kerning() {
        return checkDirectory("text/font-kerning");
    }

    @TestFactory
    Collection<DynamicTest> text_font_size() {
        return checkDirectory("text/font-size");
    }

    @TestFactory
    Collection<DynamicTest> text_font_size_adjust() {
        return checkDirectory("text/font-size-adjust", Set.of(
                "simple-case.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_font_stretch() {
        return checkDirectory("text/font-stretch", Set.of(
                "extra-condensed.svg",
                "inherit.svg",
                "narrower.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_font_style() {
        return checkDirectory("text/font-style", Set.of(
                "inherit.svg",
                "italic.svg",
                "oblique.svg"));
    }

    @Disabled("The font-variant property is not supported.")
    @TestFactory
    Collection<DynamicTest> text_font_variant() {
        return checkDirectory("text/font-variant");
    }

    @Disabled("Variable-font axes and font-variation-settings are not supported.")
    @TestFactory
    Collection<DynamicTest> text_font_variation_settings() {
        return checkDirectory("text/font-variation-settings");
    }

    @TestFactory
    Collection<DynamicTest> text_font_weight() {
        return checkDirectory("text/font-weight", Set.of(
                "850.svg",
                "bolder-on-variable-font.svg",
                "lighter-on-variable-font.svg"));
    }

    @Disabled("The glyph-orientation-horizontal property is not supported.")
    @TestFactory
    Collection<DynamicTest> text_glyph_orientation_horizontal() {
        return checkDirectory("text/glyph-orientation-horizontal");
    }

    @Disabled("The glyph-orientation-vertical property is not supported.")
    @TestFactory
    Collection<DynamicTest> text_glyph_orientation_vertical() {
        return checkDirectory("text/glyph-orientation-vertical");
    }

    @Disabled("The kerning property is not supported.")
    @TestFactory
    Collection<DynamicTest> text_kerning() {
        return checkDirectory("text/kerning");
    }

    @TestFactory
    Collection<DynamicTest> text_length_adjust() {
        return checkDirectory("text/lengthAdjust", Set.of(
                "text-on-path.svg",
                "vertical.svg",
                "with-underline.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_letter_spacing() {
        return checkDirectory("text/letter-spacing", Set.of(
                "5percent.svg",
                "filter-bbox.svg",
                "mixed-scripts.svg",
                "non-ASCII-character.svg",
                "on-Arabic.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_text() {
        return checkDirectory("text/text", Set.of(
                "bidi-reordering.svg",
                "complex-graphemes.svg",
                "complex-graphemes-and-coordinates-list.svg",
                "compound-emojis-and-coordinates-list.svg",
                "compound-emojis.svg",
                "dx-and-dy-with-less-values-than-characters.svg",
                "dx-and-dy-with-more-values-than-characters.svg",
                "dx-and-dy-with-multiple-values.svg",
                "em-and-ex-coordinates.svg",
                "emojis.svg",
                "fill-rule=evenodd.svg",
                "filter-bbox.svg",
                "ligatures-handling-in-mixed-fonts-1.svg",
                "ligatures-handling-in-mixed-fonts-2.svg",
                "glyph-splitting.svg",
                "nested.svg",
                "percent-value-on-dx-and-dy.svg",
                "percent-value-on-x-and-y.svg",
                "real-text-height.svg",
                "rotate-on-Arabic.svg",
                "rotate-with-less-values-than-characters.svg",
                "rotate-with-more-values-than-characters.svg",
                "rotate-with-multiple-values-and-complex-text.svg",
                "rotate-with-multiple-values-underline-and-pattern.svg",
                "rotate-with-multiple-values.svg",
                "rotate.svg",
                "x-and-y-with-multiple-values-and-arabic-text.svg",
                "x-and-y-with-multiple-values-and-tspan.svg",
                "xml-lang=ja.svg",
                "xml-space.svg",
                "zalgo.svg",
                "mixed-scripts-in-one-run.svg",
                "trailing-whitespace-in-an-embedding.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_text_anchor() {
        return checkDirectory("text/text-anchor", Set.of(
                "coordinates-list.svg",
                "end-with-letter-spacing.svg",
                "inheritance-2.svg",
                "inheritance-3.svg",
                "on-the-first-tspan.svg",
                "on-tspan-with-arabic.svg",
                "on-tspan.svg",
                "arabic-with-dx.svg",
                "negative-dx.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_text_decoration() {
        // Unsupported: text-decoration.
        return checkDirectory("text/text-decoration", Set.of(
                "all-types-inline-comma-separated.svg",
                "all-types-inline-no-spaces.svg",
                "all-types-inline.svg",
                "all-types-nested.svg",
                "indirect-with-multiple-colors.svg",
                "indirect.svg",
                "line-through.svg",
                "outside-the-text-element.svg",
                "overline.svg",
                "style-resolving-1.svg",
                "style-resolving-2.svg",
                "style-resolving-3.svg",
                "style-resolving-4.svg",
                "tspan-decoration.svg",
                "underline-with-dy-list-1.svg",
                "underline-with-dy-list-2.svg",
                "underline-with-rotate-list-3.svg",
                "underline-with-rotate-list-4.svg",
                "underline-with-y-list.svg",
                "underline.svg",
                "underline-with-dy-on-arabic.svg",
                "with-paint-order-on-tspan.svg",
                "with-paint-order.svg"));
    }

    @Disabled("text-rendering is not supported; passing fixtures do not require an observable change.")
    @TestFactory
    Collection<DynamicTest> text_text_rendering() {
        return checkDirectory("text/text-rendering");
    }

    @TestFactory
    Collection<DynamicTest> text_textLength() {
        return checkDirectory("text/textLength", Set.of(
                "arabic-with-lengthAdjust.svg",
                "arabic.svg",
                "on-a-single-tspan.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_textPath() {
        return checkDirectory("text/textPath", Set.of(
                "closed-path.svg",
                "dy-with-tiny-coordinates.svg",
                "invalid-link.svg",
                "invalid-textPath-in-the-middle.svg",
                "link-to-rect.svg",
                "m-A-path.svg",
                "m-L-Z-path.svg",
                "method=stretch.svg",
                "mixed-children-1.svg",
                "mixed-children-2.svg",
                "nested.svg",
                "no-link.svg",
                "path-with-ClosePath.svg",
                "path-with-subpaths.svg",
                "side=right.svg",
                "simple-case.svg",
                "spacing=auto.svg",
                "startOffset=10percent.svg",
                "startOffset=30.svg",
                "startOffset=5mm.svg",
                "tspan-with-absolute-position.svg",
                "tspan-with-relative-position.svg",
                "two-paths.svg",
                "very-long-text.svg",
                "with-baseline-shift.svg",
                "with-coordinates-on-text.svg",
                "with-coordinates-on-textPath.svg",
                "with-filter.svg",
                "with-invalid-path-and-xlink-href.svg",
                "with-letter-spacing.svg",
                "with-path-and-xlink-href.svg",
                "with-path.svg",
                "with-rotate.svg",
                "with-transform-on-a-referenced-path.svg",
                "with-transform-outside-a-referenced-path.svg",
                "with-underline.svg",
                "writing-mode=tb.svg",
                "arabic-with-dy.svg",
                "startOffset-with-pathLength-on-transformed-path.svg",
                "startOffset-with-pathLength.svg",
                "startOffset-with-zero-pathLength.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_tref() {
        return checkDirectory("text/tref", Set.of(
                "link-to-a-complex-text.svg",
                "link-to-a-non-SVG-element.svg",
                "link-to-a-non-text-element.svg",
                "link-to-an-external-file-element.svg",
                "link-to-text.svg",
                "nested.svg",
                "position-attributes.svg",
                "style-attributes.svg",
                "with-a-title-child.svg",
                "with-text.svg",
                "xml-space.svg"));
    }

    @TestFactory
    Collection<DynamicTest> text_tspan() {
        return checkDirectory("text/tspan", Set.of(
                "bidi-reordering.svg",
                "mixed-font-size.svg",
                "mixed-xml-space-1.svg",
                "mixed-xml-space-2.svg",
                "mixed-xml-space-3.svg",
                "multiple-coordinates.svg",
                "nested-rotate.svg",
                "nested.svg",
                "outside-the-text.svg",
                "rotate-and-display-none.svg",
                "rotate-on-child.svg",
                "text-shaping-across-multiple-tspan-1.svg",
                "text-shaping-across-multiple-tspan-2.svg",
                "tspan-bbox-1.svg",
                "tspan-bbox-2.svg",
                "with-opacity.svg",
                "xml-space-1.svg",
                "xml-space-2.svg",
                "arabic-with-dy.svg"));
    }

    @Disabled("The unicode-bidi property is not supported.")
    @TestFactory
    Collection<DynamicTest> text_unicode_bidi() {
        return checkDirectory("text/unicode-bidi");
    }

    @TestFactory
    Collection<DynamicTest> text_word_spacing() {
        return checkDirectory("text/word-spacing", Set.of(
                "-5.svg",
                "10.svg",
                "2mm.svg",
                "5percent.svg"));
    }

    @Disabled("Vertical writing modes are not supported; passing fixtures are no-op cases.")
    @TestFactory
    Collection<DynamicTest> text_writing_mode() {
        return checkDirectory("text/writing-mode");
    }

    record ReSVGRefTest(@NotNull Path testFile, boolean excluded) implements Executable {
        ReSVGRefTest(@NotNull Path testFile) {
            this(testFile, false);
        }

        @Override
        public void execute() throws Throwable {
            var pngRef = testFile.resolveSibling(testFile.getFileName().toString().replace(".svg", ".png"));
            var undefinedBehaviorDetector = new UndefinedBehaviorDetector();
            var compareInfo = new ImageComparison.CompareInfo(
                    expected(new UrlImageSource(pngRef.toUri().toURL()),
                            RenderType.DiskImage),
                    actual(new UrlImageSource(testFile.toUri().toURL()),
                            renderTypeWithPreProcessor(undefinedBehaviorDetector)));
            String resultName = "resvg/" + Path.of(RESVG_TEST_SUITE_PATH).relativize(testFile).toString()
                    .replace('\\', '/');
            // Remove images from older runs that used only the fixture filename.
            ImageComparison.deleteStaleResultImages(compareInfo.name(), RUN_START_MILLIS);
            if (excluded) {
                ImageComparison.deleteStaleResultImages(resultName, RUN_START_MILLIS);
                throw new TestAbortedException("Excluded resvg reference test: " + testFile.getFileName());
            }
            var expectedImage = compareInfo.expected().render(null);
            var actualImage = assertDoesNotThrow(() -> compareInfo.actual().render(expectedImage));

            if (undefinedBehaviorDetector.isUndefinedBehavior()) {
                ImageComparison.deleteStaleResultImages(resultName, RUN_START_MILLIS);
                throw new TestAbortedException("Undefined behavior resvg reference test: " + testFile.getFileName());
            }
            var result = ImageComparison.compareImageRasterization(
                    expectedImage, actualImage, compareInfo, resultName);
            assertEquals(SUCCESS, result);
        }
    }
}

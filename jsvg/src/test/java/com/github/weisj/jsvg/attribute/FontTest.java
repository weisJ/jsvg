/*
 * MIT License
 *
 * Copyright (c) 2022-2026 Jannis Weis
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
package com.github.weisj.jsvg.attribute;

import java.awt.Font;
import java.awt.font.TextAttribute;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.github.weisj.jsvg.attributes.font.AWTSVGFont;
import com.github.weisj.jsvg.attributes.font.FontParser;
import com.github.weisj.jsvg.attributes.font.FontResolver;
import com.github.weisj.jsvg.attributes.font.MeasurableFontSpec;
import com.github.weisj.jsvg.attributes.font.SVGFont;
import com.github.weisj.jsvg.nodes.text.Glyph;
import com.github.weisj.jsvg.parser.css.data.ComponentValue;
import com.github.weisj.jsvg.parser.css.impl.FullCssParser;
import com.github.weisj.jsvg.parser.impl.ParserTestUtil;
import com.github.weisj.jsvg.renderer.FontLoader;
import com.github.weisj.jsvg.renderer.MeasureContext;
import com.github.weisj.jsvg.renderer.animation.AnimationState;
import com.github.weisj.jsvg.view.FloatSize;

class FontTest {

    private static final MeasureContext MEASURE_CONTEXT =
            MeasureContext.createInitial(
                    new FloatSize(100, 100), 12, 6,
                    AnimationState.NO_ANIMATION);

    @BeforeEach
    void clearFontCache() {
        FontResolver.clearFontCache();
    }

    @Test
    void cachedFontShouldBeUsed() {
        Supplier<MeasurableFontSpec> fontSpec = () -> createFontSpec(
                entry("font-family", "sans-serif"),
                entry("font-size", "11"));
        SVGFont font1 = FontResolver.resolve(fontSpec.get(), MEASURE_CONTEXT, SVGFont.defaultFontFamily(), null);
        SVGFont font2 = FontResolver.resolve(fontSpec.get(), MEASURE_CONTEXT, SVGFont.defaultFontFamily(), null);
        Assertions.assertSame(awtFont(font1), awtFont(font2));
    }

    @Test
    void concurrentResolveDoesNotFail() {
        MeasurableFontSpec fontSpec = createFontSpec(
                entry("font-family", "sans-serif"),
                entry("font-size", "11"));
        // Every distinct viewport size is a new cache key,
        // so concurrent calls all insert into the cache.
        IntStream.range(0, 2000).parallel().forEach(i -> {
            MeasureContext context = MeasureContext.createInitial(
                    new FloatSize(100 + i, 100), 12, 6,
                    AnimationState.NO_ANIMATION);
            FontResolver.resolve(fontSpec, context, SVGFont.defaultFontFamily(), null);
        });
    }

    @Test
    void checkFontParsing() {
        String fontName = FontResolver.supportedFonts().getFirst();
        MeasurableFontSpec fontSpec = createFontSpec(
                // Quoted: system names like macOS ".AppleSystemUIFont" aren't valid <custom-ident>s.
                entry("font-family", '"' + fontName + '"'),
                entry("font-size", "3em"));
        SVGFont font = FontResolver.resolveWithoutCache(
                fontSpec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), null);
        Assertions.assertEquals(fontName, font.family());
        Assertions.assertEquals(3 * MEASURE_CONTEXT.em(), font.size());
    }

    String queriedFontFamily;

    @Test
    void customFontIsUsed() {
        FontLoader fontLoader = getFontLoader();

        // "NoSuchFamily" is not a registered AWT family, so the custom hook must be used.
        MeasurableFontSpec fontSpec = createFontSpec(
                entry("font-family", "NoSuchFamily"),
                entry("font-size", "12"));
        SVGFont font = FontResolver.resolveWithoutCache(
                fontSpec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), fontLoader);

        Assertions.assertEquals("nosuchfamily", queriedFontFamily); // CSS-canonicalized
        Assertions.assertEquals(12f, font.size());
    }

    @Test
    void customFontReceivesWeightAndStyle() {
        float[] queriedWeight = new float[1];
        boolean[] queriedItalic = new boolean[1];
        Font stub = new Font(Font.DIALOG, Font.PLAIN, 1);
        FontLoader loader = (family, attributes) -> {
            queriedWeight[0] = ((Number) attributes.get(FontLoader.Attribute.CSS_WEIGHT)).floatValue();
            queriedItalic[0] = TextAttribute.POSTURE_OBLIQUE.equals(attributes.get(TextAttribute.POSTURE))
                    || attributes.containsKey(TextAttribute.TRANSFORM);
            return stub;
        };

        FontResolver.resolveWithoutCache(createFontSpec(
                entry("font-family", "NoSuchFamily")), MEASURE_CONTEXT, SVGFont.defaultFontFamily(), loader);
        Assertions.assertEquals(400f, queriedWeight[0]);
        Assertions.assertFalse(queriedItalic[0]);

        FontResolver.resolveWithoutCache(createFontSpec(
                entry("font-family", "NoSuchFamily"),
                entry("font-weight", "bold"),
                entry("font-style", "italic")), MEASURE_CONTEXT, SVGFont.defaultFontFamily(), loader);
        Assertions.assertEquals(700f, queriedWeight[0]);
        Assertions.assertTrue(queriedItalic[0]);

        FontResolver.resolveWithoutCache(createFontSpec(
                entry("font-family", "NoSuchFamily"),
                entry("font-weight", "600"),
                entry("font-style", "oblique")), MEASURE_CONTEXT, SVGFont.defaultFontFamily(), loader);
        Assertions.assertEquals(600f, queriedWeight[0]);
        Assertions.assertTrue(queriedItalic[0]);
    }

    @Test
    void unquotedFamilyNameKeepsIntegers() {
        FontLoader loader = getFontLoader();

        // Not a valid <custom-ident>+ sequence, but emitted by SVG generators (e.g. ECharts)
        FontResolver.resolveWithoutCache(createFontSpec(
                entry("font-family", "Frutiger LT Com 47 Light Cn"),
                entry("font-size", "12")), MEASURE_CONTEXT, SVGFont.defaultFontFamily(), loader);
        Assertions.assertEquals("frutiger lt com 47 light cn", queriedFontFamily);

        FontResolver.resolveWithoutCache(createFontSpec(
                entry("font-family", "Univers 45Light"),
                entry("font-size", "12")), MEASURE_CONTEXT, SVGFont.defaultFontFamily(), loader);
        Assertions.assertEquals("univers 45light", queriedFontFamily);
    }

    @Test
    void defaultIgnorableCodepointsTakeNoSpace() {
        AWTSVGFont font = new AWTSVGFont(new Font(Font.SANS_SERIF, Font.PLAIN, 100));
        String[] ignorable = {
                "­", "͏", "؜", "឴", "᠋", "᠏", "​", "‍", "‏",
                "‪", "‮", "⁠", "⁯", "︀", "️", "﻿", "￸",
                "𝅳", "󠀀", "󠀁", "󠿿", "​​"};
        for (String codepoint : ignorable) {
            Glyph glyph = font.codepointGlyph(codepoint);
            String label = "U+" + Integer.toHexString(codepoint.codePointAt(0));
            Assertions.assertEquals(0, glyph.advance(), label);
            Assertions.assertFalse(glyph.isRendered(), label);
            Assertions.assertEquals(0, font.kerningAdjustment("A", codepoint), label);
            Assertions.assertEquals(0, font.kerningAdjustment(codepoint, "V"), label);
        }
    }

    @Test
    void visibleCodepointsKeepTheirAdvance() {
        AWTSVGFont font = new AWTSVGFont(new Font(Font.SANS_SERIF, Font.PLAIN, 100));
        Assertions.assertTrue(font.codepointGlyph("A").isRendered());
        String[] visible = {"A", " ", "¬", "®", "‐", "A️", "ㅤ"};
        for (String codepoint : visible) {
            String label = "U+" + Integer.toHexString(codepoint.codePointAt(0));
            Assertions.assertTrue(font.codepointGlyph(codepoint).advance() > 0, label);
        }
    }

    @Test
    void checkFontShorthandExpansion() {
        //@formatter:off

        // font-size font-family
        assertFontShorthand("1.2em \"Fira Sans\", sans-serif",
            mapOf(
                "font-style", "normal",
                "font-variant", "normal",
                "font-weight", "normal",
                "font-stretch", "normal",
                "font-size", "1.2em",
                "line-height", "normal",
                "font-family", "\"Fira Sans\", sans-serif"));

        // font-size/line-height font-family
        assertFontShorthand("1.2em/2 \"Fira Sans\", sans-serif",
            mapOf(
                "font-style", "normal",
                "font-variant", "normal",
                "font-weight", "normal",
                "font-stretch", "normal",
                "font-size", "1.2em",
                "line-height", "2",
                "font-family", "\"Fira Sans\", sans-serif"));

        // font-style font-weight font-size font-family
        assertFontShorthand("italic bold 1.2em \"Fira Sans\", sans-serif",
            mapOf(
                "font-style", "italic",
                "font-variant", "normal",
                "font-weight", "bold",
                "font-stretch", "normal",
                "font-size", "1.2em",
                "line-height", "normal",
                "font-family", "\"Fira Sans\", sans-serif"));

        // font-stretch font-variant font-size font-family
        assertFontShorthand("ultra-condensed small-caps 1.2em \"Fira Sans\", sans-serif",
            mapOf(
                "font-style", "normal",
                "font-variant", "small-caps",
                "font-weight", "normal",
                "font-stretch", "ultra-condensed",
                "font-size", "1.2em",
                "line-height", "normal",
                "font-family", "\"Fira Sans\", sans-serif"));

        // each "normal" takes one of the four style/variant/weight/stretch slots
        assertFontShorthand("normal normal 12px sans-serif",
            mapOf(
                "font-style", "normal",
                "font-variant", "normal",
                "font-weight", "normal",
                "font-stretch", "normal",
                "font-size", "12px",
                "line-height", "normal",
                "font-family", "sans-serif"));
        assertFontShorthand("normal italic normal bold 12px sans-serif",
            mapOf(
                "font-style", "italic",
                "font-variant", "normal",
                "font-weight", "bold",
                "font-stretch", "normal",
                "font-size", "12px",
                "line-height", "normal",
                "font-family", "sans-serif"));
        assertFontShorthand("normal normal normal normal 12px sans-serif",
            mapOf(
                "font-style", "normal",
                "font-variant", "normal",
                "font-weight", "normal",
                "font-stretch", "normal",
                "font-size", "12px",
                "line-height", "normal",
                "font-family", "sans-serif"));
        assertFontShorthand("italic normal 12px sans-serif",
            mapOf(
                "font-style", "italic",
                "font-variant", "normal",
                "font-weight", "normal",
                "font-stretch", "normal",
                "font-size", "12px",
                "line-height", "normal",
                "font-family", "sans-serif"));

        // more than four or repeated prefix keywords are invalid
        assertFontShorthand("normal normal normal normal normal 12px sans-serif", mapOf());
        assertFontShorthand("italic small-caps bold condensed normal 12px sans-serif", mapOf());
        assertFontShorthand("bold bold 12px sans-serif", mapOf());

        // system font
        assertFontShorthand("caption", mapOf("font", "caption"));

        //@formatter:on
    }

    private static void assertFontShorthand(@NotNull String input,
            @NotNull Map<String, List<ComponentValue>> expected) {
        List<ComponentValue> parsedInput = new FullCssParser().parseCssAttribute(input);
        Assertions.assertEquals(expected, FontParser.expandFontShorthand(parsedInput));
    }

    private static @NotNull Map<String, List<ComponentValue>> mapOf(@NotNull String... keysAndValues) {
        FullCssParser parser = new FullCssParser();
        Map<String, List<ComponentValue>> map = new HashMap<>();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            map.put(keysAndValues[i], parser.parseCssAttribute(keysAndValues[i + 1]));
        }
        return map;
    }

    @Test
    void customFontOverridesGenericFamily() {
        SVGFont font = FontResolver.resolveWithoutCache(createFontSpec(
                entry("font-family", "serif"),
                entry("font-size", "12")), MEASURE_CONTEXT, SVGFont.defaultFontFamily(), getFontLoader());

        Assertions.assertEquals(Font.SERIF, queriedFontFamily);
        Assertions.assertEquals(12f, font.size());
    }

    @Test
    void customFontMissUsesRequestedPlatformFamily() {
        MeasurableFontSpec spec = createFontSpec(entry("font-family", "monospace"));
        FontLoader fontLoader = (family, attributes) -> null;
        SVGFont cached = FontResolver.resolve(spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), fontLoader);
        SVGFont uncached = FontResolver.resolveWithoutCache(
                spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), fontLoader);

        Assertions.assertEquals(Font.MONOSPACED, cached.family());
        Assertions.assertEquals(uncached.family(), cached.family());
        Assertions.assertSame(awtFont(cached), awtFont(FontResolver.resolve(
                spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), fontLoader)));
    }

    @SuppressWarnings("unchecked")
    @Test
    void customFontCachesAreScopedToLoader() {
        MeasurableFontSpec spec = createFontSpec(entry("font-family", "serif"));
        SVGFont platform = FontResolver.resolve(spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), null);
        FontLoader first = (family, attributes) -> new Font(Font.DIALOG, Font.PLAIN, 1)
                .deriveFont((Map<TextAttribute, Object>) (Object) attributes);
        FontLoader second = (family, attributes) -> new Font(Font.MONOSPACED, Font.PLAIN, 1)
                .deriveFont((Map<TextAttribute, Object>) (Object) attributes);
        SVGFont firstFont = FontResolver.resolve(spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), first);
        SVGFont secondFont = FontResolver.resolve(spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), second);

        Assertions.assertEquals(Font.SERIF, platform.family());
        Assertions.assertEquals(Font.DIALOG, firstFont.family());
        Assertions.assertEquals(Font.MONOSPACED, secondFont.family());
        Assertions.assertSame(awtFont(firstFont), awtFont(FontResolver.resolve(
                spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), first)));
        Assertions.assertSame(awtFont(secondFont), awtFont(FontResolver.resolve(
                spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), second)));
        Assertions.assertSame(awtFont(platform),
                awtFont(FontResolver.resolve(spec, MEASURE_CONTEXT, SVGFont.defaultFontFamily(), null)));
    }

    private static @NotNull Font awtFont(@NotNull SVGFont font) {
        return ((AWTSVGFont) font).font();
    }

    private @NotNull FontLoader getFontLoader() {
        Font stub = new Font(Font.DIALOG, Font.PLAIN, 1);
        return new FontLoader() {
            @Override
            public @NotNull Font customFont(@NotNull String family,
                    @NotNull Map<@NotNull Object, Object> attributes) {
                queriedFontFamily = family;
                // noinspection unchecked
                return stub.deriveFont((Map<TextAttribute, Object>) (Object) attributes);
            }
        };
    }

    private static @NotNull MeasurableFontSpec createFontSpec(@NotNull AttributeEntry... attributes) {
        Map<String, String> attrs = new HashMap<>();
        for (AttributeEntry attribute : attributes) {
            attrs.put(attribute.key, attribute.value);
        }
        return MeasurableFontSpec.createDefault(SVGFont.defaultFontSize()).derive(FontParser.parseFontSpec(
                ParserTestUtil.createDummyAttributeNode(attrs)));
    }

    private static AttributeEntry entry(@NotNull String key, @NotNull String value) {
        return new AttributeEntry(key, value);
    }

    private record AttributeEntry(String key, String value) {
    }
}

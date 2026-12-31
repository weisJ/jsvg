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
package com.github.weisj.jsvg.parser.css.impl;

import java.util.Locale;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import com.github.weisj.jsvg.parser.css.data.Token;

/** Character classes shared by CSS tokenization and declaration scanning. */
public final class CssSyntax {
    private CssSyntax() {}

    /** Includes the raw CR and FF characters normalized to LF during input preprocessing. */
    public static boolean isNewline(int c) {
        return c == '\n' || c == '\r' || c == '\f';
    }

    public static boolean isQuote(int c) {
        return c == '"' || c == '\'';
    }

    public static boolean isWhitespace(int c) {
        return c == ' ' || c == '\t' || isNewline(c);
    }

    public static boolean isDigit(int c) {
        return c >= '0' && c <= '9';
    }

    public static boolean isHexDigit(int c) {
        return isDigit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    /** Returns -1 if not a valid hex digit */
    public static int hexDigitToInt(int c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        } else if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        } else if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    public static boolean isLetter(int c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }

    public static boolean isIdentStart(int c) {
        return isLetter(c) || isNonAsciiCodePoint(c) || c == '_';
    }

    public static boolean isNonAsciiCodePoint(int c) {
        return c >= 0x80;
    }

    public static boolean isIdentCodePoint(int c) {
        return isIdentStart(c) || isDigit(c) || c == '-';
    }

    public static boolean isNonPrintable(int c) {
        return (c >= 0 && c <= 0x08) || c == 0x0B || (c >= 0x0E && c <= 0x1F) || c == 0x7F;
    }

    /** §4.3.8 Check if two code points are a valid escape. */
    public static boolean isValidEscapeStart(int first, int second) {
        return first == '\\' && second != '\n';
    }

    /** §4.3.9 Check if three code points would start an ident sequence. */
    public static boolean wouldStartIdentSequence(int first, int second, int third) {
        if (first == '-') {
            return isIdentStart(second) || second == '-' || isValidEscapeStart(second, third);
        }
        if (isIdentStart(first)) return true;
        if (first == '\\') return isValidEscapeStart(first, second);
        return false;
    }

    /** Property names are ASCII case-insensitive (CSS 2 §4.1.3), except custom properties (css-variables-1 §2). */
    public static @NotNull String normalizePropertyName(@NotNull String name) {
        return name.startsWith("--") ? name : name.toLowerCase(Locale.ENGLISH);
    }

    public static boolean isDeclarationTerminator(int c) {
        return c == ';';
    }

    public static @Nullable Token.Static punctuation(int c) {
        if (isDeclarationTerminator(c)) return Token.Static.SEMICOLON;
        switch (c) {
            case '(':
                return Token.Static.LEFT_PAREN;
            case ')':
                return Token.Static.RIGHT_PAREN;
            case ',':
                return Token.Static.COMMA;
            case ':':
                return Token.Static.COLON;
            case '[':
                return Token.Static.LEFT_BRACKET;
            case ']':
                return Token.Static.RIGHT_BRACKET;
            case '{':
                return Token.Static.LEFT_BRACE;
            case '}':
                return Token.Static.RIGHT_BRACE;
            default:
                return null;
        }
    }
}

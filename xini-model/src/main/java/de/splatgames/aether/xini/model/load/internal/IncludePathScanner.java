/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.model.load.internal;

import de.splatgames.aether.xini.model.load.IncludePathCheck;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Applies platform-independent shape rules and lexical normalization to include paths.
 *
 * <p>The length check precedes every scan, bounding all subsequent work to 1,024 UTF-16 units. Rules are evaluated in
 * their public declaration order before normalization so a segment removed by {@code ..} cannot hide an unsafe name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class IncludePathScanner {

    /**
     * Case-folded device stems recognized by Windows file systems.
     */
    @NotNull
    private static final Set<String> DEVICE_NAMES = Set.of(
            "CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "COM\u00B9", "COM\u00B2", "COM\u00B3",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9",
            "LPT\u00B9", "LPT\u00B2", "LPT\u00B3");

    /**
     * Prevents construction of the scanner container.
     *
     * @throws AssertionError always
     */
    private IncludePathScanner() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks one decoded path literal and computes its normal form when accepted.
     *
     * @param written the exact decoded path text
     * @return an accepted normal form or the first rejection
     * @throws NullPointerException if {@code written} is {@code null}
     */
    @NotNull
    public static IncludePathCheck scan(@NotNull final String written) {
        Objects.requireNonNull(written, "written");
        final int length = written.length();
        if (length == 0) {
            return rejected(written, IncludePathCheck.Rule.EMPTY, "empty include path");
        }
        if (length > IncludePathCheck.MAX_LENGTH) {
            return rejected(written, IncludePathCheck.Rule.TOO_LONG, "include path too long");
        }
        for (int index = 0; index < length; index++) {
            final char unit = written.charAt(index);
            if (unit <= '\u001F' || (unit >= '\u007F' && unit <= '\u009F')) {
                return rejected(written, IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "control character in include path");
            }
        }
        if (written.codePoints().anyMatch(IncludePathScanner::isInvisible)) {
            return rejected(written, IncludePathCheck.Rule.CONTROL_CHARACTER,
                    "invisible formatting character in include path");
        }
        if (length >= 2 && isSeparator(written.charAt(0)) && isSeparator(written.charAt(1))) {
            return rejected(written, IncludePathCheck.Rule.NETWORK_PATH, "network (UNC) paths are not supported");
        }

        final IncludePathCheck.Form form;
        final int start;
        final char drive;
        if (length >= 3 && isAsciiLetter(written.charAt(0)) && written.charAt(1) == ':'
                && isSeparator(written.charAt(2))) {
            form = IncludePathCheck.Form.DRIVE;
            start = 3;
            drive = lowerAscii(written.charAt(0));
        } else if (isSeparator(written.charAt(0))) {
            form = IncludePathCheck.Form.ROOTED;
            start = 1;
            drive = 0;
        } else {
            form = IncludePathCheck.Form.RELATIVE;
            start = 0;
            drive = 0;
        }

        for (int index = 0; index < length; index++) {
            if (written.charAt(index) == ':' && !(form == IncludePathCheck.Form.DRIVE && index == 1)) {
                return rejected(written, IncludePathCheck.Rule.COLON,
                        "\":\" is allowed only in a drive prefix such as 'C:\\'; "
                                + "include paths are file paths, not URLs");
            }
        }

        final List<String> segments = segments(written, start);
        for (final String segment : segments) {
            if (segment.isEmpty()) {
                return rejected(written, IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment");
            }
        }
        if (form == IncludePathCheck.Form.RELATIVE && written.charAt(0) == '~') {
            return rejected(written, IncludePathCheck.Rule.TILDE, "\"~\" is not expanded");
        }
        if (written.indexOf("${") >= 0) {
            return rejected(written, IncludePathCheck.Rule.SUBSTITUTION,
                    "include paths are literal; nothing is substituted");
        }
        for (int index = 0; index < length; index++) {
            if (isGlob(written.charAt(index))) {
                return rejected(written, IncludePathCheck.Rule.GLOB, "glob includes are reserved");
            }
        }
        for (final String segment : segments) {
            if (!".".equals(segment) && !"..".equals(segment)) {
                final char last = segment.charAt(segment.length() - 1);
                if (last == '.' || last == ' ') {
                    return rejected(written, IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                            "segment ends in \".\" or a blank");
                }
            }
        }
        for (final String segment : segments) {
            final String stem = deviceStem(segment);
            if (DEVICE_NAMES.contains(upperUnits(stem))) {
                return rejected(written, IncludePathCheck.Rule.DEVICE_NAME,
                        "\"" + stem + "\" is a reserved device name on Windows");
            }
        }
        if (form != IncludePathCheck.Form.RELATIVE && climbsAboveRoot(segments)) {
            return rejected(written, IncludePathCheck.Rule.ABOVE_ROOT, "path climbs above the root");
        }

        final List<String> normalized = normalize(segments, form);
        final String joined = String.join("/", normalized);
        final String request = switch (form) {
            case RELATIVE -> normalized.isEmpty() ? "."
                    : normalized.getFirst().startsWith("~") ? "./" + joined : joined;
            case ROOTED -> normalized.isEmpty() ? "/." : "/" + joined;
            case DRIVE -> normalized.isEmpty() ? drive + ":/." : drive + ":/" + joined;
        };
        return new IncludePathCheck.Accepted(written, request, form, written.indexOf('\\') >= 0);
    }

    /**
     * Reports a character that is not seen in a path or changes the order in which the path is shown.
     *
     * <p>This is a list, not a Unicode category: the category of format characters also holds visible marks, such as
     * the Arabic number signs, and characters that ordinary words and emoji need. The list is: the bidirectional
     * controls U+061C, U+200E, U+200F, U+202A to U+202E and U+2066 to U+2069; and the blank or invisible characters
     * U+00AD, U+034F, U+115F, U+1160, U+180B to U+180D, U+200B, U+2028, U+2029, U+2060, U+3164 and U+FEFF. The joiners
     * U+200C and U+200D are not in it, so two paths that differ only in a joiner still look alike.
     *
     * @param codePoint the character
     * @return {@code true} for a character of the list
     * @since 0.2.0
     */
    private static boolean isInvisible(final int codePoint) {
        return switch (codePoint) {
            case 0x00AD, 0x034F, 0x061C, 0x115F, 0x1160, 0x180B, 0x180C, 0x180D, 0x200B, 0x200E, 0x200F, 0x2028, 0x2029,
                 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2060, 0x2066, 0x2067, 0x2068, 0x2069, 0x3164, 0xFEFF -> true;
            default -> false;
        };
    }

    /**
     * Creates one rejected result without repeating its construction at each rule.
     *
     * @param written the exact input
     * @param rule the winning rule
     * @param reason the stable reason
     * @return a rejected check
     */
    @NotNull
    private static IncludePathCheck.Rejected rejected(@NotNull final String written,
                                                      @NotNull final IncludePathCheck.Rule rule,
                                                      @NotNull final String reason) {
        return new IncludePathCheck.Rejected(written, rule, reason);
    }

    /**
     * Splits a suffix at either separator while retaining empty segments.
     *
     * @param written the complete input
     * @param start first unit of the suffix
     * @return mutable-order segment values
     */
    @NotNull
    private static List<String> segments(@NotNull final String written, final int start) {
        final List<String> result = new ArrayList<>();
        int segmentStart = start;
        for (int index = start; index < written.length(); index++) {
            if (isSeparator(written.charAt(index))) {
                result.add(written.substring(segmentStart, index));
                segmentStart = index + 1;
            }
        }
        result.add(written.substring(segmentStart));
        return result;
    }

    /**
     * Lexically removes dot segments using an iterative stack.
     *
     * @param segments written segments
     * @param form root form controlling leading parent retention
     * @return normalized stack in path order
     */
    @NotNull
    private static List<String> normalize(@NotNull final List<String> segments,
                                          @NotNull final IncludePathCheck.Form form) {
        final List<String> stack = new ArrayList<>();
        for (final String segment : segments) {
            if (".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (!stack.isEmpty() && !"..".equals(stack.getLast())) {
                    stack.removeLast();
                } else if (form == IncludePathCheck.Form.RELATIVE) {
                    stack.add(segment);
                }
            } else {
                stack.add(segment);
            }
        }
        return stack;
    }

    /**
     * Reports whether parent traversal underflows a rooted path.
     *
     * @param segments written segments
     * @return {@code true} on the first parent without a cancellable segment
     */
    private static boolean climbsAboveRoot(@NotNull final List<String> segments) {
        int depth = 0;
        for (final String segment : segments) {
            if (".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (depth == 0) {
                    return true;
                }
                depth--;
            } else {
                depth++;
            }
        }
        return false;
    }

    /**
     * Extracts and trims the device-comparison stem before the first dot.
     *
     * @param segment one non-empty segment
     * @return the stem in its written case
     */
    @NotNull
    private static String deviceStem(@NotNull final String segment) {
        final int dot = segment.indexOf('.');
        final String raw = dot < 0 ? segment : segment.substring(0, dot);
        int end = raw.length();
        while (end > 0 && raw.charAt(end - 1) == ' ') {
            end--;
        }
        return raw.substring(0, end);
    }

    /**
     * Applies the locale-independent per-unit fold used for device names.
     *
     * @param value the written stem
     * @return its per-unit upper-case form
     */
    @NotNull
    private static String upperUnits(@NotNull final String value) {
        final StringBuilder builder = new StringBuilder(value.length());
        for (int index = 0; index < value.length(); index++) {
            builder.append(Character.toUpperCase(value.charAt(index)));
        }
        return builder.toString();
    }

    /**
     * Reports whether one unit separates path segments.
     *
     * @param unit the unit to classify
     * @return {@code true} for slash or backslash
     */
    private static boolean isSeparator(final char unit) {
        return unit == '/' || unit == '\\';
    }

    /**
     * Reports whether one unit may begin a drive prefix.
     *
     * @param unit the unit to classify
     * @return {@code true} for an ASCII letter
     */
    private static boolean isAsciiLetter(final char unit) {
        return (unit >= 'A' && unit <= 'Z') || (unit >= 'a' && unit <= 'z');
    }

    /**
     * Lower-cases one already validated ASCII drive letter.
     *
     * @param unit the ASCII letter
     * @return its lower-case form
     */
    private static char lowerAscii(final char unit) {
        return unit >= 'A' && unit <= 'Z' ? (char) (unit | 0x20) : unit;
    }

    /**
     * Reports whether one unit is reserved glob syntax.
     *
     * @param unit the unit to classify
     * @return {@code true} for a glob metacharacter
     */
    private static boolean isGlob(final char unit) {
        return unit == '*' || unit == '?' || unit == '[' || unit == ']' || unit == '{' || unit == '}';
    }
}

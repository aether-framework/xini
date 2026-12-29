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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies include-path rules and normal forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncludePathScannerTest {

    /**
     * A file name holding an emoji flag tag sequence.
     */
    @NotNull
    private static final String TAG_FLAG = "\ud83c\udff4\udb40\udc67\udb40\udc62\udb40\udc7f.xini";

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("acceptedPaths")
    @DisplayName("accepted paths normalize platform-independently")
    void acceptsAndNormalizes(@NotNull final String written, @NotNull final String request,
                              @NotNull final IncludePathCheck.Form form, final boolean backslash) {
        assertThat(IncludePathScanner.scan(written)).isEqualTo(
                new IncludePathCheck.Accepted(written, request, form, backslash));
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @MethodSource("rejectedPaths")
    @DisplayName("the first matching rule supplies its literal reason")
    void rejectsWithRuleAndReason(@NotNull final String written, @NotNull final IncludePathCheck.Rule rule,
                                  @NotNull final String reason) {
        assertThat(IncludePathScanner.scan(written)).isEqualTo(new IncludePathCheck.Rejected(written, rule, reason));
    }

    @Test
    @DisplayName("the length limit accepts 1024 units and rejects 1025 before scanning")
    void lengthLimitAtAndOneOver() {
        assertAll(
                () -> assertThat(IncludePathScanner.scan("x".repeat(1_024)))
                        .isInstanceOf(IncludePathCheck.Accepted.class),
                () -> assertThat(IncludePathScanner.scan("x".repeat(1_024) + "\u0000"))
                        .isEqualTo(new IncludePathCheck.Rejected("x".repeat(1_024) + "\u0000",
                                IncludePathCheck.Rule.TOO_LONG, "include path too long")));
    }

    @Test
    @DisplayName("every accepted normal form is a fixed point")
    void normalFormsAreFixedPoints() {
        acceptedPaths().forEach(arguments -> {
            final Object[] values = arguments.get();
            final IncludePathCheck.Accepted accepted = (IncludePathCheck.Accepted) IncludePathScanner.scan(
                    (String) values[0]);
            assertThat(IncludePathScanner.scan(accepted.request())).isEqualTo(
                    new IncludePathCheck.Accepted(accepted.request(), accepted.request(), accepted.form(), false));
        });
    }

    @Test
    @DisplayName("rule order preserves the earliest rejection")
    void ruleOrder() {
        assertAll(
                () -> assertThat(IncludePathScanner.scan("/".repeat(2_000))).isEqualTo(
                        new IncludePathCheck.Rejected("/".repeat(2_000), IncludePathCheck.Rule.TOO_LONG,
                                "include path too long")),
                () -> assertThat(IncludePathScanner.scan("${a}/")).isEqualTo(
                        new IncludePathCheck.Rejected("${a}/", IncludePathCheck.Rule.EMPTY_SEGMENT,
                                "empty path segment")),
                () -> assertThat(IncludePathScanner.scan("~/*")).isEqualTo(
                        new IncludePathCheck.Rejected("~/*", IncludePathCheck.Rule.TILDE, "\"~\" is not expanded")),
                () -> assertThat(IncludePathScanner.scan("a:*")).isEqualTo(new IncludePathCheck.Rejected("a:*",
                        IncludePathCheck.Rule.COLON, "\":\" is allowed only in a drive prefix such as 'C:\\'; "
                                + "include paths are file paths, not URLs")));
    }

    @Test
    @DisplayName("device names and near misses are classified independently")
    void deviceNamesAndNearMisses() {
        final String deviceReason = "\"%s\" is a reserved device name on Windows";
        assertAll(
                () -> assertThat(IncludePathScanner.scan("COM1")).isEqualTo(new IncludePathCheck.Rejected("COM1",
                        IncludePathCheck.Rule.DEVICE_NAME, deviceReason.formatted("COM1"))),
                () -> assertThat(IncludePathScanner.scan("COM9")).isEqualTo(new IncludePathCheck.Rejected("COM9",
                        IncludePathCheck.Rule.DEVICE_NAME, deviceReason.formatted("COM9"))),
                () -> assertThat(IncludePathScanner.scan("LPT1")).isEqualTo(new IncludePathCheck.Rejected("LPT1",
                        IncludePathCheck.Rule.DEVICE_NAME, deviceReason.formatted("LPT1"))),
                () -> assertThat(IncludePathScanner.scan("LPT9")).isEqualTo(new IncludePathCheck.Rejected("LPT9",
                        IncludePathCheck.Rule.DEVICE_NAME, deviceReason.formatted("LPT9"))),
                () -> assertThat(IncludePathScanner.scan("CONIN$")).isEqualTo(new IncludePathCheck.Rejected("CONIN$",
                        IncludePathCheck.Rule.DEVICE_NAME, deviceReason.formatted("CONIN$"))),
                () -> assertThat(IncludePathScanner.scan("conout$")).isEqualTo(new IncludePathCheck.Rejected("conout$",
                        IncludePathCheck.Rule.DEVICE_NAME, deviceReason.formatted("conout$"))),
                () -> assertThat(IncludePathScanner.scan("c:/nul")).isEqualTo(new IncludePathCheck.Rejected("c:/nul",
                        IncludePathCheck.Rule.DEVICE_NAME, deviceReason.formatted("nul"))),
                () -> assertThat(IncludePathScanner.scan("a/prn/b.xini")).isEqualTo(
                        new IncludePathCheck.Rejected("a/prn/b.xini", IncludePathCheck.Rule.DEVICE_NAME,
                                deviceReason.formatted("prn"))),
                () -> assertThat(IncludePathScanner.scan("COM10")).isInstanceOf(IncludePathCheck.Accepted.class),
                () -> assertThat(IncludePathScanner.scan("null")).isInstanceOf(IncludePathCheck.Accepted.class),
                () -> assertThat(IncludePathScanner.scan("xnul")).isInstanceOf(IncludePathCheck.Accepted.class),
                () -> assertThat(IncludePathScanner.scan("con1")).isInstanceOf(IncludePathCheck.Accepted.class),
                () -> assertThat(IncludePathScanner.scan("COM")).isInstanceOf(IncludePathCheck.Accepted.class),
                () -> assertThat(IncludePathScanner.scan("CONIN")).isInstanceOf(IncludePathCheck.Accepted.class),
                () -> assertThat(IncludePathScanner.scan("LPT0")).isInstanceOf(IncludePathCheck.Accepted.class));
    }

    @Test
    @DisplayName("a null path is API misuse")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> IncludePathScanner.scan(null)).withMessage("written");
    }

    /**
     * Supplies accepted spellings from every normalization form and text edge.
     *
     * @return literal accepted rows
     */
    @NotNull
    private static Stream<Arguments> acceptedPaths() {
        return Stream.of(
                Arguments.of("conf/db.xini", "conf/db.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("conf\\db.xini", "conf/db.xini", IncludePathCheck.Form.RELATIVE, true),
                Arguments.of("..\\shared\\net.xini", "../shared/net.xini", IncludePathCheck.Form.RELATIVE, true),
                Arguments.of(".\\sub\\..\\base.xini", "base.xini", IncludePathCheck.Form.RELATIVE, true),
                Arguments.of("a/./b/../c.xini", "a/c.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a/../../x.xini", "../x.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a/..", ".", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a/../..", "..", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of(".", ".", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("./.", ".", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("..", "..", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("../../x.xini", "../../x.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("C:\\conf\\base.xini", "c:/conf/base.xini", IncludePathCheck.Form.DRIVE, true),
                Arguments.of("Z:\\x", "z:/x", IncludePathCheck.Form.DRIVE, true),
                Arguments.of("C:/a\\b", "c:/a/b", IncludePathCheck.Form.DRIVE, true),
                Arguments.of("c:/conf/base.xini", "c:/conf/base.xini", IncludePathCheck.Form.DRIVE, false),
                Arguments.of("C:\\.", "c:/.", IncludePathCheck.Form.DRIVE, true),
                Arguments.of("c:/a/..", "c:/.", IncludePathCheck.Form.DRIVE, false),
                Arguments.of("\\conf\\base.xini", "/conf/base.xini", IncludePathCheck.Form.ROOTED, true),
                Arguments.of("/etc/app/base.xini", "/etc/app/base.xini", IncludePathCheck.Form.ROOTED, false),
                Arguments.of("/~x", "/~x", IncludePathCheck.Form.ROOTED, false),
                Arguments.of("/a/..", "/.", IncludePathCheck.Form.ROOTED, false),
                Arguments.of("/a/../b.xini", "/b.xini", IncludePathCheck.Form.ROOTED, false),
                Arguments.of("/.", "/.", IncludePathCheck.Form.ROOTED, false),
                Arguments.of("./~x.xini", "./~x.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a/../~/x", "./~/x", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("cafe\u0301.xini", "cafe\u0301.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a\uD800b.xini", "a\uD800b.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a<b>|\"c.xini", "a<b>|\"c.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("conf/ db.xini", "conf/ db.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("conf/~x.xini", "conf/~x.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a b.xini", "a b.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a~b.xini", "a~b.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a\u00a0b.xini", "a\u00a0b.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a\u200c\u200db.xini", "a\u200c\u200db.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a\u180eb.xini", "a\u180eb.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a\u0600b.xini", "a\u0600b.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a\ud80d\udc30b.xini", "a\ud80d\udc30b.xini", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of(TAG_FLAG, TAG_FLAG, IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a!#%&'()+,;=@^_-b.xini", "a!#%&'()+,;=@^_-b.xini",
                        IncludePathCheck.Form.RELATIVE, false),
                Arguments.of(".hidden", ".hidden", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("..x", "..x", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("COM0", "COM0", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("LPT10", "LPT10", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("a.nul", "a.nul", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("nul_", "nul_", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("nul-x.txt", "nul-x.txt", IncludePathCheck.Form.RELATIVE, false),
                Arguments.of("com\u2074", "com\u2074", IncludePathCheck.Form.RELATIVE, false));
    }

    /**
     * Supplies literal rejection rows including rule-order collisions.
     *
     * @return literal rejected rows
     */
    @NotNull
    private static Stream<Arguments> rejectedPaths() {
        final String colon = "\":\" is allowed only in a drive prefix such as 'C:\\'; "
                + "include paths are file paths, not URLs";
        return Stream.of(
                Arguments.of("", IncludePathCheck.Rule.EMPTY, "empty include path"),
                Arguments.of("a\tb", IncludePathCheck.Rule.CONTROL_CHARACTER, "control character in include path"),
                Arguments.of("a\u0000b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "control character in include path"),
                Arguments.of("a\u001fb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "control character in include path"),
                Arguments.of("a\u007fb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "control character in include path"),
                Arguments.of("a\u0085b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "control character in include path"),
                Arguments.of("a\u202Ab", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u202Eb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u2066b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u2069b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u200Eb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u200Fb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u061Cb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u200Bb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u2060b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\uFEFFb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u00ADb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u034Fb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u3164b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u115Fb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u1160b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u180Bb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u180Db", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u2028b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u2029b", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "invisible formatting character in include path"),
                Arguments.of("a\u009fb", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "control character in include path"),
                Arguments.of("\u0001://x", IncludePathCheck.Rule.CONTROL_CHARACTER,
                        "control character in include path"),
                Arguments.of("a\nb", IncludePathCheck.Rule.CONTROL_CHARACTER, "control character in include path"),
                Arguments.of("//host/x", IncludePathCheck.Rule.NETWORK_PATH, "network (UNC) paths are not supported"),
                Arguments.of("//", IncludePathCheck.Rule.NETWORK_PATH, "network (UNC) paths are not supported"),
                Arguments.of("\\\\?\\C:\\x.xini", IncludePathCheck.Rule.NETWORK_PATH,
                        "network (UNC) paths are not supported"),
                Arguments.of("\\\\.\\NUL", IncludePathCheck.Rule.NETWORK_PATH,
                        "network (UNC) paths are not supported"),
                Arguments.of("/\\x", IncludePathCheck.Rule.NETWORK_PATH, "network (UNC) paths are not supported"),
                Arguments.of("\\/x", IncludePathCheck.Rule.NETWORK_PATH, "network (UNC) paths are not supported"),
                Arguments.of("http://h/x", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("file:///c:/x", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("C:x", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("C:", IncludePathCheck.Rule.COLON, colon),
                Arguments.of(":", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("ab:/x", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("é:/x", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("/a:b", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("./c:/x", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("a.xini:s", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("jar:file:/x!/y", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("1:/x", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("C:\\a:b", IncludePathCheck.Rule.COLON, colon),
                Arguments.of("a//b", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("conf/", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("a/\\b", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("C:\\", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("/", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("C:\\\\x", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("c://host/x", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("a/b\\", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("~/x", IncludePathCheck.Rule.TILDE, "\"~\" is not expanded"),
                Arguments.of("~", IncludePathCheck.Rule.TILDE, "\"~\" is not expanded"),
                Arguments.of("~x.xini", IncludePathCheck.Rule.TILDE, "\"~\" is not expanded"),
                Arguments.of("~user/x", IncludePathCheck.Rule.TILDE, "\"~\" is not expanded"),
                Arguments.of("a/${x}", IncludePathCheck.Rule.SUBSTITUTION,
                        "include paths are literal; nothing is substituted"),
                Arguments.of("${", IncludePathCheck.Rule.SUBSTITUTION,
                        "include paths are literal; nothing is substituted"),
                Arguments.of("a/*.xini", IncludePathCheck.Rule.GLOB, "glob includes are reserved"),
                Arguments.of("a?.xini", IncludePathCheck.Rule.GLOB, "glob includes are reserved"),
                Arguments.of("[a].xini", IncludePathCheck.Rule.GLOB, "glob includes are reserved"),
                Arguments.of("a].xini", IncludePathCheck.Rule.GLOB, "glob includes are reserved"),
                Arguments.of("{a,b}.xini", IncludePathCheck.Rule.GLOB, "glob includes are reserved"),
                Arguments.of("a}.xini", IncludePathCheck.Rule.GLOB, "glob includes are reserved"),
                Arguments.of("$}{", IncludePathCheck.Rule.GLOB, "glob includes are reserved"),
                Arguments.of("a./b.xini", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of("a /b.xini", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of("x.xini ", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of("...", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of(".../x", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of(". ", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of("a/.. /b", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of("x.xini.", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of(".. ", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of("NUL", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"NUL\" is a reserved device name on Windows"),
                Arguments.of("con.txt", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"con\" is a reserved device name on Windows"),
                Arguments.of("com9.xini", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"com9\" is a reserved device name on Windows"),
                Arguments.of("lpt9", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"lpt9\" is a reserved device name on Windows"),
                Arguments.of("nul.tar.gz", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"nul\" is a reserved device name on Windows"),
                Arguments.of("conf/Aux.xini", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"Aux\" is a reserved device name on Windows"),
                Arguments.of("nul .txt", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"nul\" is a reserved device name on Windows"),
                Arguments.of("COM\u00B9", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"COM\u00B9\" is a reserved device name on Windows"),
                Arguments.of("lpt\u00B3.x", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"lpt\u00B3\" is a reserved device name on Windows"),
                Arguments.of("con\u0131n$", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"con\u0131n$\" is a reserved device name on Windows"),
                Arguments.of("/../x", IncludePathCheck.Rule.ABOVE_ROOT, "path climbs above the root"),
                Arguments.of("/a/../../x", IncludePathCheck.Rule.ABOVE_ROOT, "path climbs above the root"),
                Arguments.of("/..", IncludePathCheck.Rule.ABOVE_ROOT, "path climbs above the root"),
                Arguments.of("C:\\..\\x.xini", IncludePathCheck.Rule.ABOVE_ROOT, "path climbs above the root"),
                Arguments.of("c:/..", IncludePathCheck.Rule.ABOVE_ROOT, "path climbs above the root"),
                Arguments.of("nul/../a.xini", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"nul\" is a reserved device name on Windows"),
                Arguments.of("a./../b", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of("*//x", IncludePathCheck.Rule.EMPTY_SEGMENT, "empty path segment"),
                Arguments.of("${*}", IncludePathCheck.Rule.SUBSTITUTION,
                        "include paths are literal; nothing is substituted"),
                Arguments.of("nul.", IncludePathCheck.Rule.TRAILING_DOT_OR_BLANK,
                        "segment ends in \".\" or a blank"),
                Arguments.of("/nul/../..", IncludePathCheck.Rule.DEVICE_NAME,
                        "\"nul\" is a reserved device name on Windows"));
    }
}

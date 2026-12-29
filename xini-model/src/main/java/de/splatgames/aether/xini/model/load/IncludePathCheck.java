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

package de.splatgames.aether.xini.model.load;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes whether a literal include path is safe to pass to a resolver.
 *
 * <h2>Rules</h2>
 * A path is rejected with {@code XINI1401} when it is empty, exceeds {@link #MAX_LENGTH}, contains controls, names a
 * network path or URL-like spelling, has empty segments, requests expansion or substitution, contains glob syntax,
 * ends a segment with a dot or blank, uses a Windows device name, or climbs above an absolute root. The first matching
 * {@link Rule} in declaration order is reported.
 *
 * <h2>Normal form</h2>
 * Both slash characters separate segments. Accepted paths use {@code /}, lower-case an ASCII drive letter, and retain
 * all other characters exactly. Normalization removes ordinary dot segments and cancellable parent segments, but
 * retains the dot needed when segments cancel completely ({@code .}, {@code /.}, or {@code c:/.}) and a leading
 * {@code ./} before a relative tilde segment. Relative, rooted and drive forms remain distinct. The normal form is
 * suitable for the one resource-snapshot lookup of an include.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=checkIncludePath :
 * final IncludePathCheck check = XiniResolvers.checkIncludePath("conf\\db.xini");
 * return switch (check) {
 *     case IncludePathCheck.Accepted accepted -> accepted.request() + " portable=" + accepted.isPortable();
 *     case IncludePathCheck.Rejected rejected -> rejected.reason();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Implementations are immutable and thread-safe. Scanner-produced {@link Accepted} values contain at most
 * {@link #MAX_LENGTH} UTF-16 units; a {@link Rejected} value retains its complete supplied spelling.
 * Validation examines no more than that fixed bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniResolvers#checkIncludePath(String)
 */
@ApiStatus.Experimental
public sealed interface IncludePathCheck permits IncludePathCheck.Accepted, IncludePathCheck.Rejected {

    /**
     * Largest accepted written path length in UTF-16 code units.
     */
    int MAX_LENGTH = 1_024;

    /**
     * Returns the path exactly as supplied after string-literal decoding.
     *
     * @return the untrimmed and unfolded written text
     */
    @NotNull
    String written();

    /**
     * Classifies where an accepted path obtains its root.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    enum Form {

        /**
         * A path interpreted relative to the including resource.
         */
        RELATIVE,

        /**
         * A path rooted on the current file-system drive where drives exist.
         */
        ROOTED,

        /**
         * A path carrying an ASCII drive-letter prefix.
         */
        DRIVE
    }

    /**
     * Identifies the first include-path rule that rejected a spelling.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    enum Rule {

        /**
         * The path has no UTF-16 units, for example {@code ""}.
         */
        EMPTY,

        /**
         * The path exceeds {@link IncludePathCheck#MAX_LENGTH} UTF-16 units.
         */
        TOO_LONG,

        /**
         * The path contains a C0 or C1 control character, for example a tab, or one of these: the bidirectional
         * controls U+061C, U+200E, U+200F, U+202A to U+202E and U+2066 to U+2069, or the blank or invisible
         * characters U+00AD, U+034F, U+115F, U+1160, U+180B to U+180D, U+200B, U+2028, U+2029, U+2060, U+3164 and
         * U+FEFF. The joiners U+200C and U+200D are accepted, so two paths that differ only in a joiner look alike.
         */
        CONTROL_CHARACTER,

        /**
         * Two leading separators form a network path, for example {@code //host/file.xini}.
         */
        NETWORK_PATH,

        /**
         * A colon occurs outside an absolute drive prefix, for example {@code https://host/file.xini}.
         */
        COLON,

        /**
         * Consecutive or trailing separators produce an empty segment, for example {@code a//b.xini}.
         */
        EMPTY_SEGMENT,

        /**
         * A relative path starts with a tilde, for example {@code ~/app.xini}.
         */
        TILDE,

        /**
         * The literal contains substitution syntax, for example {@code ${ENV}.xini}.
         */
        SUBSTITUTION,

        /**
         * The literal contains reserved glob syntax, for example {@code conf/*.xini}.
         */
        GLOB,

        /**
         * A segment ends in a dot or U+0020, for example {@code app.xini.}.
         */
        TRAILING_DOT_OR_BLANK,

        /**
         * A segment has a Windows device stem, for example {@code NUL.txt}.
         */
        DEVICE_NAME,

        /**
         * Parent segments climb above a rooted or drive path, for example {@code /../app.xini}.
         */
        ABOVE_ROOT
    }

    /**
     * Holds the resolver request and portability facts of an accepted path.
     *
     * @param written the exact supplied path text
     * @param request the non-empty slash-separated normal form passed to a resolver; it contains no backslash, a colon
     *                appears only at index 1 of a {@link Form#DRIVE} form, and {@code ..} appears only in a leading
     *                {@link Form#RELATIVE} run
     * @param form the root form of the path
     * @param backslash whether the supplied text contained U+005C
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Accepted(@NotNull String written, @NotNull String request, @NotNull Form form, boolean backslash)
            implements IncludePathCheck {

        /**
         * Rejects null record components.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Accepted {
            Objects.requireNonNull(written, "written");
            Objects.requireNonNull(request, "request");
            Objects.requireNonNull(form, "form");
        }

        /**
         * Reports whether the request names a rooted or drive location.
         *
         * @return {@code true} unless the form is {@link Form#RELATIVE}
         */
        @Contract(pure = true)
        public boolean isAbsolute() {
            return this.form != Form.RELATIVE;
        }

        /**
         * Reports whether the spelling is relative and uses only slash separators.
         *
         * @return {@code true} for a relative spelling without U+005C
         */
        @Contract(pure = true)
        public boolean isPortable() {
            return this.form == Form.RELATIVE && !this.backslash;
        }

        /**
         * Compares every record component using value equality.
         *
         * @param other the object to compare
         * @return {@code true} when every component is equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Accepted accepted
                    && this.backslash == accepted.backslash
                    && this.written.equals(accepted.written)
                    && this.request.equals(accepted.request)
                    && this.form == accepted.form);
        }

        /**
         * Returns a deterministic hash independent of enum object identity.
         *
         * @return a hash of all record components
         */
        @Override
        @SuppressWarnings("EnumOrdinal")
        public int hashCode() {
            return 31 * (31 * (31 * this.written.hashCode() + this.request.hashCode()) + this.form.ordinal())
                    + Boolean.hashCode(this.backslash);
        }
    }

    /**
     * Holds the winning rule and stable reason of a rejected path.
     *
     * @param written the exact supplied path text
     * @param rule the first rule that rejected the path
     * @param reason the text used in the {@code XINI1401} diagnostic
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Rejected(@NotNull String written, @NotNull Rule rule, @NotNull String reason) implements IncludePathCheck {

        /**
         * Rejects null record components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Rejected {
            Objects.requireNonNull(written, "written");
            Objects.requireNonNull(rule, "rule");
            Objects.requireNonNull(reason, "reason");
        }

        /**
         * Compares every record component using value equality.
         *
         * @param other the object to compare
         * @return {@code true} when every component is equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Rejected rejected
                    && this.written.equals(rejected.written)
                    && this.rule == rejected.rule
                    && this.reason.equals(rejected.reason));
        }

        /**
         * Returns a deterministic hash independent of enum object identity.
         *
         * @return a hash of all record components
         */
        @Override
        @SuppressWarnings("EnumOrdinal")
        public int hashCode() {
            return 31 * (31 * this.written.hashCode() + this.rule.ordinal()) + this.reason.hashCode();
        }
    }
}

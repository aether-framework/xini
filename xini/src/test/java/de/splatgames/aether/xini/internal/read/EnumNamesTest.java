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

package de.splatgames.aether.xini.internal.read;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests locale-free exact and lenient enum matching.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnumNamesTest {

    /**
     * Representative names, including two folded aliases and a constant body.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("UnicodeInCode")
    private enum Names {
        /**
         * Uppercase alias.
         */
        FAST,
        /**
         * Lowercase alias.
         */
        fast,
        /**
         * Underscore name.
         */
        READ_ONLY,
        /**
         * Non-ASCII uppercase.
         */
        É,
        /**
         * Constant with a body.
         */
        BODY {
            /* Returns a stable constant-specific representation. */
            @NotNull
            @Override
            @SuppressWarnings("RequireJavadocPresent")
            public String toString() {
                return "body";
            }
        }
    }

    /**
     * Nine constants for bounded listing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Nine {
        /**
         * One.
         */
        A,
        /**
         * Two.
         */
        B,
        /**
         * Three.
         */
        C,
        /**
         * Four.
         */
        D,
        /**
         * Five.
         */
        E,
        /**
         * Six.
         */
        F,
        /**
         * Seven.
         */
        G,
        /**
         * Eight.
         */
        H,
        /**
         * Nine.
         */
        I
    }

    @Test
    void exactAndLenientRulesAreDeterministic() {
        assertAll(
                () -> assertThat(EnumNames.exact(Names.class, "FAST")).isEqualTo(Names.FAST),
                () -> assertThat(EnumNames.exact(Names.class, "Fast")).isNull(),
                () -> assertThat(EnumNames.lenient(Names.class, "fast").constant()).isEqualTo(Names.fast),
                () -> assertThat(EnumNames.lenient(Names.class, " fast ").constant()).isNull(),
                () -> assertThat(EnumNames.lenient(Names.class, " fast ").ambiguous())
                        .containsExactly("FAST", "fast"),
                () -> assertThat(EnumNames.lenient(Names.class, " read-only\t").constant())
                        .isEqualTo(Names.READ_ONLY),
                () -> assertThat(EnumNames.lenient(Names.class, "Fast").constant()).isNull(),
                () -> assertThat(EnumNames.lenient(Names.class, "Fast").ambiguous())
                        .containsExactly("FAST", "fast"),
                () -> assertThat(EnumNames.lenient(Names.class, "é").constant()).isNull(),
                () -> assertThat(EnumNames.exact(Names.class, "BODY")).isEqualTo(Names.BODY));
    }

    @Test
    void listingStopsAfterEightConstants() {
        assertThat(EnumNames.listing(Nine.class))
                .isEqualTo("`A`, `B`, `C`, `D`, `E`, `F`, `G`, `H` and 1 more");
    }
}

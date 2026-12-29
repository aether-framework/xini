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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;

/**
 * What an export writes for one key: a value, the mask, or the text of a script.
 *
 * <p>The three cases are fixed. A {@link Value} never holds a script and never holds a secret carrier: under
 * {@link XiniExport.Secrets#REVEAL} it holds the revealed payload, and its {@code toString} prints the kind of the
 * value only. A {@link Redacted} stands for a masked value: JSON writes the mask {@code ***}, flattened XINI the
 * placeholder {@code <redacted>}, which the loader refuses. A {@link Source} holds the text inside the braces
 * of a computed key {@code ${ ... }}. No {@code toString} of any case prints a value.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportEntry
 */
@ApiStatus.Experimental
public sealed interface ExportContent permits ExportContent.Value, ExportContent.Redacted, ExportContent.Source {

    /**
     * A data value to write.
     *
     * @param value the value; never a script and never a secret carrier
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Value(@NotNull XiniValue value) implements ExportContent {

        /**
         * Validates the value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         * @throws IllegalArgumentException if {@code value} is a script or a secret carrier
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            Objects.requireNonNull(value, "value");
            if (value instanceof XiniValue.Script || value instanceof XiniValue.Secret) {
                throw new IllegalArgumentException("an exported value is neither a script nor a secret carrier");
            }
        }

        /**
         * Describes the content by the kind of its value.
         *
         * @return {@code Value[kind]}, never the value
         */
        @NotNull
        @Override
        public String toString() {
            return "Value[" + this.value.kind().name().toLowerCase(Locale.ROOT) + ']';
        }
    }

    /**
     * The mask of a redacted secret key.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Redacted() implements ExportContent {

        /**
         * Describes the content.
         *
         * @return {@code Redacted}
         */
        @NotNull
        @Override
        public String toString() {
            return "Redacted";
        }
    }

    /**
     * The text of the script of a computed key.
     *
     * @param body the script text between the braces of {@code ${ }}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Source(@NotNull String body) implements ExportContent {

        /**
         * Validates the body.
         *
         * @throws NullPointerException if {@code body} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Source {
            Objects.requireNonNull(body, "body");
        }

        /**
         * Describes the content by the length of its text.
         *
         * @return {@code Source[length=n]}, never the text
         */
        @NotNull
        @Override
        public String toString() {
            return "Source[length=" + this.body.length() + ']';
        }
    }
}

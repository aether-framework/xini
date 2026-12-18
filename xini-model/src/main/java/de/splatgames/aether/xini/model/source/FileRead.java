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

package de.splatgames.aether.xini.model.source;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadProblem;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.Charset;
import java.util.Objects;

/**
 * Represents the outcome of reading one file through a load's resource snapshot.
 *
 * <p>The permitted set is closed forever. A successful read carries an exact or derived image. A failed read retains
 * the framework loading problem unchanged and can additionally identify the charset used by a XINI resolver. Missing,
 * denied, oversized and malformed input are values rather than exceptions.
 *
 * <h2>Thread safety</h2>
 * Both variants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniFileImage
 */
@ApiStatus.Experimental
public sealed interface FileRead permits FileRead.Loaded, FileRead.Failed {

    /**
     * Returns the canonical identity that was read.
     *
     * @return the immutable resource identity
     */
    @NotNull
    ResourceId resource();

    /**
     * Carries a successfully created file image.
     *
     * @param image the exact or derived image
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Loaded(@NotNull XiniFileImage image) implements FileRead {

        /**
         * Rejects a null image.
         *
         * @throws NullPointerException if {@code image} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Loaded {
            Objects.requireNonNull(image, "image");
        }

        /**
         * Returns the canonical identity retained by the image.
         *
         * @return the image's resource identity
         */
        @NotNull
        @Override
        public ResourceId resource() {
            return this.image.resource();
        }
    }

    /**
     * Carries a source-loading failure and the effective charset when known.
     *
     * <p>The problem's byte offset counts from the first byte, including a stripped byte-order mark. A charset is
     * present for failures produced by XINI's own resolver members and absent for failures produced by host resolvers.
     *
     * @param resource the identity that could not be loaded
     * @param problem the unchanged loading problem
     * @param charset the effective or configured charset, or {@code null} for a host failure
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Failed(@NotNull ResourceId resource, @NotNull LoadProblem problem, @Nullable Charset charset)
            implements FileRead {

        /**
         * Rejects a null identity or problem while allowing an unknown charset.
         *
         * @throws NullPointerException if {@code resource} or {@code problem} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(resource, "resource");
            Objects.requireNonNull(problem, "problem");
        }

        /**
         * Compares every record component structurally.
         *
         * @param other the value to compare
         * @return {@code true} for the same resource, problem and optional charset
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other
                    || (other instanceof final Failed that
                    && this.resource.equals(that.resource)
                    && this.problem.equals(that.problem)
                    && Objects.equals(this.charset, that.charset));
        }

        /**
         * Hashes stable failure fields without the identity hash of the problem-kind enum.
         *
         * @return a deterministic hash consistent with record equality
         */
        @Override
        @SuppressWarnings("EnumOrdinal")
        public int hashCode() {
            return 31 * (31 * (31 * this.resource.hashCode() + this.problem.kind().ordinal())
                    + Long.hashCode(this.problem.byteOffset())) + this.problem.detail().hashCode();
        }
    }
}

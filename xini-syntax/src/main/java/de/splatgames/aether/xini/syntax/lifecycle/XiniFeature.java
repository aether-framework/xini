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
package de.splatgames.aether.xini.syntax.lifecycle;

import de.splatgames.aether.xini.syntax.internal.FeatureNames;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one entry of the feature table: a named unit of the lifecycle and its stage in this release.
 *
 * <p>A name is never reused and never deleted. A release line is written as two numbers joined by a dot, such as
 * {@code 0.3}. The record is immutable and thread-safe.
 *
 * @param name the feature name, {@code area "." word} with at most 64 characters, for example {@code units.nautical}
 * @param stage the stage in this release
 * @param since the release line in which the feature reached its stage
 * @param languageVersion for experimental and preview the lowest {@code #xini} version a file must declare to enable
 *                        the feature, for stable and deprecated the version it is part of; {@code null} for Java API
 *                        and command-line features
 * @param removedFrom for {@link XiniFeatureStage#REMOVED} the major language version from which files no longer see
 *                    the feature; files that declare a lower major version see it as deprecated; {@code 0} otherwise
 * @param codes the 8xxx codes the feature raises while it is unfinished, afterwards the permanent codes that replaced
 *              them
 * @param reason for withdrawn, removed and deprecated one sentence that says why; {@code null} otherwise
 * @param successor the feature that replaces a withdrawn, removed or deprecated one; {@code null} when there is none
 * @param history the stage and release line of each earlier step, oldest first
 * @author Erik Pförtner
 * @since 0.2.0
 * @see FeatureTable
 */
@ApiStatus.Experimental
public record XiniFeature(@NotNull String name, @NotNull XiniFeatureStage stage, @NotNull String since,
                          @Nullable String languageVersion, int removedFrom, @NotNull @Unmodifiable List<String> codes,
                          @Nullable String reason, @Nullable String successor,
                          @NotNull @Unmodifiable List<Step> history) {

    /**
     * Validates the spellings and copies the lists.
     *
     * @throws NullPointerException if a non-null component or a list element is {@code null}
     * @throws IllegalArgumentException if {@code name} or {@code successor} is not a feature name, {@code since} is not
     *                                  a release line, {@code languageVersion} is not two numbers joined by a dot,
     *                                  or {@code removedFrom} is negative or set for a stage other than removed
     */
    @SuppressWarnings("RequireJavadocComplete")
    public XiniFeature {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(stage, "stage");
        Objects.requireNonNull(since, "since");
        if (!FeatureNames.isName(name)) {
            throw new IllegalArgumentException("not a feature name: " + name);
        }
        if (!FeatureNames.isReleaseLine(since)) {
            throw new IllegalArgumentException("not a release line: " + since);
        }
        if (languageVersion != null && !FeatureNames.isReleaseLine(languageVersion)) {
            throw new IllegalArgumentException("not a language version: " + languageVersion);
        }
        if (removedFrom < 0 || removedFrom > 0 && stage != XiniFeatureStage.REMOVED) {
            throw new IllegalArgumentException("removedFrom applies to a removed feature only: " + removedFrom);
        }
        if (successor != null && !FeatureNames.isName(successor)) {
            throw new IllegalArgumentException("not a feature name: " + successor);
        }
        codes = List.copyOf(Objects.requireNonNull(codes, "codes"));
        history = List.copyOf(Objects.requireNonNull(history, "history"));
    }

    /**
     * Describes one earlier step of a feature.
     *
     * @param stage the stage the feature had
     * @param since the release line in which it reached that stage
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record Step(@NotNull XiniFeatureStage stage, @NotNull String since) {

        /**
         * Validates the release line.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code since} is not a release line
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Step {
            Objects.requireNonNull(stage, "stage");
            Objects.requireNonNull(since, "since");
            if (!FeatureNames.isReleaseLine(since)) {
                throw new IllegalArgumentException("not a release line: " + since);
            }
        }
    }
}

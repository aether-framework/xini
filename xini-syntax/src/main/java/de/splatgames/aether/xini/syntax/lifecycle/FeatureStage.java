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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks an element of the Java API that belongs to a feature which is experimental, preview or deprecated.
 *
 * <p>An experimental or preview element may change incompatibly or disappear in the next release line, as the stage
 * of its feature promises. The mark is removed when the feature becomes stable or is
 * withdrawn; a stable element carries no mark. A deprecated element keeps working until a new major release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
@Documented
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.CONSTRUCTOR, ElementType.FIELD})
public @interface FeatureStage {

    /**
     * Returns the name of the feature the element belongs to.
     *
     * @return the feature name, for example {@code stdlib.units}
     */
    @NotNull
    String feature();

    /**
     * Returns the stage of the feature in this release.
     *
     * @return the stage; equal to the stage the feature table gives the name
     */
    @NotNull
    Stage stage();

    /**
     * Returns the release line in which the feature reached its stage.
     *
     * @return the release line, for example {@code 0.3}; equal to the feature table's entry
     */
    @NotNull
    String since();

    /**
     * Returns the replacement of a deprecated element.
     *
     * @return the name of the replacing element or feature; empty when
     *         there is none or the stage is not {@link Stage#DEPRECATED}
     */
    @NotNull
    String replacement() default "";

    /**
     * The stages that carry a mark. Stable needs none.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    enum Stage {
        /**
         * The feature is experimental: try it, do not depend on it.
         */
        EXPERIMENTAL,
        /**
         * The feature is preview: complete, expected to become stable, and it may still change in the next release
         * line.
         */
        PREVIEW,
        /**
         * The feature is deprecated and is removed in a new major release.
         */
        DEPRECATED
    }
}

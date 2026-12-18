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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * The run-time value of the script type {@code Section}: a section path and the lookup of the run that made it.
 *
 * <p>A script gets one from {@code self}, {@code super}, {@code root} or a path that names a section, and asks it for
 * its members with the built-in methods {@code keys}, {@code sections}, {@code has} and {@code get}. The value holds no
 * member itself; each method asks the lookup, which records the read. Two values are equal when they name the same
 * path for the same lookup. The string form shows the path only.
 *
 * @param path absolute path of the section
 * @param lookup lookup of the run that made the value
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SectionLookup
 */
@ApiStatus.Experimental
public record SectionRef(@NotNull XiniPath path, @NotNull SectionLookup lookup) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SectionRef {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(lookup, "lookup");
    }

    /**
     * Describes the value by its path.
     *
     * @return the path in a fixed frame
     */
    @NotNull
    @Override
    public String toString() {
        return "SectionRef[" + this.path + ']';
    }
}

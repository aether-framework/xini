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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.xini.script.name.ScriptModuleNames;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Answers which functions and constructors the library module {@code xini.prelude} has for a file.
 *
 * <p>The names have the lowest rank of all: a local, a declaration or an import of the file hides them. Their full
 * path, such as {@code xini.prelude::clamp}, is never hidden. A file sees the members up to the minor version of the
 * language that its header names.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class PreludeNames {
    /**
     * Name of the lint that warns where a name hides a check function.
     */
    public static final String SHADOWED_CHECK = "shadowed-check";
    /**
     * Answer of {@link #minorOf(String)} for a name that the library does not have.
     */
    public static final int ABSENT = -1;
    /**
     * First minor version in which a file may take a name of the library and write its full path.
     */
    public static final int RANKED_SINCE = 1;
    /**
     * Phrase for the library module in the report of an unknown name.
     */
    @NotNull public static final String SCOPE = "module `" + ScriptModuleNames.PRELUDE + "`";
    /**
     * Functions that exist to stop a script.
     */
    @NotNull private static final Set<String> CHECK_FUNCTIONS = Set.of("assert", "fail", "todo", "unreachable");
    /**
     * Constructors, which are no functions of the table of signatures.
     */
    @NotNull private static final List<String> CONSTRUCTORS = List.of("Err", "None", "Ok", "Some");

    /**
     * Prevents construction of the static helper.
     */
    private PreludeNames() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the minor version of the language that has a value of the library.
     *
     * @param name the normalised name
     * @return the minor version that added the function or the constructor, or {@link #ABSENT}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static int minorOf(@NotNull final String name) {
        if (CONSTRUCTORS.contains(Objects.requireNonNull(name, "name"))) {
            return 0;
        }
        final BuiltinSignature function = BuiltinSignatures.standard().function(name, Integer.MAX_VALUE);
        return function == null ? ABSENT : function.minor();
    }

    /**
     * Finds the minor version of the language that a file needs to write the full path of a name.
     *
     * @param name the normalised name, which the library may lack
     * @return the minor version, never below {@link #RANKED_SINCE}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static int pathMinor(@NotNull final String name) {
        return Math.max(RANKED_SINCE, minorOf(name));
    }

    /**
     * Reports whether a file of a minor version sees a value of the library.
     *
     * @param name the normalised name
     * @param minor minor version of the language that the file uses
     * @return whether the function or the constructor exists in that version
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static boolean isVisible(@NotNull final String name, final int minor) {
        final int since = minorOf(name);
        return since != ABSENT && since <= minor;
    }

    /**
     * Reports whether a name is one of the functions that exist to stop a script.
     *
     * @param name the normalised name
     * @return whether it is {@code assert}, {@code fail}, {@code todo} or {@code unreachable}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static boolean isCheckFunction(@NotNull final String name) {
        return CHECK_FUNCTIONS.contains(Objects.requireNonNull(name, "name"));
    }

    /**
     * Writes the full path of a member, which nothing can hide.
     *
     * @param name the name of the member
     * @return the path, such as {@code xini.prelude::clamp}
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static String path(@NotNull final String name) {
        return ScriptModuleNames.PRELUDE + "::" + Objects.requireNonNull(name, "name");
    }

    /**
     * Finds the member whose name is closest to a wrong one.
     *
     * @param name the wrong name
     * @param minor minor version of the language that the file uses
     * @return the closest name, or {@code null} when none is close
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public static String closest(@NotNull final String name, final int minor) {
        Objects.requireNonNull(name, "name");
        final List<String> candidates = Stream.concat(CONSTRUCTORS.stream(),
                BuiltinSignatures.standard().functions(minor).stream().map(BuiltinSignature::name)).toList();
        return EditDistance.bestMatch(name, candidates);
    }
}

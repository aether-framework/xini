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

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.script.name.ReservedModules;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Answers which functions, constructors and types the library module {@code xini.prelude} has for a file.
 *
 * <p>The names have the lowest rank of all: a local, a declaration or an import of the file hides them. Their full
 * path, such as {@code xini.prelude::clamp}, is never hidden. A file sees the members up to the minor version of the
 * language that its header names.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class PreludeNames {
    /**
     * Name of the lint that warns where a name hides a check function.
     */
    public static final String SHADOWED_CHECK = "shadowed-check";
    /**
     * Name of the lint that warns where a {@code match} over an enum that later versions extend has no catch-all.
     */
    public static final String MISSING_CATCH_ALL = "missing-catch-all";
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
    @NotNull public static final String SCOPE = "module `" + ReservedModules.PRELUDE + "`";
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
     * Reports whether later versions of the library add variants to one of its enums.
     *
     * <p>Outside the library a {@code match} over such an enum needs an arm that takes every variant, such as
     * {@code _}, so that it still works when a variant is added. The declaration of the enum carries
     * {@code #[non_exhaustive]}.
     *
     * @param name the name of the enum in the library, such as {@code Value}
     * @return {@code true} for an enum that later versions extend
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public static boolean isNonExhaustive(@NotNull final String name) {
        return BuiltinRows.isNonExhaustive(name);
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
     * Finds the built-in type that a plain name means as a type in a file.
     *
     * <p>From minor version {@value #RANKED_SINCE} on, the order is: the primitive types, which no file can take;
     * then the types that the file declares or imports; then {@code List}, {@code Map}, {@code Result},
     * {@code Section} and {@code Value}. In an older file every built-in type comes first.
     *
     * @param scopes scopes of the load
     * @param file the file that writes the name
     * @param name the normalised name
     * @return the name of the type in the library, which differs from {@code name} under an import with an alias, or
     *         {@code null} when the name means a type of a file or no type
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static String typeOf(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                @NotNull final String name) {
        Objects.requireNonNull(scopes, "scopes");
        Objects.requireNonNull(file, "file");
        final boolean builtIn = CheckType.isBuiltInName(Objects.requireNonNull(name, "name"));
        if (CheckType.isPrimitiveName(name) || builtIn && scopes.minor(file) < RANKED_SINCE) {
            return name;
        }
        if (scopes.resolve(file, name, XiniNamespace.TYPE).resolution() instanceof Resolution.Found<?>) {
            return null;
        }
        return importsType(scopes, file, name) ? scopes.preludeImport(file, name) : builtIn ? name : null;
    }

    /**
     * Reports whether a name of a built-in type means something else in a file.
     *
     * @param scopes scopes of the load
     * @param file the file
     * @param name the name of the built-in type
     * @return whether a text in the file has to write the path of the type
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean isHidden(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                   @NotNull final String name) {
        return !Objects.requireNonNull(name, "name").equals(typeOf(scopes, file, name));
    }

    /**
     * Reports whether an import from the library gives a name to a built-in type.
     *
     * @param scopes scopes of the load
     * @param file the file with the import
     * @param name the normalised local name
     * @return {@code false} without such an import and for the import of a function or a constructor
     */
    private static boolean importsType(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                       @NotNull final String name) {
        final String imported = scopes.preludeImport(file, name);
        return imported != null && CheckType.isBuiltInName(imported);
    }

    /**
     * Finds the built-in type that a plain name before {@code ::} means in a file, where it may also name a module.
     *
     * <p>From minor version {@value #RANKED_SINCE} on, a visible module hides {@code List}, {@code Map},
     * {@code Result}, {@code Section} and {@code Value} like a type of the file does, but neither a primitive type
     * nor a type that the file imports.
     *
     * @param scopes scopes of the load
     * @param file the file that writes the name
     * @param name the normalised name
     * @param module the module of that name, or {@code null} when the name is no module name
     * @return the name of the type in the library, or {@code null} when the name means something else
     * @throws NullPointerException if {@code scopes}, {@code file} or {@code name} is {@code null}
     */
    @Nullable
    public static String typeBeforeModule(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                          @NotNull final String name, @Nullable final ModuleName module) {
        final String type = typeOf(scopes, file, name);
        final boolean hidden = type != null && module != null && scopes.minor(file) >= RANKED_SINCE
                && !CheckType.isPrimitiveName(name) && !importsType(scopes, file, name)
                && scopes.module(file, module) != null;
        return hidden ? null : type;
    }

    /**
     * Finds the namespace in which a member of the library binds its name.
     *
     * @param member the name of the member
     * @return the namespace of types for a built-in type, else the namespace of values
     * @throws NullPointerException if {@code member} is {@code null}
     */
    @NotNull
    public static XiniNamespace namespaceOf(@NotNull final String member) {
        return CheckType.isBuiltInName(Objects.requireNonNull(member, "member")) ? XiniNamespace.TYPE
                : XiniNamespace.VALUE;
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
        return ReservedModules.PRELUDE + "::" + Objects.requireNonNull(name, "name");
    }

    /**
     * Lists the constructors and the functions that a file of a version can use.
     *
     * @param minor minor version of the language that the file uses
     * @return the immutable names, the constructors first
     */
    @NotNull
    public static @Unmodifiable List<String> values(final int minor) {
        return Stream.concat(CONSTRUCTORS.stream(),
                BuiltinSignatures.standard().functions(minor).stream().map(BuiltinSignature::name)).toList();
    }
}

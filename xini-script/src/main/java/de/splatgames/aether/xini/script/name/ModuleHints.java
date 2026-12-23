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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.header.ModuleName;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Finds the module that a name, or a mistyped module name, was meant to come from.
 *
 * <p>Only modules that the file can see are looked at, and only when they export the needed name, so the file finds the
 * name once the offered text is written. The answers are the bare names; the help lines are made from them here, too.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ModuleHints {

    /**
     * Phrase for a name that can only be a module.
     */
    @NotNull public static final String MODULE = "a module";
    /**
     * Phrase for a single name before {@code ::} in a body, which can be a type or a module.
     */
    @NotNull public static final String TYPE_OR_MODULE = "a type or module";
    /**
     * Help for a module name that resembles no visible one.
     */
    @NotNull public static final String ORIGIN = "a module name comes from the `#module` line of an included file";
    /**
     * Longest part of a module name that is too short to resemble another one.
     */
    private static final int MAX_SHORT_PART = 2;
    /**
     * Most modules that one help names.
     */
    private static final int MAX_NAMED = 2;
    /**
     * Largest number of changes that is counted between two module names.
     */
    private static final int MAX_DISTANCE = 256;

    /**
     * Prevents construction of the static helper.
     */
    private ModuleHints() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the modules whose export an import would bring into the file under its own name.
     *
     * <p>Two modules that export the name are both offered, because neither is more likely; more than two are none.
     * Nothing is offered for a name that a rejected import was to bring: the report of that import already names the
     * mistake, and a second import of the name would be an error.
     *
     * @param scopes scopes of the load
     * @param file the file that lacks the name
     * @param need the name and what it has to be
     * @return {@code module::Name} of the one or two modules, sorted; empty when there is none, there are more, or the
     *         file has something else with this name, beside which an import is an error
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<String> importOf(@NotNull final ScriptScopes scopes,
                                                      @NotNull final ResourceId file, @NotNull final Need need) {
        Objects.requireNonNull(need, "need");
        if (scopes.isRejectedImport(file, need.name())) {
            return List.of();
        }
        final Set<String> exporting = new TreeSet<>();
        for (final ModuleName module : scopes.visibleModules(file).keySet()) {
            if (exports(scopes, file, module, need)) {
                exporting.add(module.toString());
            }
        }
        return exporting.isEmpty() || exporting.size() > MAX_NAMED || isTaken(scopes, file, need.name())
                ? List.of() : exporting.stream().map(module -> module + "::" + need.name()).toList();
    }

    /**
     * Finds the modules that a wrong module name was meant to be.
     *
     * <p>A module whose last part is the written name wins; otherwise the closest name does. Two modules that are
     * equally close are both named, more than two are none.
     *
     * @param scopes scopes of the load
     * @param file the file that wrote the name
     * @param written the module name as written
     * @param need the name that the module has to export, and what it has to be
     * @return the one or two module names, sorted; empty when no module comes close or more than two do
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static @Unmodifiable List<String> module(@NotNull final ScriptScopes scopes,
                                                    @NotNull final ResourceId file, @NotNull final String written,
                                                    @NotNull final Need need) {
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(need, "need");
        final Set<String> near = new TreeSet<>();
        for (final ModuleName module : scopes.visibleModules(file).keySet()) {
            final String text = module.toString();
            if ((text.endsWith("." + written) || resembles(written, text)) && exports(scopes, file, module, need)) {
                near.add(text);
            }
        }
        final List<String> ending = near.stream().filter(text -> text.endsWith("." + written)).toList();
        final List<String> meant = ending.isEmpty() ? closest(written, near) : ending;
        return meant.size() > MAX_NAMED ? List.of() : meant;
    }

    /**
     * Writes the help that offers an import.
     *
     * @param paths the paths of the name, {@code module::Name}, one or two
     * @return the help
     * @throws NullPointerException if {@code paths} is {@code null}
     * @throws java.util.NoSuchElementException if {@code paths} is empty
     */
    @NotNull
    public static String importHelp(@NotNull final List<String> paths) {
        final String second = paths.size() > 1 ? " or `use " + paths.getLast() + ";`" : "";
        return "add `use " + paths.getFirst() + ";`" + second + " to a `script { }` block";
    }

    /**
     * Writes the help for a module name that means nothing.
     *
     * @param modules the modules that can have been meant, empty when it is not known
     * @return the question, or where module names come from
     * @throws NullPointerException if {@code modules} is {@code null}
     */
    @NotNull
    public static String moduleHelp(@NotNull final List<String> modules) {
        if (modules.isEmpty()) {
            return ORIGIN;
        }
        return modules.size() == 1 ? NearNames.question(modules.getFirst())
                : "did you mean `" + modules.getFirst() + "` or `" + modules.getLast() + "`?";
    }

    /**
     * Finds the names that are closest to a wrong name, all of them when several are equally close.
     *
     * @param written the wrong name
     * @param names the names, sorted
     * @return the closest names, sorted; empty when none is close
     */
    @NotNull
    private static @Unmodifiable List<String> closest(@NotNull final String written,
                                                      @NotNull final Set<String> names) {
        final String first = NearNames.closest(written, names);
        if (first == null) {
            return List.of();
        }
        final int distance = distance(written, first);
        return names.stream().filter(name -> name.equals(first)
                || distance(written, name) == distance && NearNames.closest(written, List.of(name)) != null).toList();
    }

    /**
     * Counts the changes between two names; names that only differ in case are not apart.
     *
     * @param written the wrong name
     * @param name a candidate
     * @return the number of changes
     */
    private static int distance(@NotNull final String written, @NotNull final String name) {
        return written.equalsIgnoreCase(name) ? 0 : EditDistance.distance(written, name, MAX_DISTANCE);
    }

    /**
     * Reports whether another file exports a needed name so that this file can use it.
     *
     * @param scopes scopes of the load
     * @param file the file that needs the name
     * @param module the module of the other file
     * @param need the name and what it has to be
     * @return {@code false} for the module of the file itself, too
     */
    private static boolean exports(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                   @NotNull final ModuleName module, @NotNull final Need need) {
        if (file.equals(scopes.module(file, module))) {
            return false;
        }
        for (final XiniNamespace namespace : need.namespace() == null ? List.of(XiniNamespace.values())
                : List.of(need.namespace())) {
            if (scopes.resolveQualifiedWithoutSuggestions(file, module, need.name(), namespace)
                    .resolution() instanceof final Resolution.Found<XiniSymbol> found
                    && found.symbol() instanceof final XiniSymbol.Item item && need.fits().test(item)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a file declares or imports something of any kind with a name.
     *
     * @param scopes scopes of the load
     * @param file the file
     * @param name the normalised name
     * @return {@code true} if an import of the name would clash
     */
    private static boolean isTaken(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                   @NotNull final String name) {
        for (final XiniNamespace namespace : XiniNamespace.values()) {
            if (scopes.fileScope(file) == null
                    || !(scopes.resolve(file, name, namespace).resolution() instanceof Resolution.NotFound<?>)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether two module names can be the same name with a typing mistake: a part of one or two letters that
     * differs is another part.
     *
     * @param written the name as written
     * @param module the name of a module
     * @return {@code false} when a short part differs in more than its case
     */
    private static boolean resembles(@NotNull final String written, @NotNull final String module) {
        final String[] left = written.split("\\.", -1);
        final String[] right = module.split("\\.", -1);
        for (int index = 0; index < Math.min(left.length, right.length); index++) {
            if (Math.min(left[index].length(), right[index].length()) <= MAX_SHORT_PART
                    && !left[index].equalsIgnoreCase(right[index])) {
                return false;
            }
        }
        return true;
    }

    /**
     * Says which name a module has to export.
     *
     * @param name the normalised name
     * @param namespace the namespace of the name, or {@code null} when an item of any namespace will do
     * @param fits whether an item with that name is correct where the name stands
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Need(@NotNull String name, @Nullable XiniNamespace namespace,
                       @NotNull Predicate<XiniSymbol.Item> fits) {

        /**
         * Rejects missing parts.
         *
         * @throws NullPointerException if {@code name} or {@code fits} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Need {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(fits, "fits");
        }
    }
}

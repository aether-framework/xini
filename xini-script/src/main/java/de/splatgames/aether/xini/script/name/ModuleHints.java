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

import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Finds the module that a name, or a mistyped module name, was meant to come from.
 *
 * <p>Only modules that the file can see are looked at, and only when they export the needed name, so the file finds the
 * name once the offered text is written. The answers are the bare names; the help lines are made from them here, too.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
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
     * Prevents construction of the static helper.
     */
    private ModuleHints() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the import that would bring a missing name into the file under its own name.
     *
     * <p>Two modules that export the name are both offered, because neither is more likely; more than two are none.
     * Nothing is offered for a name that a rejected import was to bring: the report of that import already names the
     * mistake, and a second import of the name would be an error.
     *
     * @param scopes scopes of the load
     * @param file the file that lacks the name
     * @param span the span of the missing name, in that file
     * @param need the name and what it has to be
     * @param site gives the place for the import; asked only when there is something to import
     * @param locals gives the locals at the place of the name; asked only when there is something to import
     * @return the import from the one or two modules, sorted, with one change for each; it is certain when only one
     *         module has the name and the file has no similar one that can be meant; {@code null} when there is none,
     *         there are more, or the file has something else with this name, beside which an import is an error
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static Repair importOf(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                  @NotNull final Span span, @NotNull final Need need,
                                  @NotNull final Supplier<List<UseSite>> site,
                                  @NotNull final Supplier<List<String>> locals) {
        Objects.requireNonNull(need, "need");
        if (scopes.isRejectedImport(file, need.name())) {
            return null;
        }
        final Set<String> exporting = new TreeSet<>();
        for (final ModuleName module : scopes.visibleModules(file).keySet()) {
            if (exports(scopes, file, module, need)) {
                exporting.add(module.toString());
            }
        }
        if (exporting.isEmpty() || exporting.size() > TextFixes.MAX_CHANGES || isTaken(scopes, file, need.name())) {
            return null;
        }
        final List<String> paths = exporting.stream().map(module -> module + "::" + need.name()).toList();
        final boolean certain = paths.size() == 1 && !hasSimilar(scopes, file, need, locals.get());
        final String second = paths.size() > 1 ? " or `use " + paths.getLast() + ";`" : "";
        return new Repair("add `use " + paths.getFirst() + ";`" + second + " to a `script { }` block",
                site.get().stream().flatMap(found -> paths.stream()
                        .map(path -> found.add(span.unit(), path, certain))).toList());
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
    public static @Unmodifiable List<String> modules(@NotNull final ScriptScopes scopes,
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
        final List<String> meant = ending.isEmpty() ? NearNames.nearest(written, near) : ending;
        return meant.size() > TextFixes.MAX_CHANGES ? List.of() : meant.stream().sorted().toList();
    }

    /**
     * Offers names in place of a module name that means nothing.
     *
     * @param span the span of the module name
     * @param modules the one or two modules that can be meant, or a type in their place; empty when it is not known
     * @return the question and a change for each name, or only where module names come from
     */
    @NotNull
    public static Repair moduleRepair(@NotNull final Span span, @NotNull final List<String> modules) {
        if (modules.isEmpty()) {
            return new Repair(ORIGIN);
        }
        return new Repair(modules.size() == 1 ? NearNames.question(modules.getFirst())
                : "did you mean `" + modules.getFirst() + "` or `" + modules.getLast() + "`?",
                TextFixes.changes(span, modules));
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
        for (final XiniNamespace namespace : need.namespaces()) {
            if (scopes.resolveQualifiedWithoutSuggestions(file, module, need.name(), namespace)
                    .resolution() instanceof final Resolution.Found<XiniSymbol> found
                    && found.symbol() instanceof final XiniSymbol.Item item && need.fits().test(item)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a needed name can be a typing mistake for a name that the file has already.
     *
     * @param scopes scopes of the load
     * @param file the file
     * @param need the name and what it has to be
     * @param locals the locals at the place of the name
     * @return {@code true} if a local or a name of the file is spelled much like it
     */
    private static boolean hasSimilar(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                      @NotNull final Need need, @NotNull final List<String> locals) {
        final Set<String> own = new LinkedHashSet<>(locals);
        for (final XiniNamespace namespace : need.namespaces()) {
            scopes.spelledLike(file, namespace, need.name()).forEach(symbol -> own.add(symbol.name().text()));
        }
        return !NearNames.nearest(need.name(), own).isEmpty();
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

        /**
         * Lists the namespaces to look in.
         *
         * @return the one namespace, or all of them when an item of any namespace will do
         */
        @NotNull
        private List<XiniNamespace> namespaces() {
            return this.namespace == null ? List.of(XiniNamespace.values()) : List.of(this.namespace);
        }
    }
}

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
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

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
     * Prevents construction of the static helper.
     */
    private ModuleHints() {
        throw new AssertionError("no instances");
    }

    /**
     * Finds the import that would bring a missing name into the file under its own name.
     *
     * <p>Nothing is offered for a name that a rejected import was to bring: the report of that import already names the
     * mistake, and a second import of the name would be an error.
     *
     * @param scopes scopes of the load
     * @param file the file that lacks the name
     * @param span the span of the missing name, in that file
     * @param need the name and what it has to be
     * @param site gives the place for the import; asked only when there is something to import
     * @return the import from the first such module by name, with one change for each module; it is certain when only
     *         one module has the name, and {@code null} when none has it or the file has something else with this name,
     *         beside which an import is an error
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public static Repair importOf(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                  @NotNull final Span span, @NotNull final Need need,
                                  @NotNull final Supplier<Optional<UseSite>> site) {
        Objects.requireNonNull(need, "need");
        if (scopes.isRejectedImport(file, need.name())) {
            return null;
        }
        final List<String> paths = scopes.visibleModules(file).keySet().stream()
                .filter(module -> exports(scopes, file, module, need))
                .map(module -> module + "::" + need.name()).sorted().toList();
        if (paths.isEmpty() || isTaken(scopes, file, need.name())) {
            return null;
        }
        final Optional<UseSite> place = paths.size() > TextFixes.MAX_CHANGES ? Optional.empty() : site.get();
        return new Repair("add `use " + paths.getFirst() + ";` to a `script { }` block", place.map(found -> paths
                .stream().map(path -> found.add(span.unit(), path, paths.size() == 1)).toList()).orElse(List.of()));
    }

    /**
     * Finds the modules that a wrong module name can have meant.
     *
     * <p>Modules whose last part is the written name win; otherwise the closest names do.
     *
     * @param scopes scopes of the load
     * @param file the file that wrote the name
     * @param written the module name as written
     * @param need the name that the module has to export, and what it has to be
     * @return the module names, equally likely; empty when no module comes close
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static List<String> modules(@NotNull final ScriptScopes scopes, @NotNull final ResourceId file,
                                       @NotNull final String written, @NotNull final Need need) {
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(need, "need");
        final Map<String, ModuleName> near = new TreeMap<>();
        for (final ModuleName module : scopes.visibleModules(file).keySet()) {
            final String text = module.toString();
            if ((text.endsWith("." + written) || resembles(written, text)) && exports(scopes, file, module, need)) {
                near.put(text, module);
            }
        }
        final List<String> ending = near.keySet().stream().filter(text -> text.endsWith("." + written)).toList();
        return ending.isEmpty() ? NearNames.nearest(written, near.keySet()) : ending;
    }

    /**
     * Offers names in place of a module name that means nothing.
     *
     * @param span the span of the module name
     * @param modules the names that can be meant, equally likely
     * @return the question and the changes of the name, or only where module names come from
     */
    @NotNull
    public static Repair moduleRepair(@NotNull final Span span, @NotNull final List<String> modules) {
        final Repair repair = NearNames.repair(span, modules);
        return repair == null ? new Repair(ORIGIN) : repair;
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
        final Scope<XiniSymbol> own = scopes.fileScope(file);
        for (final XiniNamespace namespace : XiniNamespace.values()) {
            if (own == null || own.visible(namespace).stream()
                    .anyMatch(symbol -> symbol.name().text().equals(name))) {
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

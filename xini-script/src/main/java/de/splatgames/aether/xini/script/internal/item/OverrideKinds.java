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


package de.splatgames.aether.xini.script.internal.item;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.pipeline.query.QueryContext;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.diagnostic.XiniOverrideCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniPathCodes;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.OpenPermit;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.internal.key.KeyTable;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Applies the override rules to the functions and checks of a load.
 *
 * <p>The declaration chain of the model holds values only, so the rules that involve a function or a check are applied
 * here, to every path that a function or a check defines in at least one file. Going up through the files, each
 * definition is compared with the nearest definition that was accepted below it:
 *
 * <ol>
 *   <li>A check is never open and cannot be overridden, and a check replaces nothing: any second definition at the
 *       path of a check is {@code XINI1600}, at the path of any other definition too.</li>
 *   <li>A value never overrides a function and the reverse, a {@code fn} never overrides a {@code mut fn} and the
 *       reverse, and the parameter types and the result type stay as they are: {@code XINI2510}, whatever
 *       {@code open} and {@code override} say.</li>
 *   <li>A function below that is not {@code open} is {@code XINI1600}. A targeted {@code open} permits the files it
 *       names, as it does for a value; another file is {@code XINI1603}.</li>
 *   <li>An override of a function without {@code override} is {@code XINI1602}, and {@code override} at the first
 *       definition of a path is {@code XINI1601}.</li>
 *   <li>A second definition at a path inside one file, of which one is a function or a check, is
 *       {@code XINI1201}.</li>
 * </ol>
 *
 * <p>A refused definition does not stand: the next one is compared with the one below it, so a refusal causes no
 * second error, and every reader of the key table leaves the refused definitions out through {@link Refusals}, also
 * when the host chose to continue after refused overrides. The overrides of values among themselves belong to the
 * model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OverrideKinds {

    /**
     * Prevents instances.
     */
    private OverrideKinds() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks every path that a function or a check defines.
     *
     * @param context active query context
     * @param load the load
     * @return the definitions that were refused; the errors are diagnostics of the query
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Refusals check(@NotNull final QueryContext context, @NotNull final LoadKey load) {
        final KeyTable table = context.get(KeyQueries.KEY_TABLE, load);
        final List<Map<XiniPath, List<SectionItems.Item>>> items = new ArrayList<>(table.files().size());
        final Set<XiniPath> scripted = new HashSet<>();
        for (int rank = 0; rank < table.files().size(); rank++) {
            context.checkCancelled();
            final FileKey file = new FileKey(load, table.files().get(rank).file());
            final Map<XiniPath, List<SectionItems.Item>> found = new HashMap<>();
            for (final SectionItems.Item item : context.get(KeyQueries.SECTION_ITEMS, file).items()) {
                if (item.active() && !item.local()) {
                    found.computeIfAbsent(item.path(), _ -> new ArrayList<>(1)).add(item);
                    scripted.add(item.path());
                }
            }
            items.add(found);
        }
        final Set<Refusal> refused = new HashSet<>();
        for (final XiniPath path : new TreeSet<>(scripted)) {
            context.checkCancelled();
            duplicates(context, load, table, items, path);
            Layer standing = null;
            for (final KeyTable.Placed placed : table.definitions(path)) {
                if (placed.item().local()) {
                    continue;
                }
                final List<SectionItems.Item> own = items.get(placed.rank()).get(path);
                final SectionItems.Item item = own == null ? null : own.getLast();
                final KeyTable.Kind kind = item == null ? placed.item().kind() : item.kind();
                final Layer layer = new Layer(placed.rank(), kind, item);
                final FileKey file = new FileKey(load, table.files().get(layer.rank()).file());
                final Span site = item != null ? item.span() : declarationSite(context, file, path);
                if (site == null) {
                    continue;
                }
                if (standing == null) {
                    if (item != null && item.override() && kind != KeyTable.Kind.CHECK) {
                        report(context, XiniOverrideCodes.OVERRIDES_NOTHING, site, null, path);
                    }
                    standing = layer;
                    continue;
                }
                if (!refuse(context, load, table, path, standing, layer, site)) {
                    standing = layer;
                } else {
                    refused.add(new Refusal(layer.rank(), path));
                }
            }
        }
        return new Refusals(refused);
    }

    /**
     * Decides whether a definition is refused by the accepted one below it, and reports it.
     *
     * @param context active query context
     * @param load the load
     * @param table the key table
     * @param path the path
     * @param standing the accepted definition below
     * @param layer the overriding definition
     * @param site where the overriding definition stands
     * @return whether the definition is refused
     */
    private static boolean refuse(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                  @NotNull final KeyTable table, @NotNull final XiniPath path,
                                  @NotNull final Layer standing, @NotNull final Layer layer,
                                  @NotNull final Span site) {
        final SectionItems.Item item = layer.item();
        if (standing.kind() == KeyTable.Kind.CHECK || layer.kind() == KeyTable.Kind.CHECK) {
            if (item != null && item.override() && layer.kind() == KeyTable.Kind.CHECK) {
                return true; // the modifier of a check is reported by the model as not allowed
            }
            report(context, XiniOverrideCodes.NOT_OPEN, site, null, path);
            return true;
        }
        final String aspect = changes(context, load, table, path, standing, layer);
        if (aspect != null) {
            report(context, XiniScriptCodes.OVERRIDE_CHANGES_KIND, site, aspect, path);
            return true;
        }
        if (!layer.kind().isFunction()) {
            return false;
        }
        final SectionItems.Item lower = Objects.requireNonNull(standing.item(), "function item");
        if (!lower.open()) {
            report(context, XiniOverrideCodes.NOT_OPEN, site, null, path);
            return true;
        }
        final ResourceId upper = table.files().get(layer.rank()).file();
        if (!lower.targets().isEmpty() && !context.get(XiniModelQueries.OPEN_PERMITS,
                new OpenPermit(new FileKey(load, table.files().get(standing.rank()).file()), upper,
                        lower.targets()))) {
            notPermitted(context, load, upper, path, site);
            return true;
        }
        if (item != null && !item.override()) {
            report(context, XiniOverrideCodes.OVERRIDE_REQUIRED, site, null, path);
            return true;
        }
        return false;
    }

    /**
     * Reports a second definition of a path in one file when a function or a check is one of them.
     *
     * @param context active query context
     * @param load the load
     * @param table the key table
     * @param items the functions and checks of each file by path
     * @param path the path
     */
    private static void duplicates(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                   @NotNull final KeyTable table,
                                   @NotNull final List<Map<XiniPath, List<SectionItems.Item>>> items,
                                   @NotNull final XiniPath path) {
        for (int rank = 0; rank < table.files().size(); rank++) {
            final List<SectionItems.Item> own = items.get(rank).get(path);
            if (own == null) {
                continue;
            }
            final FileKey file = new FileKey(load, table.files().get(rank).file());
            final List<Site> sites = new ArrayList<>();
            for (final SectionItems.Item item : own) {
                sites.add(new Site(item.span(), true));
            }
            for (final Declaration declaration : context.get(XiniModelQueries.FILE_ENTRIES, file).find(path)) {
                if (!declaration.effectiveModifiers().contains(XiniModifier.LOCAL)) {
                    sites.add(new Site(declaration.keySpan(), false));
                }
            }
            sites.sort(Comparator.comparingInt(site -> site.span().start()));
            boolean script = false;
            for (int index = 0; index < sites.size(); index++) {
                final Site site = sites.get(index);
                if (index > 0 && (site.script() || script)) {
                    context.diagnostics().emit(Diagnostic.builder(XiniPathCodes.KEY_DEFINED_TWICE,
                                    XiniPathCodes.KEY_DEFINED_TWICE.message(Arg.code("path", path.toString())))
                            .primary(site.span(), null).secondary(sites.getFirst().span(), "first defined here")
                            .build());
                }
                script |= site.script();
            }
        }
    }

    /**
     * Names what an override changes of the definition below it.
     *
     * @param context active query context
     * @param load the load
     * @param table the key table
     * @param path the path
     * @param below the accepted definition below
     * @param above the overriding definition
     * @return what changes, or {@code null} if the override keeps the kind and the signature
     */
    @Nullable
    private static String changes(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                  @NotNull final KeyTable table, @NotNull final XiniPath path,
                                  @NotNull final Layer below, @NotNull final Layer above) {
        if (below.kind().isFunction() != above.kind().isFunction()) {
            return "the kind";
        }
        if (!above.kind().isFunction()) {
            return null;
        }
        if (below.kind() != above.kind()) {
            return "the purity";
        }
        final CheckType lower = context.get(KeyQueries.KEY_OUTLINE,
                new KeyDefinition(new FileKey(load, table.files().get(below.rank()).file()), path)).type();
        final CheckType upper = context.get(KeyQueries.KEY_OUTLINE,
                new KeyDefinition(new FileKey(load, table.files().get(above.rank()).file()), path)).type();
        return lower.hasError() || upper.hasError() || lower.equals(upper) ? null : "the signature";
    }

    /**
     * Finds the key of a value definition of a path in a file.
     *
     * @param context active query context
     * @param file the file
     * @param path the path
     * @return the span of the last definition, or {@code null} if the file has none
     */
    @Nullable
    private static Span declarationSite(@NotNull final QueryContext context, @NotNull final FileKey file,
                                        @NotNull final XiniPath path) {
        final FileEntries entries = context.get(XiniModelQueries.FILE_ENTRIES, file);
        final List<Declaration> found = entries.find(path);
        return found.isEmpty() ? null : found.getLast().keySpan();
    }

    /**
     * Reports an override from a file that a targeted {@code open} does not name.
     *
     * @param context active query context
     * @param load the load
     * @param upper the overriding file
     * @param path the path
     * @param site where the overriding definition stands
     */
    private static void notPermitted(@NotNull final QueryContext context, @NotNull final LoadKey load,
                                     @NotNull final ResourceId upper, @NotNull final XiniPath path,
                                     @NotNull final Span site) {
        final ModuleName name = context.get(XiniModelQueries.MODULE_TABLE, load).nameOf(upper);
        final XiniDocument document = context.get(XiniModelQueries.SOURCE_GRAPH, load).find(upper);
        final Arg file = name != null ? Arg.code("file", name.text())
                : Arg.path("file", document == null ? upper.toString() : document.unit().name());
        context.diagnostics().emit(Diagnostic.builder(XiniOverrideCodes.NOT_PERMITTED,
                XiniOverrideCodes.NOT_PERMITTED.message(file, Arg.code("path", path.toString())))
                .primary(site, null).build());
    }

    /**
     * Emits one error of the path.
     *
     * @param context active query context
     * @param code the code
     * @param site where it stands
     * @param aspect what changes, or {@code null} for a code without that argument
     * @param path the path
     */
    private static void report(@NotNull final QueryContext context, @NotNull final CodeDeclaration code,
                               @NotNull final Span site, @Nullable final String aspect,
                               @NotNull final XiniPath path) {
        final Arg shown = Arg.code("path", path.toString());
        final Message message;
        if (code == XiniScriptCodes.OVERRIDE_CHANGES_KIND) {
            message = XiniScriptCodes.OVERRIDE_CHANGES_KIND.message(Arg.text("aspect", aspect), shown);
        } else if (code == XiniOverrideCodes.OVERRIDE_REQUIRED) {
            message = XiniOverrideCodes.OVERRIDE_REQUIRED.message();
        } else {
            message = ((XiniOverrideCodes) code).message(shown);
        }
        final Diagnostic.Builder builder = Diagnostic.builder(code, message).primary(site, null);
        if (code == XiniOverrideCodes.OVERRIDE_REQUIRED) {
            final Diagnostic.Builder _ = builder.suggest(TextFixes.likely("Add `override`",
                    TextEdit.insert(site.unit(), site.start(), "override ")));
        }
        context.diagnostics().emit(builder.build());
    }

    /**
     * Names one definition that was refused.
     *
     * @param rank rank of its file
     * @param path its path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Refusal(int rank, @NotNull XiniPath path) {
    }

    /**
     * Lists the definitions that the override rules refused.
     *
     * @param refused the refused definitions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Refusals(@NotNull Set<Refusal> refused) {

        /**
         * Copies the set.
         *
         * @throws NullPointerException if the set or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Refusals {
            refused = Set.copyOf(refused);
        }

        /**
         * Reports whether a definition was refused.
         *
         * @param rank rank of its file
         * @param path its path
         * @return {@code true} if the definition does not stand
         */
        public boolean contains(final int rank, @NotNull final XiniPath path) {
            return this.refused.contains(new Refusal(rank, path));
        }
    }

    /**
     * Couples a definition with the rank of its file.
     *
     * @param rank rank of the file
     * @param kind what the definition is
     * @param item the function or check, or {@code null} for a value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Layer(int rank, @NotNull KeyTable.Kind kind, @Nullable SectionItems.Item item) {
    }

    /**
     * Places one definition inside a file.
     *
     * @param span where the definition stands
     * @param script whether it is a function or a check
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Site(@NotNull Span span, boolean script) {
    }
}

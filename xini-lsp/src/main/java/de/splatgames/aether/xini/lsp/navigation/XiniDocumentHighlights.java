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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightProvider;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.internal.LibraryDocuments;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Marks the occurrences of the name under the caret in its own document.
 *
 * <p>Editors ask at every move of the caret, so only the sites of the requesting document are read; no other open
 * document is searched, unlike the references. A key, a section, a script item, a quantity type, a unit, an enum
 * variant, a field, a method, a parameter and a local variable are marked. Where a name is declared or assigned it is
 * a write, anywhere else a read. In a script path such as {@code root.server.port} the sections and the key are marked
 * one by one. A path of another file, such as {@code app.base::root.server.port}, names that file's own key, and an
 * alias that a {@code use} item introduces is a name of its own.
 *
 * <p>The parts of a section header such as {@code [a.b]} are one name. A symbol of the preprocessor is marked where
 * {@code #define} and {@code #undef} name it, as a write, and where a condition tests it, as a read, also in a branch
 * that is not active. Names in the scripts of a file that does not allow them are not marked, because such scripts are
 * not analysed.
 *
 * <p>A unit of a quantity is marked from its letters and from the digits in front of them.
 *
 * <p>Other values, keywords, literals and comments mark nothing. Neither does a name inside an element with a syntax
 * error, because a recovered name may be wrong; the names around it are marked as far as they resolve. The result
 * holds at most {@link XiniReferences#MAX_REFERENCES} ranges. A text of the standard library has none.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniReferences
 */
@ApiStatus.Internal
public final class XiniDocumentHighlights implements DocumentHighlightProvider {

    /**
     * The shared stateless instance.
     */
    @NotNull
    public static final XiniDocumentHighlights INSTANCE = new XiniDocumentHighlights();

    /**
     * Sites visited between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction outside the shared instance.
     */
    private XiniDocumentHighlights() {
    }

    /**
     * Returns the occurrences of the name at a caret offset of the context's document.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @return the occurrences in offset order, the one under the caret included; empty when no name is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<DocumentHighlight> documentHighlights(@NotNull final FeatureContext context,
                                                      @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        Objects.requireNonNull(context, "context");
        if (LibraryDocuments.isLibraryDocument(context)) {
            return List.of();
        }
        final List<DocumentHighlight> symbols = PreprocessorSymbols.highlights(context, offset);
        if (!symbols.isEmpty()) {
            return symbols;
        }
        try (NavigationLoad load = NavigationLoad.open(context)) {
            if (load == null) {
                return List.of();
            }
            final SiteIndex index = load.index(load.document());
            final XiniDocument document = index.document();
            if (document == null) {
                return List.of();
            }
            final BrokenElements broken = load.broken(document);
            final List<Site> sites = sites(load, index);
            final Object target = targetAt(context, load, index, sites, broken,
                    load.meantOffset(offset));
            if (target == null) {
                return List.of();
            }
            final List<DocumentHighlight> result = new ArrayList<>();
            int steps = 0;
            for (final Site site : sites) {
                if (++steps % POLL_INTERVAL == 0) {
                    context.cancellation().checkCancelled();
                }
                if (!target.equals(target(site, context, load.document())) || broken.covers(site.span())) {
                    continue;
                }
                final TextRange name = name(site, context, load, index);
                if (name != null) {
                    result.add(new DocumentHighlight(name,
                            isWrite(site) ? DocumentHighlightKind.WRITE : DocumentHighlightKind.READ));
                    if (result.size() == XiniReferences.MAX_REFERENCES) {
                        break;
                    }
                }
            }
            return List.copyOf(result);
        }
    }

    /**
     * Collects the names of the document: those of the text and those that its documentation comments mention.
     *
     * @param load the load of the provider call
     * @param index the sites of the document
     * @return the sites in ascending order
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    private static List<Site> sites(@NotNull final NavigationLoad load, @NotNull final SiteIndex index) {
        final List<Site> mentions = load.mentions(load.document());
        if (mentions.isEmpty()) {
            return index.all();
        }
        final List<Site> sites = new ArrayList<>(index.all());
        sites.addAll(mentions);
        sites.sort(Comparator.comparingInt(site -> site.span().start()));
        return List.copyOf(sites);
    }

    /**
     * Finds what the name at a caret offset names: the name that contains the offset, else one that ends there.
     *
     * @param context active feature context
     * @param load the load of the provider call
     * @param index the sites of the document
     * @param sites the same sites with those of the comments, in ascending order
     * @param broken the elements of the document with a syntax error
     * @param offset caret offset
     * @return the target, or {@code null} when no name is at the offset
     */
    @Nullable
    private static Object targetAt(@NotNull final FeatureContext context, @NotNull final NavigationLoad load,
                                   @NotNull final SiteIndex index, @NotNull final List<Site> sites,
                                   @NotNull final BrokenElements broken, final int offset) {
        Object touching = null;
        int steps = 0;
        for (final Site site : sites) {
            if (++steps % POLL_INTERVAL == 0) {
                context.cancellation().checkCancelled();
            }
            if (site.span().start() > offset) {
                break;
            }
            if (site.span().end() < offset || broken.covers(site.span())) {
                continue;
            }
            final Object target = target(site, context, load.document());
            final TextRange name = target == null ? null : name(site, context, load, index);
            if (name == null || offset < name.start() || offset > name.end()) {
                continue;
            }
            if (offset < name.end()) {
                return target;
            }
            if (touching == null) {
                touching = target;
            }
        }
        return touching;
    }

    /**
     * Returns the identity of what a site names.
     *
     * @param site a site of the document
     * @param context active feature context
     * @param document the file of the document
     * @return a value equal for every site of the same name, or {@code null} for a site that marks nothing
     */
    @Nullable
    private static Object target(@NotNull final Site site, @NotNull final FeatureContext context,
                                 @NotNull final ResourceId document) {
        return switch (site) {
            case Site.KeyValue _ -> null;
            case Site.KeyName name -> new PathTarget(false, name.declaration().path(), null);
            case Site.KeyRead read -> path(false, read.target().path(), read.target().definingFile(), document);
            case Site.KeyWrite write -> path(false, write.target().path(), write.target().definingFile(), document);
            case Site.CallName call -> call.key() == null ? null : new PathTarget(false, call.key(), null);
            case Site.SectionName name -> new PathTarget(true, name.section().path(), null);
            case Site.SectionRead read -> path(true, read.target().path(), read.definingFile(), document);
            default -> NameTarget.nominal(site);
        };
    }

    /**
     * Returns the identity of a path that a script reads or assigns.
     *
     * @param section whether the path names a section
     * @param path the path
     * @param definingFile the file that a qualified path names, or {@code null}
     * @param document the file of the document
     * @return the identity; a path qualified with the document's own module equals the plain one
     */
    @NotNull
    private static PathTarget path(final boolean section, @NotNull final XiniPath path,
                                   @Nullable final ResourceId definingFile, @NotNull final ResourceId document) {
        return new PathTarget(section, path, document.equals(definingFile) ? null : definingFile);
    }

    /**
     * Returns the range of a site's name in the document text.
     *
     * @param site a site of the document
     * @param context active feature context
     * @param load the load of the provider call
     * @param index the sites of the document
     * @return the range, or {@code null} when the site has none
     */
    @Nullable
    private static TextRange name(@NotNull final Site site, @NotNull final FeatureContext context,
                                  @NotNull final NavigationLoad load, @NotNull final SiteIndex index) {
        final TextRange name = load.ownRange(site.nameSpan());
        return name == null || name.isEmpty() || name.end() > context.text().length() ? null : name;
    }

    /**
     * Reports whether a site declares or assigns its name.
     *
     * @param site a site that names something
     * @return whether the occurrence is a write
     */
    private static boolean isWrite(@NotNull final Site site) {
        return switch (site) {
            case Site.KeyName _, Site.KeyWrite _, Site.SectionName _, Site.ItemName _ -> true;
            case Site.CallName call -> call.declaration();
            case Site.ItemUse use -> use.span().equals(use.alias());
            case Site.QuantityName name -> name.isDeclaration() || name.span().equals(name.alias());
            case Site.UnitName unit -> unit.isDeclaration();
            case Site.VariantName variant -> variant.declaration();
            case Site.LocalName local -> local.declaration() || local.assigned();
            case Site.FieldName field -> field.declaration() || field.assigned();
            case Site.MethodName method -> method.declaration();
            default -> false;
        };
    }

    /**
     * A key or section.
     *
     * @param section whether the path names a section
     * @param path the path
     * @param definingFile the other file whose own key or section is named, or {@code null} for the configuration's
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record PathTarget(boolean section, @NotNull XiniPath path, @Nullable ResourceId definingFile) {
    }
}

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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.lsp.analysis.InactiveRegions;
import de.splatgames.aether.xini.lsp.analysis.XiniEditorLoad;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.IncludeEdgeInfo;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.ModuleDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Every site of one file, in offset order.
 *
 * <p>Only spans in the file's own model unit that end inside its text become sites, so an offset of the file always
 * means the same position in a site.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SiteIndex {

    /**
     * Sites added between two cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Orders sites by start, then by end.
     */
    private static final Comparator<Site> ORDER = Comparator.<Site>comparingInt(site -> site.span().start())
            .thenComparingInt(site -> site.span().end())
            .thenComparingInt(site -> site instanceof final Site.FieldName field && field.shorthand() ? 1 : 0);

    /**
     * The index of a file the model did not read.
     */
    private static final SiteIndex EMPTY = new SiteIndex(List.of(), null);

    /**
     * Sites in offset order.
     */
    private final List<Site> sites;

    /**
     * Spans of the key, section, item, function, quantity-type and unit name sites in their declarations.
     */
    private final Set<Span> names;

    /**
     * The declarations of fields, methods, variants, locals and section functions by their identity.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Map<Object, Site> declared;

    /**
     * The parsed file, or {@code null} for an index built without one.
     */
    @Nullable
    private final XiniDocument document;

    /**
     * Creates an index.
     *
     * @param sites sites in offset order
     * @param document the parsed file, or {@code null}
     */
    private SiteIndex(@NotNull final List<Site> sites, @Nullable final XiniDocument document) {
        this.sites = sites;
        final Set<Span> spans = new HashSet<>();
        final Map<Object, Site> members = new HashMap<>();
        for (final Site site : sites) {
            if (site instanceof Site.KeyName || site instanceof Site.SectionName || site instanceof Site.ItemName
                    || site instanceof final Site.QuantityName quantity && quantity.isDeclaration()
                    || site instanceof final Site.UnitName unit && unit.isDeclaration()
                    || site instanceof final Site.CallName function && function.declaration()) {
                spans.add(site.span());
            }
            final boolean declares = switch (site) {
                case Site.FieldName field -> field.declaration();
                case Site.MethodName method -> method.declaration();
                case Site.VariantName variant -> variant.declaration();
                case Site.LocalName local -> local.declaration();
                case Site.CallName call -> call.declaration();
                default -> false;
            };
            final Object target = !declares ? null
                    : site instanceof final Site.CallName call ? call.key() : NameTarget.nominal(site);
            if (target != null) {
                members.putIfAbsent(target, site);
            }
        }
        this.names = Set.copyOf(spans);
        this.declared = Map.copyOf(members);
        this.document = document;
    }

    /**
     * Builds the index of one file of a load.
     *
     * @param load the load of the provider call
     * @param file a file the load read
     * @return the file's index, empty when the load is empty or did not read the file
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static SiteIndex of(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file) {
        return of(load, file, SitePlace.EVERYWHERE);
    }

    /**
     * Finds the site at one caret without the sites of the rest of the file.
     *
     * @param load the load of the provider call
     * @param file a file the load read
     * @param offset the caret, not negative
     * @return what {@link #at(int)} of the whole index gives
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @Nullable
    static Site at(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file, final int offset) {
        return of(load, file, SitePlace.at(offset)).at(offset);
    }

    /**
     * Builds the index of a part of a file.
     *
     * @param load the load of the provider call
     * @param file a file the load read
     * @param place the part of the file
     * @return an index with every site of the place
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    private static SiteIndex of(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                @NotNull final SitePlace place) {
        Objects.requireNonNull(load, "load");
        Objects.requireNonNull(file, "file");
        if (!load.isLoaded()) {
            return EMPTY;
        }
        final XiniDocument document = load.graph().find(file);
        if (document == null) {
            return EMPTY;
        }
        final Cancellation cancellation = load.cancellation();
        final FileEntries entries = load.evaluator().get(XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), file));
        final SiteIndex built = build(file, document.unit().id(), document.text().length(), lines(entries),
                entries.sections(), load.graph().edgesFrom(file), cancellation);
        final List<Site> merged = new ArrayList<>(built.sites);
        final List<Span> symbolReads = new ArrayList<>();
        final List<Site> scripts = ScriptSites.of(load, file, document, entries, symbolReads, place);
        merged.addAll(scripts);
        merged.addAll(QuantitySites.of(load, file, document, entries, place));
        merged.addAll(EnumValueSites.of(load, file, document, entries, place));
        merged.addAll(annotations(load, file, document));
        merged.addAll(DirectiveSites.of(load, file, document, entries, scripts, symbolReads, cancellation));
        if (document.options().docComments()) {
            merged.addAll(header(file, document, cancellation));
        }
        merged.removeIf(site -> !place.covers(site.span()));
        merged.sort(ORDER);
        return new SiteIndex(List.copyOf(merged), document);
    }

    /**
     * Finds the names that the {@code #module} and {@code #define} directives of a file give.
     *
     * @param file the file
     * @param document the parsed file
     * @param cancellation request cancellation
     * @return the sites in written order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    private static List<Site> header(@NotNull final ResourceId file, @NotNull final XiniDocument document,
                                     @NotNull final Cancellation cancellation) {
        final List<Site> found = new ArrayList<>();
        int count = 0;
        for (final SyntaxNode node : document.syntax().root().descendants()) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final boolean module = node.kind().equals(XiniKind.MODULE_DIRECTIVE.kind());
            if (!module && !node.kind().equals(XiniKind.DEFINE_DIRECTIVE.kind())) {
                continue;
            }
            final SyntaxToken name = module ? new ModuleDirectiveView(node).name()
                    : new DefineDirectiveView(node).name();
            if (name != null && !name.range().isEmpty()) {
                found.add(new Site.HeaderName(module, name.text(), Span.of(document.unit().id(), name.range()), file));
            }
        }
        return found;
    }

    /**
     * Finds the built-in types in the key annotations of a file that stand in no inactive branch.
     *
     * @param load the load of the provider call
     * @param file the file
     * @param document the parsed file
     * @return the sites in written order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @since 0.2.0
     */
    @NotNull
    private static List<Site> annotations(@NotNull final XiniEditorLoad load, @NotNull final ResourceId file,
                                          @NotNull final XiniDocument document) {
        final List<Site> found = BuiltInSites.annotations(document.syntax().root(),
                QuantitySites.names(load, file), file, load.cancellation());
        final List<TextRange> inactive = file.equals(load.rootFile().resource()) ? InactiveRegions.of(load) : List.of();
        if (found.isEmpty() || inactive.isEmpty()) {
            return found;
        }
        final List<Site> active = new ArrayList<>(found.size());
        int next = 0;
        for (final Site site : found) {
            while (next < inactive.size() && inactive.get(next).end() <= site.span().start()) {
                next++;
            }
            if (next == inactive.size() || inactive.get(next).start() >= site.span().end()) {
                active.add(site);
            }
        }
        return active;
    }

    /**
     * Builds an index from the model's entries of one file.
     *
     * @param file the file the entries belong to
     * @param unit the file's model unit
     * @param length the length of the file's text
     * @param declarations visible declarations of the file
     * @param sections section headers of the file
     * @param edges include edges whose includer is the file
     * @param cancellation request cancellation
     * @return the index, without a parsed file
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static SiteIndex build(@NotNull final ResourceId file, @NotNull final SourceId unit, final int length,
                           @NotNull final List<Declaration> declarations,
                           @NotNull final List<SectionDeclaration> sections, @NotNull final List<IncludeEdgeInfo> edges,
                           @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(declarations, "declarations");
        Objects.requireNonNull(sections, "sections");
        Objects.requireNonNull(edges, "edges");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<Site> sites = new ArrayList<>();
        int count = 0;
        for (final Declaration declaration : declarations) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final Span key = declaration.keySpan();
            if (!declaration.resource().equals(file) || !inFile(key, unit, length)) {
                continue;
            }
            sites.add(new Site.KeyName(declaration));
            final Span value = declaration.valueSpan();
            if (value != null && inFile(value, unit, length)) {
                sites.add(new Site.KeyValue(declaration));
            }
        }
        for (final SectionDeclaration section : sections) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final Span path = section.pathSpan();
            if (section.resource().equals(file) && inFile(path, unit, length)) {
                sites.add(new Site.SectionName(section));
            }
        }
        for (final IncludeEdgeInfo edge : edges) {
            if (++count % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final Span path = edge.directive();
            if (edge.includer().equals(file) && inFile(path, unit, length)) {
                sites.add(new Site.IncludePath(edge, path));
            }
        }
        sites.sort(ORDER);
        return new SiteIndex(List.copyOf(sites), null);
    }

    /**
     * Returns every site in offset order.
     *
     * @return immutable sites
     */
    @NotNull
    @Unmodifiable
    List<Site> all() {
        return this.sites;
    }

    /**
     * Returns the sites that start in a range.
     *
     * @param range the range
     * @return the sites in order
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<Site> within(@NotNull final TextRange range) {
        int low = 0;
        int high = this.sites.size();
        while (low < high) {
            final int middle = low + high >>> 1;
            if (this.sites.get(middle).span().start() < range.start()) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        int end = low;
        while (end < this.sites.size() && this.sites.get(end).span().start() < range.end()) {
            end++;
        }
        return this.sites.subList(low, end);
    }

    /**
     * Reports whether a name is a shorthand, which names a field and a local at once.
     *
     * @param name the span of the name
     * @return whether it is
     * @since 0.2.0
     */
    boolean isShorthand(@NotNull final Span name) {
        for (final Site site : this.within(name.range())) {
            if (site instanceof final Site.FieldName field && field.shorthand() && field.span().equals(name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a span is the span of a key, section, item, function,
     * quantity-type or unit name in its declaration.
     *
     * @param span a model span
     * @return whether a response may point at the span
     */
    boolean isName(@NotNull final Span span) {
        return this.names.contains(span);
    }

    /**
     * Returns the parsed file.
     *
     * @return the parsed file, or {@code null} for an empty index or one built without it
     */
    @Nullable
    XiniDocument document() {
        return this.document;
    }

    /**
     * Finds the innermost site at a caret offset.
     *
     * <p>A site whose range contains the offset wins, the shortest first; otherwise a site that ends at the offset, so
     * a caret right after a name still hits it.
     *
     * @param offset caret offset in the file
     * @return the site, or {@code null} when none is at the offset
     */
    @Nullable
    Site at(final int offset) {
        Site inside = null;
        Site touching = null;
        for (final Site site : this.sites) {
            final Span span = site.span();
            if (span.start() > offset) {
                break;
            }
            if (site instanceof final Site.KeyValue value && this.insideScript(value, offset)) {
                continue;
            }
            if (offset < span.end()) {
                if (inside == null || span.length() < inside.span().length() && !callsKey(site, inside)
                        || callsKey(inside, site) || namesVariant(site, inside)) {
                    inside = site;
                }
            } else if (offset == span.end() && (touching == null || namesVariant(site, touching)
                    || isUnit(site) && touching instanceof Site.KeyValue)) {
                touching = site;
            }
        }
        // behind a quantity inside a list, the caret means the unit, not the list around it
        return inside == null || inside instanceof Site.KeyValue && isUnit(touching) ? touching : inside;
    }

    /**
     * Reports whether a site is the variant that the written value of a key names, which answers instead of the value.
     *
     * @param site a site
     * @param value a site that stands before it
     * @return whether the second site is a value and the first one the variant that is its whole text
     * @since 0.2.0
     */
    private static boolean namesVariant(@NotNull final Site site, @NotNull final Site value) {
        return site instanceof Site.VariantName && value instanceof Site.KeyValue && site.span().equals(value.span());
    }

    /**
     * Returns whether a site is the name of a unit, which a caret right behind {@code 2g} means.
     *
     * @param site a site, or {@code null}
     * @return whether it names a unit
     * @since 0.2.0
     */
    private static boolean isUnit(@Nullable final Site site) {
        return site instanceof Site.UnitName || site instanceof Site.BuiltInUnit;
    }

    /**
     * Reports whether an offset lies inside the script that computes a value, where the key has nothing to say: the
     * value answers only on the delimiters of a computed value.
     *
     * @param value the value of a key
     * @param offset the offset
     * @return whether a script stands at the offset
     * @since 0.2.0
     */
    private boolean insideScript(@NotNull final Site.KeyValue value, final int offset) {
        final Span span = value.span();
        final String text = this.document == null ? "" : this.document.text();
        if (text.startsWith("${", span.start())) {
            // written text decides, so a preprocessor name inside and a script without its closing brace count too
            final boolean closed = span.end() - 1 > span.start() + 1 && text.charAt(span.end() - 1) == '}';
            return offset >= span.start() + 2 && (!closed || offset < span.end() - 1);
        }
        return value.declaration().value() instanceof XiniValue.Script;
    }

    /**
     * Returns the site that declares a field, method, variant, local or function of a section.
     *
     * @param target the identity as {@link NameTarget#nominal(Site)} gives it, or the path of a
     *               section function
     * @return the site, or {@code null} when this file does not declare it
     * @since 0.2.0
     */
    @Nullable
    Site declared(@NotNull final Object target) {
        return this.declared.get(target);
    }

    /**
     * Reports whether a call name is the end of a path to a function that is a key, such as {@code f} of
     * {@code self.f(1)}: the key answers for it.
     *
     * @param call a site
     * @param path a site around it
     * @return whether the path names what the call calls
     */
    private static boolean callsKey(@NotNull final Site call, @NotNull final Site path) {
        return call instanceof final Site.CallName name && name.key() == null && path instanceof Site.KeyRead
                && path.nameSpan().equals(name.span());
    }

    /**
     * Returns every active key line of a file, those included whose list or map with units has no value before the
     * type of its path is known.
     *
     * @param entries the model's entries of the file
     * @return the declarations
     */
    @NotNull
    static List<Declaration> lines(@NotNull final FileEntries entries) {
        final List<XiniPath> withheld = entries.withheldPaths();
        if (withheld.isEmpty()) {
            return entries.declarations();
        }
        final List<Declaration> lines = new ArrayList<>(entries.declarations());
        for (final XiniPath path : withheld) {
            lines.addAll(entries.findWithheld(path));
        }
        return lines;
    }

    /**
     * Reports whether a span lies in the file's own unit and text.
     *
     * @param span a model span
     * @param unit the file's model unit
     * @param length the length of the file's text
     * @return whether the span can be a site
     */
    private static boolean inFile(@NotNull final Span span, @NotNull final SourceId unit, final int length) {
        return span.unit().equals(unit) && span.end() <= length;
    }
}

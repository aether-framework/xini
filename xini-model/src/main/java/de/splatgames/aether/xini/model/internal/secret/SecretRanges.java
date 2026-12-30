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

package de.splatgames.aether.xini.model.internal.secret;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.document.DocumentNames;
import de.splatgames.aether.xini.model.internal.entry.ItemWalk;
import de.splatgames.aether.xini.model.internal.entry.PathReader;
import de.splatgames.aether.xini.model.internal.modifier.LoadProtection;
import de.splatgames.aether.xini.model.internal.modifier.ModifierReader;
import de.splatgames.aether.xini.model.internal.modifier.ModifierScope;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.SectionPath;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.item.CheckItemView;
import de.splatgames.aether.xini.syntax.view.item.FunctionItemView;
import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Builds source ranges that cover every value position known to be secret in one parsed file.
 *
 * <p>The item walk includes rejected and inactive entries but never decodes or retains a value. Active and inactive
 * modifier scopes are selected independently, so an inactive modifier cannot expose or change the active model. Ranges
 * extend from behind the delimiter through the last physical line and adjacent ranges are merged. A secret
 * function, and a check in a secret section, is masked from behind its name, because its script can hold the secret as
 * a literal. The syntax of this layer does not separate the signature from the script.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SecretRanges {

    /**
     * Prevents construction of the static range builder.
     */
    private SecretRanges() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds bounded masking ranges with separate active and inactive modifier scopes.
     *
     * @param view parsed file view
     * @param steps items of the file in source order
     * @param document containing document
     * @param active evaluated active-item index
     * @param secretFileSymbols file-symbol names whose references are secret
     * @param activeScope complete active modifier scope
     * @param inactiveScope conservative inactive modifier scope
     * @param protection load-wide protective modifiers
     * @param iniSectionSeparator optional INI section-name separator, or {@code -1}
     * @param names model names of the document
     * @param cap maximum retained ranges after merging
     * @param cancellation cooperative token
     * @return immutable ranges and completeness flag
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code cap} is negative
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static Result of(@NotNull final FileView view, @NotNull final List<ItemWalk.Step> steps,
                            @NotNull final XiniDocument document,
                            @NotNull final ActiveItems active, @NotNull final Set<String> secretFileSymbols,
                            @NotNull final ModifierScope activeScope, @NotNull final ModifierScope inactiveScope,
                            @NotNull final LoadProtection protection,
                            final int iniSectionSeparator, @NotNull final DocumentNames names, final int cap,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(view, "view");
        Objects.requireNonNull(steps, "steps");
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(active, "active");
        Objects.requireNonNull(secretFileSymbols, "secretFileSymbols");
        Objects.requireNonNull(activeScope, "activeScope");
        Objects.requireNonNull(inactiveScope, "inactiveScope");
        Objects.requireNonNull(protection, "protection");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(cancellation, "cancellation");
        if (cap < 0) {
            throw new IllegalArgumentException("cap must not be negative");
        }
        final List<SectionInfo> sections = new ArrayList<>();
        final Accumulator ranges = new Accumulator(document, protection, names, cap, cancellation);
        ranges.fileSymbolDefinitions(view.syntax(), active, secretFileSymbols);
        long inspectedSteps = 0L;
        for (final ItemWalk.Step step : steps) {
            if ((inspectedSteps & 1_023L) == 0L) {
                cancellation.checkCancelled();
            }
            inspectedSteps++;
            if (!ranges.complete()) {
                break;
            }
            if (step instanceof final ItemWalk.Header header) {
                while (sections.size() <= header.section()) {
                    sections.add(null);
                }
                sections.set(header.section(),
                        section(header.view(), document, iniSectionSeparator, names, cancellation));
                continue;
            }
            final int number;
            final boolean live;
            switch (step) {
                case final ItemWalk.Entries entries -> {
                    number = entries.section();
                    live = entries.active();
                }
                case final ItemWalk.ScriptItem item -> {
                    number = item.section();
                    live = item.active();
                }
                default -> {
                    continue;
                }
            }
            final SectionInfo section = number < 0
                    ? new SectionInfo(XiniPath.root(), true, false) : sections.get(number);
            if (section == null) {
                continue;
            }
            final ModifierScope scope = live ? activeScope : inactiveScope;
            final boolean inheritedSecret = section.readable && scope.inheritedBy(section.prefix)
                    .contains(XiniModifier.SECRET);
            final boolean foreignSecret = protection.coveringSection(section.prefix).contains(XiniModifier.SECRET);
            if (step instanceof final ItemWalk.Entries entries) {
                ranges.entries(entries.entries(), section.prefix, section.readable,
                        section.writtenSecret || inheritedSecret, foreignSecret, scope);
            } else if (step instanceof final ItemWalk.ScriptItem item) {
                ranges.script(item.node(), section.prefix, section.readable,
                        section.writtenSecret || inheritedSecret, foreignSecret, scope);
            }
        }
        return new Result(List.copyOf(ranges.ranges()), ranges.complete());
    }

    /**
     * Reports whether a function of the file writes {@code secret} itself.
     *
     * <p>No modifier scope knows the modifiers of a function, so a file can have a secret that no scope mentions.
     *
     * @param steps items of the file in source order
     * @param cancellation cooperative token
     * @return whether an active or inactive function carries the modifier
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean hasSecretScript(@NotNull final List<ItemWalk.Step> steps,
                                   @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        long inspected = 0L;
        for (final ItemWalk.Step step : Objects.requireNonNull(steps, "steps")) {
            if ((inspected & 1_023L) == 0L) {
                cancellation.checkCancelled();
            }
            inspected++;
            if (step instanceof final ItemWalk.ScriptItem item && scriptModifiers(item.node())
                    .contains(XiniModifier.SECRET)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reads the modifiers of one function, check or script block.
     *
     * @param node item node
     * @return written modifiers of a function; empty for a check and a script block, where every modifier is an error
     *         without effect
     */
    @NotNull
    private static ModifierSet scriptModifiers(@NotNull final SyntaxNode node) {
        return node.kind().equals(XiniKind.FN_ITEM.kind())
                ? ModifierReader.read(new FunctionItemView(node).modifiers()).set() : ModifierSet.empty();
    }

    /**
     * Decodes one section context without reporting model diagnostics.
     *
     * @param section section view
     * @param document containing document
     * @param iniSectionSeparator optional INI section-name separator, or {@code -1}
     * @param names model names of the document
     * @param cancellation cooperative token
     * @return readable section context or a root placeholder carrying a written secret modifier
     */
    @NotNull
    private static SectionInfo section(@NotNull final SectionView section, @NotNull final XiniDocument document,
                                       final int iniSectionSeparator, @NotNull final DocumentNames names,
                                       @NotNull final Cancellation cancellation) {
        final PathReader.Reading reading = PathReader.section(section, document.level(), iniSectionSeparator,
                document.options().limits().maxPathDepth(), cancellation);
        final ModifierSet written = ModifierReader.read(section.modifiers()).set();
        if (reading.outcome() == PathReader.Outcome.PATH) {
            return new SectionInfo(names.section(Objects.requireNonNull(reading.path(), "section path")), true,
                    written.contains(XiniModifier.SECRET));
        }
        if (reading.outcome() == PathReader.Outcome.ROOT) {
            return new SectionInfo(XiniPath.root(), true, written.contains(XiniModifier.SECRET));
        }
        return new SectionInfo(XiniPath.root(), false, written.contains(XiniModifier.SECRET));
    }

    /**
     * Carries one section-number lookup value.
     *
     * @param prefix readable prefix or root placeholder
     * @param readable whether the header produced a path
     * @param writtenSecret whether the header writes {@code secret}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SectionInfo(@NotNull XiniPath prefix, boolean readable, boolean writtenSecret) {

        /**
         * Validates the path.
         *
         * @throws NullPointerException if {@code prefix} is {@code null}
         */
        private SectionInfo {
            Objects.requireNonNull(prefix, "prefix");
        }
    }

    /**
     * Carries mutable state confined to one item walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Accumulator {
        /**
         * Containing document.
         */
        @NotNull
        private final XiniDocument document;
        /**
         * Load-wide protective modifiers.
         */
        @NotNull
        private final LoadProtection protection;
        /**
         * Model names of the document.
         */
        @NotNull
        private final DocumentNames names;
        /**
         * Maximum output range count.
         */
        private final int cap;
        /**
         * Cooperative token.
         */
        @NotNull
        private final Cancellation cancellation;
        /**
         * Merged ranges in document order.
         */
        @NotNull
        private final List<Span> ranges = new ArrayList<>();
        /**
         * Whether the cap has not omitted a range.
         */
        private boolean complete = true;
        /**
         * Number of inspected entries.
         */
        private int inspected;

        /**
         * Stores one confined walk.
         *
         * @param document containing document
         * @param protection load-wide protective modifiers
         * @param names model names of the document
         * @param cap maximum output range count
         * @param cancellation cooperative token
         */
        private Accumulator(@NotNull final XiniDocument document, @NotNull final LoadProtection protection,
                            @NotNull final DocumentNames names, final int cap,
                            @NotNull final Cancellation cancellation) {
            this.document = document;
            this.protection = protection;
            this.names = names;
            this.cap = cap;
            this.cancellation = cancellation;
        }

        /**
         * Adds active file-definition literals whose symbol values feed a secret entry.
         *
         * <p>Only the literal token is masked: the directive name remains navigable and no value is decoded here. The
         * iterative pre-order walk preserves source order, which keeps the range accumulator sorted.
         *
         * @param syntax complete file syntax
         * @param active evaluated active-item index
         * @param secretFileSymbols names whose file definitions supply secret entry values
         */
        private void fileSymbolDefinitions(@NotNull final SyntaxNode syntax, @NotNull final ActiveItems active,
                                           @NotNull final Set<String> secretFileSymbols) {
            if (secretFileSymbols.isEmpty()) {
                return;
            }
            final ArrayDeque<SyntaxNode> pending = new ArrayDeque<>();
            pending.push(syntax);
            long visited = 0L;
            while (!pending.isEmpty() && this.complete) {
                if ((visited & 1_023L) == 0L) {
                    this.cancellation.checkCancelled();
                }
                visited++;
                final SyntaxNode current = pending.pop();
                if (current.kind().equals(XiniKind.DEFINE_DIRECTIVE.kind())) {
                    final DefineDirectiveView directive = new DefineDirectiveView(current);
                    final SyntaxToken name = directive.name();
                    if (name != null && secretFileSymbols.contains(name.text())
                            && active.isActive(name.range().start())) {
                        for (final SyntaxToken value : directive.body()) {
                            this.add(value.span());
                        }
                    }
                    continue;
                }
                for (int index = current.elementCount() - 1; index >= 0; index--) {
                    final SyntaxElement element = current.element(index);
                    if (element instanceof final SyntaxNode child) {
                        pending.push(child);
                    }
                }
            }
        }

        /**
         * Inspects one batch of entries sharing a section and activity state.
         *
         * @param entries entries to inspect
         * @param prefix readable prefix or root placeholder
         * @param readable whether the prefix is readable
         * @param sectionSecret whether the containing section positions every value as secret
         * @param foreignSectionSecret whether a foreign header positions non-local unreadable entries as secret
         * @param scope modifier scope selected for this activity state
         */
        private void entries(@NotNull final List<EntryView> entries, @NotNull final XiniPath prefix,
                             final boolean readable, final boolean sectionSecret, final boolean foreignSectionSecret,
                             @NotNull final ModifierScope scope) {
            for (final EntryView entry : entries) {
                if (!this.complete) {
                    return;
                }
                if ((this.inspected & 1_023) == 0) {
                    this.cancellation.checkCancelled();
                }
                this.inspected++;
                final ModifierSet own = ModifierReader.read(entry.modifiers()).set();
                boolean positioned = own.contains(XiniModifier.SECRET) || sectionSecret;
                boolean resolvedPath = false;
                if (!positioned && readable) {
                    final PathReader.Reading reading = PathReader.key(entry, this.document.level(),
                            this.document.options().limits().maxPathDepth(), this.cancellation);
                    if (reading.outcome() == PathReader.Outcome.PATH) {
                        final XiniPath relative = this.names.key(prefix,
                                Objects.requireNonNull(reading.path(), "entry path"));
                        final SectionPath sectionPath = SectionPath.of(prefix);
                        if (sectionPath.admits(relative, this.document.options().limits().maxPathDepth())) {
                            final ModifierSet local = scope.effective(sectionPath.key(relative), own);
                            resolvedPath = true;
                            positioned = local.contains(XiniModifier.SECRET)
                                    || (!local.contains(XiniModifier.LOCAL)
                                    && this.protection.at(sectionPath.key(relative)).contains(XiniModifier.SECRET));
                        }
                    }
                }
                if (!positioned && !resolvedPath) {
                    positioned = !own.contains(XiniModifier.LOCAL) && foreignSectionSecret;
                }
                if (positioned) {
                    this.add(entry);
                }
            }
        }

        /**
         * Inspects one function or check; a script block declares no key and is never secret.
         *
         * @param node item node
         * @param prefix readable prefix or root placeholder
         * @param readable whether the prefix is readable
         * @param sectionSecret whether the containing section makes every value secret
         * @param foreignSectionSecret whether a header of another file makes every non-local value secret
         * @param scope modifier scope selected for this activity state
         */
        private void script(@NotNull final SyntaxNode node, @NotNull final XiniPath prefix, final boolean readable,
                            final boolean sectionSecret, final boolean foreignSectionSecret,
                            @NotNull final ModifierScope scope) {
            final boolean function = node.kind().equals(XiniKind.FN_ITEM.kind());
            if (!function && !node.kind().equals(XiniKind.CHECK_ITEM.kind())) {
                return;
            }
            final ModifierSet own = scriptModifiers(node);
            final SyntaxToken name = function ? new FunctionItemView(node).nameToken()
                    : new CheckItemView(node).nameToken();
            boolean positioned = own.contains(XiniModifier.SECRET) || sectionSecret
                    || (!own.contains(XiniModifier.LOCAL) && foreignSectionSecret);
            if (!positioned && readable && function && name != null) {
                final XiniPath relative = this.names.key(prefix,
                        XiniPath.of(Normalizer.normalize(name.text(), Normalizer.Form.NFC)));
                final SectionPath sectionPath = SectionPath.of(prefix);
                if (sectionPath.admits(relative, this.document.options().limits().maxPathDepth())) {
                    final ModifierSet local = scope.effective(sectionPath.key(relative), own);
                    positioned = local.contains(XiniModifier.SECRET)
                            || (!local.contains(XiniModifier.LOCAL)
                            && this.protection.at(sectionPath.key(relative)).contains(XiniModifier.SECRET));
                }
            }
            if (!positioned) {
                return;
            }
            final SyntaxNode body = node.child(XiniKind.SCRIPT_BODY.kind());
            final int start = body != null ? body.range().start()
                    : name != null ? name.range().end() : node.range().start();
            final int end = lineEnd(this.document.text(), node.range().end(), this.cancellation);
            if (start < end) {
                this.add(Span.of(this.document.unit().id(), start, end));
            }
        }

        /**
         * Adds one secret-positioned entry through the end of its physical line.
         *
         * @param entry secret-positioned entry
         */
        private void add(@NotNull final EntryView entry) {
            final int start = rangeStart(entry);
            final int end = lineEnd(this.document.text(), entry.syntax().range().end(), this.cancellation);
            if (start < end) {
                this.add(Span.of(this.document.unit().id(), start, end));
            }
        }

        /**
         * Adds and merges one source-ordered secret range.
         *
         * @param next secret source range
         */
        private void add(@NotNull final Span next) {
            if (!this.ranges.isEmpty()) {
                final Span previous = this.ranges.getLast();
                if (next.start() <= previous.end()) {
                    this.ranges.set(this.ranges.size() - 1,
                            Span.of(previous.unit(), previous.start(), Math.max(previous.end(), next.end())));
                    return;
                }
            }
            if (this.ranges.size() == this.cap) {
                this.complete = false;
                return;
            }
            this.ranges.add(next);
        }

        /**
         * Returns whether no range was omitted by the cap.
         *
         * @return completeness flag
         */
        private boolean complete() {
            return this.complete;
        }

        /**
         * Returns the mutable merged range list owned by the accumulator.
         *
         * @return range list
         */
        @NotNull
        private List<Span> ranges() {
            return this.ranges;
        }
    }

    /**
     * Finds the beginning of an entry's maskable value position.
     *
     * @param entry secret-positioned entry
     * @return UTF-16 source offset
     */
    private static int rangeStart(@NotNull final EntryView entry) {
        final SyntaxToken delimiter = entry.delimiter();
        if (delimiter != null) {
            return delimiter.range().end();
        }
        int end = -1;
        if (entry.keyPath() != null) {
            end = Math.max(end, entry.keyPath().syntax().range().end());
        }
        if (entry.type() != null) {
            end = Math.max(end, entry.type().syntax().range().end());
        }
        final SyntaxNode modifiers = entry.syntax().child(XiniKind.MODIFIER_LIST.kind());
        if (modifiers != null) {
            end = Math.max(end, modifiers.range().end());
        }
        return end < 0 ? entry.syntax().range().end() : end;
    }

    /**
     * Finds the first physical line terminator at or behind an entry range.
     *
     * @param text complete source text
     * @param start first offset to inspect
     * @param cancellation cooperative token
     * @return terminator offset, or end of text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static int lineEnd(@NotNull final String text, final int start,
                               @NotNull final Cancellation cancellation) {
        final int first = Math.max(0, start);
        for (int index = first; index < text.length(); index++) {
            if (((index - first) & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final char current = text.charAt(index);
            if (current == '\n' || current == '\r') {
                return index;
            }
        }
        return text.length();
    }

    /**
     * Holds immutable masking ranges and whether the list is complete.
     *
     * @param ranges ascending, merged ranges
     * @param complete whether no range was omitted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Result(@NotNull List<Span> ranges, boolean complete) {
        /**
         * Defensively copies the range list.
         *
         * @throws NullPointerException if {@code ranges} or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Result {
            ranges = List.copyOf(Objects.requireNonNull(ranges, "ranges"));
        }
    }
}

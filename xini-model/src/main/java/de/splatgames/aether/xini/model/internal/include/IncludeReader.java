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

package de.splatgames.aether.xini.model.internal.include;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticSink;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.internal.IncludePathDiagnostics;
import de.splatgames.aether.xini.model.internal.condition.ConditionReader;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.library.LibraryModules;
import de.splatgames.aether.xini.model.load.IncludePathCheck;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.internal.FileScanner;
import de.splatgames.aether.xini.model.load.internal.IncludeLine;
import de.splatgames.aether.xini.model.load.internal.IncludeRouting;
import de.splatgames.aether.xini.model.load.internal.PrefixedRequest;
import de.splatgames.aether.xini.model.path.internal.QuotedText;
import de.splatgames.aether.xini.syntax.LevelDetection;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalGroupView;
import de.splatgames.aether.xini.syntax.view.directive.IncludeDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Reads direct and active conditional include directives from a valid XINI header.
 *
 * <p>A direct header error ends the scan as a recovery boundary. Well-formed conditional groups are evaluated with the
 * same options as the active-item query and walked iteratively; malformed, inactive, misplaced and frontend-limited
 * groups produce no request or include diagnostic. One reader belongs to one provider execution and retains only line
 * diagnostics keyed by source unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IncludeReader implements FileScanner {

    /**
     * Load options supplying the symbols and limits used for conditional evaluation.
     */
    @NotNull
    private final XiniLoadOptions options;
    /**
     * Line diagnostics retained in source order for each scanned unit.
     */
    @NotNull
    private final Map<SourceId, List<Diagnostic>> diagnostics = new HashMap<>();

    /**
     * Creates an empty execution-local reader using one load's authority and limits.
     *
     * @param options load options for conditional evaluation
     * @throws NullPointerException if {@code options} is {@code null}
     */
    IncludeReader(@NotNull final XiniLoadOptions options) {
        this.options = Objects.requireNonNull(options, "options");
    }

    /**
     * Scans direct header children and records accepted requests in source order.
     *
     * @param document parsed file
     * @param cancellation cooperative cancellation token
     * @return immutable accepted include lines
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Override
    public @Unmodifiable List<IncludeLine> scan(@NotNull final XiniDocument document,
                                                @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<IncludeLine> result = new ArrayList<>();
        final List<Diagnostic> reports = new ArrayList<>();
        this.diagnostics.put(document.unit().id(), reports);
        if (document.level() == XiniLevel.INI
                || document.detection().marker() == LevelDetection.MarkerState.UNSUPPORTED) {
            return List.of();
        }
        final FileView file = document.view();
        if (file == null) {
            return List.of();
        }
        final HeaderView header = file.header();
        if (header == null) {
            return List.of();
        }
        final long[] visited = {0L};
        final SyntaxNode headerSyntax = header.syntax();
        final boolean headerError = hasDirectError(headerSyntax, cancellation, visited);
        final SectionView root = file.rootSection();
        final boolean hasGroups = hasDirectGroup(headerSyntax, true, cancellation, visited)
                || (!headerError && root != null
                && hasDirectGroup(root.syntax(), false, cancellation, visited));
        ActiveItems active = null;
        int[] misplaced = new int[0];
        if (hasGroups && !ConditionReader.hasFrontendLimit(document, cancellation)) {
            final Diagnostics discarded = Diagnostics.builder()
                    .sink(DiagnosticSink.discarding()).retain(false).build();
            active = ConditionReader.read(document, this.options, discarded, cancellation);
            misplaced = ConditionReader.misplacedKeywords(document, cancellation);
        }
        final Scope scope = new Scope(LibraryModules.isAvailable(document.detection()), Set.of());
        if (!scanHeader(headerSyntax, scope, active, misplaced, reports, result, cancellation, visited)) {
            return List.copyOf(result);
        }
        if (root != null) {
            scanRoot(root.syntax(), scope, active, misplaced, reports, result, cancellation, visited);
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether a direct error child makes the header a recovery boundary.
     *
     * @param syntax header syntax
     * @param cancellation cooperative token
     * @param visited shared visited-element counter
     * @return whether a direct error child is present
     */
    private static boolean hasDirectError(@NotNull final SyntaxNode syntax,
                                          @NotNull final Cancellation cancellation,
                                          @NotNull final long[] visited) {
        for (int index = 0; index < syntax.elementCount(); index++) {
            visit(cancellation, visited);
            final SyntaxElement element = syntax.element(index);
            if (element instanceof final SyntaxNode child && child.kind().equals(XiniKind.ERROR.kind())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a syntax container has a direct conditional group before its recovery boundary.
     *
     * @param syntax header or root-section syntax
     * @param stopAtError whether a direct error ends inspection
     * @param cancellation cooperative token
     * @param visited shared visited-element counter
     * @return whether a direct conditional group is present
     */
    private static boolean hasDirectGroup(@NotNull final SyntaxNode syntax, final boolean stopAtError,
                                          @NotNull final Cancellation cancellation,
                                          @NotNull final long[] visited) {
        for (int index = 0; index < syntax.elementCount(); index++) {
            visit(cancellation, visited);
            final SyntaxElement element = syntax.element(index);
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            if (stopAtError && child.kind().equals(XiniKind.ERROR.kind())) {
                return false;
            }
            if (child.kind().equals(XiniKind.CONDITIONAL_GROUP.kind())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Scans direct header includes and conditionally descends into structural groups.
     *
     * @param syntax header syntax
     * @param scope version and registered prefixes of the scanned file
     * @param active evaluated item activity, or {@code null} when groups must remain unchecked
     * @param misplaced sorted misplaced keyword offsets
     * @param reports destination diagnostics
     * @param result destination include lines
     * @param cancellation cooperative token
     * @param visited shared visited-element counter
     * @return whether the header ended without a direct error child
     */
    private static boolean scanHeader(@NotNull final SyntaxNode syntax, @NotNull final Scope scope,
                                      @Nullable final ActiveItems active,
                                      @NotNull final int[] misplaced, @NotNull final List<Diagnostic> reports,
                                      @NotNull final List<IncludeLine> result,
                                      @NotNull final Cancellation cancellation, @NotNull final long[] visited) {
        for (int index = 0; index < syntax.elementCount(); index++) {
            visit(cancellation, visited);
            final SyntaxElement element = syntax.element(index);
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            if (child.kind().equals(XiniKind.ERROR.kind())) {
                return false;
            }
            if (child.kind().equals(XiniKind.INCLUDE_DIRECTIVE.kind())) {
                readInclude(new IncludeDirectiveView(child), scope, reports, result);
            } else if (child.kind().equals(XiniKind.CONDITIONAL_GROUP.kind())) {
                scanGroup(new ConditionalGroupView(child), scope, active, misplaced, reports, result,
                        cancellation, visited);
            }
        }
        return true;
    }

    /**
     * Scans direct conditional groups of the root section.
     *
     * @param syntax root-section syntax
     * @param scope version and registered prefixes of the scanned file
     * @param active evaluated item activity, or {@code null} when groups must remain unchecked
     * @param misplaced sorted misplaced keyword offsets
     * @param reports destination diagnostics
     * @param result destination include lines
     * @param cancellation cooperative token
     * @param visited shared visited-element counter
     */
    private static void scanRoot(@NotNull final SyntaxNode syntax, @NotNull final Scope scope,
                                 @Nullable final ActiveItems active,
                                 @NotNull final int[] misplaced, @NotNull final List<Diagnostic> reports,
                                 @NotNull final List<IncludeLine> result,
                                 @NotNull final Cancellation cancellation, @NotNull final long[] visited) {
        for (int index = 0; index < syntax.elementCount(); index++) {
            visit(cancellation, visited);
            final SyntaxElement element = syntax.element(index);
            if (element instanceof final SyntaxNode child
                    && child.kind().equals(XiniKind.CONDITIONAL_GROUP.kind())) {
                scanGroup(new ConditionalGroupView(child), scope, active, misplaced, reports, result,
                        cancellation, visited);
            }
        }
    }

    /**
     * Walks one well-formed conditional group iteratively in source order.
     *
     * @param group direct group
     * @param scope version and registered prefixes of the scanned file
     * @param active evaluated item activity, or {@code null} when the group must remain unchecked
     * @param misplaced sorted misplaced keyword offsets
     * @param reports destination diagnostics
     * @param result destination include lines
     * @param cancellation cooperative token
     * @param visited shared visited-element counter
     */
    private static void scanGroup(@NotNull final ConditionalGroupView group, @NotNull final Scope scope,
                                  @Nullable final ActiveItems active, @NotNull final int[] misplaced,
                                  @NotNull final List<Diagnostic> reports,
                                  @NotNull final List<IncludeLine> result,
                                  @NotNull final Cancellation cancellation, @NotNull final long[] visited) {
        if (active == null || !group.isWellFormed()) {
            return;
        }
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(group.syntax(), false));
        while (!stack.isEmpty()) {
            final Frame frame = stack.peek();
            if (frame.next >= frame.node.elementCount()) {
                stack.pop();
                continue;
            }
            visit(cancellation, visited);
            final SyntaxElement element = frame.node.element(frame.next);
            frame.next++;
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            if (!frame.branch) {
                if (ConditionalBranchView.TYPE.accepts(child.kind())) {
                    stack.push(new Frame(child, true));
                }
                continue;
            }
            if (child.kind().equals(XiniKind.INCLUDE_DIRECTIVE.kind())) {
                final IncludeDirectiveView include = new IncludeDirectiveView(child);
                final SyntaxToken keyword = include.keyword();
                if (keyword != null && active.isActive(keyword.range().start())
                        && !ConditionReader.isMisplaced(keyword, misplaced)) {
                    readInclude(include, scope, reports, result);
                }
            } else if (child.kind().equals(XiniKind.CONDITIONAL_GROUP.kind())) {
                final ConditionalGroupView nested = new ConditionalGroupView(child);
                if (nested.isWellFormed()) {
                    stack.push(new Frame(child, false));
                }
            }
        }
    }

    /**
     * Decodes, validates and retains one eligible include directive.
     *
     * @param view include view
     * @param scope version and registered prefixes of the scanned file
     * @param reports destination diagnostics
     * @param result destination include lines
     */
    private static void readInclude(@NotNull final IncludeDirectiveView view, @NotNull final Scope scope,
                                    @NotNull final List<Diagnostic> reports,
                                    @NotNull final List<IncludeLine> result) {
        final SyntaxToken path = view.path();
        if (path == null) {
            return;
        }
        final String written = decode(path, reports);
        if (written == null) {
            return;
        }
        final List<SyntaxToken> trailing = view.trailing();
        if (!trailing.isEmpty()) {
            final SyntaxToken first = trailing.getFirst();
            final Span span = first.span().cover(trailing.getLast().span());
            reports.add(Diagnostic.builder(XiniIncludeCodes.INCLUDE_OPTION_RESERVED,
                            XiniIncludeCodes.INCLUDE_OPTION_RESERVED.message(
                                    Arg.code("token", ModelReports.bounded(first.text()))))
                    .primary(span, null)
                    .build());
            return;
        }
        if (scope.version11()) {
            final PrefixedRequest prefixed = PrefixedRequest.classify(written, scope.prefixes());
            if (prefixed != null) {
                readPrefixed(view, path, prefixed, reports, result);
                return;
            }
        } else if (IncludeRouting.isReservedScheme(written)) {
            reports.add(IncludePathDiagnostics.reservedScheme(path.span()));
            return;
        }
        final IncludePathCheck checked = XiniResolvers.checkIncludePath(written);
        if (checked instanceof final IncludePathCheck.Rejected rejected) {
            reports.add(IncludePathDiagnostics.invalid(path.span(), rejected));
            return;
        }
        final IncludePathCheck.Accepted accepted = (IncludePathCheck.Accepted) checked;
        final Diagnostic portability = IncludePathDiagnostics.nonPortable(path.span(), accepted);
        if (portability != null) {
            reports.add(portability);
        }
        result.add(new IncludeLine(path.span(), accepted.written(), accepted.request(), view.isOptional()));
    }

    /**
     * Reports or retains one prefixed request of a file at version 1.1.
     *
     * <p>A library module and a request below a registered prefix become include lines; every other prefixed request
     * is an error, also under {@code #include?}, except the include of an always loaded module, which is a warning and
     * does nothing.
     *
     * @param view include view
     * @param path quoted path token
     * @param prefixed classification of the request
     * @param reports destination diagnostics
     * @param result destination include lines
     * @since 0.2.0
     */
    private static void readPrefixed(@NotNull final IncludeDirectiveView view, @NotNull final SyntaxToken path,
                                     @NotNull final PrefixedRequest prefixed,
                                     @NotNull final List<Diagnostic> reports,
                                     @NotNull final List<IncludeLine> result) {
        final Span span = path.span();
        switch (prefixed) {
            case final PrefixedRequest.Module module -> {
                final String request = LibraryModules.SCHEME + ':' + module.id();
                result.add(new IncludeLine(span, request, request, view.isOptional()));
            }
            case final PrefixedRequest.AlwaysLoaded loaded ->
                    reports.add(IncludePathDiagnostics.alwaysLoaded(span, loaded.id()));
            case final PrefixedRequest.UnknownModule unknown ->
                    reports.add(IncludePathDiagnostics.unknownModule(span, unknown.id()));
            case final PrefixedRequest.Malformed malformed ->
                    reports.add(IncludePathDiagnostics.malformedLibrary(span, malformed.request(),
                            malformed.module()));
            case final PrefixedRequest.UnknownPrefix unknown ->
                    reports.add(IncludePathDiagnostics.unknownPrefix(span, unknown.prefix(), unknown.help()));
            case final PrefixedRequest.Host host -> {
                final IncludePathCheck checked = XiniResolvers.checkIncludePath(host.rest());
                if (checked instanceof final IncludePathCheck.Rejected rejected) {
                    reports.add(IncludePathDiagnostics.invalid(span, rejected));
                    return;
                }
                final IncludePathCheck.Accepted accepted = (IncludePathCheck.Accepted) checked;
                if (accepted.form() != IncludePathCheck.Form.RELATIVE) {
                    reports.add(IncludePathDiagnostics.invalidBecause(span,
                            "a path below an include prefix is relative"));
                    return;
                }
                final String request = host.prefix() + ':' + accepted.request();
                result.add(new IncludeLine(span, host.prefix() + ':' + accepted.written(), request,
                        view.isOptional()));
            }
        }
    }

    /**
     * What the scan of one file needs to read a prefixed request.
     *
     * @param version11 whether the file is at language version 1.1 or later
     * @param prefixes prefixes the host registered
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Scope(boolean version11, @NotNull Set<String> prefixes) {
    }

    /**
     * Polls cancellation at the start of each block of 1,024 visited elements.
     *
     * @param cancellation cooperative token
     * @param visited one-element shared counter
     * @throws IllegalArgumentException if {@code visited} does not have exactly one element
     */
    private static void visit(@NotNull final Cancellation cancellation, @NotNull final long[] visited) {
        if (visited.length != 1) {
            throw new IllegalArgumentException("visited must have exactly one element");
        }
        if ((visited[0] & 1_023L) == 0L) {
            cancellation.checkCancelled();
        }
        visited[0]++;
    }

    /**
     * Returns line diagnostics collected for one source unit.
     *
     * @param unit source unit identity
     * @return immutable diagnostics in source order, or an empty list when the unit was not scanned
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    @Unmodifiable
    List<Diagnostic> diagnostics(@NotNull final SourceId unit) {
        Objects.requireNonNull(unit, "unit");
        final List<Diagnostic> found = this.diagnostics.get(unit);
        return found == null ? List.of() : List.copyOf(found);
    }

    /**
     * Decodes one accepted quote form and reports an unknown escape when necessary.
     *
     * @param path quoted path token
     * @param reports destination diagnostics
     * @return decoded path, or {@code null} after a decoding diagnostic
     */
    @Nullable
    private static String decode(@NotNull final SyntaxToken path, @NotNull final List<Diagnostic> reports) {
        final String text = path.text();
        if (path.kind().equals(XiniKind.RAW_STRING.kind())) {
            return text.substring(1, text.length() - 1);
        }
        final StringBuilder out = new StringBuilder(text.length() - 2);
        final int problem = QuotedText.decode(text, 1, text.length() - 1, out);
        if (problem < 0) {
            return out.toString();
        }
        final int start = path.span().start() + problem;
        final int escapedCodePoint = text.codePointAt(problem + 1);
        final int end = Math.min(path.span().end() - 1, start + 1 + Character.charCount(escapedCodePoint));
        final DiagnosticsSink sink = new DiagnosticsSink(reports);
        ModelReports.unknownEscape(sink.collector(), Span.of(path.span().unit(), start, end),
                TextFixes.backslash(path.span().unit(), text, path.span().start(), problem));
        sink.finish();
        return null;
    }

    /**
     * Decodes one path token without reporting.
     *
     * @param path quoted path token
     * @return decoded text, or {@code null} for a malformed escape
     */
    @Nullable
    private static String decodeWithoutReport(@NotNull final SyntaxToken path) {
        final String text = path.text();
        if (path.kind().equals(XiniKind.RAW_STRING.kind())) {
            return text.substring(1, text.length() - 1);
        }
        final StringBuilder out = new StringBuilder(text.length() - 2);
        return QuotedText.decode(text, 1, text.length() - 1, out) < 0 ? out.toString() : null;
    }

    /**
     * Holds one group or branch container during iterative conditional traversal.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * Syntax container.
         */
        @NotNull
        private final SyntaxNode node;
        /**
         * Whether the container is a branch whose includes are eligible.
         */
        private final boolean branch;
        /**
         * Next direct element index.
         */
        private int next;

        /**
         * Creates one traversal frame.
         *
         * @param node group or branch syntax
         * @param branch whether {@code node} is a branch
         */
        private Frame(@NotNull final SyntaxNode node, final boolean branch) {
            this.node = node;
            this.branch = branch;
        }
    }

    /**
     * Adapts a diagnostics collector to one retained list without duplicating diagnostic construction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DiagnosticsSink {

        /**
         * Temporary collector used by an existing report factory.
         */
        @NotNull
        private final de.splatgames.aether.nodes.diagnostic.report.Diagnostics collector =
                de.splatgames.aether.nodes.diagnostic.report.Diagnostics.create();
        /**
         * Destination list.
         */
        @NotNull
        private final List<Diagnostic> destination;

        /**
         * Creates an adapter over one destination.
         *
         * @param destination destination list
         */
        private DiagnosticsSink(@NotNull final List<Diagnostic> destination) {
            this.destination = destination;
        }

        /**
         * Returns the open temporary collector.
         *
         * @return collector used for one report
         */
        @NotNull
        private de.splatgames.aether.nodes.diagnostic.report.Diagnostics collector() {
            return this.collector;
        }

        /**
         * Finishes the collector and appends its diagnostic.
         */
        private void finish() {
            this.destination.addAll(this.collector.finish().all());
        }
    }
}

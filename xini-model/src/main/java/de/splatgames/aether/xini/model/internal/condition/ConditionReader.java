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

package de.splatgames.aether.xini.model.internal.condition;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.internal.merge.ModelProviders;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.syntax.diagnostic.MissingPieces;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalDirectiveView;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalGroupView;
import de.splatgames.aether.xini.syntax.view.directive.DefineDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.MessageDirectiveView;
import de.splatgames.aether.xini.syntax.view.directive.UndefDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Walks one XINI tree in document order to evaluate symbols, branches, and message directives.
 *
 * <p>Every group is decided at its opener before any branch body is visited. This prevents definitions inside a taken
 * body from leaking into a later elif condition. Parsing failures remain values and never escape from this helper.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConditionReader {

    /**
     * Codes whose structural, placement or authority meaning remains an error in inactive content.
     */
    @NotNull
    private static final Set<String> NOT_DEMOTABLE = Set.of(
            XiniSyntaxCodes.LIMIT_EXCEEDED.id(),
            XiniDirectiveCodes.MISPLACED_DIRECTIVE.id(),
            XiniDirectiveCodes.DIRECTIVE_IN_GROUP.id(),
            XiniDirectiveCodes.REPEATED_DIRECTIVE.id(),
            XiniPreprocessSyntaxCodes.BRANCH_WITHOUT_OPENER.id(),
            XiniPreprocessSyntaxCodes.BRANCH_AFTER_ELSE.id(),
            XiniPreprocessSyntaxCodes.UNCLOSED_GROUP.id(),
            XiniPreprocessSyntaxCodes.GROUPS_TOO_DEEP.id(),
            XiniPreprocessSyntaxCodes.UNDETERMINED_SECTION.id(),
            XiniTypeSyntaxCodes.UNIT_DECLARATION_AFTER_SECTION.id(),
            XiniPreprocessSyntaxCodes.DIRECTIVE_IN_VALUE.id());

    /**
     * Prevents construction of the static reader.
     */
    private ConditionReader() {
        throw new AssertionError("no instances");
    }

    /**
     * Evaluates one supported XINI document and forwards conditional parse diagnostics.
     *
     * <p>The symbol {@code xini.minor} has the minor version of the document's own marker.
     *
     * @param document parsed XINI document
     * @param options immutable load options
     * @param diagnostics active query collector
     * @param cancellation cooperative token
     * @return evaluated active-item result
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static ActiveItems read(@NotNull final XiniDocument document, @NotNull final XiniLoadOptions options,
                            @NotNull final Diagnostics diagnostics, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final ConditionReports reports = new ConditionReports(diagnostics, document.unit().name());
        // a marker that names no version has the minor -1
        final XiniSymbols versioned = options.symbols().withMinor(Math.max(0, document.detection().markerMinor()));
        final SymbolDirectives symbols = new SymbolDirectives(versioned, options.limits(), reports);
        final int[] misplaced = misplacedKeywords(document, cancellation);
        final List<ConditionResult> results = new ArrayList<>();
        final ArrayDeque<Frame> stack = new ArrayDeque<>();
        stack.push(new Frame(document.syntax().root(), -1, true, null));
        int groups = 0;
        int visited = 0;
        while (!stack.isEmpty()) {
            if ((visited & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final Frame frame = stack.peek();
            if (frame.next == frame.node.elementCount()) {
                stack.pop();
                continue;
            }
            final SyntaxElement element = frame.node.element(frame.next);
            frame.next++;
            visited++;
            if (!(element instanceof final SyntaxNode child)) {
                continue;
            }
            final XiniKind kind = XiniKind.of(child.kind());
            if (kind == XiniKind.DEFINE_DIRECTIVE) {
                final DefineDirectiveView directive = new DefineDirectiveView(child);
                if (frame.active && directive.isWellFormed() && !isMisplaced(directive.keyword(), misplaced)) {
                    symbols.define(directive);
                }
                continue;
            }
            if (kind == XiniKind.UNDEF_DIRECTIVE) {
                final UndefDirectiveView directive = new UndefDirectiveView(child);
                if (frame.active && directive.isWellFormed() && !isMisplaced(directive.keyword(), misplaced)) {
                    symbols.undef(directive);
                }
                continue;
            }
            if (kind == XiniKind.ERROR_DIRECTIVE || kind == XiniKind.WARNING_DIRECTIVE) {
                final MessageDirectiveView directive = new MessageDirectiveView(child);
                if (frame.active && directive.isWellFormed()) {
                    reports.messageDirective(directive);
                }
                continue;
            }
            if (kind == XiniKind.CONDITIONAL_GROUP) {
                final GroupDecision decision = decide(document, new ConditionalGroupView(child), frame.active,
                        frame.enclosingBranch, groups, symbols, reports, cancellation);
                groups++;
                stack.push(new Frame(child, frame.enclosingBranch, frame.active, decision.results));
                continue;
            }
            if (kind == XiniKind.IF_BRANCH || kind == XiniKind.ELIF_BRANCH || kind == XiniKind.ELSE_BRANCH) {
                if (frame.branchResults == null || frame.branchCursor >= frame.branchResults.size()) {
                    continue;
                }
                final ConditionResult result = frame.branchResults.get(frame.branchCursor);
                frame.branchCursor++;
                final int branchIndex = results.size();
                results.add(result);
                stack.push(new Frame(child, branchIndex, frame.active && result.isActive(), null));
                continue;
            }
            if (kind == XiniKind.FILE || kind == XiniKind.HEADER || kind == XiniKind.ROOT_SECTION
                    || kind == XiniKind.SECTION) {
                stack.push(new Frame(child, frame.enclosingBranch, frame.active, null));
            }
        }
        final ActiveItems active = ActiveItems.of(symbols.finish(), results, true);
        forward(document, reports, cancellation, active);
        return active;
    }

    /**
     * Forwards withheld parse diagnostics unchanged up to the finite provider cap when evaluation cannot run.
     *
     * @param document parsed document
     * @param diagnostics active query collector
     * @param cancellation cooperative token
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static void forwardUnchanged(@NotNull final XiniDocument document, @NotNull final Diagnostics diagnostics,
                                 @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final ConditionReports reports = new ConditionReports(diagnostics, document.unit().name());
        final ConditionalRegions regions = ConditionalRegions.of(document, cancellation);
        int index = 0;
        for (final Diagnostic diagnostic : document.diagnostics()) {
            if (index == ModelProviders.MAX_FORWARDED) {
                break;
            }
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            if (regions.withholds(diagnostic)) {
                reports.unchanged(diagnostic);
            }
            index++;
        }
    }

    /**
     * Reports whether a lexer or parser resource limit cut a document tree.
     *
     * @param document parsed document
     * @param cancellation cooperative token
     * @return whether a frontend limit diagnostic is present
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public static boolean hasFrontendLimit(@NotNull final XiniDocument document,
                                    @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(cancellation, "cancellation");
        int index = 0;
        for (final Diagnostic diagnostic : document.diagnostics()) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            if (diagnostic.code() == XiniSyntaxCodes.LIMIT_EXCEEDED) {
                return true;
            }
            index++;
        }
        return false;
    }

    /**
     * Tells whether a directive form tests one symbol instead of a condition.
     *
     * @param form directive form
     * @return whether the form is {@code #ifdef}, {@code #ifndef}, {@code #elifdef} or {@code #elifndef}
     * @since 0.2.0
     */
    private static boolean isSymbolForm(@NotNull final ConditionalDirectiveView.Form form) {
        return form == ConditionalDirectiveView.Form.IFDEF || form == ConditionalDirectiveView.Form.IFNDEF
                || form == ConditionalDirectiveView.Form.ELIFDEF || form == ConditionalDirectiveView.Form.ELIFNDEF;
    }

    /**
     * Decides every branch of one group before any branch body is visited.
     *
     * <p>Static validation uses the symbols present at the group's opener for every condition. A definition in a branch
     * therefore does not affect validation of a sibling {@code #elif}, even when the defining branch is taken.
     *
     * @param document parsed source document
     * @param group conditional group
     * @param active whether all enclosing branches are active
     * @param parent enclosing branch result index
     * @param number document-order group number
     * @param symbols current symbols at the opener
     * @param reports shared diagnostics
     * @param cancellation cooperative token
     * @return immutable branch decisions
     */
    @NotNull
    private static GroupDecision decide(@NotNull final XiniDocument document,
                                        @NotNull final ConditionalGroupView group, final boolean active,
                                        final int parent, final int number, @NotNull final SymbolDirectives symbols,
                                        @NotNull final ConditionReports reports,
                                        @NotNull final Cancellation cancellation) {
        final List<ConditionalBranchView> branches = group.branches();
        if (!active) {
            return results(document, branches, ConditionResult.Outcome.NOT_EVALUATED, number, parent, cancellation);
        }
        if (!group.isWellFormed()) {
            return results(document, branches, ConditionResult.Outcome.ERROR, number, parent, cancellation);
        }
        boolean valid = true;
        for (final ConditionalBranchView branch : branches) {
            cancellation.checkCancelled();
            final ConditionalDirectiveView directive = Objects.requireNonNull(branch.directive(), "directive");
            final ConditionalDirectiveView.Form form = Objects.requireNonNull(directive.form(), "form");
            if (isSymbolForm(form)) {
                final SyntaxToken token = directive.symbol();
                if (token == null || !token.kind().equals(XiniKind.DIRECTIVE_ARGUMENT.kind())
                        || !de.splatgames.aether.xini.model.condition.XiniSymbols.isValidName(token.text())) {
                    if (token != null) {
                        reports.invalidName(token);
                    }
                    valid = false;
                }
            } else if (form == ConditionalDirectiveView.Form.IF || form == ConditionalDirectiveView.Form.ELIF) {
                valid &= ConditionEvaluator.check(Objects.requireNonNull(directive.condition(), "condition"),
                        symbols, reports, cancellation);
            }
        }
        if (!valid) {
            return results(document, branches, ConditionResult.Outcome.ERROR, number, parent, cancellation);
        }
        final List<ConditionResult.Outcome> outcomes = new ArrayList<>(branches.size());
        boolean taken = false;
        boolean failed = false;
        for (int index = 0; index < branches.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final ConditionalBranchView branch = branches.get(index);
            if (taken) {
                outcomes.add(ConditionResult.Outcome.NOT_TAKEN);
                continue;
            }
            final ConditionalDirectiveView directive = Objects.requireNonNull(branch.directive(), "directive");
            final ConditionalDirectiveView.Form form = Objects.requireNonNull(directive.form(), "form");
            final ConditionEvaluator.Verdict verdict;
            if (isSymbolForm(form)) {
                final String name = Objects.requireNonNull(directive.symbol(), "symbol").text();
                final boolean defined = symbols.isDefined(name);
                verdict = defined == (form == ConditionalDirectiveView.Form.IFDEF
                        || form == ConditionalDirectiveView.Form.ELIFDEF)
                        ? ConditionEvaluator.Verdict.TRUE : ConditionEvaluator.Verdict.FALSE;
            } else if (form == ConditionalDirectiveView.Form.ELSE) {
                verdict = ConditionEvaluator.Verdict.TRUE;
            } else {
                verdict = ConditionEvaluator.evaluate(Objects.requireNonNull(directive.condition(), "condition"),
                        symbols, reports, cancellation);
            }
            if (verdict == ConditionEvaluator.Verdict.ERROR) {
                failed = true;
                break;
            }
            if (verdict == ConditionEvaluator.Verdict.TRUE) {
                outcomes.add(ConditionResult.Outcome.TAKEN);
                taken = true;
            } else {
                outcomes.add(ConditionResult.Outcome.NOT_TAKEN);
            }
        }
        if (failed) {
            return results(document, branches, ConditionResult.Outcome.ERROR, number, parent, cancellation);
        }
        final List<ConditionResult> result = new ArrayList<>(branches.size());
        for (int index = 0; index < branches.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            result.add(result(document, branches.get(index), outcomes.get(index), number, parent, cancellation));
        }
        return new GroupDecision(List.copyOf(result));
    }

    /**
     * Creates equal outcomes for every recovered or unevaluated branch.
     *
     * @param document parsed source document
     * @param branches branches in source order
     * @param outcome shared outcome
     * @param group group number
     * @param parent enclosing branch index
     * @param cancellation cooperative token
     * @return immutable decision
     */
    @NotNull
    private static GroupDecision results(@NotNull final XiniDocument document,
                                         @NotNull final List<ConditionalBranchView> branches,
                                         @NotNull final ConditionResult.Outcome outcome,
                                         final int group, final int parent,
                                         @NotNull final Cancellation cancellation) {
        final List<ConditionResult> result = new ArrayList<>(branches.size());
        for (int index = 0; index < branches.size(); index++) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            result.add(result(document, branches.get(index), outcome, group, parent, cancellation));
        }
        return new GroupDecision(List.copyOf(result));
    }

    /**
     * Creates one source-ranged branch result.
     *
     * @param document parsed source document
     * @param branch branch view
     * @param outcome branch outcome
     * @param group group number
     * @param parent enclosing branch index
     * @param cancellation cooperative token
     * @return immutable branch result
     */
    @NotNull
    private static ConditionResult result(@NotNull final XiniDocument document,
                                          @NotNull final ConditionalBranchView branch,
                                          @NotNull final ConditionResult.Outcome outcome, final int group,
                                          final int parent, @NotNull final Cancellation cancellation) {
        final ConditionalDirectiveView directive = branch.directive();
        final TextRange directiveRange = directive == null
                ? TextRange.empty(branch.syntax().range().start()) : directive.syntax().range();
        return ConditionResult.of(directiveRange,
                TextRange.of(ConditionalRegions.bodyStart(document, branch, directive, cancellation),
                        ConditionalRegions.bodyEnd(branch)), branch.branchKind(), outcome, group, parent);
    }

    /**
     * Forwards withheld diagnostics up to the finite provider cap, demoting eligible errors in inactive bodies.
     *
     * @param document parsed document
     * @param reports shared diagnostics
     * @param cancellation cooperative token
     * @param active evaluated active items
     */
    private static void forward(@NotNull final XiniDocument document, @NotNull final ConditionReports reports,
                                @NotNull final Cancellation cancellation, @NotNull final ActiveItems active) {
        final ConditionalRegions regions = ConditionalRegions.of(document, cancellation);
        final String text = document.unit().text().asString();
        int index = 0;
        for (final Diagnostic diagnostic : document.diagnostics()) {
            if (index == ModelProviders.MAX_FORWARDED) {
                break;
            }
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            if (regions.withholds(diagnostic)) {
                if (MissingPieces.counts(diagnostic, active::isActive) || !isDemotable(diagnostic, text)) {
                    reports.unchanged(diagnostic);
                } else {
                    reports.demoted(diagnostic);
                }
            }
            index++;
        }
    }

    /**
     * Reports whether an inactive syntax error may become the inactive-branch warning.
     *
     * @param diagnostic original diagnostic
     * @param text text of the document
     * @return whether demotion is permitted
     */
    private static boolean isDemotable(@NotNull final Diagnostic diagnostic, @NotNull final String text) {
        return diagnostic.severity() == Severity.ERROR && diagnostic.code() != null
                && diagnostic.code().id().startsWith("XINI")
                && !NOT_DEMOTABLE.contains(diagnostic.code().id())
                && !isLaterBranch(diagnostic, text);
    }

    /**
     * Reports whether a diagnostic refuses {@code #elifdef} or {@code #elifndef} in a file of version 1.0.
     *
     * <p>Such a line divides a group from version 1.1 on. Skipping it in a left-out branch would add the lines behind
     * it to that branch and drop them without an error.
     *
     * @param diagnostic original diagnostic
     * @param text text of the document
     * @return whether the diagnostic reports one of the two names
     * @since 0.2.0
     */
    private static boolean isLaterBranch(@NotNull final Diagnostic diagnostic, @NotNull final String text) {
        final Span anchor = diagnostic.anchorSpan();
        return diagnostic.code() == XiniDirectiveCodes.RESERVED_DIRECTIVE && anchor != null
                && (text.startsWith("#elifdef", anchor.start()) || text.startsWith("#elifndef", anchor.start()));
    }

    /**
     * Collects parser-owned placement anchors in sorted order.
     *
     * @param document parsed document
     * @param cancellation cooperative token
     * @return sorted keyword-start offsets
     */
    @NotNull
    public static int[] misplacedKeywords(@NotNull final XiniDocument document,
                                   @NotNull final Cancellation cancellation) {
        final Set<Integer> offsets = new TreeSet<>();
        int index = 0;
        for (final Diagnostic diagnostic : document.diagnostics()) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            final Span anchor = diagnostic.anchorSpan();
            if (diagnostic.code() == XiniDirectiveCodes.MISPLACED_DIRECTIVE && anchor != null) {
                offsets.add(anchor.start());
            }
            index++;
        }
        final int[] result = new int[offsets.size()];
        index = 0;
        for (final int offset : offsets) {
            if ((index & 1_023) == 0) {
                cancellation.checkCancelled();
            }
            result[index] = offset;
            index++;
        }
        return result;
    }

    /**
     * Reports whether a directive keyword carries a parser placement error.
     *
     * @param keyword keyword token, or {@code null}
     * @param misplaced sorted misplaced keyword offsets
     * @return whether the directive has no effect
     */
    public static boolean isMisplaced(@Nullable final SyntaxToken keyword,
                               @NotNull final int[] misplaced) {
        return keyword == null || Arrays.binarySearch(misplaced, keyword.range().start()) >= 0;
    }

    /**
     * Holds one iterative syntax-container state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * Container syntax node.
         */
        @NotNull
        private final SyntaxNode node;
        /**
         * Enclosing branch result index.
         */
        private final int enclosingBranch;
        /**
         * Whether this container contributes active directives.
         */
        private final boolean active;
        /**
         * Precomputed direct branch results for a group frame.
         */
        @Nullable
        private final List<ConditionResult> branchResults;
        /**
         * Next syntax child index.
         */
        private int next;
        /**
         * Next branch-result index within a group frame.
         */
        private int branchCursor;

        /**
         * Creates one container frame.
         *
         * @param node container node
         * @param enclosingBranch enclosing branch result index
         * @param active active-state flag
         * @param branchResults direct branch results, or {@code null}
         */
        private Frame(@NotNull final SyntaxNode node, final int enclosingBranch, final boolean active,
                      @Nullable final List<ConditionResult> branchResults) {
            this.node = node;
            this.enclosingBranch = enclosingBranch;
            this.active = active;
            this.branchResults = branchResults;
        }
    }

    /**
     * Carries branch results decided at one group opener.
     *
     * @param results branch results in source order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record GroupDecision(@NotNull List<ConditionResult> results) {
    }
}

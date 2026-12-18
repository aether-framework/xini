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

package de.splatgames.aether.xini.architecture;

import com.sun.source.doctree.AttributeTree;
import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.doctree.EndElementTree;
import com.sun.source.doctree.ErroneousTree;
import com.sun.source.doctree.ParamTree;
import com.sun.source.doctree.ReferenceTree;
import com.sun.source.doctree.ReturnTree;
import com.sun.source.doctree.StartElementTree;
import com.sun.source.doctree.TextTree;
import com.sun.source.doctree.ThrowsTree;
import com.sun.source.tree.ClassTree;
import com.sun.source.tree.ExpressionTree;
import com.sun.source.tree.ImportTree;
import com.sun.source.tree.LiteralTree;
import com.sun.source.tree.MethodTree;
import com.sun.source.tree.NewClassTree;
import com.sun.source.tree.Tree;
import com.sun.source.tree.VariableTree;
import com.sun.source.util.DocTreeScanner;
import com.sun.source.util.TreePath;
import com.sun.source.util.TreePathScanner;
import com.sun.source.util.TreeScanner;
import de.splatgames.aether.xini.architecture.support.CodeEnums;
import de.splatgames.aether.xini.architecture.support.Declarations;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.JavaNames;
import de.splatgames.aether.xini.architecture.support.JavaSources;
import de.splatgames.aether.xini.architecture.support.JavadocScanner;
import de.splatgames.aether.xini.architecture.support.JavadocScanner.Prose;
import de.splatgames.aether.xini.architecture.support.ModuleMap;
import de.splatgames.aether.xini.architecture.support.ModuleMap.ModuleSpec;
import de.splatgames.aether.xini.architecture.support.NodesArtifacts;
import de.splatgames.aether.xini.architecture.support.NodesCodes;
import de.splatgames.aether.xini.architecture.support.ParsedSource;
import de.splatgames.aether.xini.architecture.support.References;
import de.splatgames.aether.xini.architecture.support.References.Origin;
import de.splatgames.aether.xini.architecture.support.References.Reference;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.architecture.support.SourceFile;
import de.splatgames.aether.xini.architecture.support.SourceSet;
import de.splatgames.aether.xini.architecture.support.SyntheticRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Enforces mechanically decidable JavaDoc wording, linking and markup rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JavadocStyleTest {

    /**
     * Natural-language emoji ranges rejected from prose.
     */
    private static final Pattern EMOJI = Pattern.compile(
            "[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}]");
    /**
     * Case-sensitive first-person wording pattern.
     */
    private static final Pattern FIRST_PERSON = Pattern.compile(
            "(?<![\\w/-])(?:I(?:'(?:m|ll|ve|d))?|[Ww]e(?:'(?:ve|ll|d|re))?|[Uu]s|[Oo]urs?|[Mm]y|[Ll]et's)"
                    + "(?![\\w/'-])");
    /**
     * Self-referential documentation wording pattern.
     *
     * <p>A configured phrase remains a match when ordinary prose continues after its final term.
     */
    private static final Pattern SELF_REFERENCE = Pattern.compile(
            "(?<![\\w-])(?:this (?:documentation|javadoc|comment|class|interface|enum|record|annotation|method|"
                    + "constructor|field|package)|as (?:mentioned|noted|described|stated) "
                    + "(?:above|below|earlier)|"
                    + "see (?:above|below)|note to (?:self|the reader))(?![\\w-])",
            Pattern.CASE_INSENSITIVE);
    /**
     * Unfinished-work marker pattern.
     */
    private static final Pattern MARKERS = Pattern.compile("(?<![\\w-])(?:TODO|FIXME|XXX)(?![\\w-])");
    /**
     * Historical-change wording pattern.
     */
    private static final Pattern HISTORY = Pattern.compile(
            "(?<![\\w-])(?:used to (?:be|read|say|have)|previously|formerly|in an earlier|"
                    + "before this (?:commit|change|release)|no longer (?:reads|said)|"
                    + "has been (?:renamed|moved) from|was renamed)(?![\\w-])",
            Pattern.CASE_INSENSITIVE);
    /**
     * Uncertain wording pattern.
     */
    private static final Pattern HEDGING = Pattern.compile(
            "(?<![\\w-])(?:probably|presumably|arguably|it seems|apparently|for some reason|somehow|"
                    + "might be why|should work)(?![\\w-])",
            Pattern.CASE_INSENSITIVE);
    /**
     * XINI or framework diagnostic code mention pattern.
     */
    private static final Pattern DIAGNOSTIC_CODE =
            Pattern.compile("(?<![A-Za-z0-9])(?:XINI|AN)\\d{4}(?![0-9])");
    /**
     * Tag-description words that start sentence-style prose.
     */
    private static final Pattern SENTENCE_START = Pattern.compile(
            "^(The|A|An|If|When|Whether|True|False|Returns|Return|This|These|Must|Should|Will|Never|Always|"
                    + "Optional|Non|Any|All|Each|Every|Some|Is|Are|Not|Null)(?=$|[^A-Za-z])");

    /**
     * Report for the real repository, initialized before test methods run.
     */
    @NotNull
    private Report report = Report.empty();

    /**
     * Framework code inventory used by the real-repository scan.
     */
    @NotNull
    private NodesCodes nodesCodes = NodesCodes.load(List.of(), JavadocStyleTest.class.getClassLoader());

    /**
     * Scans the real repository once for all component assertions.
     */
    @BeforeAll
    void scanRepository() {
        this.nodesCodes = NodesCodes.ofClassPath(JavadocStyleTest.class.getClassLoader());
        this.report = scan(Repository.current(), this.nodesCodes.declared());
    }

    @Test
    @DisplayName("JavaDoc prose contains no emoji")
    void proseContainsNoEmoji() {
        assertThat(this.report.emoji()).as("JavaDoc emoji").isEmpty();
    }

    @Test
    @DisplayName("JavaDoc prose stays in the third person")
    void proseStaysInThirdPerson() {
        assertThat(this.report.firstPerson()).as("first-person JavaDoc").isEmpty();
    }

    @Test
    @DisplayName("JavaDoc declarations do not refer to their own documentation text")
    void proseAvoidsSelfReference() {
        assertThat(this.report.selfReference()).as("self-referential JavaDoc").isEmpty();
    }

    @Test
    @DisplayName("JavaDoc contains no unfinished-work markers")
    void proseContainsNoMarkers() {
        assertThat(this.report.markers()).as("JavaDoc markers").isEmpty();
    }

    @Test
    @DisplayName("JavaDoc specifies current behavior rather than change history")
    void proseContainsNoHistory() {
        assertThat(this.report.history()).as("historical JavaDoc").isEmpty();
    }

    @Test
    @DisplayName("JavaDoc makes definite claims rather than hedging")
    void proseContainsNoHedging() {
        assertThat(this.report.hedging()).as("hedging JavaDoc").isEmpty();
    }

    @Test
    @DisplayName("every diagnostic code named in JavaDoc is declared in its code space")
    void diagnosticCodesExist() {
        assertThat(this.report.diagnosticCodes())
                .as("unknown diagnostic code mentions; unavailable code enums: %s; enum loading problems: %s",
                        this.nodesCodes.absent(), this.nodesCodes.problems())
                .isEmpty();
    }

    @Test
    @DisplayName("published JavaDoc does not link to inaccessible types")
    void publishedLinksAreAccessible() {
        assertThat(this.report.inaccessibleLinks()).as("inaccessible JavaDoc links").isEmpty();
    }

    @Test
    @DisplayName("cross-module imports are not retained only for JavaDoc")
    void crossModuleImportsAreUsedInCode() {
        assertThat(this.report.javadocOnlyImports()).as("JavaDoc-only imports").isEmpty();
    }

    @Test
    @DisplayName("JavaDoc summaries, markup, descriptions and block-tag order follow the project form")
    void javadocFormIsConsistent() {
        assertThat(this.report.form()).as("JavaDoc form violations").isEmpty();
    }

    @Test
    @DisplayName("a JavaDoc comment stands on lines of its own")
    void commentsUseTheThreeLineForm() {
        assertThat(this.report.layout()).as("JavaDoc layout violations").isEmpty();
    }

    /**
     * Scans all source JavaDoc with declaration indexes and diagnostic-code declarations.
     *
     * @param repository repository to inspect
     * @param frameworkCodes declared framework diagnostic ids
     * @return immutable component report
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Report scan(@NotNull final Repository repository, @NotNull final Set<String> frameworkCodes) {
        Objects.requireNonNull(repository, "repository");
        Objects.requireNonNull(frameworkCodes, "frameworkCodes");
        final MutableReport findings = new MutableReport();
        final Set<String> declaredCodes = declaredDiagnosticCodes(repository);
        final Map<String, Boolean> typeIndex = publishedTypeIndex(repository);
        JavaSources.forEach(repository, (@NotNull final SourceFile file) -> true,
                (@NotNull final ParsedSource source) ->
                        scanSource(source, declaredCodes, frameworkCodes, typeIndex, findings));
        return findings.freeze();
    }

    /**
     * Collects XINI codes from string literals nested in enum constant arguments.
     *
     * <p>{@link CodeEnums#discover(List, Findings)} performs the corresponding discovery from compiled class files. The
     * scans remain separate because this source pass validates JavaDoc before compiled output is loaded.
     *
     * @param repository repository to inspect
     * @return immutable declared-code set
     */
    @NotNull
    private static Set<String> declaredDiagnosticCodes(@NotNull final Repository repository) {
        final Set<String> result = new LinkedHashSet<>();
        JavaSources.forEach(repository, JavadocStyleTest::isPublishedMainSource,
                (@NotNull final ParsedSource source) -> new TreePathScanner<Void, Void>() {
                    /* Collects code strings from matching enum constants. */
                    @Override
                    @Nullable
                    public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                        if (node.getKind() == Tree.Kind.ENUM && implementsDiagnosticCode(node)) {
                            for (final Tree member : node.getMembers()) {
                                if (member instanceof final VariableTree variable
                                        && Declarations.isEnumConstant(variable, node)
                                        && variable.getInitializer() instanceof final NewClassTree creation) {
                                    collectCodeLiterals(creation.getArguments(), result);
                                }
                            }
                        }
                        return super.visitClass(node, unused);
                    }
                }.scan(source.unit(), null));
        return Set.copyOf(result);
    }

    /**
     * Collects exact code-id literals without entering anonymous constant class bodies.
     *
     * @param arguments enum constant arguments
     * @param destination declared-code destination
     */
    private static void collectCodeLiterals(@NotNull final List<? extends ExpressionTree> arguments,
                                            @NotNull final Set<String> destination) {
        new TreeScanner<Void, Void>() {
            /* Records an exact XINI code literal. */
            @Override
            @Nullable
            public Void visitLiteral(@NotNull final LiteralTree node, @Nullable final Void unused) {
                if (node.getValue() instanceof final String value && value.matches("XINI\\d{4}")) {
                    destination.add(value);
                }
                return super.visitLiteral(node, unused);
            }

            /* Descends into constructor arguments but excludes an anonymous class body. */
            @Override
            @Nullable
            public Void visitNewClass(@NotNull final NewClassTree node, @Nullable final Void unused) {
                return this.scan(node.getArguments(), unused);
            }
        }.scan(arguments, null);
    }

    /**
     * Reports whether an enum implements a diagnostic code declaration interface.
     *
     * @param type enum declaration
     * @return {@code true} when a supported marker interface is present
     */
    private static boolean implementsDiagnosticCode(@NotNull final ClassTree type) {
        for (final Tree implemented : type.getImplementsClause()) {
            final String name = JavaNames.qualifiedName(implemented);
            if (name != null) {
                final String simple = JavaNames.simpleName(name);
                if ("CodeDeclaration".equals(simple) || "DiagnosticCode".equals(simple)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Builds qualified type visibility for published production modules.
     *
     * @param repository repository to inspect
     * @return insertion-ordered type visibility index
     */
    @NotNull
    private static Map<String, Boolean> publishedTypeIndex(@NotNull final Repository repository) {
        final Map<String, Boolean> result = new LinkedHashMap<>();
        JavaSources.forEach(repository, JavadocStyleTest::isPublishedMainSource,
                (@NotNull final ParsedSource source) -> new TreePathScanner<Void, Void>() {
                    /* Indexes member and top-level types. */
                    @Override
                    @Nullable
                    public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                        final TreePath path = this.getCurrentPath();
                        if (Declarations.isMemberOrTopLevel(path)) {
                            result.put(Declarations.qualifiedTypeName(path, source.packageName()),
                                    Declarations.isPublished(path));
                        }
                        return super.visitClass(node, unused);
                    }
                }.scan(source.unit(), null));
        return Map.copyOf(result);
    }

    /**
     * Selects production sources belonging to a published module with sources.
     *
     * @param file candidate source
     * @return {@code true} when published-link indexing applies
     */
    private static boolean isPublishedMainSource(@NotNull final SourceFile file) {
        if (file.set() != SourceSet.MAIN || !ModuleMap.hasSources(file.module())) {
            return false;
        }
        final ModuleSpec module = ModuleMap.find(file.module());
        return module != null && module.published();
    }

    /**
     * Checks comments and JavaDoc-only imports in one compilation unit.
     *
     * @param source parsed source
     * @param declaredCodes declared XINI diagnostic codes
     * @param frameworkCodes declared framework diagnostic codes
     * @param typeIndex published-module type visibility
     * @param findings mutable findings
     */
    private static void scanSource(@NotNull final ParsedSource source, @NotNull final Set<String> declaredCodes,
                                   @NotNull final Set<String> frameworkCodes,
                                   @NotNull final Map<String, Boolean> typeIndex,
                                   @NotNull final MutableReport findings) {
        checkJavadocOnlyImports(source, findings.javadocOnlyImports);
        final String sourceText;
        try {
            sourceText = source.unit().getSourceFile().getCharContent(true).toString();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + source.file().path(), exception);
        }
        final BiConsumer<TreePath, DocCommentTree> action =
                (@NotNull final TreePath path, @NotNull final DocCommentTree comment) ->
                        checkComment(source, sourceText, path, comment, declaredCodes, frameworkCodes,
                                typeIndex, findings);
        if (source.unit().getPackage() != null) {
            final TreePath packagePath = new TreePath(new TreePath(source.unit()), source.unit().getPackage());
            final DocCommentTree comment = source.docComment(packagePath);
            if (comment != null) {
                action.accept(packagePath, comment);
            }
        }
        new TreePathScanner<Void, Void>() {
            /* Checks JavaDoc attached to a type declaration. */
            @Override
            @Nullable
            public Void visitClass(@NotNull final ClassTree node, @Nullable final Void unused) {
                this.checkCurrent();
                return super.visitClass(node, unused);
            }

            /* Checks JavaDoc attached to a method or constructor. */
            @Override
            @Nullable
            public Void visitMethod(@NotNull final MethodTree node, @Nullable final Void unused) {
                this.checkCurrent();
                return super.visitMethod(node, unused);
            }

            /* Checks JavaDoc attached to a field, constant or component. */
            @Override
            @Nullable
            public Void visitVariable(@NotNull final VariableTree node, @Nullable final Void unused) {
                this.checkCurrent();
                return super.visitVariable(node, unused);
            }

            /**
             * Processes the current declaration when it has an attached comment.
             */
            private void checkCurrent() {
                final TreePath path = this.getCurrentPath();
                final DocCommentTree comment = source.docComment(path);
                if (comment != null) {
                    action.accept(path, comment);
                }
            }
        }.scan(source.unit(), null);
    }

    /**
     * Checks every style category for one attached comment.
     *
     * @param source parsed source
     * @param sourceText complete source text
     * @param path declaration or package path
     * @param comment attached comment
     * @param declaredCodes declared XINI diagnostic codes
     * @param frameworkCodes declared framework diagnostic codes
     * @param typeIndex published-module type visibility
     * @param findings mutable findings
     */
    private static void checkComment(@NotNull final ParsedSource source, @NotNull final String sourceText,
                                     @NotNull final TreePath path, @NotNull final DocCommentTree comment,
                                     @NotNull final Set<String> declaredCodes,
                                     @NotNull final Set<String> frameworkCodes,
                                     @NotNull final Map<String, Boolean> typeIndex,
                                     @NotNull final MutableReport findings) {
        for (final Prose prose : JavadocScanner.prose(comment)) {
            checkPattern(source, comment, prose, EMOJI, findings.emoji, MatchKind.EMOJI);
            checkPattern(source, comment, prose, FIRST_PERSON, findings.firstPerson, MatchKind.FIRST_PERSON);
            checkPattern(source, comment, prose, SELF_REFERENCE, findings.selfReference, MatchKind.SELF_REFERENCE);
            checkPattern(source, comment, prose, MARKERS, findings.markers, MatchKind.MARKER);
            checkPattern(source, comment, prose, HISTORY, findings.history, MatchKind.HISTORY);
            checkPattern(source, comment, prose, HEDGING, findings.hedging, MatchKind.HEDGING);
        }
        for (final DocTree text : JavadocScanner.allText(comment)) {
            final String body = text instanceof final TextTree textTree ? textTree.getBody() : "";
            final Matcher matcher = DIAGNOSTIC_CODE.matcher(body);
            while (matcher.find()) {
                final String code = matcher.group();
                if (code.startsWith("XINI") && !declaredCodes.contains(code)) {
                    findings.diagnosticCodes.add(source, comment, text,
                            "JavaDoc names " + code + ", which no XINI code enum declares");
                } else if (code.startsWith("AN") && !frameworkCodes.contains(code)) {
                    findings.diagnosticCodes.add(source, comment, text,
                            "JavaDoc names " + code
                                    + ", which no Aether Nodes code enum on the test class path declares");
                }
            }
        }
        checkForm(source, path.getLeaf(), comment, findings.form);
        checkLayout(source, sourceText, comment, findings.layout);
        if (isPublishedComment(source, path)) {
            checkLinks(source, path, comment, typeIndex, findings.inaccessibleLinks);
        }
    }

    /**
     * Applies one prose pattern and formats its category-specific finding.
     *
     * @param source parsed source
     * @param comment enclosing comment
     * @param prose prose node
     * @param pattern wording pattern
     * @param findings destination findings
     * @param kind message category
     */
    private static void checkPattern(@NotNull final ParsedSource source, @NotNull final DocCommentTree comment,
                                     @NotNull final Prose prose, @NotNull final Pattern pattern,
                                     @NotNull final Findings findings, @NotNull final MatchKind kind) {
        final Matcher matcher = pattern.matcher(prose.text());
        while (matcher.find()) {
            final String match = matcher.group();
            final String message = switch (kind) {
                case EMOJI -> "JavaDoc contains the emoji U+" + String.format(Locale.ROOT, "%04X",
                        match.codePointAt(0));
                case FIRST_PERSON -> "JavaDoc speaks in the first person: \"" + match + "\"";
                case SELF_REFERENCE -> "JavaDoc refers to itself: \"" + match + "\"";
                case MARKER -> "JavaDoc carries the marker " + match;
                case HISTORY -> "JavaDoc describes history: \"" + match + "\"";
                case HEDGING -> "JavaDoc hedges: \"" + match + "\"";
            };
            findings.add(source, comment, prose.node(), message);
        }
    }

    /**
     * Checks markup, summaries, tag descriptions and block-tag order.
     *
     * @param source parsed source
     * @param declaration declaration or package tree
     * @param comment attached JavaDoc
     * @param findings destination findings
     */
    private static void checkForm(@NotNull final ParsedSource source, @NotNull final Tree declaration,
                                  @NotNull final DocCommentTree comment, @NotNull final Findings findings) {
        new DocTreeScanner<Void, Void>() {
            /* Checks forbidden HTML start elements. */
            @Override
            @Nullable
            public Void visitStartElement(@NotNull final StartElementTree node, @Nullable final Void unused) {
                final String name = node.getName().toString();
                if ("code".equalsIgnoreCase(name)) {
                    findings.add(source, comment, node, "use {@code ...} instead of <code>");
                }
                if ("a".equalsIgnoreCase(name) && hasHref(node)) {
                    findings.add(source, comment, node, "use {@link ...} instead of <a href>");
                }
                return super.visitStartElement(node, unused);
            }

            /* Checks forbidden closing paragraph elements. */
            @Override
            @Nullable
            public Void visitEndElement(@NotNull final EndElementTree node, @Nullable final Void unused) {
                if (node.getName().contentEquals("p")) {
                    findings.add(source, comment, node, "</p> is not written; <p> opens a paragraph");
                }
                return super.visitEndElement(node, unused);
            }

            /* Reports malformed JavaDoc nodes with bounded source text. */
            @Override
            @Nullable
            public Void visitErroneous(@NotNull final ErroneousTree node, @Nullable final Void unused) {
                final String normalized = node.getBody().replace('\n', ' ').replace('\r', ' ');
                final String bounded = normalized.substring(0, Math.min(40, normalized.length()));
                findings.add(source, comment, node, "malformed JavaDoc: " + bounded);
                return super.visitErroneous(node, unused);
            }
        }.scan(comment, null);
        checkSummary(source, comment, findings);
        for (final DocTree tag : comment.getBlockTags()) {
            checkDescription(source, comment, tag, findings);
        }
        checkTagOrder(source, declaration, comment, findings);
    }

    /**
     * Rejects Markdown documentation comments and checks that block JavaDoc delimiters occupy separate lines.
     *
     * @param source parsed source
     * @param sourceText complete source text
     * @param comment attached comment
     * @param findings destination findings
     */
    private static void checkLayout(@NotNull final ParsedSource source, @NotNull final String sourceText,
                                    @NotNull final DocCommentTree comment, @NotNull final Findings findings) {
        final long start = source.docTrees().getSourcePositions()
                .getStartPosition(source.unit(), comment, comment);
        final long end = source.docTrees().getSourcePositions().getEndPosition(source.unit(), comment, comment);
        if (start < 0 || end < 0 || start > sourceText.length() || end > sourceText.length()) {
            return;
        }
        final int contentStart = (int) start;
        final int contentLineStart = Math.max(sourceText.lastIndexOf('\n', contentStart - 1),
                sourceText.lastIndexOf('\r', contentStart - 1)) + 1;
        if (sourceText.substring(contentLineStart, contentStart).stripLeading().startsWith("///")) {
            findings.add(source, comment, comment, "documentation comments use the /** */ form");
            return;
        }
        final int open = sourceText.lastIndexOf("/**", contentStart - 1);
        final int close = sourceText.indexOf("*/", (int) end);
        if (open < 0 || close < 0) {
            return;
        }
        final int openingLineStart = Math.max(sourceText.lastIndexOf('\n', open - 1),
                sourceText.lastIndexOf('\r', open - 1)) + 1;
        if (!sourceText.substring(openingLineStart, open).isBlank()) {
            findings.add(source, comment, comment, "text precedes the opening /** on its line");
        }
        final String beforeText = sourceText.substring(open + 3, (int) start);
        if (beforeText.indexOf('\n') < 0 && beforeText.indexOf('\r') < 0) {
            findings.add(source, comment, comment, "JavaDoc text starts on the line of the opening /**");
        }
        final String afterText = sourceText.substring((int) end, close);
        if (afterText.indexOf('\n') < 0 && afterText.indexOf('\r') < 0) {
            findings.add(source, comment, comment, "JavaDoc closes on the line of its text");
        }
        int lineEnd = close + 2;
        while (lineEnd < sourceText.length() && sourceText.charAt(lineEnd) != '\n'
                && sourceText.charAt(lineEnd) != '\r') {
            lineEnd++;
        }
        if (!sourceText.substring(close + 2, lineEnd).isBlank()) {
            findings.add(source, comment, comment, "text follows the closing */ on its line");
        }
    }

    /**
     * Reports missing summary text or a summary lacking a final period.
     *
     * @param source parsed source
     * @param comment attached comment
     * @param findings destination findings
     */
    private static void checkSummary(@NotNull final ParsedSource source, @NotNull final DocCommentTree comment,
                                     @NotNull final Findings findings) {
        final List<? extends DocTree> summary = comment.getFirstSentence();
        if (summary.isEmpty()) {
            findings.add(source, comment, comment, "JavaDoc has no summary sentence");
            return;
        }
        final DocTree first = summary.getFirst();
        final DocTree last = summary.getLast();
        if (first.getKind() != DocTree.Kind.RETURN
                && first.getKind() != DocTree.Kind.INHERIT_DOC
                && first.getKind() != DocTree.Kind.SUMMARY
                && (!(last instanceof final TextTree text) || !text.getBody().strip().endsWith("."))) {
            findings.add(source, comment, last, "summary sentence does not end with a period");
        }
    }

    /**
     * Checks phrase form of parameter, return and throws descriptions.
     *
     * @param source parsed source
     * @param comment attached comment
     * @param tag block tag
     * @param findings destination findings
     */
    private static void checkDescription(@NotNull final ParsedSource source, @NotNull final DocCommentTree comment,
                                         @NotNull final DocTree tag, @NotNull final Findings findings) {
        final List<? extends DocTree> description;
        final String tagName;
        if (tag instanceof final ParamTree parameter) {
            description = parameter.getDescription();
            tagName = "param";
        } else if (tag instanceof final ReturnTree returnTree) {
            description = returnTree.getDescription();
            tagName = "return";
        } else if (tag instanceof final ThrowsTree throwsTree) {
            description = throwsTree.getDescription();
            tagName = tag.getKind() == DocTree.Kind.EXCEPTION ? "exception" : "throws";
        } else {
            return;
        }
        if (description.isEmpty()) {
            findings.add(source, comment, tag, "@" + tagName + " has no description");
            return;
        }
        final DocTree first = description.getFirst();
        if (first instanceof final TextTree text) {
            final Matcher sentence = SENTENCE_START.matcher(text.getBody().stripLeading());
            if (sentence.find()) {
                findings.add(source, comment, first,
                        "@" + tagName + " description starts a sentence: \"" + sentence.group(1) + "\"");
            }
        }
        final DocTree last = description.getLast();
        if (last instanceof final TextTree text) {
            final String ending = text.getBody().strip();
            if (ending.endsWith(".") && !endsWithAbbreviation(ending)) {
                findings.add(source, comment, last, "@" + tagName + " description ends with a period");
            }
        }
    }

    /**
     * Reports whether a period-ended phrase uses an accepted abbreviation ending.
     *
     * @param text stripped description text
     * @return {@code true} for accepted abbreviation or ellipsis endings
     */
    private static boolean endsWithAbbreviation(@NotNull final String text) {
        return text.endsWith("e.g.") || text.endsWith("i.e.") || text.endsWith("etc.")
                || text.endsWith("vs.") || text.endsWith("...");
    }

    /**
     * Checks ranked block-tag order for methods, constructors and types.
     *
     * @param source parsed source
     * @param declaration declaration carrying the comment
     * @param comment attached comment
     * @param findings destination findings
     */
    private static void checkTagOrder(@NotNull final ParsedSource source, @NotNull final Tree declaration,
                                      @NotNull final DocCommentTree comment, @NotNull final Findings findings) {
        final boolean method = declaration instanceof MethodTree;
        final boolean type = declaration instanceof ClassTree;
        if (!method && !type) {
            return;
        }
        int highest = -1;
        for (final DocTree tag : comment.getBlockTags()) {
            final int rank = method ? methodTagRank(tag) : typeTagRank(tag);
            if (rank < 0) {
                continue;
            }
            if (rank < highest) {
                findings.add(source, comment, tag, method
                        ? "block tags are not in the order @param, @return, @throws"
                        : "block tags are not in the order @param, @author, @since, @see");
                return;
            }
            highest = rank;
        }
    }

    /**
     * Returns the ranked method-tag category, or minus one for an unranked tag.
     *
     * @param tag block tag to rank
     * @return tag-order rank, or minus one when unranked
     */
    private static int methodTagRank(@NotNull final DocTree tag) {
        return switch (tag.getKind()) {
            case PARAM -> 0;
            case RETURN -> 1;
            case THROWS, EXCEPTION -> 2;
            default -> -1;
        };
    }

    /**
     * Returns the ranked type-tag category, or minus one for an unranked tag.
     *
     * @param tag block tag to rank
     * @return tag-order rank, or minus one when unranked
     */
    private static int typeTagRank(@NotNull final DocTree tag) {
        return switch (tag.getKind()) {
            case PARAM -> 0;
            case AUTHOR -> 1;
            case SINCE -> 2;
            case SEE -> 3;
            default -> -1;
        };
    }

    /**
     * Reports whether a start element has an href attribute.
     *
     * @param element start element to inspect
     * @return {@code true} when an href attribute is present
     */
    private static boolean hasHref(@NotNull final StartElementTree element) {
        for (final DocTree attribute : element.getAttributes()) {
            if (attribute instanceof final AttributeTree value && value.getName().contentEquals("href")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a comment belongs to a published declaration or a published package source.
     *
     * @param source parsed source
     * @param path declaration or package path
     * @return {@code true} when inaccessible-link checking applies
     */
    private static boolean isPublishedComment(@NotNull final ParsedSource source, @NotNull final TreePath path) {
        if (!isPublishedMainSource(source.file())) {
            return false;
        }
        return path.getLeaf().getKind() == Tree.Kind.PACKAGE || Declarations.isPublished(path);
    }

    /**
     * Resolves link type parts and reports links to indexed non-published types.
     *
     * @param source parsed source
     * @param path declaration or package path
     * @param comment attached comment
     * @param typeIndex qualified type visibility
     * @param findings destination findings
     */
    private static void checkLinks(@NotNull final ParsedSource source, @NotNull final TreePath path,
                                   @NotNull final DocCommentTree comment,
                                   @NotNull final Map<String, Boolean> typeIndex,
                                   @NotNull final Findings findings) {
        final Map<String, String> imports = singleTypeImports(source);
        final List<String> enclosing = enclosingTypeNames(path, source.packageName());
        for (final ReferenceTree reference : JavadocScanner.links(comment)) {
            String typePart = reference.getSignature();
            final int member = typePart.indexOf('#');
            if (member >= 0) {
                typePart = typePart.substring(0, member);
            }
            typePart = stripGenericArguments(typePart).strip();
            if (typePart.isEmpty()) {
                continue;
            }
            final String resolved = resolveType(typePart, source.packageName(), enclosing, imports, typeIndex);
            if (resolved != null && Boolean.FALSE.equals(typeIndex.get(resolved))) {
                findings.add(source, comment, reference, "JavaDoc of a published declaration links to " + resolved
                        + ", which is not public or protected");
            }
        }
    }

    /**
     * Builds simple-name single-type imports for link resolution.
     *
     * @param source parsed source
     * @return import map
     */
    @NotNull
    private static Map<String, String> singleTypeImports(@NotNull final ParsedSource source) {
        final Map<String, String> result = new LinkedHashMap<>();
        for (final ImportTree importTree : source.unit().getImports()) {
            final String name = JavaNames.qualifiedName(importTree.getQualifiedIdentifier());
            if (name != null && !name.endsWith(".*")) {
                result.put(JavaNames.simpleName(name), name);
            }
        }
        return result;
    }

    /**
     * Returns enclosing qualified type names from innermost to outermost.
     *
     * @param path declaration path
     * @param packageName declared package
     * @return enclosing type names
     */
    @NotNull
    private static List<String> enclosingTypeNames(@NotNull final TreePath path,
                                                   @NotNull final String packageName) {
        final List<String> result = new ArrayList<>();
        TreePath current = path;
        while (current != null) {
            if (current.getLeaf() instanceof ClassTree) {
                result.add(Declarations.qualifiedTypeName(current, packageName));
            }
            current = current.getParentPath();
        }
        return List.copyOf(result);
    }

    /**
     * Resolves a JavaDoc type name using enclosing members, imports, package and qualified spelling.
     *
     * @param text generic-free type text
     * @param packageName declared package
     * @param enclosing enclosing types, innermost first
     * @param imports single-type imports
     * @param typeIndex known types
     * @return resolved indexed name, or {@code null}
     */
    @Nullable
    private static String resolveType(@NotNull final String text, @NotNull final String packageName,
                                      @NotNull final List<String> enclosing,
                                      @NotNull final Map<String, String> imports,
                                      @NotNull final Map<String, Boolean> typeIndex) {
        final int separator = text.indexOf('.');
        final String first = separator < 0 ? text : text.substring(0, separator);
        final String remainder = separator < 0 ? "" : text.substring(separator);
        for (final String owner : enclosing) {
            final String candidate = owner + "." + first + remainder;
            if (typeIndex.containsKey(candidate)) {
                return candidate;
            }
        }
        final String imported = imports.get(first);
        if (imported != null && typeIndex.containsKey(imported + remainder)) {
            return imported + remainder;
        }
        final String samePackage = packageName.isEmpty() ? text : packageName + "." + text;
        if (typeIndex.containsKey(samePackage)) {
            return samePackage;
        }
        return typeIndex.containsKey(text) ? text : null;
    }

    /**
     * Removes balanced and malformed generic argument text from a link type part.
     *
     * @param text link type part
     * @return text outside angle-bracket regions
     */
    @NotNull
    private static String stripGenericArguments(@NotNull final String text) {
        final StringBuilder result = new StringBuilder();
        int depth = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '<') {
                depth++;
            } else if (character == '>') {
                depth = Math.max(0, depth - 1);
            } else if (depth == 0) {
                result.append(character);
            }
        }
        return result.toString();
    }

    /**
     * Reports cross-module imports referenced only from JavaDoc.
     *
     * @param source parsed source
     * @param findings destination findings
     */
    private static void checkJavadocOnlyImports(@NotNull final ParsedSource source,
                                                @NotNull final Findings findings) {
        final Set<String> codeIdentifiers = References.codeIdentifiers(source);
        for (final Reference reference : References.collect(source)) {
            if (reference.origin() != Origin.IMPORT || reference.qualifiedName().endsWith(".*")) {
                continue;
            }
            final String moduleOwner = ModuleMap.ownerOf(reference.packageName());
            final String owner = moduleOwner == null
                    ? NodesArtifacts.artifactOf(reference.packageName()) : moduleOwner;
            final String simple = JavaNames.simpleName(reference.qualifiedName());
            if (owner != null && !owner.equals(source.file().module()) && !codeIdentifiers.contains(simple)) {
                findings.add(source, reference.tree(), "import of " + reference.qualifiedName() + " from " + owner
                        + " is not used in code; a JavaDoc reference across modules is written fully qualified");
            }
        }
    }

    /**
     * Identifies the wording message rendered for one matched prose pattern.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum MatchKind {
        /**
         * Emoji code point.
         */
        EMOJI,
        /**
         * First-person wording.
         */
        FIRST_PERSON,
        /**
         * Documentation self-reference.
         */
        SELF_REFERENCE,
        /**
         * Unfinished-work marker.
         */
        MARKER,
        /**
         * Historical wording.
         */
        HISTORY,
        /**
         * Uncertain wording.
         */
        HEDGING
    }

    /**
     * Holds mutable finding categories during one scan.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MutableReport {
        /**
         * Emoji findings.
         */
        private final Findings emoji = Findings.create();
        /**
         * First-person findings.
         */
        private final Findings firstPerson = Findings.create();
        /**
         * Self-reference findings.
         */
        private final Findings selfReference = Findings.create();
        /**
         * Marker findings.
         */
        private final Findings markers = Findings.create();
        /**
         * History findings.
         */
        private final Findings history = Findings.create();
        /**
         * Hedging findings.
         */
        private final Findings hedging = Findings.create();
        /**
         * Unknown diagnostic code findings.
         */
        private final Findings diagnosticCodes = Findings.create();
        /**
         * Inaccessible link findings.
         */
        private final Findings inaccessibleLinks = Findings.create();
        /**
         * JavaDoc-only import findings.
         */
        private final Findings javadocOnlyImports = Findings.create();
        /**
         * Form findings.
         */
        private final Findings form = Findings.create();
        /**
         * Comment layout findings.
         */
        private final Findings layout = Findings.create();

        /**
         * Freezes all categories into an immutable report.
         *
         * @return immutable report of accumulated findings
         */
        @NotNull
        private Report freeze() {
            return new Report(
                    this.emoji.list(), this.firstPerson.list(), this.selfReference.list(), this.markers.list(),
                    this.history.list(), this.hedging.list(), this.diagnosticCodes.list(),
                    this.inaccessibleLinks.list(), this.javadocOnlyImports.list(), this.form.list(),
                    this.layout.list());
        }
    }

    /**
     * Groups independently asserted JavaDoc style findings.
     *
     * @param emoji emoji in prose
     * @param firstPerson first-person wording
     * @param selfReference documentation self-reference
     * @param markers unfinished-work markers
     * @param history historical-change wording
     * @param hedging uncertain wording
     * @param diagnosticCodes undeclared code mentions
     * @param inaccessibleLinks links from published declarations to inaccessible types
     * @param javadocOnlyImports cross-module imports absent from code
     * @param form markup, summary, description and tag-order violations
     * @param layout comments whose delimiters or declarations share text lines
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Report(@NotNull List<String> emoji, @NotNull List<String> firstPerson,
                  @NotNull List<String> selfReference, @NotNull List<String> markers,
                  @NotNull List<String> history, @NotNull List<String> hedging,
                  @NotNull List<String> diagnosticCodes, @NotNull List<String> inaccessibleLinks,
                  @NotNull List<String> javadocOnlyImports, @NotNull List<String> form,
                  @NotNull List<String> layout) {

        /**
         * Returns an empty initialization report.
         *
         * @return report whose categories are all empty
         */
        @NotNull
        static Report empty() {
            return new Report(List.of(), List.of(), List.of(), List.of(), List.of(),
                    List.of(), List.of(), List.of(), List.of(), List.of(), List.of());
        }
    }

    /**
     * Verifies the checker against isolated repository trees.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned directory for synthetic repositories.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("reports each prohibited wording category from prose")
        void reportsWordingCategories() {
            final Repository repository = source("""
                    /** We probably changed this class previously. TODO 😀 */
                    final class A { }
                    """);
            final Report result = scan(repository, Set.of());

            final String location = "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: ";
            assertThat(result.emoji()).containsExactly(location + "JavaDoc contains the emoji U+1F600");
            assertThat(result.firstPerson()).containsExactly(
                    location + "JavaDoc speaks in the first person: \"We\"");
            assertThat(result.selfReference()).containsExactly(
                    location + "JavaDoc refers to itself: \"this class\"");
            assertThat(result.markers()).containsExactly(location + "JavaDoc carries the marker TODO");
            assertThat(result.history()).containsExactly(
                    location + "JavaDoc describes history: \"previously\"");
            assertThat(result.hedging()).containsExactly(location + "JavaDoc hedges: \"probably\"");
        }

        @Test
        @DisplayName("reports a configured self-reference phrase before a following noun")
        void reportsSelfReferenceBeforeFollowingNoun() {
            final Repository repository = source("""
                    /** Documentation refers to this class segment. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).selfReference()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc refers to itself: \"this class\"");
        }

        @Test
        @DisplayName("ignores protected wording inside code and preformatted regions")
        void ignoresCodeLikeWording() {
            final Repository repository = source("""
                    /** Summary. {@code TODO} <pre>we</pre> I/O and i.e. remain. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).markers()).isEmpty();
            assertThat(scan(repository, Set.of()).firstPerson()).isEmpty();
        }

        @Test
        @DisplayName("applies wording rules to standard prose block tags")
        void checksWordingInStandardBlockTags() {
            final Repository repository = source("""
                    /**
                     * Summary.
                     * @apiNote We describe the API.
                     * @implNote This class records the implementation detail.
                     * @implSpec The behavior probably remains stable.
                     */
                    final class A { }
                    """);
            final String location = "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:";
            final Report result = scan(repository, Set.of());

            assertThat(result.firstPerson()).containsExactly(
                    location + "4: JavaDoc speaks in the first person: \"We\"");
            assertThat(result.selfReference()).containsExactly(
                    location + "5: JavaDoc refers to itself: \"This class\"");
            assertThat(result.hedging()).containsExactly(
                    location + "6: JavaDoc hedges: \"probably\"");
        }

        @Test
        @DisplayName("excludes unknown block-tag text from wording rules")
        void excludesUnknownBlockTagText() {
            final Repository repository = source("""
                    /**
                     * Summary.
                     * @future We describe this class probably.
                     */
                    final class A { }
                    """);
            final Report result = scan(repository, Set.of());

            assertThat(result.firstPerson()).isEmpty();
            assertThat(result.selfReference()).isEmpty();
            assertThat(result.hedging()).isEmpty();
        }

        @Test
        @DisplayName("recognizes first-person contractions and possessives without matching US-ASCII")
        void recognizesFirstPersonWordingPrecisely() {
            final Repository repository = source("""
                    /** We're certain. Our format keeps I'm present while US-ASCII remains technical text. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).firstPerson()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc speaks in the first person: \"I'm\"",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc speaks in the first person: \"Our\"",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc speaks in the first person: \"We're\"");
        }

        @Test
        @DisplayName("checks prose in link labels while excluding preformatted block tag text")
        void distinguishesLinkLabelsAndBlockPreformattedText() {
            final Repository repository = source("""
                    /** Summary. {@link Missing we} */
                    final class A {
                        /**
                         * Summary.
                         * @param value <pre>we</pre>
                         */
                        void set(Object value) { }
                    }
                    """);

            assertThat(scan(repository, Set.of()).firstPerson()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc speaks in the first person: \"we\"");
        }

        @Test
        @DisplayName("accepts declared framework diagnostic codes and rejects unknown mentions")
        void checksDiagnosticCodeMentions() {
            final Repository repository = source("""
                    /** Summary. {@code AN0001} and {@code AN0002}. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of("AN0001")).diagnosticCodes()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc names AN0002, which no Aether Nodes code enum on the test class path declares");
        }

        @Test
        @DisplayName("recognizes a XINI code nested in a code declaration argument")
        void acceptsXiniCodeDeclaredThroughCodeSpec() {
            final Repository repository = source("""
                    enum XiniDemoCodes implements CodeDeclaration {
                        X(CodeSpec.of("XINI0001", null, "s", "see XINI0002"));
                    }
                    /** Summary. {@code XINI0001} and {@code XINI0002}. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).diagnosticCodes()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:5: "
                            + "JavaDoc names XINI0002, which no XINI code enum declares");
        }

        @Test
        @DisplayName("recognizes a XINI code passed directly to a diagnostic code enum constant")
        void acceptsXiniCodeDeclaredAsDirectArgument() {
            final Repository repository = source("""
                    enum C implements DiagnosticCode { X("XINI0003") }
                    /** Summary. {@code XINI0003}. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).diagnosticCodes()).isEmpty();
        }

        @Test
        @DisplayName("ignores code-shaped literals in anonymous enum constant bodies")
        void ignoresCodesInAnonymousConstantBodies() {
            final Repository repository = source("""
                    enum C implements CodeDeclaration {
                        X("XINI0001") { String other = "XINI0002"; }
                    }
                    /** Summary. {@code XINI0001} and {@code XINI0002}. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).diagnosticCodes()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:5: "
                            + "JavaDoc names XINI0002, which no XINI code enum declares");
        }

        @Test
        @DisplayName("recognizes a code declared by an enum nested inside a class")
        void recognizesCodesInNestedEnums() {
            final Repository repository = source("""
                    final class Holder {
                        enum C implements CodeDeclaration { X("XINI0003") }
                    }
                    /** Summary. {@code XINI0003}. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).diagnosticCodes()).isEmpty();
        }

        @Test
        @DisplayName("recognizes diagnostic mentions separated by a hyphen")
        void recognizesHyphenSeparatedDiagnosticCodeMentions() {
            final Repository repository = source("""
                    /** Summary. {@code XINI0001-XINI0099}. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).diagnosticCodes()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc names XINI0001, which no XINI code enum declares",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc names XINI0099, which no XINI code enum declares");
        }

        @Test
        @DisplayName("codes declared only by unpublished modules or test sources remain unknown")
        void ignoresCodesOfUnpublishedAndTestSources() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .module("xini-examples")
                    .file("xini-examples/src/main/java/de/splatgames/aether/xini/examples/ExampleCodes.java", """
                            package de.splatgames.aether.xini.examples;
                            enum ExampleCodes implements CodeDeclaration { X("XINI0004") }
                            """)
                    .file("xini-syntax/src/test/java/de/splatgames/aether/xini/syntax/TestCodes.java", """
                            package de.splatgames.aether.xini.syntax;
                            enum TestCodes implements CodeDeclaration { X("XINI0005") }
                            """)
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java", """
                            package de.splatgames.aether.xini.syntax;
                            /** Summary. {@code XINI0004} and {@code XINI0005}. */
                            final class A { }
                            """)
                    .build();

            assertThat(scan(repository, Set.of()).diagnosticCodes()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc names XINI0004, which no XINI code enum declares",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc names XINI0005, which no XINI code enum declares");
        }

        @Test
        @DisplayName("code-shaped text outside the diagnostic id boundaries is ignored")
        void ignoresCodeShapedTextBeyondTheForm() {
            final Repository repository = source("""
                    /** Summary. XINI00012, XXINI0001 and XINInnnn remain text. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).diagnosticCodes()).isEmpty();
        }

        @Test
        @DisplayName("domain nouns after this are accepted while documentation nouns are reported")
        void acceptsDomainNounsAfterThis() {
            final Repository accepted = source("""
                    /** Returns the keys of this section and of this document. */
                    final class A { }
                    """);
            final Report acceptedReport = scan(accepted, Set.of());
            final Repository rejected = source("""
                    /** See this documentation and this package. */
                    final class A { }
                    """);

            assertThat(acceptedReport.selfReference()).isEmpty();
            assertThat(scan(rejected, Set.of()).selfReference()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc refers to itself: \"this documentation\"",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc refers to itself: \"this package\"");
        }

        @Test
        @DisplayName("reports forbidden HTML and a closing paragraph")
        void reportsForbiddenHtml() {
            final Repository repository = source("""
                    /** Summary. <code>x</code> <a href="x">x</a><p>text</p> */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).form()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "</p> is not written; <p> opens a paragraph",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "use {@code ...} instead of <code>",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "use {@link ...} instead of <a href>");
        }

        @Test
        @DisplayName("published JavaDoc links only to visible types")
        void checksPublishedLinkVisibility() {
            final Repository repository = source("""
                    public class A {
                        /** Summary. {@link Hidden} */
                        public Object hidden() { return null; }
                        /** Summary. {@link Visible} */
                        public Object visible() { return null; }
                        /** Summary. {@link Hidden} */
                        private Object privateLink() { return null; }
                        public static class Visible { }
                    }
                    class Hidden { }
                    """);

            assertThat(scan(repository, Set.of()).inaccessibleLinks()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "JavaDoc of a published declaration links to de.splatgames.aether.xini.syntax.Hidden, "
                            + "which is not public or protected");
        }

        @Test
        @DisplayName("resolves generic link type parts before checking declaration visibility")
        void resolvesGenericLinkTypePart() {
            final Repository repository = source("""
                    public class A {
                        /** Summary. {@link Hidden<String>} */
                        public Object hidden() { return null; }
                    }
                    class Hidden<T> { }
                    """);

            assertThat(scan(repository, Set.of()).inaccessibleLinks()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "JavaDoc of a published declaration links to de.splatgames.aether.xini.syntax.Hidden, "
                            + "which is not public or protected");
        }

        @Test
        @DisplayName("published JavaDoc resolves statically imported nested types")
        void resolvesStaticallyImportedLinkType() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java", """
                            package de.splatgames.aether.xini.model;
                            import static de.splatgames.aether.xini.model.Outer.Hidden;
                            public class Api {
                                /** Summary. {@link Hidden}. */
                                public Object value() { return null; }
                            }
                            class Outer { static class Hidden { } }
                            """)
                    .build();

            assertThat(scan(repository, Set.of()).inaccessibleLinks()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/Api.java:4: "
                            + "JavaDoc of a published declaration links to "
                            + "de.splatgames.aether.xini.model.Outer.Hidden, which is not public or protected");
        }

        @Test
        @DisplayName("reports a cross-module import used only by JavaDoc")
        void reportsJavadocOnlyImport() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.xini.syntax.Span;
                            /** Summary. {@link Span} */
                            final class A { }
                            """)
                    .build();

            assertThat(scan(repository, Set.of()).javadocOnlyImports()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/A.java:2: "
                            + "import of de.splatgames.aether.xini.syntax.Span from xini-syntax is not used in "
                            + "code; a JavaDoc reference across modules is written fully qualified");
        }

        @Test
        @DisplayName("accepts cross-module imports used by code")
        void acceptsImportUsedInCode() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.xini.syntax.Span;
                            /** Summary. {@link Span} */
                            final class A { Span span; }
                            """)
                    .build();

            assertThat(scan(repository, Set.of()).javadocOnlyImports()).isEmpty();
        }

        @Test
        @DisplayName("accepts JavaDoc-only imports from the same module")
        void acceptsSameModuleJavadocImport() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.xini.model.Value;
                            /** Summary. {@link Value} */
                            final class A { }
                            """)
                    .build();

            assertThat(scan(repository, Set.of()).javadocOnlyImports()).isEmpty();
        }

        @Test
        @DisplayName("reports framework imports retained only for JavaDoc")
        void reportsFrameworkImportUsedOnlyByJavadoc() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.source.Span;
                            /** Summary. {@link Span} */
                            final class A { }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/B.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.query.Durability;
                            /** Summary. {@link Durability} */
                            final class B { }
                            """)
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/C.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.pipeline.query.QueryDef;
                            /** Summary. {@link QueryDef} */
                            final class C { }
                            """)
                    .build();

            assertThat(scan(repository, Set.of()).javadocOnlyImports()).containsExactly(
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/A.java:2: import of "
                            + "de.splatgames.aether.nodes.source.Span from aether-nodes-core is not used in code; "
                            + "a JavaDoc reference across modules is written fully qualified",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/B.java:2: import of "
                            + "de.splatgames.aether.nodes.query.Durability from aether-nodes-query is not used "
                            + "in code; a JavaDoc reference across modules is written fully qualified",
                    "xini-model/src/main/java/de/splatgames/aether/xini/model/C.java:2: import of "
                            + "de.splatgames.aether.nodes.pipeline.query.QueryDef from aether-nodes-core is not used "
                            + "in code; a JavaDoc reference across modules is written fully qualified");
        }

        @Test
        @DisplayName("accepts framework imports used in code and foreign JavaDoc-only imports")
        void acceptsFrameworkImportUsedInCodeAndForeignJavadocImports() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .module("xini-model")
                    .file("xini-model/src/main/java/de/splatgames/aether/xini/model/A.java", """
                            package de.splatgames.aether.xini.model;
                            import de.splatgames.aether.nodes.source.Span;
                            import java.util.List;
                            /** Summary. {@link Span} and {@link List}. */
                            final class A { Span span; }
                            """)
                    .build();

            assertThat(scan(repository, Set.of()).javadocOnlyImports()).isEmpty();
        }

        @Test
        @DisplayName("reports a summary without a final period")
        void checksSummaryPeriod() {
            final Repository repository = source("""
                    /** Summary without period */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).form()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "summary sentence does not end with a period");
        }

        @Test
        @DisplayName("reports sentence-style parameter descriptions")
        void checksParameterDescriptionForm() {
            final Repository repository = source("""
                    final class A {
                        /**
                         * Summary.
                         * @param value The value.
                         */
                        void set(Object value) { }
                    }
                    """);

            assertThat(scan(repository, Set.of()).form()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:5: "
                            + "@param description ends with a period",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:5: "
                            + "@param description starts a sentence: \"The\"");
        }

        @Test
        @DisplayName("accepts an abbreviation at the end of a tag phrase")
        void acceptsDescriptionAbbreviation() {
            final Repository repository = source("""
                    final class A {
                        /**
                         * Summary.
                         * @param value the value, e.g.
                         */
                        void set(Object value) { }
                    }
                    """);

            assertThat(scan(repository, Set.of()).form()).isEmpty();
        }

        @Test
        @DisplayName("accepts JavaDoc tag descriptions formed solely from inline tags")
        void acceptsInlineOnlyTagDescriptions() {
            final Repository repository = source("""
                    final class A {
                        /**
                         * Summary.
                         * @param value {@link Object}
                         * @return {@link String}
                         */
                        String convert(Object value) { return ""; }
                        /**
                         * Summary.
                         * @return {@inheritDoc}
                         */
                        @Override public String toString() { return ""; }
                    }
                    """);

            assertThat(scan(repository, Set.of()).form()).isEmpty();
        }

        @Test
        @DisplayName("reports method block tags outside parameter return throws order")
        void checksMethodTagOrder() {
            final Repository repository = source("""
                    final class A {
                        /**
                         * Summary.
                         * @return the value
                         * @param value the value
                         */
                        Object get(Object value) { return value; }
                    }
                    """);

            assertThat(scan(repository, Set.of()).form()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:6: "
                            + "block tags are not in the order @param, @return, @throws");
        }

        @Test
        @DisplayName("a one-line JavaDoc comment shares both delimiters with its text")
        void reportsOneLineComment() {
            final Repository repository = source("""
                    /** Summary. */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).layout()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc closes on the line of its text",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc text starts on the line of the opening /**");
        }

        @Test
        @DisplayName("opening and closing delimiters cannot share a line with JavaDoc text")
        void reportsOpeningAndClosingSharedWithText() {
            final Repository repository = source("""
                    /** Summary.
                     */
                    final class A { }
                    /**
                     * Summary. */
                    final class B { }
                    """);

            assertThat(scan(repository, Set.of()).layout()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "JavaDoc text starts on the line of the opening /**",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:6: "
                            + "JavaDoc closes on the line of its text");
        }

        @Test
        @DisplayName("a declaration cannot follow the JavaDoc closing delimiter on its line")
        void reportsTextAfterClosing() {
            final Repository repository = source("""
                    /**
                     * Summary.
                     */ final class A { }
                    """);

            assertThat(scan(repository, Set.of()).layout()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:3: "
                            + "text follows the closing */ on its line");
        }

        @Test
        @DisplayName("a declaration cannot precede the JavaDoc opening delimiter on its line")
        void reportsTextBeforeOpening() {
            final Repository repository = source("""
                    final class A {
                        int d; /**
                         * Summary.
                         */
                        int e;
                    }
                    """);

            assertThat(scan(repository, Set.of()).layout()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:4: "
                            + "text precedes the opening /** on its line");
        }

        @Test
        @DisplayName("three-line comments accept tags, empty text, annotations, tabs and CRLF")
        void acceptsThreeLineForms() {
            final Repository repository = source("/**\r\n"
                    + " * Summary.\r\n"
                    + " */\r\n"
                    + "@Deprecated\r\n"
                    + "final class A {\r\n"
                    + "    /**\r\n"
                    + "     * @param value the value\r\n"
                    + "     */\r\n"
                    + "    void set(Object value) { }\r\n"
                    + "    /**\r\n"
                    + "     */\r\n"
                    + "    int empty;\r\n"
                    + "    /**\r\n"
                    + "     * Summary.\r\n"
                    + "\t */\r\n"
                    + "    void tabbed() { }\r\n"
                    + "    /**\r\n"
                    + "     * Summary.\r\n"
                    + "     * @return a /** b\r\n"
                    + "     */\r\n"
                    + "    Object text() { return null; }\r\n"
                    + "}\r\n");

            assertThat(scan(repository, Set.of()).layout()).isEmpty();
        }

        @Test
        @DisplayName("accepts a three-line comment whose first content begins with an opening delimiter")
        void acceptsNestedOpeningDelimiterAtFirstContent() {
            final Repository repository = source("""
                    /**
                     * /** nested text.
                     */
                    final class A { }
                    """);

            assertThat(scan(repository, Set.of()).layout()).isEmpty();
        }

        @Test
        @DisplayName("reports Markdown documentation comments with the required delimiter form")
        void reportsMarkdownDocumentationComments() {
            final Repository repository = source("""
                    /// Summary of the type.
                    ///
                    /// @author Erik Pförtner
                    /// @since 0.1.0
                    final class A {
                        /// Returns one.
                        /// @return one
                        int one() { return 1; }
                    }
                    """);

            assertThat(scan(repository, Set.of()).layout()).containsExactly(
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:2: "
                            + "documentation comments use the /** */ form",
                    "xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java:7: "
                            + "documentation comments use the /** */ form");
        }

        /**
         * Builds one syntax production source with supplied declarations.
         *
         * @param declaration source content after the package declaration
         * @return synthetic repository
         */
        @NotNull
        private Repository source(@NotNull final String declaration) {
            return SyntheticRepository.in(this.directory)
                    .module("xini-syntax")
                    .file("xini-syntax/src/main/java/de/splatgames/aether/xini/syntax/A.java",
                            "package de.splatgames.aether.xini.syntax;\n" + declaration)
                    .build();
        }
    }
}

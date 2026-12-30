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

package de.splatgames.aether.xini.model.doc;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.diagnostic.XiniDocCodes;
import de.splatgames.aether.xini.model.entry.KeyProvenance;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.library.FileDocs;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.modifier.SectionDeclaration;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.value.SecretValues;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the doc comments of the files of one load and reports what the documentation check finds.
 *
 * <p>Only a file whose version reads doc comments, {@code 1.1} or later, is checked. The check runs nothing. It
 * reports doc comments in script code that document nothing, unknown tags and example options, tags that break their
 * rule, examples that do not begin with {@code #xini} and, through the loader of examples it is given, examples that do
 * not pass, links to key paths, sections and modules that name nothing or more than one thing, links in the doc of a
 * {@code pub} member to a member of the same file that is not {@code pub}, destinations that are neither a target nor
 * an allowed address, documentation beyond its limits, the value of a {@code secret} key repeated in a doc comment, and
 * a named module without a file doc. Any other link to a member of script code is left unresolved and reports nothing.
 *
 * <p>The lint levels a caller passes decide which lints are reported and at which severity; {@code missing-docs} is
 * reported only when a level enables it.
 *
 * <p>The class has no state and is thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class DocumentationCheck {

    /**
     * The tags a doc comment knows.
     */
    @NotNull
    private static final List<String> TAGS = List.of("param", "return", "trap", "see", "since", "author");

    /**
     * The tags for what a declaration says itself, with the help that tells where it is said.
     */
    @NotNull
    private static final Map<String, String> FACTS = Map.of(
            "type", "the type annotation states it",
            "unit", "the type annotation states it",
            "default", "the default is the value of the key",
            "deprecated", "deprecate with `deprecated(\"...\")` or `#[deprecated(...)]`",
            "example", "write an example as a fenced `xini` block");

    /**
     * The kinds a link may name before an {@code @}.
     */
    @NotNull
    private static final String KINDS = "key|section|type|unit|variant|facet|fn|method|field|const|attribute|symbol"
            + "|module";

    /**
     * A doc target: an optional kind, a name of identifiers joined by {@code ::} or {@code .}, and optional
     * parentheses. The identifiers are those of
     * {@link de.splatgames.aether.xini.syntax.lex.DocLineNames}.
     */
    @NotNull
    private static final Pattern TARGET = Pattern.compile("(?:(" + KINDS + ")@)?+([\\p{L}_][\\p{L}\\p{N}_-]*+"
            + "(?:(?:::|\\.)[\\p{L}_][\\p{L}\\p{N}_-]*+){0,32}+)(\\(\\))?+");

    /**
     * A bracketed label with an optional destination in parentheses or reference in brackets. The label may hold code
     * spans; the destination may stand in angle brackets, hold one level of parentheses and have a title.
     */
    @NotNull
    private static final Pattern LINK = Pattern.compile("\\[((?:`[^`\\n]*+`|[^\\[\\]\\n`])*+)]"
            + "(?:\\([ \\t]*+(<[^<>\\n]*+>|(?:[^()\\s]|\\([^()\\s]*+\\))*+)"
            + "(?:[ \\t]++(?:\"[^\"\\n]*+\"|'[^'\\n]*+'))?+[ \\t]*+\\)|\\[([^\\[\\]\\n]*+)])?+");

    /**
     * A link reference definition: a label, a destination and at most a title.
     */
    @NotNull
    private static final Pattern DEFINITION = Pattern.compile(" {0,3}\\[([^\\[\\]\\n]++)]:[ \\t]*+"
            + "(?:<[^<>\\n]*+>|\\S++)(?:[ \\t]++(?:\"[^\"\\n]*+\"|'[^'\\n]*+'|\\([^()\\n]*+\\)))?+[ \\t]*+");

    /**
     * A line indented as code.
     */
    @NotNull
    private static final Pattern INDENTED = Pattern.compile("(?: {4}|\t).*+");

    /**
     * An address a link may go to.
     */
    @NotNull
    private static final Pattern ADDRESS = Pattern.compile("(?i:https?://|mailto:)\\S++");

    /**
     * The beginning of an address that stands in the text.
     */
    @NotNull
    private static final Pattern SCHEME = Pattern.compile("(?i:https?://|mailto:)");

    /**
     * What stands in front of the box of a task.
     */
    @NotNull
    private static final Pattern TASK_PREFIX = Pattern.compile("[ \\t>]*+(?:[-*+]|[0-9]{1,9}[.)])[ \\t]*+");

    /**
     * A code of XINI as {@code @trap} names it.
     */
    @NotNull
    private static final Pattern CODE = Pattern.compile("XINI[0-9]{4}");

    /**
     * Most characters of the text of one target.
     */
    private static final int MAX_TEXT = 16_384;

    /**
     * Most examples of one target.
     */
    private static final int MAX_EXAMPLES = 16;

    /**
     * Most links of one target.
     */
    private static final int MAX_LINKS = 256;

    /**
     * Most tags of one target.
     */
    private static final int MAX_TAGS = 64;

    /**
     * Most characters of an {@code @since} text.
     */
    private static final int MAX_SINCE = 64;

    /**
     * Fewest Unicode scalar values of a secret value that is compared.
     */
    private static final int MIN_SECRET = 4;

    /**
     * Fewest letters and digits that have to be left of a compared secret.
     */
    private static final int MIN_LEFT = 2;

    /**
     * Most names of one check that a close name is looked for, as each search reads every name of the load.
     */
    private static final int MAX_SUGGESTIONS = 32;

    /**
     * Most examples one check loads.
     */
    private static final int MAX_LOADED_EXAMPLES = 1_024;

    /**
     * Characters the loads of the examples of one check may read before further examples are not loaded.
     */
    private static final long MAX_EXAMPLE_READ = 16L << 20;

    /**
     * The trees with script structure of the documents that are still in use.
     */
    private static final Map<XiniDocument, SyntaxTree> STRUCTURED_TREES =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Most errors of an example shown with the finding, as labels on its doc lines.
     */
    private static final int MAX_NOTES = 16;

    /**
     * Kinds of the declarations of script code that a doc comment documents: items, methods, fields and variants.
     */
    private static final Set<XiniKind> DOCUMENTED = EnumSet.of(XiniKind.FN_ITEM, XiniKind.FN_DECL,
            XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL, XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL,
            XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL, XiniKind.FIELD_DECL, XiniKind.VARIANT,
            XiniKind.CHECK_ITEM, XiniKind.ATTRIBUTE, XiniKind.UNIT_DECLARATION, XiniKind.UNIT_ENTRY);

    /**
     * Kinds of the named declarations of a file that a link without a module may name.
     */
    private static final Set<XiniKind> MEMBERS = EnumSet.of(XiniKind.FN_ITEM, XiniKind.FN_DECL,
            XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL, XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL,
            XiniKind.EXTERN_FN_DECL, XiniKind.EXTERN_CAPABILITY_DECL, XiniKind.UNIT_DECLARATION);

    /**
     * Kinds of the declarations of a file that an {@code impl} block may add to.
     */
    private static final Set<XiniKind> TYPES = EnumSet.of(XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL,
            XiniKind.TYPE_ALIAS_DECL);

    /**
     * Tokens read at most to get past the attributes of a declaration, which are at most 16.
     */
    private static final int MAX_ATTRIBUTE_TOKENS = 4_096;

    /**
     * Loads one example of a doc comment for the check.
     *
     * <p>The check hands over the documented file and the text of the example; the loader loads the example as a file
     * beside it, runs nothing and returns the diagnostics of that load with the unit that holds the example. A loader
     * that cannot load an example in that place returns {@code null}, and the example is then not judged.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    public interface ExampleLoader {

        /**
         * Loads one example and returns its errors.
         *
         * @param file the documented file
         * @param text the text of the example, which begins with {@code #xini}
         * @param cancellation token the load observes
         * @return the outcome of the load, or {@code null} when the example cannot be loaded
         * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
         */
        @Nullable
        ExampleOutcome load(@NotNull final XiniDocument file, @NotNull final String text,
                            @NotNull final Cancellation cancellation);
    }

    /**
     * The diagnostics of the load of one example.
     *
     * @param diagnostics diagnostics of the load in the order reported; only its errors count
     * @param unit the unit that holds the example, in whose text the ranges of its spans count, or {@code null} when
     * the load has none
     * @param read number of characters of the files the load read, the example included
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record ExampleOutcome(@NotNull @Unmodifiable List<Diagnostic> diagnostics, @Nullable SourceId unit,
                                 long read) {

        /**
         * Copies the diagnostics.
         *
         * @throws NullPointerException if {@code diagnostics} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ExampleOutcome {
            diagnostics = List.copyOf(diagnostics);
        }
    }

    /**
     * Prevents instances.
     */
    private DocumentationCheck() {
    }

    /**
     * Checks every file of a load that reads doc comments, except those of the standard library.
     *
     * @param graph files of the load
     * @param snapshot resolved model of the load
     * @param cancellation token observed once per comment and per line
     * @return the diagnostics in the order of the files and their comments
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static @Unmodifiable List<Diagnostic> check(@NotNull final XiniSourceGraph graph,
                                                       @NotNull final XiniResolvedSnapshot snapshot,
                                                       @NotNull final Cancellation cancellation) {
        return check(graph, snapshot, Map.of(), null, cancellation);
    }

    /**
     * Checks every file of a load that reads doc comments, under lint levels and with a loader of examples.
     *
     * <p>A file of the standard library is not checked: it has no finding, and none of its examples is loaded.
     *
     * <p>A level is keyed by a lint name, such as {@code missing-docs}, or by a code, such as {@code XINI0128}; a key
     * that names no lint changes nothing. Without a loader the check judges no example beyond its {@code #xini} line.
     * At most 1,024 examples are loaded; the rest are not, and {@code XINI0126} says so once.
     *
     * @param graph files of the load
     * @param snapshot resolved model of the load
     * @param levels lint levels by lint name or code, applied in their order
     * @param examples loader of examples, or {@code null} to load none
     * @param cancellation token observed once per comment and per line
     * @return the diagnostics in the order of the files and their comments
     * @throws NullPointerException if an argument other than {@code examples} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static @Unmodifiable List<Diagnostic> check(@NotNull final XiniSourceGraph graph,
                                                       @NotNull final XiniResolvedSnapshot snapshot,
                                                       @NotNull final Map<String, LintLevel> levels,
                                                       @Nullable final ExampleLoader examples,
                                                       @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(levels, "levels");
        Objects.requireNonNull(cancellation, "cancellation");
        final DiagnosticPolicy.Builder policy = DiagnosticPolicy.builder();
        levels.forEach(policy::level);
        final Diagnostics diagnostics = Diagnostics.create(policy.build());
        final Names names = Names.of(graph, snapshot, cancellation);
        final SecretMatcher secrets = SecretMatcher.of(names.secrets());
        final Budget budget = new Budget(examples);
        for (final XiniDocument document : graph.documents()) {
            cancellation.checkCancelled();
            // the standard library is not the file's to repair, and what it shows publicly cannot give a secret away
            if (document.options().docComments() && document.image().origin() != OriginKind.LIBRARY) {
                new FileCheck(document, names, secrets, diagnostics, budget, cancellation).run(snapshot);
            }
        }
        return diagnostics.finish().all();
    }

    /**
     * Tells the kinds a target names, for a message.
     *
     * @param kinds kinds in the order key, section, module
     * @return the kinds as words, as "a module and a section"
     */
    @NotNull
    private static String kindsText(@NotNull final List<String> kinds) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < kinds.size(); index++) {
            if (index > 0) {
                text.append(index == kinds.size() - 1 ? " and " : ", ");
            }
            text.append("a ").append(kinds.get(index));
        }
        return text.toString();
    }

    /**
     * Tells whether a value holds a computed part, which the file does not hold.
     *
     * @param value the value, or {@code null}
     * @return whether it or an element of it is a script
     */
    private static boolean isComputed(@Nullable final XiniValue value) {
        final Deque<XiniValue> open = new ArrayDeque<>();
        if (value != null) {
            open.add(value);
        }
        while (!open.isEmpty()) {
            final XiniValue current = SecretValues.unmask(open.pop());
            if (current instanceof XiniValue.Script) {
                return true;
            }
            if (current instanceof final XiniValue.ListValue list) {
                list.elements().forEach(open::add);
            } else if (current instanceof final XiniValue.MapValue map) {
                map.entries().values().forEach(open::add);
            }
        }
        return false;
    }

    /**
     * The names of a load that links resolve to, and its secret values.
     *
     * @param keys absolute key paths
     * @param sections absolute section paths
     * @param modules module names
     * @param targets per file, the name of the declaration that starts at an offset
     * @param secrets per secret key path, its values as letters and digits in lower case
     * @param candidates every name of the load in sorted order, filled when the first close name is asked for
     * @param suggestions per name asked for, the closest candidate or an empty string
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Names(@NotNull Set<String> keys, @NotNull Set<String> sections, @NotNull Set<String> modules,
                         @NotNull Map<SourceId, Map<Integer, Target>> targets,
                         @NotNull Map<String, Set<String>> secrets,
                         @NotNull List<String> candidates, @NotNull Map<String, String> suggestions) {

        /**
         * Collects the names of one load.
         *
         * @param graph files of the load
         * @param snapshot resolved model
         * @param cancellation token observed once per entry
         * @return the names
         */
        @NotNull
        static Names of(@NotNull final XiniSourceGraph graph, @NotNull final XiniResolvedSnapshot snapshot,
                        @NotNull final Cancellation cancellation) {
            final Map<ResourceId, XiniDocument> documents = new HashMap<>();
            for (final XiniDocument document : graph.documents()) {
                documents.put(document.image().resource(), document);
            }
            final Names names = new Names(new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashMap<>(),
                    new LinkedHashMap<>(), new ArrayList<>(), new HashMap<>());
            for (final XiniFile file : snapshot.files()) {
                if (file.module() != null) {
                    names.modules().add(file.module());
                }
            }
            for (final SectionDeclaration section : snapshot.sectionDeclarations()) {
                final String path = section.path().toString();
                names.sections().add(path);
                final XiniDocument document = documents.get(section.resource());
                if (document != null) {
                    final Map<Integer, Target> starts = names.targets().computeIfAbsent(document.unit().id(),
                            _ -> new HashMap<>());
                    starts.putIfAbsent(section.span().range().start(), new Target(path, true, false));
                    starts.putIfAbsent(section.pathSpan().range().start(), new Target(path, true, false));
                }
            }
            for (final ResolvedEntry entry : snapshot.entries()) {
                cancellation.checkCancelled();
                final String path = entry.path().toString();
                names.keys().add(path);
                for (final KeyProvenance provenance : entry.provenance()) {
                    final Declaration declaration = provenance.declaration();
                    final XiniDocument document = documents.get(declaration.resource());
                    if (document == null) {
                        continue;
                    }
                    final Map<Integer, Target> starts = names.targets().computeIfAbsent(document.unit().id(),
                            _ -> new HashMap<>());
                    starts.putIfAbsent(declaration.span().range().start(), new Target(path, true, false));
                    starts.putIfAbsent(declaration.keySpan().range().start(), new Target(path, true, false));
                    if (entry.isSecret() && !isComputed(declaration.value())) {
                        names.secret(path, document, declaration.valueSpan(), declaration.value());
                    }
                }
            }
            return names;
        }

        /**
         * Records the value of one definition of a secret key, as written and as read.
         *
         * <p>A value is not compared when it has fewer than four Unicode scalar values, or when fewer than two
         * letters and digits are left of it after normalisation, which drops everything else: {@code "!!!!a"} would
         * flag every word {@code a}. A reference to a symbol is compared as read only, as the file writes the symbol's
         * name in its place.
         *
         * @param path key path
         * @param document file of the declaration
         * @param span span of the value, or {@code null} when the key has none
         * @param value the value as read, or {@code null}
         */
        private void secret(@NotNull final String path, @NotNull final XiniDocument document,
                            @Nullable final Span span, @Nullable final XiniValue value) {
            final String written = span == null || span.range().end() > document.text().length() ? ""
                    : document.text().substring(span.range().start(), span.range().end());
            final String read = value != null && SecretValues.unmask(value) instanceof final XiniValue.Text text
                    ? text.value() : null;
            final String measured = read != null ? read : written;
            final String compared = SecretMatcher.normalized(measured);
            if (measured.codePointCount(0, measured.length()) < MIN_SECRET
                    || compared.codePointCount(0, compared.length()) < MIN_LEFT) {
                return;
            }
            if (!written.startsWith("${")) {
                this.add(path, written);
            }
            if (read != null) {
                this.add(path, read);
            }
        }

        /**
         * Records one spelling of a secret value, unless it holds no letter and no digit.
         *
         * @param path key path
         * @param value the spelling
         */
        private void add(@NotNull final String path, @NotNull final String value) {
            final String letters = SecretMatcher.normalized(value);
            if (!letters.isEmpty()) {
                this.secrets.computeIfAbsent(path, _ -> new HashSet<>()).add(letters);
            }
        }

        /**
         * Finds the key path, section or module closest to a name, for the first names asked for.
         *
         * @param name the name
         * @return the closest name, or {@code null}
         */
        @Nullable
        String close(@NotNull final String name) {
            String found = this.suggestions.get(name);
            if (found == null) {
                if (this.suggestions.size() >= MAX_SUGGESTIONS) {
                    return null;
                }
                if (this.candidates.isEmpty()) {
                    final Set<String> all = new TreeSet<>(this.keys);
                    all.addAll(this.sections);
                    all.addAll(this.modules);
                    this.candidates.addAll(all);
                }
                found = Objects.requireNonNullElse(EditDistance.bestMatch(name, this.candidates), "");
                this.suggestions.put(name, found);
            }
            return found.isEmpty() ? null : found;
        }
    }

    /**
     * The declaration a doc comment documents.
     *
     * @param name its name in messages
     * @param data whether it is a key, a section or a file, which take no function tags
     * @param pub whether it is a {@code pub} member, which other files see
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Target(@NotNull String name, boolean data, boolean pub) {
    }

    /**
     * The loader of examples of one check and the number of examples it has loaded.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Budget {

        /**
         * Loader of examples, or {@code null} to load none.
         */
        @Nullable
        private final ExampleLoader loader;

        /**
         * Examples loaded so far.
         */
        private int loaded;

        /**
         * Characters the loads of the examples have read so far.
         */
        private long read;

        /**
         * Whether the limit of loaded examples has been reported.
         */
        private boolean reported;

        /**
         * Stores the loader.
         *
         * @param loader loader of examples, or {@code null}
         */
        Budget(@Nullable final ExampleLoader loader) {
            this.loader = loader;
        }
    }

    /**
     * Checks the doc comments of one file.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class FileCheck {

        /**
         * The file.
         */
        @NotNull
        private final XiniDocument document;

        /**
         * Names of the load.
         */
        @NotNull
        private final Names names;

        /**
         * Finds the secret values of the load.
         */
        @NotNull
        private final SecretMatcher secrets;

        /**
         * Receives the findings.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Loader of examples and the examples the check has loaded.
         */
        @NotNull
        private final Budget budget;

        /**
         * Token observed once per comment and per line.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Per name of a declaration of the file, whether it is {@code pub}; filled when the first link asks.
         */
        @Nullable
        private Map<String, Boolean> members;

        /**
         * Per name of a type of the file, whether it is {@code pub}; filled when first asked.
         */
        @Nullable
        private Map<String, Boolean> types;

        /**
         * The file parsed with the structure of its scripts; filled when the check first reads the tree.
         */
        @Nullable
        private SyntaxTree tree;

        /**
         * Stores the state of one file.
         *
         * @param document the file
         * @param names names of the load
         * @param secrets finds the secret values of the load
         * @param diagnostics receives the findings
         * @param budget loader of examples and the examples loaded so far
         * @param cancellation cooperative token
         */
        FileCheck(@NotNull final XiniDocument document, @NotNull final Names names,
                  @NotNull final SecretMatcher secrets, @NotNull final Diagnostics diagnostics,
                  @NotNull final Budget budget, @NotNull final Cancellation cancellation) {
            this.document = document;
            this.names = names;
            this.secrets = secrets;
            this.diagnostics = diagnostics;
            this.budget = budget;
            this.cancellation = cancellation;
        }

        /**
         * Returns the file parsed with the structure of its scripts.
         *
         * <p>A load keeps the bodies of scripts as flat runs of tokens, so the declarations that doc comments of script
         * code document are visible only in a second parse with script structure. A file without a script body, and one
         * in which nothing looks into script code, is returned as loaded, without a second parse.
         *
         * @return the tree the check reads
         */
        @NotNull
        private SyntaxTree tree() {
            SyntaxTree found = this.tree;
            if (found == null) {
                found = this.document.syntax();
                if (this.document.options().scriptStructure() == ScriptStructure.OPAQUE && this.needsStructure()
                        && hasScriptBody(found)) {
                    found = structured(this.document, this.cancellation);
                }
                this.tree = found;
            }
            return found;
        }

        /**
         * Parses a file with the structure of its scripts, once for every content of the file.
         *
         * <p>An editor checks every file of a load again on each change, and only the changed file differs, so the
         * trees are kept as long as their documents are in use. Equal documents parse to equal trees, and a tree holds
         * no reference to its document.
         *
         * @param document the file
         * @param cancellation cooperative token; a cancelled parse keeps nothing
         * @return the tree with the structure of scripts
         */
        @NotNull
        private static SyntaxTree structured(@NotNull final XiniDocument document,
                                             @NotNull final Cancellation cancellation) {
            SyntaxTree found = STRUCTURED_TREES.get(document);
            if (found == null) {
                found = XiniLanguage.of(document.level(),
                                document.options().withScriptStructure(ScriptStructure.STRUCTURED))
                        .parse(document.unit(), cancellation).tree();
                STRUCTURED_TREES.put(document, found);
            }
            return found;
        }

        /**
         * Tells whether anything of the check looks into script code: a doc line, or the lint for missing docs.
         *
         * <p>A file without either is read from the tree of its load, so that a check on every change of an editor
         * parses no script a second time.
         *
         * @return whether the structure of scripts is needed
         */
        private boolean needsStructure() {
            final String text = this.document.text();
            return text.contains("///") || text.contains("//!")
                    || this.diagnostics.isEnabled(XiniDocCodes.MISSING_DOCS, this.span(TextRange.of(0, 0)));
        }

        /**
         * Tells whether a tree holds the body of a script.
         *
         * @param tree the tree as loaded
         * @return whether a script body stands in it
         */
        private boolean hasScriptBody(@NotNull final SyntaxTree tree) {
            final Deque<SyntaxNode> open = new ArrayDeque<>();
            open.push(tree.root());
            while (!open.isEmpty()) {
                this.cancellation.checkCancelled();
                final SyntaxNode node = open.pop();
                if (XiniKind.of(node.kind()) == XiniKind.SCRIPT_BODY) {
                    return true;
                }
                node.children().forEach(open::push);
            }
            return false;
        }

        /**
         * Checks every comment of the file and the file doc of a module.
         *
         * @param snapshot resolved model, which names the module of the file
         */
        void run(@NotNull final XiniResolvedSnapshot snapshot) {
            final XiniFile file = snapshot.file(this.document.image().resource());
            final String module = file == null ? null : file.module();
            final List<FileDocs.Comment> comments = FileDocs.comments(this.tree(), this.cancellation);
            boolean fileDoc = false;
            final Set<Integer> targets = new HashSet<>();
            for (final FileDocs.Comment comment : comments) {
                this.cancellation.checkCancelled();
                final SyntaxToken documented = comment.target();
                if (documented != null) {
                    SyntaxToken body = documented;
                    while (body.nextToken() != null && inAttribute(body)) {
                        body = body.nextToken();
                    }
                    targets.add(body.range().start());
                }
                if (documented != null && isScriptRun(documented) && !documents(documented)) {
                    this.dangling(this.docLine(documented), false);
                    continue;
                }
                final Target target;
                if (comment.target() == null) {
                    fileDoc = true;
                    target = new Target(module != null ? module : this.document.unit().name(), true, false);
                } else {
                    target = this.target(comment.target());
                }
                this.comment(comment, target);
            }
            if (module != null && !fileDoc) {
                this.missingFileDoc(module);
            }
            this.scriptComments();
            if (module != null) {
                this.missingMembers(targets);
            }
        }

        /**
         * Reports the {@code pub} members of a module and their parts that have no doc comment, when the lint is
         * enabled.
         *
         * @param targets the start offsets of everything a doc comment documents
         */
        private void missingMembers(@NotNull final Set<Integer> targets) {
            if (!this.diagnostics.isEnabled(XiniDocCodes.MISSING_DOCS, this.span(TextRange.of(0, 0)))) {
                return;
            }
            final Deque<Map.Entry<SyntaxNode, Boolean>> open = new ArrayDeque<>();
            open.push(Map.entry(this.tree().root(), false));
            while (!open.isEmpty()) {
                this.cancellation.checkCancelled();
                final Map.Entry<SyntaxNode, Boolean> next = open.pop();
                final SyntaxNode node = next.getKey();
                final XiniKind kind = XiniKind.of(node.kind());
                boolean inside = next.getValue()
                        || kind == XiniKind.IMPL_DECL && Boolean.TRUE.equals(this.types().get(implType(node)));
                final Map.Entry<String, Boolean> named = kind != null && DOCUMENTED.contains(kind)
                        && kind != XiniKind.ATTRIBUTE && kind != XiniKind.CHECK_ITEM ? pubName(node) : null;
                if (named != null && (inside || MEMBERS.contains(kind) && named.getValue())) {
                    inside = true;
                    if (!targets.contains(bodyStart(node))) {
                        this.missing(node, named.getKey());
                    }
                }
                for (final SyntaxNode child : node.children()) {
                    open.push(Map.entry(child, inside));
                }
            }
        }

        /**
         * Reports one member without a doc comment, when the lint is enabled at its name.
         *
         * @param node the member
         * @param name its name
         */
        private void missing(@NotNull final SyntaxNode node, @NotNull final String name) {
            SyntaxToken token = null;
            for (final SyntaxToken candidate : node.descendantTokens()) {
                if (XiniKind.of(candidate.kind()) == XiniKind.IDENT && candidate.text().equals(name)) {
                    token = candidate;
                    break;
                }
            }
            final Span span = this.span(token == null ? node.range() : token.range());
            if (!this.diagnostics.isEnabled(XiniDocCodes.MISSING_DOCS, span)) {
                return;
            }
            this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.MISSING_DOCS,
                            XiniDocCodes.MISSING_DOCS.message(Arg.code("member", ModelReports.bounded(name))))
                    .primary(span, null)
                    .help("add `///` lines before it")
                    .build());
        }

        /**
         * Reports the {@code //!} lines of script code, the {@code ///} lines behind code on its line and the
         * {@code ///} lines that a blank line separates from what follows.
         *
         * <p>A {@code ///} run above a token is judged with the comment it forms; these lines form none.
         */
        private void scriptComments() {
            // the first doc line that no blank line and no declaration has followed yet
            Span open = null;
            for (final SyntaxToken token : this.tree().root().descendantTokens()) {
                this.cancellation.checkCancelled();
                int offset = token.fullRange().start();
                boolean emptyLine = true;
                for (final SyntaxTrivia trivia : token.leadingTrivia()) {
                    final XiniKind kind = XiniKind.of(trivia.kind());
                    if (isInnerScriptDoc(trivia)) {
                        this.dangling(this.span(TextRange.of(offset, offset + trivia.text().stripTrailing()
                                .length())), true);
                    } else if (kind == XiniKind.DOC_COMMENT && open == null) {
                        open = this.span(TextRange.of(offset, offset + trivia.text().stripTrailing().length()));
                    }
                    if (kind == XiniKind.NEWLINE) {
                        if (emptyLine && open != null) {
                            this.dangling(open, false);
                            open = null;
                        }
                        emptyLine = true;
                    } else if (kind != XiniKind.WHITESPACE) {
                        emptyLine = false;
                    }
                    offset += trivia.text().length();
                }
                if (!inAttribute(token)) {
                    open = null;
                }
                offset = token.range().end();
                for (final SyntaxTrivia trivia : token.trailingTrivia()) {
                    final boolean outer = XiniKind.of(trivia.kind()) == XiniKind.DOC_COMMENT;
                    if (outer || isInnerScriptDoc(trivia)) {
                        this.dangling(this.span(TextRange.of(offset, offset + trivia.text().stripTrailing()
                                .length())), !outer);
                    }
                    offset += trivia.text().length();
                }
            }
        }

        /**
         * Tells whether a comment is a {@code //!} line of script code, where the file doc cannot stand.
         *
         * @param trivia the comment
         * @return whether it is a line comment that begins with {@code //!}
         */
        private static boolean isInnerScriptDoc(@NotNull final SyntaxTrivia trivia) {
            return XiniKind.of(trivia.kind()) == XiniKind.LINE_COMMENT && trivia.text().startsWith("//!");
        }

        /**
         * Tells whether the doc comment above a token is written in script code.
         *
         * @param token the token below the comment
         * @return whether its leading trivia holds a {@code ///} line of script code
         */
        private static boolean isScriptRun(@NotNull final SyntaxToken token) {
            for (final SyntaxTrivia trivia : token.leadingTrivia()) {
                if (XiniKind.of(trivia.kind()) == XiniKind.DOC_COMMENT) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Tells whether a token begins a declaration of script code that a doc comment documents.
         *
         * @param token the token below the comment
         * @return whether it begins an item, a method, a field, a variant or an attribute before one
         */
        private static boolean documents(@NotNull final SyntaxToken token) {
            return declaration(token, DOCUMENTED) != null;
        }

        /**
         * Finds the declaration of one of some kinds that a token begins.
         *
         * @param token the first token
         * @param kinds kinds of declarations
         * @return the outermost such node that begins with the token, or {@code null}
         */
        @Nullable
        private static SyntaxNode declaration(@NotNull final SyntaxToken token, @NotNull final Set<XiniKind> kinds) {
            SyntaxNode found = null;
            SyntaxNode node = token.parent();
            final int start = token.range().start();
            for (int depth = 0; node != null && depth < MAX_TAGS
                    && (node.range().start() == start || bodyStart(node) == start); depth++) {
                if (kinds.contains(XiniKind.of(node.kind()))) {
                    found = node;
                }
                node = node.parent();
            }
            return found;
        }

        /**
         * Tells whether a token is part of an attribute.
         *
         * @param token the token
         * @return whether an attribute node holds it
         */
        private static boolean inAttribute(@NotNull final SyntaxToken token) {
            SyntaxNode node = token.parent();
            for (int depth = 0; node != null && depth < 4; depth++) {
                final XiniKind kind = XiniKind.of(node.kind());
                if (kind == XiniKind.ATTRIBUTE || kind == XiniKind.LIBRARY_ATTRIBUTE) {
                    return true;
                }
                node = node.parent();
            }
            return false;
        }

        /**
         * Returns where a declaration begins behind its attributes.
         *
         * @param node the declaration
         * @return offset of its first token that is in no attribute, or of the node
         */
        private static int bodyStart(@NotNull final SyntaxNode node) {
            int count = 0;
            for (final SyntaxToken token : node.descendantTokens()) {
                if (!inAttribute(token)) {
                    return token.range().start();
                }
                if (++count > MAX_ATTRIBUTE_TOKENS) {
                    break;
                }
            }
            return node.range().start();
        }

        /**
         * Returns the {@code impl} block that holds a method or an associated constant.
         *
         * @param node the declaration
         * @return the block, or {@code null}
         */
        @Nullable
        private static SyntaxNode implOf(@NotNull final SyntaxNode node) {
            SyntaxNode found = node.parent();
            for (int depth = 0; found != null && depth < 3; depth++) {
                if (XiniKind.of(found.kind()) == XiniKind.IMPL_DECL) {
                    return found;
                }
                found = found.parent();
            }
            return null;
        }

        /**
         * Reads the name of the type an {@code impl} block adds to.
         *
         * @param impl the block
         * @return the name, or the empty string
         */
        @NotNull
        private static String implType(@NotNull final SyntaxNode impl) {
            int generics = 0;
            int count = 0;
            for (final SyntaxToken token : impl.descendantTokens()) {
                if ("<".equals(token.text())) {
                    generics++;
                } else if (">".equals(token.text())) {
                    generics--;
                } else if (generics == 0 && XiniKind.of(token.kind()) == XiniKind.IDENT && !inAttribute(token)) {
                    return token.text();
                }
                if (++count > MAX_ATTRIBUTE_TOKENS) {
                    break;
                }
            }
            return "";
        }

        /**
         * Tells whether a method or constant of an {@code impl} block is visible as a {@code pub} type.
         *
         * @param node the declaration
         * @return whether it stands in the block of a {@code pub} type
         */
        private boolean ofPubType(@NotNull final SyntaxNode node) {
            final SyntaxNode impl = implOf(node);
            return impl != null && Boolean.TRUE.equals(this.types().get(implType(impl)));
        }

        /**
         * Collects the types of the file and whether each is {@code pub}.
         *
         * @return per name of a type, whether it is {@code pub}
         */
        @NotNull
        private Map<String, Boolean> types() {
            Map<String, Boolean> found = this.types;
            if (found == null) {
                found = new HashMap<>();
                final Deque<SyntaxNode> open = new ArrayDeque<>();
                open.push(this.tree().root());
                while (!open.isEmpty()) {
                    this.cancellation.checkCancelled();
                    final SyntaxNode node = open.pop();
                    if (TYPES.contains(XiniKind.of(node.kind()))) {
                        final Map.Entry<String, Boolean> named = pubName(node);
                        if (named != null) {
                            found.merge(named.getKey(), named.getValue(), Boolean::logicalOr);
                        }
                    }
                    node.children().forEach(open::push);
                }
                this.types = found;
            }
            return found;
        }

        /**
         * Tells whether the declaration a token begins is {@code pub}.
         *
         * @param token first token of the declaration
         * @return whether a {@code pub} keyword stands before its name
         */
        private boolean isPub(@NotNull final SyntaxToken token) {
            final SyntaxNode node = declaration(token, MEMBERS);
            final Map.Entry<String, Boolean> named = node == null ? null : pubName(node);
            return named != null && (named.getValue() || this.ofPubType(node));
        }

        /**
         * Reads the name of a declaration and whether {@code pub} stands before it.
         *
         * @param node the declaration
         * @return the name and whether it is {@code pub}, or {@code null} for a declaration without a name
         */
        @Nullable
        private static Map.Entry<String, Boolean> pubName(@NotNull final SyntaxNode node) {
            boolean pub = false;
            int count = 0;
            for (final SyntaxToken token : node.descendantTokens()) {
                if (inAttribute(token)) {
                    continue;
                }
                final XiniKind kind = XiniKind.of(token.kind());
                if (kind == XiniKind.KW_PUB || kind == XiniKind.PUB) {
                    pub = true;
                } else if (kind == XiniKind.IDENT) {
                    return Map.entry(token.text(), pub);
                }
                if (++count > MAX_TAGS) {
                    break;
                }
            }
            return null;
        }

        /**
         * Collects the named declarations of the file and whether each is {@code pub}.
         *
         * @return per name, whether a declaration of that name is {@code pub}
         */
        @NotNull
        private Map<String, Boolean> members() {
            Map<String, Boolean> found = this.members;
            if (found == null) {
                found = new HashMap<>();
                final Deque<SyntaxNode> open = new ArrayDeque<>();
                open.push(this.tree().root());
                while (!open.isEmpty()) {
                    this.cancellation.checkCancelled();
                    final SyntaxNode node = open.pop();
                    if (MEMBERS.contains(XiniKind.of(node.kind()))) {
                        final Map.Entry<String, Boolean> named = pubName(node);
                        if (named != null) {
                            found.merge(named.getKey(), named.getValue() || this.ofPubType(node),
                                    Boolean::logicalOr);
                        }
                    }
                    node.children().forEach(open::push);
                }
                this.members = found;
            }
            return found;
        }

        /**
         * Reports a doc comment of script code that documents nothing.
         *
         * @param span its first line
         * @param inner whether it is a {@code //!} line
         */
        private void dangling(@NotNull final Span span, final boolean inner) {
            if (!this.diagnostics.isEnabled(XiniDocSyntaxCodes.DANGLING_SCRIPT_DOC, span)) {
                return;
            }
            this.diagnostics.emit(Diagnostic.builder(XiniDocSyntaxCodes.DANGLING_SCRIPT_DOC,
                            XiniDocSyntaxCodes.DANGLING_SCRIPT_DOC.message())
                    .primary(span, null)
                    .help(inner ? "file documentation is written `//!` in the header"
                            : "`///` documents an item, a method, a field or a variant")
                    .build());
        }

        /**
         * Finds the declaration a token begins.
         *
         * @param token first token of the declaration
         * @return the target
         */
        @NotNull
        private Target target(@NotNull final SyntaxToken token) {
            final Map<Integer, Target> starts = this.names.targets().getOrDefault(this.document.unit().id(), Map.of());
            SyntaxToken current = token;
            while (current.nextToken() != null && inAttribute(current)) {
                current = current.nextToken();
            }
            final SyntaxToken body = current;
            for (int index = 0; current != null && index < MAX_TAGS; index++) {
                final Target known = starts.get(current.range().start());
                if (known != null) {
                    return known;
                }
                final XiniKind kind = XiniKind.of(current.kind());
                if (kind == XiniKind.IDENT) {
                    return new Target(current.text(), false, this.isPub(body));
                }
                if (kind == XiniKind.EOF || hasNewline(current)) {
                    break;
                }
                current = current.nextToken();
            }
            return new Target(token.text(), false, false);
        }

        /**
         * Tells whether a line ends behind a token.
         *
         * @param token the token
         * @return whether its trailing trivia holds a line break
         */
        private static boolean hasNewline(@NotNull final SyntaxToken token) {
            for (final var trivia : token.trailingTrivia()) {
                if (XiniKind.of(trivia.kind()) == XiniKind.NEWLINE) {
                    return true;
                }
            }
            return false;
        }

        /**
         * Checks one comment.
         *
         * @param comment the comment
         * @param target the declaration it documents
         */
        private void comment(@NotNull final FileDocs.Comment comment, @NotNull final Target target) {
            final int text = comment.lines().stream().mapToInt(line -> line.text().codePointCount(0,
                    line.text().length())).sum();
            if (text > MAX_TEXT) {
                this.limit(comment, target, "16,384 characters");
            }
            this.tags(comment, target);
            this.examples(comment, target);
            this.links(comment, target);
            this.secrets(comment);
        }

        /**
         * Checks the tags of one comment.
         *
         * @param comment the comment
         * @param target the declaration it documents
         */
        private void tags(@NotNull final FileDocs.Comment comment, @NotNull final Target target) {
            if (comment.tags().size() > MAX_TAGS) {
                this.limit(comment, target, "64 tags");
            }
            final Set<String> once = new HashSet<>();
            final Set<String> traps = new HashSet<>();
            final Set<String> authors = new HashSet<>();
            final Set<String> params = new HashSet<>();
            int count = 0;
            for (final LibraryDoc.Tag tag : comment.tags()) {
                if (count++ >= MAX_TAGS) {
                    break;
                }
                final Span span = this.span(tag.range());
                final String name = tag.name();
                if (tag.miss() || !TAGS.contains(name)) {
                    this.unknownTag(span, name);
                    continue;
                }
                final String first = firstWord(tag.text());
                switch (name) {
                    case "return", "param" -> {
                        if (target.data()) {
                            this.invalid(span, name, "applies to " + ("param".equals(name)
                                    ? "functions, methods and attribute declarations" : "functions and methods"));
                        } else if ("return".equals(name) && !once.add(name)) {
                            this.invalid(span, name, "is given twice");
                        } else if ("param".equals(name) && !first.isEmpty() && !params.add(first)) {
                            this.invalid(span, name, "names `" + ModelReports.bounded(first) + "` twice");
                        }
                    }
                    case "since" -> {
                        if (!once.add(name)) {
                            this.invalid(span, name, "is given twice");
                        } else if (tag.text().codePointCount(0, tag.text().length()) > MAX_SINCE) {
                            this.invalid(span, name, "holds at most 64 characters");
                        }
                    }
                    case "trap" -> {
                        if (!CODE.matcher(first).matches()) {
                            this.invalid(span, name, first.isEmpty() ? "names no code"
                                    : "`" + ModelReports.bounded(first) + "` is no XINI code");
                        } else if (!traps.add(first)) {
                            this.invalid(span, name, "names `" + first + "` twice");
                        }
                    }
                    case "author" -> this.author(span, tag.text(), authors);
                    case "see" -> this.see(span, tag.text(), target);
                    default -> {
                        // every known tag has a case above
                    }
                }
            }
            this.fenceInTag(comment);
        }

        /**
         * Checks the text of one {@code @author} tag.
         *
         * @param span the tag line
         * @param text text behind the tag name
         * @param authors identities of the persons named so far
         */
        private void author(@NotNull final Span span, @NotNull final String text, @NotNull final Set<String> authors) {
            final LibraryDoc.Author author = LibraryDoc.Author.of(text);
            if (author == null) {
                this.invalid(span, "author", "has no name");
            } else if (LibraryDoc.Author.problem(text) != null) {
                this.invalid(span, "author", "gives its address as an `https` or `http` URL in angle brackets");
            } else if (!authors.add(author.identity())) {
                this.invalid(span, "author", "names one person twice");
            }
        }

        /**
         * Checks the target of one {@code @see} tag. The target may stand in brackets or be written as a link.
         *
         * @param span the tag line
         * @param text text behind the tag name
         * @param documented the declaration the comment documents
         */
        private void see(@NotNull final Span span, @NotNull final String text, @NotNull final Target documented) {
            final String stripped = text.strip();
            final Matcher link = LINK.matcher(stripped);
            String first = firstWord(stripped);
            if (link.lookingAt()) {
                if (link.group(2) != null) {
                    this.destination(span, this.behind(span, "](", link.group(2)), link.group(2), documented);
                    return;
                }
                final String reference = link.group(3);
                first = reference == null || reference.isEmpty() ? link.group(1) : reference;
            }
            first = stripAngles(first);
            if (first.isEmpty() || ADDRESS.matcher(first).matches()) {
                return;
            }
            final String target = stripTicks(first);
            if (TARGET.matcher(target).matches()) {
                final Span where = link.lookingAt() && link.group(3) != null && !link.group(3).isEmpty()
                        ? this.behind(span, "][", link.group(3)) : span;
                this.resolve(span, where, target, false, documented);
            } else {
                this.broken(span, span, target, null, true);
            }
        }

        /**
         * Reports a fenced code block in the text of a tag, once per comment.
         *
         * @param comment the comment
         */
        private void fenceInTag(@NotNull final FileDocs.Comment comment) {
            if (comment.tags().isEmpty()) {
                return;
            }
            final int firstTag = comment.tags().getFirst().range().start();
            for (final FileDocs.Line line : comment.lines()) {
                if (line.start() > firstTag && line.code()) {
                    final LibraryDoc.Tag owner = owner(comment.tags(), line.start());
                    this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.INVALID_TAG,
                                    XiniDocCodes.INVALID_TAG.message(Arg.code("tag", "@" + (owner == null ? "see"
                                            : owner.name())), Arg.text("detail", "holds an example")))
                            .primary(this.lineSpan(line), null)
                            .help("an example stands in the description, before the first tag")
                            .build());
                    return;
                }
            }
        }

        /**
         * Finds the tag a line belongs to.
         *
         * @param tags tags of the comment
         * @param offset start of the line
         * @return the last tag before the line, or {@code null}
         */
        @Nullable
        private static LibraryDoc.Tag owner(@NotNull final List<LibraryDoc.Tag> tags, final int offset) {
            LibraryDoc.Tag owner = null;
            for (final LibraryDoc.Tag tag : tags) {
                if (tag.range().start() < offset) {
                    owner = tag;
                }
            }
            return owner;
        }

        /**
         * Checks the examples of one comment.
         *
         * @param comment the comment
         * @param target the declaration it documents
         */
        private void examples(@NotNull final FileDocs.Comment comment, @NotNull final Target target) {
            final List<LibraryDoc.Example> examples = comment.doc().examples();
            if (examples.size() > MAX_EXAMPLES) {
                this.limit(comment, target, "16 examples");
            }
            for (int index = 0; index < examples.size() && index < MAX_EXAMPLES; index++) {
                final LibraryDoc.Example example = examples.get(index);
                final Span fence = this.span(this.firstLine(example.range()));
                final String[] options = example.info().split(",", -1);
                boolean ignored = false;
                String fails = null;
                for (int option = 1; option < options.length; option++) {
                    final String value = options[option].strip();
                    final boolean failing = value.startsWith("fails=")
                            && CODE.matcher(value.substring("fails=".length())).matches();
                    ignored |= "ignore".equals(value);
                    if (failing) {
                        fails = value.substring("fails=".length());
                    }
                    if (!"ignore".equals(value) && !failing) {
                        this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.UNKNOWN_TAG,
                                        XiniDocCodes.UNKNOWN_TAG.message(Arg.text("kind", "example option"),
                                                Arg.code("name", ModelReports.bounded(value))))
                                .primary(fence, null)
                                .help("the options `ignore` and `fails=XINInnnn`")
                                .build());
                    }
                }
                if (!example.text().stripLeading().startsWith("#xini")) {
                    this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.BROKEN_EXAMPLE,
                                    XiniDocCodes.BROKEN_EXAMPLE.message(Arg.text("n", Integer.toString(index + 1)),
                                            Arg.code("target", ModelReports.bounded(target.name())),
                                            Arg.text("detail", "is no file")))
                            .primary(fence, null)
                            .help("an example is a file; begin it with `#xini 1.1`")
                            .build());
                } else if (!ignored) {
                    this.load(comment, target, example, index + 1, fails);
                }
            }
        }

        /**
         * Loads one example and reports it when it does not pass.
         *
         * <p>An example passes when its load reports no error, and with {@code fails=} when its load reports an error
         * of that code. A failed example is labelled at the doc line of its first error, and each of its errors
         * becomes a help line, which every view of a diagnostic keeps.
         *
         * @param comment the comment that holds the example
         * @param target the declaration it documents
         * @param example the example
         * @param number its number in the comment, from one
         * @param fails the code it must fail with, or {@code null}
         */
        private void load(@NotNull final FileDocs.Comment comment, @NotNull final Target target,
                          @NotNull final LibraryDoc.Example example, final int number, @Nullable final String fails) {
            final ExampleLoader loader = this.budget.loader;
            if (loader == null) {
                return;
            }
            if (this.budget.loaded >= MAX_LOADED_EXAMPLES) {
                if (!this.budget.reported) {
                    this.budget.reported = true;
                    this.limit(comment, target, "1,024 examples per check");
                }
                return;
            }
            if (this.budget.read >= MAX_EXAMPLE_READ) {
                if (!this.budget.reported) {
                    this.budget.reported = true;
                    this.limit(comment, target, "16 MiB read by examples per check");
                }
                return;
            }
            this.budget.loaded++;
            final ExampleOutcome found = loader.load(this.document, example.text(), this.cancellation);
            if (found == null) {
                return;
            }
            this.budget.read += found.read();
            final List<Diagnostic> errors = found.diagnostics().stream()
                    .filter(diagnostic -> diagnostic.severity() == Severity.ERROR).toList();
            final String detail;
            if (fails == null) {
                if (errors.isEmpty()) {
                    return;
                }
                detail = "does not load";
            } else if (errors.isEmpty()) {
                detail = "loads, but `fails=" + fails + "` expects an error";
            } else if (errors.stream().anyMatch(error -> error.code() != null && fails.equals(error.code().id()))) {
                return;
            } else {
                final Set<String> codes = new LinkedHashSet<>();
                errors.forEach(error -> codes.add(error.code() == null ? "an error" : error.code().id()));
                detail = "fails with " + String.join(", ", codes) + ", not " + fails;
            }
            final List<FileDocs.Line> lines = this.exampleLines(comment, example);
            final Span fence = this.span(this.firstLine(example.range()));
            final Span primary = errors.isEmpty() ? fence
                    : this.exampleSpan(errors.getFirst(), found.unit(), example, lines, fence);
            Diagnostic.Builder builder = Diagnostic.builder(XiniDocCodes.BROKEN_EXAMPLE,
                            XiniDocCodes.BROKEN_EXAMPLE.message(Arg.text("n", Integer.toString(number)),
                                    Arg.code("target", ModelReports.bounded(target.name())),
                                    Arg.text("detail", detail)))
                    .primary(primary, null);
            for (int index = 0; index < errors.size() && index < MAX_NOTES; index++) {
                builder = builder.help(describe(errors.get(index)));
            }
            this.diagnostics.emit(builder.build());
        }

        /**
         * Describes an error of an example in one line.
         *
         * @param error the error
         * @return its code and message, as {@code error[XINI1201]: key `host` is defined twice in this file}
         */
        @NotNull
        private static String describe(@NotNull final Diagnostic error) {
            return (error.code() == null ? "error" : "error[" + error.code().id() + "]") + ": "
                    + error.message().toPlainString();
        }

        /**
         * Returns the doc lines that hold the lines of an example, in order.
         *
         * @param comment the comment that holds the example
         * @param example the example
         * @return the lines behind its opening fence, as many as it has lines
         */
        @NotNull
        private List<FileDocs.Line> exampleLines(@NotNull final FileDocs.Comment comment,
                                                 @NotNull final LibraryDoc.Example example) {
            final List<FileDocs.Line> all = comment.lines();
            int fence = 0;
            while (fence < all.size() && all.get(fence).start() + all.get(fence).text().length()
                    < example.range().start()) {
                fence++;
            }
            final int first = Math.min(fence + 1, all.size());
            final int count = (int) example.text().chars().filter(unit -> unit == '\n').count() + 1;
            return all.subList(first, Math.min(all.size(), first + count));
        }

        /**
         * Maps the place of an error of an example onto the doc line that holds it.
         *
         * @param error the error
         * @param unit the unit that holds the example, or {@code null} when the load has none
         * @param example the example
         * @param lines the doc lines that hold the example
         * @param fallback the span to use when the error names no line of the example
         * @return the span of the doc line
         */
        @NotNull
        private Span exampleSpan(@NotNull final Diagnostic error, @Nullable final SourceId unit,
                                 @NotNull final LibraryDoc.Example example, @NotNull final List<FileDocs.Line> lines,
                                 @NotNull final Span fallback) {
            final Span primary = error.anchorSpan();
            if (primary == null || !primary.unit().equals(unit)) {
                return fallback;
            }
            final String text = example.text();
            final int offset = Math.min(primary.range().start(), text.length());
            int line = 0;
            int lineStart = 0;
            for (int index = 0; index < offset; index++) {
                if (text.charAt(index) == '\n') {
                    line++;
                    lineStart = index + 1;
                }
            }
            if (line >= lines.size()) {
                return fallback;
            }
            final FileDocs.Line doc = lines.get(line);
            final int lineEnd = text.indexOf('\n', lineStart);
            final String written = text.substring(lineStart, lineEnd < 0 ? text.length() : lineEnd);
            // an indented fence strips its indentation from the lines of the example
            final int shift = doc.text().endsWith(written) ? doc.text().length() - written.length() : 0;
            final int column = Math.min(shift + offset - lineStart, doc.text().length());
            final int width = Math.max(0, Math.min(primary.range().end() - primary.range().start(),
                    doc.text().length() - column));
            return this.span(TextRange.of(doc.start() + column, doc.start() + column + width));
        }

        /**
         * Checks the links of one comment.
         *
         * <p>A line in a code block or indented as code, a tag line and a definition hold no link. What else refers
         * to nothing follows {@link de.splatgames.aether.xini.syntax.lex.DocLineNames}, by which editors colour the
         * names: code spans, escaped brackets, addresses in angle brackets and task boxes. Addresses in the text and
         * images refer to nothing as well.
         *
         * @param comment the comment
         * @param target the declaration it documents
         */
        private void links(@NotNull final FileDocs.Comment comment, @NotNull final Target target) {
            final Set<String> defined = new HashSet<>();
            for (final FileDocs.Line line : comment.lines()) {
                final Matcher definition = DEFINITION.matcher(line.text());
                if (!line.code() && definition.matches()) {
                    defined.add(label(definition.group(1)));
                }
            }
            int count = 0;
            for (final FileDocs.Line line : comment.lines()) {
                this.cancellation.checkCancelled();
                final String text = line.text();
                if (line.code() || INDENTED.matcher(text).matches() || text.stripLeading().startsWith("@")
                        || DEFINITION.matcher(text).matches()) {
                    continue;
                }
                final Set<Integer> lonely = new HashSet<>();
                final Matcher link = LINK.matcher(text);
                final Matcher scheme = SCHEME.matcher(text);
                int index = 0;
                while (index < text.length()) {
                    final char unit = text.charAt(index);
                    if (unit == '\\') {
                        index += 2;
                    } else if (unit == '`') {
                        index = behindCode(text, index, lonely);
                    } else if (unit == '<') {
                        index = scheme.region(index + 1, text.length()).lookingAt()
                                ? behindAddress(text, index) : index + 1;
                    } else if (unit == '!' && text.startsWith("[", index + 1)) {
                        index = link.region(index + 1, text.length()).lookingAt() ? link.end() : index + 2;
                    } else if (unit == '[' && link.region(index, text.length()).lookingAt()) {
                        if (count++ >= MAX_LINKS) {
                            this.limit(comment, target, "256 links");
                            return;
                        }
                        this.link(link, text, line.start(), defined,
                                this.span(TextRange.of(line.start() + link.start(), line.start() + link.end())),
                                target);
                        index = link.end();
                    } else if (scheme.region(index, text.length()).lookingAt()) {
                        index = behindAddress(text, index);
                    } else {
                        index++;
                    }
                }
            }
        }

        /**
         * Passes an address up to the next blank, or up to the {@code >} that closes it.
         *
         * @param text the line
         * @param start offset of the address or of its {@code <}
         * @return offset behind it
         */
        private static int behindAddress(@NotNull final String text, final int start) {
            int end = start + 1;
            while (end < text.length() && !Character.isWhitespace(text.charAt(end)) && text.charAt(end) != '<'
                    && text.charAt(end) != '>') {
                end++;
            }
            return end < text.length() && text.charAt(end) == '>' ? end + 1 : end;
        }

        /**
         * Passes the code span that begins at a run of backticks, or the run when no run of the same length follows.
         *
         * @param text the line
         * @param start offset of the run
         * @param lonely lengths of runs that have no partner in the rest of the line
         * @return offset behind the span or the run
         */
        private static int behindCode(@NotNull final String text, final int start,
                                      @NotNull final Set<Integer> lonely) {
            final int open = runEnd(text, start);
            final int length = open - start;
            if (lonely.contains(length)) {
                return open;
            }
            int at = text.indexOf('`', open);
            while (at >= 0) {
                final int end = runEnd(text, at);
                if (end - at == length) {
                    return end;
                }
                at = text.indexOf('`', end);
            }
            lonely.add(length);
            return open;
        }

        /**
         * Finds the end of a run of backticks.
         *
         * @param text the line
         * @param start offset of its first backtick
         * @return offset behind its last backtick
         */
        private static int runEnd(@NotNull final String text, final int start) {
            int end = start;
            while (end < text.length() && text.charAt(end) == '`') {
                end++;
            }
            return end;
        }

        /**
         * Folds a label as CommonMark compares labels.
         *
         * @param label the label
         * @return the label in lower case with single blanks
         */
        @NotNull
        private static String label(@NotNull final String label) {
            return label.strip().replaceAll("[ \\t]++", " ").toLowerCase(Locale.ROOT);
        }

        /**
         * Checks one bracketed label and what follows it.
         *
         * @param matcher matcher at the label
         * @param text the line
         * @param base offset of the line in the file
         * @param defined labels of the link reference definitions of the comment
         * @param span the label in the file
         * @param documented the declaration the comment documents
         */
        private void link(@NotNull final Matcher matcher, @NotNull final String text, final int base,
                          @NotNull final Set<String> defined, @NotNull final Span span,
                          @NotNull final Target documented) {
            final String written = matcher.group(1);
            final String destination = matcher.group(2);
            final String reference = matcher.group(3);
            if (destination != null) {
                this.destination(span, this.span(TextRange.of(base + matcher.start(2), base + matcher.end(2))),
                        destination, documented);
                return;
            }
            if (reference == null && matcher.end() < text.length()) {
                final char next = text.charAt(matcher.end());
                if (next == '(' || next == '[' || (next == ':' && text.substring(0, matcher.start()).isBlank())) {
                    return;
                }
            }
            final String named = reference == null || reference.isEmpty() ? written : reference;
            if (defined.contains(label(named))) {
                return;
            }
            final String target = stripTicks(named);
            if (TARGET.matcher(target).matches() && !isTaskBox(text, matcher.start(), target)) {
                final int group = reference == null || reference.isEmpty() ? 1 : 3;
                this.resolve(span, this.span(TextRange.of(base + matcher.start(group), base + matcher.end(group))),
                        target, false, documented);
            }
        }

        /**
         * Checks the destination of a link, which is an address or a doc target.
         *
         * @param span the link
         * @param where the written target, which a quick fix replaces
         * @param written the destination as written
         * @param documented the declaration the comment documents
         */
        private void destination(@NotNull final Span span, @NotNull final Span where,
                                 @NotNull final String written,
                                 @NotNull final Target documented) {
            final String destination = stripAngles(written);
            if (destination.isEmpty() || ADDRESS.matcher(destination).matches()) {
                return;
            }
            final String target = stripTicks(destination);
            if (TARGET.matcher(target).matches()) {
                this.resolve(span, where, target, true, documented);
            } else {
                this.broken(span, where, destination, null, true);
            }
        }

        /**
         * Resolves one doc target and reports what does not resolve.
         *
         * @param span the link
         * @param where the written target, which a quick fix replaces
         * @param target the target
         * @param destination whether the target stands as the destination of a link
         * @param documented the declaration the comment documents
         */
        private void resolve(@NotNull final Span span, @NotNull final Span where,
                             @NotNull final String target, final boolean destination,
                             @NotNull final Target documented) {
            final Matcher matcher = TARGET.matcher(target);
            if (!matcher.matches()) {
                return;
            }
            final String kind = matcher.group(1);
            final String name = matcher.group(2);
            final boolean data = kind == null || "key".equals(kind) || "section".equals(kind)
                    || "module".equals(kind);
            if (documented.pub() && (kind == null || !data) && !name.contains("::") && name.indexOf('.') < 0
                    && Boolean.FALSE.equals(this.members().get(name))) {
                this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.PRIVATE_LINK,
                                XiniDocCodes.PRIVATE_LINK.message(
                                        Arg.code("member", ModelReports.bounded(documented.name())),
                                        Arg.code("target", ModelReports.bounded(name))))
                        .primary(span, null)
                        .help("make `" + ModelReports.bounded(name) + "` `pub`, or remove the link")
                        .build());
                return;
            }
            if (!data || matcher.group(3) != null || name.contains("::")) {
                return;
            }
            final List<String> kinds = new ArrayList<>();
            if (this.names.keys().contains(name)) {
                kinds.add("key");
            }
            if (this.names.modules().contains(name)) {
                kinds.add("module");
            }
            if (this.names.sections().contains(name)) {
                kinds.add("section");
            }
            if (kind != null) {
                if (!kinds.contains(kind)) {
                    this.broken(span, where, target, this.names.close(name), destination);
                }
                return;
            }
            if (kinds.isEmpty()) {
                if (name.indexOf('.') >= 0) {
                    this.broken(span, where, target, this.names.close(name), destination);
                }
                return;
            }
            if (kinds.size() > 1) {
                Diagnostic.Builder builder = Diagnostic.builder(XiniDocCodes.AMBIGUOUS_LINK,
                                XiniDocCodes.AMBIGUOUS_LINK.message(Arg.code("target", ModelReports.bounded(name)),
                                        Arg.text("kinds", kindsText(kinds))))
                        .primary(span, null);
                for (final String each : kinds) {
                    builder = builder.help("write `" + each + "@" + ModelReports.bounded(name) + "`");
                }
                this.diagnostics.emit(builder.build());
            }
        }

        /**
         * Reports a link that resolves to nothing.
         *
         * @param span the link
         * @param where the written target, which a quick fix replaces
         * @param target what it names
         * @param close the closest name, or {@code null}
         * @param destination whether the target stands as a destination, where an address could stand too
         */
        private void broken(@NotNull final Span span, @NotNull final Span where, @NotNull final String target,
                            @Nullable final String close,
                            final boolean destination) {
            Diagnostic.Builder builder = Diagnostic.builder(XiniDocCodes.BROKEN_LINK,
                            XiniDocCodes.BROKEN_LINK.message(Arg.code("target", ModelReports.bounded(target))))
                    .primary(span, null);
            if (close != null) {
                builder = builder.help("did you mean `" + ModelReports.bounded(close) + "`?");
                final Span name = this.nameIn(where, target);
                if (name != null) {
                    builder = builder.suggest(TextFixes.likely("Change to `" + ModelReports.bounded(close) + "`",
                            TextEdit.replace(name, close)));
                }
            } else if (destination) {
                builder = builder.help("a link goes to a declaration or to an `https`, `http` or `mailto` URL");
            }
            this.diagnostics.emit(builder.build());
        }

        /**
         * Returns the part of the written target that the close name replaces.
         *
         * @param where the part of the comment that holds the target, not the label
         * @param target the target as resolved
         * @return the name in the target, behind its kind, or {@code null}
         */
        @Nullable
        private Span nameIn(@NotNull final Span where, @NotNull final String target) {
            final int at = target.indexOf('@');
            String name = at < 0 ? target : target.substring(at + 1);
            if (name.endsWith("()")) {
                name = name.substring(0, name.length() - 2);
            }
            final String text = this.document.text();
            final int start = where.range().start();
            final int end = Math.min(where.range().end(), text.length());
            final int found = start < end ? text.substring(start, end).indexOf(target) : -1;
            final int offset = start + found + at + 1;
            return found < 0 || name.isEmpty() ? null : this.span(TextRange.of(offset, offset + name.length()));
        }

        /**
         * Returns the part of a span that stands behind a marker.
         *
         * @param span the span that holds the marker
         * @param marker the characters before the part
         * @param part the part
         * @return the span of the part, or the whole span when it is not found
         */
        @NotNull
        private Span behind(@NotNull final Span span, @NotNull final String marker, @NotNull final String part) {
            final String text = this.document.text();
            final int end = Math.min(span.range().end(), text.length());
            final int found = text.substring(Math.min(span.range().start(), end), end).indexOf(marker + part);
            final int start = span.range().start() + found + marker.length();
            return found < 0 ? span : this.span(TextRange.of(start, start + part.length()));
        }

        /**
         * Reports the value of a secret key in one comment, once per key, at the line where it begins.
         *
         * @param comment the comment
         */
        private void secrets(@NotNull final FileDocs.Comment comment) {
            if (this.secrets.isEmpty() || comment.lines().isEmpty()) {
                return;
            }
            this.secrets.find(comment.lines(), this.cancellation).forEach((path, line) ->
                    this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.SECRET_IN_DOC,
                                    XiniDocCodes.SECRET_IN_DOC.message(Arg.code("path", ModelReports.bounded(path))))
                            .primary(this.lineSpan(line), null)
                            .help("remove the value; documentation shows a secret as `***`")
                            .build()));
        }

        /**
         * Reports a named module without a file doc, when the lint is enabled.
         *
         * @param module the module name
         */
        private void missingFileDoc(@NotNull final String module) {
            SyntaxToken found = null;
            for (final SyntaxToken token : this.tree().root().descendantTokens()) {
                this.cancellation.checkCancelled();
                if (XiniKind.of(token.kind()) == XiniKind.KW_MODULE) {
                    found = token;
                    break;
                }
            }
            if (found == null) {
                return;
            }
            final Span span = this.span(found.range());
            if (!this.diagnostics.isEnabled(XiniDocCodes.MISSING_DOCS, span)) {
                return;
            }
            this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.MISSING_DOCS,
                            XiniDocCodes.MISSING_DOCS.message(Arg.code("member", ModelReports.bounded(module))))
                    .primary(span, null)
                    .help("add `//!` lines to the header")
                    .build());
        }

        /**
         * Reports an unknown tag with the closest tag or the place where its fact is said.
         *
         * @param span the tag line
         * @param name the name as written
         */
        private void unknownTag(@NotNull final Span span, @NotNull final String name) {
            Diagnostic.Builder builder = Diagnostic.builder(XiniDocCodes.UNKNOWN_TAG,
                            XiniDocCodes.UNKNOWN_TAG.message(Arg.text("kind", "tag"),
                                    Arg.code("name", "@" + ModelReports.bounded(name))))
                    .primary(span, null);
            final String lower = name.toLowerCase(Locale.ROOT);
            final String fact = FACTS.get(lower);
            if (fact != null) {
                builder = builder.help(fact);
            } else {
                final String close = TAGS.contains(lower) ? lower : EditDistance.bestMatch(lower, TAGS);
                if (close != null) {
                    builder = builder.help("did you mean `@" + close + "`?");
                }
            }
            this.diagnostics.emit(builder.build());
        }

        /**
         * Reports a tag that breaks its rule.
         *
         * @param span the tag line
         * @param name the tag name
         * @param detail what is wrong
         */
        private void invalid(@NotNull final Span span, @NotNull final String name, @NotNull final String detail) {
            this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.INVALID_TAG,
                    XiniDocCodes.INVALID_TAG.message(Arg.code("tag", "@" + name), Arg.text("detail", detail)))
                    .primary(span, null).build());
        }

        /**
         * Reports documentation beyond one limit.
         *
         * @param comment the comment
         * @param target the declaration it documents
         * @param limit the limit as words
         */
        private void limit(@NotNull final FileDocs.Comment comment, @NotNull final Target target,
                           @NotNull final String limit) {
            this.diagnostics.emit(Diagnostic.builder(XiniDocCodes.LIMIT,
                            XiniDocCodes.LIMIT.message(Arg.code("target", ModelReports.bounded(target.name())),
                                    Arg.text("limit", limit)))
                    .primary(this.lineSpan(comment.lines().getFirst()), null)
                    .help("split the text, or move examples to the module's file doc")
                    .build());
        }

        /**
         * Cuts the first line out of a range.
         *
         * @param range range in the file
         * @return its first line
         */
        @NotNull
        private TextRange firstLine(@NotNull final TextRange range) {
            final String text = this.document.text();
            int end = range.start();
            while (end < range.end() && end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
                end++;
            }
            return TextRange.of(range.start(), end);
        }

        /**
         * Returns the span of the first {@code ///} line above a token, marks included.
         *
         * @param token the token below the comment
         * @return the span of the line without trailing blanks, or the token's when no doc line stands above it
         */
        @NotNull
        private Span docLine(@NotNull final SyntaxToken token) {
            int offset = token.fullRange().start();
            for (final SyntaxTrivia trivia : token.leadingTrivia()) {
                if (XiniKind.of(trivia.kind()) == XiniKind.DOC_COMMENT) {
                    return this.span(TextRange.of(offset, offset + trivia.text().stripTrailing().length()));
                }
                offset += trivia.text().length();
            }
            return this.span(token.range());
        }

        /**
         * Returns the span of one line of a comment.
         *
         * @param line the line
         * @return its span without trailing blanks
         */
        @NotNull
        private Span lineSpan(@NotNull final FileDocs.Line line) {
            return this.span(TextRange.of(line.start(), line.start() + line.text().stripTrailing().length()));
        }

        /**
         * Returns a span in the file.
         *
         * @param range range in the file
         * @return the span
         */
        @NotNull
        private Span span(@NotNull final TextRange range) {
            return Span.of(this.document.unit().id(), range);
        }

        /**
         * Returns the first word of a text.
         *
         * @param text the text
         * @return the word, or an empty string
         */
        @NotNull
        private static String firstWord(@NotNull final String text) {
            final String stripped = text.strip();
            int end = 0;
            while (end < stripped.length() && !Character.isWhitespace(stripped.charAt(end))) {
                end++;
            }
            return stripped.substring(0, end);
        }

        /**
         * Removes one pair of backticks around a label.
         *
         * @param label the label
         * @return the label without them
         */
        @NotNull
        private static String stripTicks(@NotNull final String label) {
            return label.length() > 1 && label.startsWith("`") && label.endsWith("`")
                    ? label.substring(1, label.length() - 1) : label;
        }

        /**
         * Removes one pair of angle brackets around a destination.
         *
         * @param destination the destination
         * @return the destination without them
         */
        @NotNull
        private static String stripAngles(@NotNull final String destination) {
            return destination.length() > 1 && destination.startsWith("<") && destination.endsWith(">")
                    ? destination.substring(1, destination.length() - 1) : destination;
        }

        /**
         * Tells whether a label is the box of a task list item, as {@code - [x]}.
         *
         * @param text the line
         * @param start offset of the opening bracket
         * @param label the label
         * @return whether it is a task box
         */
        private static boolean isTaskBox(@NotNull final String text, final int start, @NotNull final String label) {
            return ("x".equals(label) || "X".equals(label))
                    && TASK_PREFIX.matcher(text.substring(0, start)).matches();
        }
    }
}

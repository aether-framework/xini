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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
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
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks the doc comments of the files of one load and reports what the documentation check finds.
 *
 * <p>Only a file whose version reads doc comments, {@code 1.1} or later, is checked. The check reads the text alone;
 * it loads no example and runs nothing. It reports unknown tags and example options, tags that break their rule,
 * examples that do not begin with {@code #xini}, links to key paths, sections and modules that name nothing or more
 * than one thing, destinations that are neither a target nor an allowed address, documentation beyond its limits, the
 * value of a {@code secret} key repeated in a doc comment, and a named module without a file doc. A link to a member
 * of script code, such as a type or a function, is left unresolved and reports nothing.
 *
 * <p>The class has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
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
     * Most names of one check that a close name is looked for, as each search reads every name of the load.
     */
    private static final int MAX_SUGGESTIONS = 32;

    /**
     * Prevents instances.
     */
    private DocumentationCheck() {
    }

    /**
     * Checks every file of a load that reads doc comments.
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
        Objects.requireNonNull(graph, "graph");
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(cancellation, "cancellation");
        final Diagnostics diagnostics = Diagnostics.create();
        final Names names = Names.of(graph, snapshot, cancellation);
        final SecretMatcher secrets = SecretMatcher.of(names.secrets());
        for (final XiniDocument document : graph.documents()) {
            cancellation.checkCancelled();
            if (document.options().docComments()) {
                new FileCheck(document, names, secrets, diagnostics, cancellation).run(snapshot);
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
            final XiniValue current = SecretPayloads.unmask(open.pop());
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
                    starts.putIfAbsent(section.span().range().start(), new Target(path, true));
                    starts.putIfAbsent(section.pathSpan().range().start(), new Target(path, true));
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
                    starts.putIfAbsent(declaration.span().range().start(), new Target(path, true));
                    starts.putIfAbsent(declaration.keySpan().range().start(), new Target(path, true));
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
         * <p>A value shorter than four Unicode scalar values is not compared. A reference to a symbol is compared as
         * read only, as the file writes the symbol's name in its place.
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
            final String read = value != null && SecretPayloads.unmask(value) instanceof final XiniValue.Text text
                    ? text.value() : null;
            final String measured = read != null ? read : written;
            if (measured.codePointCount(0, measured.length()) < MIN_SECRET) {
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
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Target(@NotNull String name, boolean data) {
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
         * Token observed once per comment and per line.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Stores the state of one file.
         *
         * @param document the file
         * @param names names of the load
         * @param secrets finds the secret values of the load
         * @param diagnostics receives the findings
         * @param cancellation cooperative token
         */
        FileCheck(@NotNull final XiniDocument document, @NotNull final Names names,
                  @NotNull final SecretMatcher secrets, @NotNull final Diagnostics diagnostics,
                  @NotNull final Cancellation cancellation) {
            this.document = document;
            this.names = names;
            this.secrets = secrets;
            this.diagnostics = diagnostics;
            this.cancellation = cancellation;
        }

        /**
         * Checks every comment of the file and the file doc of a module.
         *
         * @param snapshot resolved model, which names the module of the file
         */
        void run(@NotNull final XiniResolvedSnapshot snapshot) {
            final XiniFile file = snapshot.file(this.document.image().resource());
            final String module = file == null ? null : file.module();
            final List<FileDocs.Comment> comments = FileDocs.comments(this.document.syntax(), this.cancellation);
            boolean fileDoc = false;
            for (final FileDocs.Comment comment : comments) {
                this.cancellation.checkCancelled();
                final Target target;
                if (comment.target() == null) {
                    fileDoc = true;
                    target = new Target(module != null ? module : this.document.unit().name(), true);
                } else {
                    target = this.target(comment.target());
                }
                this.comment(comment, target);
            }
            if (module != null && !fileDoc) {
                this.missingFileDoc(module);
            }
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
            for (int index = 0; current != null && index < MAX_TAGS; index++) {
                final Target known = starts.get(current.range().start());
                if (known != null) {
                    return known;
                }
                final XiniKind kind = XiniKind.of(current.kind());
                if (kind == XiniKind.IDENT) {
                    return new Target(current.text(), false);
                }
                if (kind == XiniKind.EOF || hasNewline(current)) {
                    break;
                }
                current = current.nextToken();
            }
            return new Target(token.text(), false);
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
                    case "see" -> this.see(span, tag.text());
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
         */
        private void see(@NotNull final Span span, @NotNull final String text) {
            final String stripped = text.strip();
            final Matcher link = LINK.matcher(stripped);
            String first = firstWord(stripped);
            if (link.lookingAt()) {
                if (link.group(2) != null) {
                    this.destination(span, link.group(2));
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
                this.resolve(span, target, false);
            } else {
                this.broken(span, target, null, true);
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
                for (int option = 1; option < options.length; option++) {
                    final String value = options[option].strip();
                    if (!"ignore".equals(value) && !(value.startsWith("fails=")
                            && CODE.matcher(value.substring("fails=".length())).matches())) {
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
                }
            }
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
                        this.link(link, text, defined,
                                this.span(TextRange.of(line.start() + link.start(), line.start() + link.end())));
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
         * @param defined labels of the link reference definitions of the comment
         * @param span the label in the file
         */
        private void link(@NotNull final Matcher matcher, @NotNull final String text,
                          @NotNull final Set<String> defined, @NotNull final Span span) {
            final String written = matcher.group(1);
            final String destination = matcher.group(2);
            final String reference = matcher.group(3);
            if (destination != null) {
                this.destination(span, destination);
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
                this.resolve(span, target, false);
            }
        }

        /**
         * Checks the destination of a link, which is an address or a doc target.
         *
         * @param span the link
         * @param written the destination as written
         */
        private void destination(@NotNull final Span span, @NotNull final String written) {
            final String destination = stripAngles(written);
            if (destination.isEmpty() || ADDRESS.matcher(destination).matches()) {
                return;
            }
            final String target = stripTicks(destination);
            if (TARGET.matcher(target).matches()) {
                this.resolve(span, target, true);
            } else {
                this.broken(span, destination, null, true);
            }
        }

        /**
         * Resolves one doc target and reports what does not resolve.
         *
         * @param span the link
         * @param target the target
         * @param destination whether the target stands as the destination of a link
         */
        private void resolve(@NotNull final Span span, @NotNull final String target, final boolean destination) {
            final Matcher matcher = TARGET.matcher(target);
            if (!matcher.matches()) {
                return;
            }
            final String kind = matcher.group(1);
            final String name = matcher.group(2);
            final boolean data = kind == null || "key".equals(kind) || "section".equals(kind)
                    || "module".equals(kind);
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
                    this.broken(span, target, this.names.close(name), destination);
                }
                return;
            }
            if (kinds.isEmpty()) {
                if (name.indexOf('.') >= 0) {
                    this.broken(span, target, this.names.close(name), destination);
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
         * @param target what it names
         * @param close the closest name, or {@code null}
         * @param destination whether the target stands as a destination, where an address could stand too
         */
        private void broken(@NotNull final Span span, @NotNull final String target, @Nullable final String close,
                            final boolean destination) {
            Diagnostic.Builder builder = Diagnostic.builder(XiniDocCodes.BROKEN_LINK,
                            XiniDocCodes.BROKEN_LINK.message(Arg.code("target", ModelReports.bounded(target))))
                    .primary(span, null);
            if (close != null) {
                builder = builder.help("did you mean `" + ModelReports.bounded(close) + "`?");
            } else if (destination) {
                builder = builder.help("a link goes to a declaration or to an `https`, `http` or `mailto` URL");
            }
            this.diagnostics.emit(builder.build());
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
            for (final SyntaxToken token : this.document.syntax().root().descendantTokens()) {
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

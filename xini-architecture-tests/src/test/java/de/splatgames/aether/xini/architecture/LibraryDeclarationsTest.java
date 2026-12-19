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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.architecture.support.Findings;
import de.splatgames.aether.xini.architecture.support.LibraryComment;
import de.splatgames.aether.xini.architecture.support.LibraryComment.Line;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Declared;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Kind;
import de.splatgames.aether.xini.architecture.support.LibraryLinks;
import de.splatgames.aether.xini.architecture.support.LibrarySources;
import de.splatgames.aether.xini.architecture.support.ListingFile;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the declarations of the standard library: where each stands, what its doc comment says, what it costs and
 * where its links lead.
 *
 * <p>The texts are read from the source tree, so a repaired text passes before the generated sources are rendered
 * again. A failure is repaired in the text.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryDeclarationsTest {

    /**
     * Reviewed list of the built-ins and their costs.
     */
    private static final String ROWS = "xini-architecture-tests/src/test/resources/closed-world/builtins.txt";

    /**
     * List of the built-ins without an implementation.
     */
    private static final String PENDING =
            "xini-architecture-tests/src/test/resources/closed-world/pending-builtins.txt";

    /**
     * Modules whose declarations have their bodies in Java.
     */
    private static final Set<String> INTRINSIC_MODULES = Set.of("prelude", "clock", "env", "random");

    /**
     * Functions that state no cost, because the reviewed list has no row for them.
     */
    private static final Set<String> WITHOUT_COST = Set.of("quantity.count", "clock::now", "clock::unix_millis",
            "env::get", "random::next_double", "random::next_int", "random::next_long");

    /**
     * Part of every receiver, type and free function. A capability stands for all its functions.
     */
    private static final Map<String, String> HOMES = homes("""
            xini:clock = clock
            xini:env = env
            xini:random = random
            xini:prelude/collections/list = List
            xini:prelude/collections/map = Map
            xini:prelude/config/section = Section
            xini:prelude/config/value = Value
            xini:prelude/core/any = Any
            xini:prelude/core/assertions = prelude.assert prelude.debug prelude.fail prelude.todo prelude.unreachable
            xini:prelude/core/boolean = bool boolean
            xini:prelude/core/comparison = prelude.clamp prelude.max prelude.min
            xini:prelude/core/display = displayable
            xini:prelude/core/never = never
            xini:prelude/numeric/big = bigint decimal
            xini:prelude/numeric/conversion = numeric
            xini:prelude/numeric/float = double f32 f64 float
            xini:prelude/numeric/integer = i16 i32 i64 i8 int integer long u16 u32 u64 u8
            xini:prelude/outcome/option = Option
            xini:prelude/outcome/result = Result
            xini:prelude/quantity/duration = duration
            xini:prelude/quantity/quantity = quantity
            xini:prelude/quantity/size = size
            xini:prelude/temporal/date = date
            xini:prelude/temporal/datetime = datetime
            xini:prelude/temporal/offsetdatetime = offsetdatetime
            xini:prelude/temporal/period = period
            xini:prelude/temporal/time = time
            xini:prelude/text/char = char
            xini:prelude/text/path = path
            xini:prelude/text/string = string
            xini:prelude/text/uri = uri
            """);

    /**
     * Tag line: the name and the text behind it.
     */
    private static final Pattern TAG = Pattern.compile("@(\\S*)\\s*(.*)");

    /**
     * Start of a line that Markdown takes for a list, a heading, a quote or a table.
     */
    private static final Pattern BLOCK = Pattern.compile("(?:[-+*]|#{1,6}|[0-9]{1,9}[.)])(?:\\s.*)?|[>|].*");

    /**
     * Form of a diagnostic code.
     */
    private static final Pattern CODE = Pattern.compile("XINI[0-9]{4}");

    @Test
    @DisplayName("only an intrinsic module declares intrinsics, and each stands in the part of its receiver")
    void standInTheirParts() {
        final List<LibraryPart> parts = parts();
        assertThat(placement(parts, LibraryDeclarations.read(parts), HOMES)).isEmpty();
    }

    @Test
    @DisplayName("every declaration is documented completely")
    void areDocumented() {
        assertThat(docs(parts())).isEmpty();
    }

    @Test
    @DisplayName("every cost line equals the reviewed row")
    void stateTheReviewedCost() {
        final Repository repository = Repository.current();
        final Map<String, String> rows = new LinkedHashMap<>();
        for (final String line : entries(repository, ROWS)) {
            final int bar = line.indexOf(" | ");
            rows.put(line.substring(0, bar), line.substring(bar + " | ".length()));
        }
        assertThat(rows).isNotEmpty();
        assertThat(costs(parts(), rows, Set.copyOf(entries(repository, PENDING)))).isEmpty();
    }

    @Test
    @DisplayName("every link leads to a declaration")
    void linksResolve() {
        assertThat(links(parts())).isEmpty();
    }

    @Test
    @DisplayName("every declaration has an example that is an ordinary file and uses it")
    void examplesAreFiles() {
        assertThat(examples(parts())).isEmpty();
    }

    /**
     * Reads the library from the source tree.
     *
     * @return the parts
     */
    @NotNull
    private static List<LibraryPart> parts() {
        final List<LibraryPart> parts = LibrarySources.read(Repository.current());
        assertThat(parts).as("parts below " + LibrarySources.DIRECTORY).isNotEmpty();
        return parts;
    }

    /**
     * Reads the lines of a list that must exist.
     *
     * @param repository repository with the list
     * @param path path of the list
     * @return the lines
     */
    @NotNull
    private static List<String> entries(@NotNull final Repository repository, @NotNull final String path) {
        final ListingFile listing = ListingFile.read(repository, path);
        assertThat(listing).as(path).isNotNull();
        return listing.entries().stream().map(ListingFile.Entry::text).toList();
    }

    /**
     * Reads the table of the parts.
     *
     * @param table one part with what it holds per line
     * @return the part of each entry
     */
    @NotNull
    private static Map<String, String> homes(@NotNull final String table) {
        final Map<String, String> result = new HashMap<>();
        table.lines().map(line -> line.split(" = ", 2))
                .forEach(row -> List.of(row[1].split(" ")).forEach(owner -> result.put(owner, row[0])));
        return Map.copyOf(result);
    }

    /**
     * Checks the marks and the places of the declarations.
     *
     * @param parts parts to check
     * @param declared declarations of the parts
     * @param homes part of each receiver, type and free function
     * @return the findings
     */
    @NotNull
    private static List<String> placement(@NotNull final List<LibraryPart> parts,
                                          @NotNull final List<Declared> declared,
                                          @NotNull final Map<String, String> homes) {
        final Findings findings = Findings.create();
        final Set<String> owners = new HashSet<>();
        for (final Declared each : declared) {
            final String place = each.part().resource().canonical();
            final int line = LibraryComment.lineAt(each.part(), each.name().start());
            final boolean module = INTRINSIC_MODULES.contains(each.part().module());
            if (each.intrinsic() && !module) {
                findings.add(place, line, each.id() + " is intrinsic, which only the modules "
                        + INTRINSIC_MODULES.stream().sorted().toList() + " may declare");
            } else if (each.intrinsic() && each.kind() == Kind.ALIAS) {
                findings.add(place, line, each.id() + " is an alias and needs no `#[intrinsic]`");
            } else if (!each.intrinsic() && module && each.kind() != Kind.ALIAS) {
                findings.add(place, line, each.id() + " has no body and no `#[intrinsic]`");
            }
            final String owner = owner(each);
            owners.add(owner);
            final String home = homes.get(owner);
            if (home == null) {
                findings.add(place, line, each.id() + " has no part; add `" + owner + "` to the table of this test");
            } else if (!home.equals(place)) {
                findings.add(place, line, each.id() + " belongs to " + home);
            }
        }
        homes.forEach((owner, home) -> {
            if (!owners.contains(owner)) {
                findings.add(home, 0, "`" + owner + "` is in the table of this test and is not declared");
            }
        });
        for (final LibraryPart part : parts) {
            strayLines(part, declared, findings);
        }
        return findings.list();
    }

    /**
     * Finds what decides about the place of a declaration.
     *
     * @param declared the declaration
     * @return the receiver, the enum of a variant, the module of a capability, or the id itself
     */
    @NotNull
    private static String owner(@NotNull final Declared declared) {
        final String id = declared.id();
        return switch (declared.kind()) {
            case METHOD, CONSTANT, VARIANT -> id.substring(0, id.lastIndexOf('.'));
            case FUNCTION -> id.contains("::") ? id.substring(0, id.indexOf("::")) : id;
            case TYPE, ALIAS, ENUM -> id;
        };
    }

    /**
     * Reports marks with an argument, and marks and doc lines that belong to no declaration.
     *
     * @param part part to check
     * @param declared declarations of all parts
     * @param findings list that takes the findings
     */
    private static void strayLines(@NotNull final LibraryPart part, @NotNull final List<Declared> declared,
                                   @NotNull final Findings findings) {
        final List<Declared> own = declared.stream().filter(each -> each.part().equals(part)).toList();
        int start = 0;
        int number = 1;
        for (final String written : part.text().split("\n", -1)) {
            final String line = written.strip();
            final int offset = start + written.indexOf(line);
            final boolean mark = line.startsWith("#[intrinsic");
            if (mark && !line.equals("#[intrinsic]")) {
                findings.add(part.resource().canonical(), number, "`#[intrinsic]` takes no argument and stands alone");
            }
            if ((mark || line.startsWith("///") && !line.startsWith("////"))
                    && own.stream().noneMatch(each -> each.range().start() <= offset
                            && offset < each.name().start())) {
                findings.add(part.resource().canonical(), number, "this line belongs to no declaration");
            }
            start += written.length() + 1;
            number++;
        }
    }

    /**
     * Checks the doc comments.
     *
     * @param parts parts to check
     * @return the findings
     */
    @NotNull
    private static List<String> docs(@NotNull final List<LibraryPart> parts) {
        final Findings findings = Findings.create();
        for (final LibraryComment comment : LibraryComment.read(parts, LibraryDeclarations.read(parts))) {
            final LibraryDoc doc = comment.doc();
            if (doc.summary().isEmpty()) {
                report(findings, comment, "has no summary");
            }
            lines(comment, findings);
            final Declared declared = comment.declared();
            if (declared == null) {
                continue;
            }
            final boolean callable = declared.kind() == Kind.FUNCTION || declared.kind() == Kind.METHOD;
            final String head = LibraryDoc.head(comment.part().text(), declared.range());
            final Signature signature = callable ? Signature.of(head) : new Signature(List.of(), false);
            if (!List.copyOf(doc.parameters().keySet()).equals(signature.parameters())) {
                report(findings, comment, "has `@param` for " + List.copyOf(doc.parameters().keySet())
                        + " and the parameters " + signature.parameters());
            }
            if (signature.returns() && doc.returns() == null) {
                report(findings, comment, "returns a value and has no `@return`");
            } else if (!signature.returns() && doc.returns() != null) {
                report(findings, comment, "returns no value and has a `@return`");
            }
            if (!callable && !doc.traps().isEmpty()) {
                report(findings, comment, "is not called and has a `@trap`");
            }
        }
        return findings.list();
    }

    /**
     * Checks what only the written lines of a doc comment show.
     *
     * @param comment comment to check
     * @param findings list that takes the findings
     */
    private static void lines(@NotNull final LibraryComment comment, @NotNull final Findings findings) {
        final String place = comment.part().resource().canonical();
        final Set<String> tags = new HashSet<>();
        Line previous = null;
        boolean open = false;
        for (final Line line : comment.lines()) {
            if (line.code()) {
                open = line.opens() || !line.text().startsWith("```");
                if (line.opens() && !tags.isEmpty()) {
                    findings.add(place, line.number(), "an example stands before the first tag");
                }
            } else if (line.text().startsWith("@")) {
                final Matcher tag = TAG.matcher(line.text());
                if (tag.matches()) {
                    final String problem = tag(tag.group(1), tag.group(2), tags);
                    if (problem != null) {
                        findings.add(place, line.number(), problem);
                    }
                }
            } else if (previous != null && !previous.code() && !previous.text().isEmpty()
                    && !BLOCK.matcher(previous.text()).matches() && BLOCK.matcher(line.text()).matches()) {
                findings.add(place, line.number(), "a wrapped line begins like a Markdown block; wrap it elsewhere");
            }
            previous = line;
        }
        if (open) {
            report(findings, comment, "has a code block without an end");
        }
    }

    /**
     * Checks one tag.
     *
     * @param name name of the tag
     * @param text text in the line of the tag
     * @param seen tags before it, which takes this one
     * @return what is wrong, or {@code null}
     */
    @Nullable
    private static String tag(@NotNull final String name, @NotNull final String text,
                              @NotNull final Set<String> seen) {
        final String[] words = text.split("\\s+", 2);
        final boolean named = name.equals("param") || name.equals("trap");
        final String key = named || name.equals("see") ? '@' + name + ' ' + words[0] : '@' + name;
        if (!seen.add(key)) {
            return '`' + key + "` is written twice";
        }
        return switch (name) {
            case "param", "trap" -> {
                if (words.length < 2) {
                    yield '`' + key.strip() + "` has no text";
                }
                // The explanation of a code is a resource of the module that reports it.
                yield name.equals("trap") && (!CODE.matcher(words[0]).matches()
                        || LibraryDeclarationsTest.class.getResource(
                                "/META-INF/aether-nodes/explain/XINI/" + words[0] + ".md") == null)
                        ? '`' + words[0] + "` is no diagnostic code" : null;
            }
            case "return", "see" -> text.isEmpty() ? "`@" + name + "` has no text" : null;
            case "since" -> "`@since` is not written in the library; `#[stable(version)]` states it";
            default -> "`@" + name + "` is no tag";
        };
    }

    /**
     * Compares the cost lines with the reviewed rows.
     *
     * @param parts parts to check
     * @param rows cost of each built-in as the reviewed list writes it
     * @param pending built-ins that have no implementation and therefore no row yet
     * @return the findings
     */
    @NotNull
    private static List<String> costs(@NotNull final List<LibraryPart> parts, @NotNull final Map<String, String> rows,
                                      @NotNull final Set<String> pending) {
        final Findings findings = Findings.create();
        final Set<String> missing = new HashSet<>(rows.keySet());
        for (final LibraryComment comment : LibraryComment.read(parts, LibraryDeclarations.read(parts))) {
            final String id = comment.subject();
            final String stated = comment.doc().cost();
            final Declared declared = comment.declared();
            missing.remove(id);
            if (declared == null || declared.kind() != Kind.FUNCTION && declared.kind() != Kind.METHOD) {
                if (stated != null) {
                    report(findings, comment, "is not called and states a cost");
                }
                continue;
            }
            final String row = rows.get(id);
            if (row != null) {
                final String expected = row.replaceFirst("^steps: ", "steps ")
                        .replaceFirst("; allocation: ", "; allocation ");
                if (!expected.equals(stated)) {
                    report(findings, comment, "states the cost `" + stated + "`, the reviewed row is `" + expected
                            + '`');
                }
            } else if (WITHOUT_COST.contains(id)) {
                if (stated != null) {
                    report(findings, comment, "states a cost and has no reviewed row");
                }
            } else if (!pending.contains(id)) {
                report(findings, comment, "has no row in " + ROWS);
            } else if (stated == null) {
                report(findings, comment, "states no cost");
            }
        }
        missing.forEach(id -> findings.add(ROWS, 0, id + " has no declaration"));
        return findings.list();
    }

    /**
     * Checks the links in the text and in the {@code @see} tags.
     *
     * @param parts parts to check
     * @return the findings
     */
    @NotNull
    private static List<String> links(@NotNull final List<LibraryPart> parts) {
        final Findings findings = Findings.create();
        final List<Declared> declared = LibraryDeclarations.read(parts);
        final LibraryLinks links = new LibraryLinks(declared);
        for (final LibraryComment comment : LibraryComment.read(parts, declared)) {
            final String module = comment.part().module();
            for (final String see : comment.doc().see()) {
                final String problem = links.problem(see.split("\\s", 2)[0], module);
                if (problem != null) {
                    report(findings, comment, problem);
                }
            }
            for (final String paragraph : paragraphs(comment)) {
                links.broken(paragraph, module).forEach(problem -> report(findings, comment, problem));
            }
        }
        return findings.list();
    }

    /**
     * Joins the lines of each paragraph and of each tag, because a code span may be wrapped.
     *
     * @param comment comment to read
     * @return the paragraphs without the code blocks
     */
    @NotNull
    private static List<String> paragraphs(@NotNull final LibraryComment comment) {
        final List<String> result = new ArrayList<>();
        final StringBuilder paragraph = new StringBuilder();
        for (final Line line : comment.lines()) {
            if (line.code() || line.text().isEmpty() || line.text().startsWith("@")) {
                result.add(paragraph.toString());
                paragraph.setLength(0);
            }
            if (!line.code()) {
                paragraph.append(line.text()).append(' ');
            }
        }
        result.add(paragraph.toString());
        return result;
    }

    /**
     * Checks that the examples exist, parse as ordinary files and show their declaration.
     *
     * @param parts parts to check
     * @return the findings
     */
    @NotNull
    private static List<String> examples(@NotNull final List<LibraryPart> parts) {
        final Findings findings = Findings.create();
        final XiniLanguage ordinary = XiniLanguage.of(XiniLevel.XINI,
                XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED));
        for (final LibraryComment comment : LibraryComment.read(parts, LibraryDeclarations.read(parts))) {
            final Declared declared = comment.declared();
            final String place = comment.part().resource().canonical();
            if (declared != null && declared.kind() != Kind.ALIAS && comment.doc().examples().isEmpty()) {
                report(findings, comment, "has no example");
            }
            for (final LibraryDoc.Example example : comment.doc().examples()) {
                final int fence = LibraryComment.lineAt(comment.part(), example.range().start());
                if (!example.info().isEmpty() && !example.info().equals("xini")) {
                    findings.add(place, fence, "`" + example.info() + "` is no plain example");
                }
                if (!example.text().matches("(?s)#xini 1(\\.[0-9]+)?\n.*")) {
                    findings.add(place, fence, "an example is a whole file and begins with `#xini`");
                }
                final SourceText text = SourceText.of("example", example.text());
                for (final Diagnostic diagnostic : ordinary.parse(SourceUnit.standalone(text)).diagnostics()) {
                    final int line = (int) example.text().substring(0, diagnostic.anchorSpan().start()).chars()
                            .filter(unit -> unit == '\n').count();
                    findings.add(place, fence + 1L + line, "the parser reports " + diagnostic.code().id());
                }
                if (declared != null && Set.of(Kind.FUNCTION, Kind.METHOD, Kind.CONSTANT).contains(declared.kind())) {
                    final String name = declared.id().substring(
                            Math.max(declared.id().lastIndexOf('.'), declared.id().lastIndexOf(':')) + 1);
                    if (!Pattern.compile("\\b" + name + "\\b").matcher(example.text()).find()) {
                        findings.add(place, fence, "the example does not use " + declared.id());
                    }
                }
            }
        }
        return findings.list();
    }

    /**
     * Adds a finding at the declaration of a comment.
     *
     * @param findings list that takes the finding
     * @param comment the comment
     * @param message what is wrong, as the rest of a sentence about the declaration
     */
    private static void report(@NotNull final Findings findings, @NotNull final LibraryComment comment,
                               @NotNull final String message) {
        findings.add(comment.part().resource().canonical(), comment.line(), comment.subject() + ": " + message);
    }

    /**
     * Holds what the tags of a function have to describe.
     *
     * @param parameters names of the parameters without {@code self}
     * @param returns whether a call has a value
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Signature(@NotNull List<String> parameters, boolean returns) {

        /**
         * Reads the head of a function.
         *
         * @param head head without its docs and its final semicolon
         * @return the signature
         */
        @NotNull
        private static Signature of(@NotNull final String head) {
            // An arrow would close an angle bracket.
            final String text = head.replace("->", "\u2192");
            final List<String> parameters = new ArrayList<>();
            final int open = text.indexOf('(');
            int depth = 0;
            int start = open + 1;
            int index = open;
            do {
                final char unit = text.charAt(index);
                depth += "(<".indexOf(unit) >= 0 ? 1 : ")>".indexOf(unit) >= 0 ? -1 : 0;
                if (depth == 0 || depth == 1 && unit == ',') {
                    final String parameter = text.substring(start, index).strip();
                    if (parameter.contains(":")) {
                        parameters.add(parameter.substring(0, parameter.indexOf(':')).strip());
                    }
                    start = index + 1;
                }
                index++;
            } while (depth > 0);
            final String result = text.substring(index).strip();
            return new Signature(List.copyOf(parameters),
                    result.startsWith("\u2192") && !result.substring(1).strip().equals("never"));
        }
    }

    /**
     * Verifies each rule on a text that breaks it.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @Nested
    class CheckerItself {

        /**
         * Doc comment without a mistake for a function {@code f(a) -> int}.
         */
        private static final String GOOD = """
                /// Adds one to `a`, like [g()], [`int`] and [the other][int::h].
                ///
                /// Cost: steps 1 +
                /// n; allocation 0.
                ///
                /// ```xini
                /// #xini 1
                /// #scripts allow
                /// @ = 1
                /// v = ${ f(1) } # 2
                /// ```
                ///
                /// @param a the number, not [0, 1]
                /// @return the sum
                /// @trap XINI3001 when it is too large
                /// @see xini.prelude::int
                #[intrinsic]
                pub fn f(a: int) -> int;
                """;

        /**
         * Declarations that the links of {@link #GOOD} name.
         */
        private static final String OTHERS = """
                /// G.
                #[intrinsic] pub fn g();
                /// Int.
                #[intrinsic] pub type int;
                impl int {
                    /// H.
                    #[intrinsic] fn h(self);
                }
                """;

        @Test
        @DisplayName("accepts a text without a mistake")
        void acceptsGoodText() {
            final List<LibraryPart> parts = this.library("prelude/a/b", GOOD.replace("/// @ = 1\n", ""));
            final List<LibraryPart> all = List.of(parts.getFirst(), part("prelude/a/c", OTHERS));

            assertThat(placement(parts, LibraryDeclarations.read(parts), Map.of("prelude.f", "xini:prelude/a/b")))
                    .isEmpty();
            assertThat(docs(parts)).isEmpty();
            assertThat(costs(parts, Map.of("prelude.f", "steps: 1 + n; allocation: 0"), Set.of())).isEmpty();
            assertThat(links(all)).isEmpty();
            assertThat(examples(parts)).isEmpty();
        }

        @Test
        @DisplayName("reports a mark in an ordinary module, a missing one and one at an alias")
        void reportsWrongMarks() {
            final List<LibraryPart> parts = List.of(part("types", "#[intrinsic]\npub type a;"),
                    part("prelude/a/b", "pub type b;\n#[intrinsic]\npub type c = b;"),
                    part("prelude/a/c", "#[intrinsic]\npub enum d { E }\npub type f = d;"));

            assertThat(placement(parts, LibraryDeclarations.read(parts), Map.of("a", "xini:types",
                    "b", "xini:prelude/a/b", "c", "xini:prelude/a/b", "d", "xini:prelude/a/c",
                    "f", "xini:prelude/a/c"))).containsExactly(
                    "xini:prelude/a/b:6: b has no body and no `#[intrinsic]`",
                    "xini:prelude/a/b:8: c is an alias and needs no `#[intrinsic]`",
                    "xini:types:7: a is intrinsic, which only the modules [clock, env, prelude, random] may declare");
        }

        @Test
        @DisplayName("reports a declaration in the part of another receiver")
        void reportsWrongPart() {
            final List<LibraryPart> parts = List.of(part("clock", "#[intrinsic] pub fn now();"),
                    part("prelude/a/b", """
                            #[intrinsic] pub type int;
                            impl List { #[intrinsic] fn f(self); }
                            #[intrinsic] pub fn min();
                            """));

            assertThat(placement(parts, LibraryDeclarations.read(parts), Map.of("clock", "xini:clock",
                    "int", "xini:prelude/a/b", "List", "xini:prelude/a/list", "long", "xini:prelude/a/b")))
                    .contains("xini:prelude/a/b: `long` is in the table of this test and is not declared",
                            "xini:prelude/a/b:7: List.f belongs to xini:prelude/a/list",
                            "xini:prelude/a/b:8: prelude.min has no part; add `prelude.min` to the table of this test")
                    .noneMatch(finding -> finding.contains("now") || finding.contains(" int "));
        }

        @Test
        @DisplayName("reports doc lines and marks that belong to nothing, and a mark with an argument")
        void reportsStrayLines() {
            final List<LibraryPart> parts = this.library("prelude/a/b", """
                    /// Lost.

                    /// Of the block.
                    impl int {
                        /// Kept.
                        #[intrinsic(reason = "host")]
                        fn f(self);
                    }
                    """);

            assertThat(placement(parts, LibraryDeclarations.read(parts), Map.of("int", "xini:prelude/a/b")))
                    .containsExactly("xini:prelude/a/b:6: this line belongs to no declaration",
                            "xini:prelude/a/b:8: this line belongs to no declaration",
                            "xini:prelude/a/b:11: `#[intrinsic]` takes no argument and stands alone");
        }

        @ParameterizedTest
        @DisplayName("reports a doc comment that misses something or has too much")
        @CsvSource(delimiter = '|', value = {
                "/// @return the sum                  | ''                          | has no `@return`",
                "/// @return the sum                  | /// @return                 | `@return` has no text",
                "/// @return the sum                  | /// @returns the sum        | `@returns` is no tag",
                "/// @return the sum                  | /// @since 1.0              | `@since` is not written",
                "/// @param a the number, not [0, 1]  | /// @param b the number     | `@param` for [b] and the par",
                "/// @param a the number, not [0, 1]  | /// @param a                | `@param a` has no text",
                "/// @param a the number, not [0, 1]  | /// ```                     | without an end",
                "XINI3001                             | XINI2999                    | `XINI2999` is no diagnostic",
                "XINI3001                             | AN0001                      | `AN0001` is no diagnostic",
                "/// @see xini.prelude::int           | /// @return twice           | `@return` is written twice",
                "/// @see xini.prelude::int           | /// @trap XINI3001 twice    | `@trap XINI3001` is written",
                "/// @see xini.prelude::int           | /// @param a twice          | `@param a` is written twice",
                "/// n; allocation                    | /// + n; allocation         | begins like a Markdown block",
                "/// Adds one to `a`, like            | /// # Adds                  | has no summary",
                "pub fn f(a: int) -> int;             | pub fn f(a: int) -> never;  | returns no value and has",
                "pub fn f(a: int) -> int;             | pub fn f(a: int);           | returns no value and has",
                "pub fn f(a: int) -> int;             | pub fn f() -> int;          | and the parameters []",
                "pub fn f(a: int) -> int;             | pub type f;                 | is not called and has a `@t"})
        void reportsIncompleteDocs(@NotNull final String good, @NotNull final String bad,
                                   @NotNull final String message) {
            assertThat(GOOD).contains(good);
            assertThat(docs(this.library("prelude/a/b", GOOD.replace(good, bad))))
                    .anyMatch(finding -> finding.contains(message));
        }

        @Test
        @DisplayName("reports an example behind the first tag, and a declaration or a file without any doc")
        void reportsMissingDocs() {
            assertThat(docs(this.library("prelude/a/b", """
                    /// F.
                    /// @return one
                    /// ```xini
                    /// #xini 1
                    /// ```
                    #[intrinsic] pub fn f() -> int;
                    """))).containsExactly("xini:prelude/a/b:8: an example stands before the first tag");
            assertThat(docs(List.of(new LibraryPart(ResourceId.parse("xini:clock"), "clock",
                    "#xini 1.1\nscript { #[intrinsic] pub fn f(); }\n")))).containsExactly(
                    "xini:clock:1: the file: has no summary", "xini:clock:2: clock::f: has no summary");
        }

        @Test
        @DisplayName("reads the parameters behind type parameters, function types and pairs")
        void readsSignatures() {
            assertThat(Signature.of("fn fold<U>(mut self, init: U, f: fn(U, (T, int)) -> List<U>) -> U"))
                    .isEqualTo(new Signature(List.of("init", "f"), true));
            assertThat(Signature.of("fn sum(self) -> T where T: numeric")).isEqualTo(new Signature(List.of(), true));
            assertThat(Signature.of("fn each(self, f: fn(T) -> int)")).isEqualTo(new Signature(List.of("f"), false));
        }

        @Test
        @DisplayName("reports every difference between a cost line and the reviewed rows")
        void reportsWrongCosts() {
            final String cost = "/// F.\n///\n/// Cost: steps 1; allocation 0.\n#[intrinsic] ";
            final List<LibraryPart> parts = List.of(part("clock", cost + "pub fn now();"),
                    part("prelude/a/b", cost + "pub fn a();\n" + cost + "pub fn b();\n" + cost + "pub type c;\n"
                            + "#[intrinsic] pub fn d();\n#[intrinsic] pub fn e();\n" + cost + "pub fn g();\n"));

            assertThat(costs(parts, Map.of("prelude.a", "steps: 1; allocation: 1", "prelude.e",
                    "steps: 1; allocation: 0", "prelude.z", "steps: 1; allocation: 0"),
                    Set.of("prelude.d", "prelude.g"))).containsExactly(
                    ROWS + ": prelude.z has no declaration",
                    "xini:clock:9: clock::now: states a cost and has no reviewed row",
                    "xini:prelude/a/b:9: prelude.a: states the cost `steps 1; allocation 0`, the reviewed row is "
                            + "`steps 1; allocation 1`",
                    "xini:prelude/a/b:13: prelude.b: has no row in "
                            + "xini-architecture-tests/src/test/resources/closed-world/builtins.txt",
                    "xini:prelude/a/b:17: c: is not called and states a cost",
                    "xini:prelude/a/b:18: prelude.d: states no cost",
                    "xini:prelude/a/b:19: prelude.e: states the cost `null`, the reviewed row is "
                            + "`steps 1; allocation 0`");
        }

        @ParameterizedTest
        @DisplayName("reports a link that leads nowhere, in whatever form it is written")
        @CsvSource(delimiter = '|', value = {
                "[g()]                        | [gone()]               | `gone()` names nothing",
                "[g()]                        | [gone]                 | `gone` names nothing",
                "[g()]                        | [int()]                | `int()` names nothing",
                "[g()]                        | [int::gone]            | `int::gone` names nothing",
                "[g()]                        | [x](gone)              | `gone` names nothing",
                "[g()]                        | [x](../a.html)         | is neither a name nor an address",
                "[g()]                        | [xini.clock::now]      | `xini.clock::now` names nothing",
                "[g()]                        | [type@g]               | `type@g` names nothing",
                "[`int`]                      | [`gone`]               | `gone` names nothing",
                "[the other][int::h]          | [the other][int::i]    | `int::i` names nothing",
                "not [0, 1]                   | not [gone]             | `gone` names nothing",
                "@see xini.prelude::int       | @see gone for more     | `gone` names nothing"})
        void reportsBrokenLinks(@NotNull final String good, @NotNull final String bad,
                                @NotNull final String message) {
            assertThat(GOOD).contains(good);
            assertThat(links(List.of(part("prelude/a/b", GOOD.replace(good, bad)), part("prelude/a/c", OTHERS))))
                    .singleElement().asString().contains(message);
        }

        @Test
        @DisplayName("a name in code or in an example is no link, and a file doc is checked as well")
        void separatesLinksFromCode() {
            final LibraryPart part = new LibraryPart(ResourceId.parse("xini:clock"), "clock", """
                    #xini 1.1
                    #module xini.clock
                    //! Use `[gone]`, `a
                    //! [gone]` and [a page](https://example.org/a), not [missing].
                    script {
                        /// F, as [now], [fn@now], [xini.clock::now()], [xini.clock] and [80] do.
                        ///
                        /// ```
                        /// [gone]
                        /// ```
                        #[intrinsic] pub fn now();
                    }
                    """);

            assertThat(links(List.of(part)))
                    .containsExactly("xini:clock:1: the file: the link `missing` names nothing");
        }

        @ParameterizedTest
        @DisplayName("reports an example that is no ordinary file or does not show its declaration")
        @CsvSource(delimiter = '|', value = {
                "/// ```xini           | /// ```text             | 23: prelude.f: has no example",
                "/// ```xini           | /// ```xini,ignore      | 11: `xini,ignore` is no plain example",
                "/// #xini 1           | /// # a comment         | 11: an example is a whole file and begins with",
                "${ f(1) }             | ${ g(1) }               | 11: the example does not use prelude.f",
                "${ f(1) }             | ${ f(1 }                | 15: the parser reports XINI",
                "/// @ = 1             | /// #[intrinsic]        | 14: the parser reports XINI0052"})
        void reportsBadExamples(@NotNull final String good, @NotNull final String bad,
                                @NotNull final String message) {
            assertThat(GOOD).contains(good);
            final String text = GOOD.replace(good, bad).replace("/// @ = 1", "/// a = 1");
            assertThat(examples(this.library("prelude/a/b", text)))
                    .isNotEmpty().allMatch(finding -> finding.startsWith("xini:prelude/a/b:" + message));
        }

        /**
         * Makes a library of one part.
         *
         * @param identity identity without its scheme
         * @param declarations text between the braces of the script block
         * @return the part in a list
         */
        @NotNull
        private List<LibraryPart> library(@NotNull final String identity, @NotNull final String declarations) {
            return List.of(part(identity, declarations));
        }

        /**
         * Makes a part whose declarations begin in line 6.
         *
         * @param identity identity without its scheme
         * @param declarations text between the braces of the script block
         * @return the part
         */
        @NotNull
        private static LibraryPart part(@NotNull final String identity, @NotNull final String declarations) {
            final String module = identity.split("/", 2)[0];
            return new LibraryPart(ResourceId.parse("xini:" + identity), module, "#xini 1.1\n#module xini." + module
                    + "\n//! A part.\n\nscript {\n" + declarations + "\n}\n");
        }
    }
}

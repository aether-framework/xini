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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Removes each bracket of normal files in turn and checks that the text behind it keeps its meaning.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@DisplayName("one missing bracket")
final class MissingBracketSweepTest {

    /**
     * Largest number of errors that one missing bracket may cause.
     */
    private static final int MOST_ERRORS = 2;

    /**
     * Largest number of errors in a script on one line, where no layout tells which block is unfinished.
     */
    private static final int MOST_ERRORS_ON_ONE_LINE = 4;

    /**
     * Largest text of the conformance suite that is swept, in UTF-16 units.
     */
    private static final int LARGEST_CASE = 4_000;

    /**
     * Declarations that must survive behind the place.
     */
    @NotNull
    private static final Set<XiniKind> DECLARATIONS = EnumSet.of(XiniKind.SECTION_HEADER, XiniKind.ENTRY,
            XiniKind.FN_ITEM, XiniKind.SCRIPT_BLOCK, XiniKind.FN_DECL, XiniKind.STRUCT_DECL, XiniKind.ENUM_DECL,
            XiniKind.CONST_DECL, XiniKind.TYPE_ALIAS_DECL, XiniKind.IMPL_DECL, XiniKind.USE_DECL);

    /**
     * Forms of several lines with all their brackets.
     */
    @NotNull
    private static final List<String> FORMS = List.of(
            "script {\nfn a() -> int {\n1\n}\n}",
            "script {\nfn a() -> int { 1 }\nfn b() -> int {\n2\n}\n}",
            "fn a() -> int {\nlet x = 1;\nx\n}",
            "a = [\n1,\n2\n]",
            "a = [ [1, 2],\n[3, 4] ]",
            "a = {\nx = 1\ny = 2\n}",
            "a = ${ 1 +\n2 }",
            "unit u: int {\na = 1\nb = 2 a\n}",
            "fn a(n: string) -> string {\n\"Hello \\{n}\"\n}",
            "fn a(n: string) -> string = \"\\{n} and \\{n}\"\n",
            "a = ${ \"\\{1} and \\{2}\" }\n",
            "script {\nfn a(n: int) -> string {\n\"\"\"\n\\{n}\n\\{n}\n\"\"\"\n}\n}");

    /**
     * Places of the suite where a missing opening bracket still causes more errors than allowed: a changing function
     * without its parenthesis, and a block that opens and closes on one line.
     */
    @NotNull
    private static final List<String> OPEN_PLACES = List.of(
            "diagnostics/xini-runtime-codes/xini3010/input.xini line 3",
            "prelude/names/files/secret/input.xini line 3",
            "script/any/files/own-any/input.xini line 3",
            "script/evaluation/files/dynamic-read/input.xini line 5",
            "script/writes/files/capability-granted/input.xini line 5",
            "script/writes/files/invalidation-none-after-rollback/input.xini line 7",
            "script/writes/files/rollback-err/input.xini line 5",
            "script/writes/files/rollback-limit/input.xini line 5",
            "script/writes/files/rollback-trap-depth/input.xini line 6",
            "script/writes/files/rollback-trap-division/input.xini line 6",
            "script/writes/files/rollback-trap-fail/input.xini line 5",
            "script/writes/files/rollback-trap-index/input.xini line 5",
            "script/writes/files/rollback-trap-length/input.xini line 5",
            "script/writes/files/rollback-trap-map-key/input.xini line 5",
            "script/writes/files/rollback-trap-unhandled-error/input.xini line 7",
            "script/writes/files/rollback-trap-unwrap/input.xini line 5",
            "security/secrets/dynamic-read-fails/input.xini line 4",
            "tooling/fixes/arms-missing/expected/input.xini line 5",
            "tooling/fixes/arms-missing/expected/input.xini line 6",
            "tooling/fixes/conversions/expected/input.xini line 4",
            "tooling/fixes/conversions/expected/input.xini line 6",
            "tooling/fixes/fields-missing/expected/input.xini line 8",
            "tooling/fixes/fields/expected/input.xini line 10",
            "tooling/fixes/members/expected/input.xini line 5");

    /**
     * Name for the brackets of a parameter list, each of which causes one error at most.
     */
    @NotNull
    private static final String PARAMETERS = "parameters";

    /**
     * Functions that lack their body or the end of it.
     */
    @NotNull
    private static final List<String> UNFINISHED = List.of("fn a()", "fn a() -> int", "fn a(x: int) -> int = x +",
            "fn a() -> int =", "fn a() -> string = \"\\{1\"", "fn a(x: int = x", "fn a(x: int -> int = x",
            "fn a(x: int -> int { x }");

    /**
     * Lines of a file that follow such a form.
     */
    @NotNull
    private static final List<String> RESTS = List.of("k = 1", "k = ${ 41 + 1 }", "[s]\nk = 1", "fn z(x: int) = x",
            "script {\nfn q() -> int { 1 }\n}");

    /**
     * Blanks at the start of a line.
     */
    @NotNull
    private static final Pattern INDENTED = Pattern.compile("(?m)^[ \\t]+");

    /**
     * What one removal does to a file.
     *
     * @param errors rendered errors of the load
     * @param lost declarations behind the place that the damaged file lacks
     * @param recoloured number of tokens of these declarations with another kind
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Outcome(@NotNull List<String> errors, @NotNull List<String> lost, int recoloured) {

        /**
         * Reports whether the removal stays harmless.
         *
         * @param most largest number of errors that is allowed
         * @return whether the file has an error, few of them, and all declarations behind the place
         */
        boolean harmless(final int most) {
            return !this.errors.isEmpty() && this.errors.size() <= most && this.lost.isEmpty()
                    && this.recoloured == 0;
        }
    }

    /**
     * Removes each closing bracket of a file in turn.
     *
     * @param name name of the file
     * @throws IOException if the file cannot be read
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"town.xini", "flat.xini"})
    @Timeout(100)
    @DisplayName("a missing closing bracket gives at most two errors and leaves the text behind it alone")
    void closingBrackets(@NotNull final String name) throws IOException {
        final String text = read(name);
        assertThat(errors(text)).as("the file itself").isEmpty();

        final Map<String, List<String>> harmful = sweep(name, text, MOST_ERRORS);
        sweep(name + " with CRLF", text.replace("\n", "\r\n"), MOST_ERRORS)
                .forEach((bracket, places) -> harmful.computeIfAbsent(bracket, key -> new ArrayList<>())
                        .addAll(places));

        assertThat(harmful.getOrDefault("}", List.of())).as("removed }").isEmpty();
        assertThat(harmful.getOrDefault("]", List.of())).as("removed ]").isEmpty();
        assertThat(harmful.getOrDefault("{", List.of())).as("removed {").isEmpty();
        assertThat(harmful.getOrDefault(PARAMETERS, List.of())).as("removed ( or )").isEmpty();
    }

    /**
     * Removes each bracket of every healthy file of the conformance suite in turn, opening and closing ones.
     *
     * @throws IOException if the suite cannot be read
     */
    @Test
    @Timeout(100)
    @DisplayName("a missing bracket of any kind is as harmless in every file of the conformance suite")
    void bracketsOfTheSuite() throws IOException {
        final List<String> harmful = new ArrayList<>();
        final List<String> harmfulWithCrlf = new ArrayList<>();
        int files = 0;
        for (final Path path : suite()) {
            final String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            // a form in a conditional group goes on to the end of the file, which conditionalGroups checks
            if (!text.startsWith("#xini") || text.length() > LARGEST_CASE || text.contains("#if")
                    || !errors(text).isEmpty()) {
                continue;
            }
            files++;
            // the places are compared with forward slashes, whatever the separator of the platform is
            final String name = path.toString().replace('\\', '/');
            sweep(name, text, MOST_ERRORS_ON_ONE_LINE).values().forEach(harmful::addAll);
            sweep(name, text.replace("\r\n", "\n").replace("\n", "\r\n"), MOST_ERRORS_ON_ONE_LINE).values()
                    .forEach(harmfulWithCrlf::addAll);
        }
        assertThat(files).as("swept files").isGreaterThan(300);
        assertThat(places(harmful)).as(String.join("\n", harmful)).containsExactlyInAnyOrderElementsOf(OPEN_PLACES);
        assertThat(places(harmfulWithCrlf)).as("with CRLF:\n%s", String.join("\n", harmfulWithCrlf))
                .containsExactlyInAnyOrderElementsOf(OPEN_PLACES);
    }

    /**
     * Cuts the reports of a sweep over the suite down to their places.
     *
     * @param harmful reports, each of which starts with the file and the line and then a colon
     * @return places without repetitions, relative to the root of the suite
     */
    @NotNull
    private static List<String> places(@NotNull final List<String> harmful) {
        return harmful.stream()
                .map(place -> place.substring("src/test/resources/conformance/".length(), place.indexOf(':')))
                .distinct().toList();
    }

    /**
     * Removes each closing bracket of every healthy file of the conformance suite that has conditional groups.
     *
     * @throws IOException if the suite cannot be read
     */
    @Test
    @Timeout(100)
    @DisplayName("a missing closing bracket is an error in every file with conditional groups")
    void conditionalGroupsOfTheSuite() throws IOException {
        int places = 0;
        for (final Path path : suite()) {
            final String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            if (text.startsWith("#xini") && text.contains("#if") && errors(text).isEmpty()) {
                places += assertEachRemovalFails(path.toString(), text);
            }
        }
        assertThat(places).as("removed brackets").isGreaterThan(10);
    }

    /**
     * Removes each closing bracket of forms that stand in, around, above and below a conditional group.
     *
     * @param group first line of the group
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"#if 1 == 2", "#if 1 == 1", "#ifdef Y", "#ifndef Y"})
    @Timeout(100)
    @DisplayName("a missing closing bracket near a conditional group is an error, whatever the group decides")
    void conditionalGroups(@NotNull final String group) {
        int places = 0;
        for (final String form : FORMS) {
            for (final String rest : RESTS) {
                for (final String blanks : List.of("", "  ")) {
                    final String lines = form.replace("\n", "\n" + blanks);
                    final String below = lines.substring(lines.indexOf('\n'));
                    final String head = "#xini 1\n#scripts allow\n";
                    for (final String text : List.of(
                            head + group + "\n" + lines + "\n#endif\n" + rest + "\n",
                            head + group + "\n" + lines + "\n#else\n" + rest + "\n#endif\n",
                            head + group + "\n" + rest + "\n#else\n" + lines + "\n#endif\nm = 1\n",
                            head + group + "\n" + lines + "\n#elif 1 == 1\n" + rest + "\n#endif\n",
                            head + lines + "\n" + group + "\n" + rest + "\n#endif\n",
                            head + form.substring(0, form.indexOf('\n')) + "\n" + group + below + "\n" + rest + "\n",
                            head + group + "\nm = 1\n#endif\n" + lines + "\n" + rest + "\n")) {
                        places += assertEachRemovalFails(text, text);
                    }
                }
            }
        }
        assertThat(places).as("removed brackets").isGreaterThan(1_000);
    }

    /**
     * Puts unfinished functions at the end of each kind of branch.
     *
     * @param group first line of the group
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"#if 1 == 2", "#if 1 == 1", "#ifdef Y", "#ifndef Y"})
    @Timeout(100)
    @DisplayName("a function without its body at the end of a branch is an error, whatever the group decides")
    void unfinishedAtTheEndOfABranch(@NotNull final String group) {
        final String head = "#xini 1\n#scripts allow\n" + group + "\n";
        for (final String function : UNFINISHED) {
            for (final String text : List.of(
                    head + function + "\n#endif\nk = ${ 41 + 1 }\n",
                    head + "m = 1\n" + function + "\n\n#endif\nk = 1\n",
                    head + function + "\n#else\nk = 1\n#endif\n",
                    head + function + "\n#elif 1 == 1\nk = 1\n#endif\n",
                    head + "k = 1\n#elif 1 == 3\n" + function + "\n#endif\n",
                    head + "k = 1\n#else\n" + function + "\n#endif\nm = 1\n",
                    head + "k = 1\n#endif\n" + function + "\n")) {
                assertThat(errors(text)).as(text).isNotEmpty();
            }
        }
    }

    /**
     * Leaves a closing bracket without its opening one on the last line of a branch that is left out.
     *
     * @param branch branch in which {@code |} separates lines
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "a = |x = 1|}", "script |fn q() -> int { 1 }|}", "script {|fn q() -> int  1 }|}", "unit u: int |a = 1|}",
            "a = 1|  }", "a = 1|} }", "a = 1|//"
    })
    @Timeout(100)
    @DisplayName("a line of stray text at the end of a branch that is left out is one error")
    void strayLineAtTheEndOfABranch(@NotNull final String branch) {
        for (final String terminator : List.of("\n", "\r\n")) {
            assertThat(errors(("#xini 1\n#scripts allow\n#if 1 == 2\n" + branch.replace('|', '\n')
                    + "\n#endif\nk = 1\n").replace("\n", terminator))).as(branch).hasSize(1);
        }
    }

    /**
     * Forgets the closing bracket of a parameter list whose region reaches into the branch that is active.
     *
     * @param behind text behind the open list in the branch that is left out
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"x: int = x", "x: int -> int = x", "x: int"})
    @Timeout(100)
    @DisplayName("a parameter list whose bracket stands in the active branch is an error")
    void parametersAcrossBranches(@NotNull final String behind) {
        for (final String header : List.of("fn a) -> int", "fn a)", "fn a) -> int = 1 +")) {
            assertThat(errors("#xini 1\n#scripts allow\n#if 1 == 2\nfn z(" + behind + "\n#else\n" + header
                    + "\n#endif\nm = 1\n")).as(header).isNotEmpty();
        }
    }

    /**
     * Forgets the closing bracket of a parameter list in a script that ends inside a branch that is left out.
     *
     * @param branch branch in which {@code |} separates lines
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "script {|fn a( -> int {|1|}|}", "script {|  fn a() -> int { 1 }|  fn b(x: int -> int {|  2|  }|}",
            "fn a( -> int|  let x = 1;|  x|  }"
    })
    @Timeout(100)
    @DisplayName("a parameter list without its bracket is no error in a script that ends in a branch that is left out")
    void parametersInABranch(@NotNull final String branch) {
        assertThat(errors("#xini 1\n#scripts allow\n#if 1 == 2\n" + branch.replace('|', '\n')
                + "\n#endif\nk = 1\n")).isEmpty();
    }

    /**
     * Removes two closing brackets from files with a conditional group, at places that a seed chooses.
     *
     * @param seed seed of the choice
     */
    @ParameterizedTest(name = "seed {0}")
    @ValueSource(longs = {1, 5, 9, 23})
    @Timeout(100)
    @DisplayName("two missing closing brackets near a conditional group are an error")
    void twoMissingBrackets(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 300; round++) {
            final StringBuilder text = new StringBuilder("#xini 1\n#scripts allow\n");
            final String first = FORMS.get(random.nextInt(FORMS.size()));
            final String second = FORMS.get(random.nextInt(FORMS.size())).replaceAll("\\ba\\b", "b");
            text.append(random.nextBoolean() ? "#if 1 == 2\n" : "#ifndef Y\n").append(first).append('\n');
            text.append(random.nextBoolean() ? "#else\n" : "#elif 1 == 1\n").append(second).append("\n#endif\n");
            text.append(RESTS.get(random.nextInt(RESTS.size()))).append('\n');
            int removed = 0;
            while (removed < 2) {
                final int place = random.nextInt(text.length());
                // the header of a section is no bracket of a form
                if ("}]".indexOf(text.charAt(place)) >= 0 && !text.substring(0, place).endsWith("\n[s")) {
                    text.deleteCharAt(place);
                    removed++;
                }
            }
            assertThat(errors(text.toString())).as(text.toString()).isNotEmpty();
        }
    }

    /**
     * Removes each closing bracket of a text in turn, except in section headers, and demands an error.
     *
     * @param name name in a message
     * @param text whole file
     * @return number of removed brackets
     */
    private static int assertEachRemovalFails(@NotNull final String name, @NotNull final String text) {
        int places = 0;
        for (final SyntaxToken token : XiniSyntax.parse(XiniParseOptions.defaults(), text).tree().root()
                .descendantTokens()) {
            // a header without its bracket is no error in a group that is left out
            if (!token.text().equals("}") && !token.text().equals("]")
                    || token.parent() != null && XiniKind.of(token.parent().kind()) == XiniKind.SECTION_HEADER) {
                continue;
            }
            final int place = token.range().start();
            assertThat(errors(text.substring(0, place) + text.substring(place + 1)))
                    .as("without the bracket at %d of %s", place, name).isNotEmpty();
            places++;
        }
        return places;
    }

    /**
     * Checks that a file whose brackets are all there reads the same when no line is indented.
     *
     * @throws IOException if the suite cannot be read
     */
    @Test
    @Timeout(100)
    @DisplayName("a file with all its brackets reads the same without indentation")
    void filesWithoutIndentation() throws IOException {
        int files = 0;
        for (final Path path : suite()) {
            final String text = new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
            // blanks at the start of a line belong to the text of a block and to a continued value
            if (!INDENTED.matcher(text).find() || text.contains("\"\"\"") || text.contains("'''")
                    || !errors(text).isEmpty()) {
                continue;
            }
            files++;
            assertThat(words(INDENTED.matcher(text).replaceAll(""))).as(path.toString()).isEqualTo(words(text));
        }
        assertThat(files).as("compared files").isGreaterThan(50);
    }

    /**
     * Lists the files of the conformance suite.
     *
     * @return paths of all inputs in a stable order
     * @throws IOException if the suite cannot be read
     */
    @NotNull
    private static List<Path> suite() throws IOException {
        try (Stream<Path> walk = Files.walk(Path.of("src/test/resources/conformance"))) {
            return walk.filter(path -> path.endsWith("input.xini")).sorted().toList();
        }
    }

    /**
     * Lists the tokens of a text that are no blanks.
     *
     * @param text whole file
     * @return kind and text of each token
     */
    @NotNull
    private static List<String> words(@NotNull final String text) {
        final List<String> words = new ArrayList<>();
        for (final SyntaxToken token : XiniSyntax.parse(XiniParseOptions.defaults(), text).tree().root()
                .descendantTokens()) {
            if (XiniKind.of(token.kind()) != XiniKind.WHITESPACE) {
                words.add(token.kind() + " " + token.text());
            }
        }
        return words;
    }

    /**
     * Reports whether no error can be found without one bracket.
     *
     * <p>A value without its opening bracket is plain text, and a script that may not run is not checked.
     *
     * @param text whole file
     * @param place offset of the bracket
     * @return whether the text behind the place belongs to an unquoted value, or to a script the file does not allow
     */
    private static boolean isUnchecked(@NotNull final String text, final int place) {
        final char bracket = text.charAt(place);
        if (bracket == '(' || bracket == ')') {
            return !text.contains("#scripts allow");
        }
        if (bracket != '{' && bracket != '[') {
            return false;
        }
        final String damaged = text.substring(0, place) + text.substring(place + 1);
        int behind = place;
        while (behind < damaged.length() && damaged.charAt(behind) == ' ') {
            behind++;
        }
        for (final SyntaxToken token : XiniSyntax.parse(XiniParseOptions.defaults(), damaged).tree().root()
                .descendantTokens()) {
            if (XiniKind.of(token.kind()) == XiniKind.BARE_VALUE && token.range().start() <= behind
                    && token.range().end() > behind) {
                return true;
            }
        }
        return false;
    }

    /**
     * Removes each bracket of a text in turn and collects the places at which that does harm.
     *
     * @param name name in a message
     * @param text whole file
     * @param most largest number of errors that is allowed
     * @return harmful places by bracket
     */
    @NotNull
    private static Map<String, List<String>> sweep(@NotNull final String name, @NotNull final String text,
                                                   final int most) {
        final XiniParse whole = XiniSyntax.parse(XiniParseOptions.defaults(), text);
        final Map<String, List<String>> harmful = new TreeMap<>();
        for (final SyntaxToken token : whole.tree().root().descendantTokens()) {
            final String bracket = token.text();
            final boolean opensScript = bracket.equals("${");
            if (!opensScript && (bracket.length() != 1 || "{}[]()".indexOf(bracket.charAt(0)) < 0)) {
                continue;
            }
            final int place = token.range().start() + (opensScript ? 1 : 0);
            final Outcome outcome = remove(whole, text, place);
            final boolean parameters = token.parent() != null
                    && XiniKind.of(token.parent().kind()) == XiniKind.PARAM_LIST;
            if (!outcome.harmless(parameters ? 1 : most)
                    && !(outcome.errors().isEmpty() && isUnchecked(text, place))) {
                final int line = (int) text.substring(0, place).chars().filter(unit -> unit == '\n').count() + 1;
                harmful.computeIfAbsent(parameters ? PARAMETERS : bracket, key -> new ArrayList<>())
                        .add(name + " line " + line + ": " + outcome);
            }
        }
        return harmful;
    }

    /**
     * Removes one bracket and compares what stands behind it.
     *
     * @param whole parse of the whole file
     * @param text whole file
     * @param place offset of the bracket
     * @return what the removal does
     */
    @NotNull
    private static Outcome remove(@NotNull final XiniParse whole, @NotNull final String text, final int place) {
        final String damaged = text.substring(0, place) + text.substring(place + 1);
        final SyntaxNode root = XiniSyntax.parse(XiniParseOptions.defaults(), damaged).tree().root();
        final Set<String> present = new HashSet<>();
        for (final SyntaxNode node : root.descendants()) {
            if (DECLARATIONS.contains(XiniKind.of(node.kind()))) {
                present.add(node.range().start() + " " + node.kind() + " " + node.text());
            }
        }
        final Map<Integer, String> kinds = new HashMap<>();
        for (final SyntaxToken token : root.descendantTokens()) {
            kinds.put(token.range().start(), token.kind() + " " + token.text());
        }
        final List<String> lost = new ArrayList<>();
        int recoloured = 0;
        for (final SyntaxNode node : whole.tree().root().descendants()) {
            if (!DECLARATIONS.contains(XiniKind.of(node.kind())) || node.range().start() <= place) {
                continue;
            }
            if (!present.contains(node.range().start() - 1 + " " + node.kind() + " " + node.text())) {
                lost.add(node.kind() + " " + node.text().lines().findFirst().orElse(""));
            }
            for (final SyntaxToken token : node.descendantTokens()) {
                if (!(token.kind() + " " + token.text()).equals(kinds.get(token.range().start() - 1))) {
                    recoloured++;
                }
            }
        }
        return new Outcome(errors(damaged), lost, recoloured);
    }

    /**
     * Loads a text with scripts allowed.
     *
     * @param text whole file
     * @return line, code and message of each error
     */
    @NotNull
    private static List<String> errors(@NotNull final String text) {
        final XiniLoadResult result = Xini.loader().scripts(ScriptPolicy.allow().build()).build()
                .tryLoad(XiniSource.memory(XiniMemoryFiles.create()
                        .putBytes("main.xini", text.getBytes(StandardCharsets.UTF_8)), "main.xini"));
        final List<String> errors = new ArrayList<>();
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            if (diagnostic.severity() == XiniDiagnostic.Severity.ERROR) {
                errors.add(diagnostic.toString());
            }
        }
        return errors;
    }

    /**
     * Reads a file of the sweep.
     *
     * @param name name of the file
     * @return its text
     * @throws IOException if the file is missing or cannot be read
     */
    @NotNull
    private static String read(@NotNull final String name) throws IOException {
        try (InputStream in = MissingBracketSweepTest.class.getResourceAsStream("/brackets/" + name)) {
            if (in == null) {
                throw new IOException("missing resource " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
    }
}

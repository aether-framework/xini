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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.render.DiagnosticRenderer;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.host.XiniHost;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Breaks files with a secret in every small way and compares all that a failing load says about a short and about a
 * long literal.
 *
 * <p>A file is broken before the literal is put into it, so that both files are broken alike: one token is left out,
 * written twice, replaced or added, or the file is cut off behind it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LengthFreeReports {

    /**
     * Words that decide whether a file is masked. Breaking them would compare two files that hide nothing.
     */
    @NotNull
    private static final Set<String> KEPT = Set.of("secret", "geheim");

    /**
     * What a token is replaced with, and what is added in front of it.
     */
    @NotNull
    private static final List<String> OTHERS = List.of(";", "{", "}", "(", ")", "[", "\"", "=", ",", "x", "/");

    /**
     * A token of a template. {@code @} is the place of the literal.
     */
    @NotNull
    private static final Pattern TOKEN = Pattern.compile("\\w+|=>|->|==|\\S");

    /**
     * A renderer of a host that writes out every place a diagnostic carries, as a JSON or SARIF renderer can.
     */
    @NotNull
    private static final DiagnosticRenderer EVERYTHING = (diagnostic, sources, out) -> out.append(diagnostic.labels()
            + " " + diagnostic.notes() + " " + diagnostic.suggestions() + " " + diagnostic.trace() + " "
            + diagnostic.payload());

    /**
     * Prevents construction of the utility class.
     */
    private LengthFreeReports() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the broken files of one template whose failing loads differ between two literals.
     *
     * @param files the root file, followed by any files it includes under the names {@code b.xini} and so on; behind
     *              the header of the root
     * @param shortOne a literal
     * @param longOne a longer literal of the same kind
     * @param lineEnd the line end to write
     * @param compared counts the broken files that failed in its first element, and in its second one those that did
     *                 not report the same codes
     * @return one line for each broken file that differs
     */
    @NotNull
    static List<String> differences(@NotNull final List<String> files, @NotNull final String shortOne,
                                    @NotNull final String longOne, @NotNull final String lineEnd,
                                    @NotNull final int @NotNull [] compared) {
        final List<String> differing = new ArrayList<>();
        for (int file = 0; file < files.size(); file++) {
            for (final String broken : broken(files.get(file))) {
                final List<String> texts = new ArrayList<>(files);
                texts.set(file, broken);
                final List<String> shortSaid = said(texts, shortOne, lineEnd);
                // on the exception list: a broken file that declares nothing secret hides nothing, and one that only
                // looks as if it did shows the literal as it is written, so its length is no news
                if (shortSaid.isEmpty() || !broken.contains("secret") && (!broken.contains("geheim")
                        || shortSaid.stream().anyMatch(field -> field.contains("hunter2")))) {
                    continue;
                }
                compared[0]++;
                final List<String> longSaid = said(texts, longOne, lineEnd);
                // on the exception list: where the broken file leaves the literal outside quotes, it is read as
                // script and the two loads can report a different number of errors; these are counted
                if (!codes(shortSaid).equals(codes(longSaid))) {
                    compared[1]++;
                } else if (!shortSaid.equals(longSaid)) {
                    differing.add(broken.replace("\n", "\\n") + " :: " + firstDifference(shortSaid, longSaid));
                }
            }
        }
        return differing;
    }

    /**
     * Returns the codes of what a load says.
     *
     * @param said the fields of one load
     * @return the first word of each report that starts with a code
     */
    @NotNull
    private static List<String> codes(@NotNull final List<String> said) {
        return said.stream().filter(field -> field.startsWith("XINI"))
                .map(field -> field.substring(0, field.indexOf(' '))).toList();
    }

    /**
     * Returns every way of breaking one template, the whole template first.
     *
     * @param template a file
     * @return the broken files
     */
    @NotNull
    private static Set<String> broken(@NotNull final String template) {
        final Set<String> result = new LinkedHashSet<>();
        result.add(template);
        final Matcher tokens = TOKEN.matcher(template);
        while (tokens.find()) {
            final String before = template.substring(0, tokens.start());
            final String token = tokens.group();
            final String behind = template.substring(tokens.end());
            for (final String other : OTHERS) {
                result.add(before + other + token + behind);
                if (!KEPT.contains(token) && !token.equals("@")) {
                    result.add(before + other + behind);
                }
            }
            if (!KEPT.contains(token)) {
                result.add(before + behind);
                result.add(before + token + " " + token + behind);
            }
            result.add(before + token);
        }
        return result;
    }

    /**
     * Returns every field of every report of a failing load and of a failing read.
     *
     * @param templates the root file and the files it includes
     * @param literal what stands for {@code @}
     * @param lineEnd the line end to write
     * @return the fields, or nothing when neither the load nor a read fails
     */
    @NotNull
    private static List<String> said(@NotNull final List<String> templates, @NotNull final String literal,
                                     @NotNull final String lineEnd) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (int file = 0; file < templates.size(); file++) {
            final String text = (file == 0 ? "#xini 1\n#scripts allow\n" : "") + templates.get(file);
            files.put(file == 0 ? "case.xini" : (char) ('a' + file) + ".xini",
                    text.replace("@", literal).replace("\n", lineEnd));
        }
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.memory(files, "case.xini"));
        final List<String> said = new ArrayList<>();
        if (result.hasErrors()) {
            fields(result.diagnostics(), said);
            said.add(result.render() + result);
        } else {
            // on the exception list: a report that shows the literal as it is written hides nothing
            if (result.render().contains("hunter2")) {
                return said;
            }
            final XiniConfig config = result.config();
            // the warnings of a successful load: their places, without the lines shown with stars
            for (final XiniDiagnostic report : result.diagnostics()) {
                said.add(report.code() + " " + report.message() + " " + report.line() + ":" + report.column() + "-"
                        + report.endLine() + ":" + report.endColumn() + " " + report.help());
            }
            // on the exception list: a read of a loaded secret shows its line with one star for each character, so
            // the line is as long as the literal; it is not compared
            for (final XiniDiagnostic report : config.tryGet("a.p", Boolean.class).diagnostics()) {
                said.add(report.code() + " " + report.message() + " " + report.line() + ":" + report.column() + "-"
                        + report.endLine() + ":" + report.endColumn() + " " + report.help());
            }
        }
        return said;
    }

    /**
     * Adds what a list of reports says.
     *
     * @param diagnostics reports
     * @param said receives the fields
     */
    private static void fields(@NotNull final List<XiniDiagnostic> diagnostics, @NotNull final List<String> said) {
        if (diagnostics.stream().noneMatch(report -> report.severity() == XiniDiagnostic.Severity.ERROR)) {
            return;
        }
        for (final XiniDiagnostic report : diagnostics) {
            said.add(report.code() + " " + report.severity() + " " + report.message() + " | " + report.file() + " "
                    + report.line() + ":" + report.column() + "-" + report.endLine() + ":" + report.endColumn()
                    + " | " + report.help() + " | " + report.sourceLine() + " | " + report.render());
        }
        said.add(XiniHost.render(diagnostics, EVERYTHING));
        // the framework diagnostics a host takes, with every place they carry
        for (final Diagnostic report : XiniHost.diagnostics(diagnostics)) {
            said.add(report.labels() + " " + report.notes() + " " + report.suggestions() + " " + report.trace());
        }
    }

    /**
     * Returns the first report that two loads do not share.
     *
     * @param shortSaid what was said about the short literal
     * @param longSaid what was said about the long one
     * @return both versions of it
     */
    @NotNull
    private static String firstDifference(@NotNull final List<String> shortSaid,
                                          @NotNull final List<String> longSaid) {
        for (int index = 0; index < Math.min(shortSaid.size(), longSaid.size()); index++) {
            if (!shortSaid.get(index).equals(longSaid.get(index))) {
                return shortSaid.get(index) + " <> " + longSaid.get(index);
            }
        }
        return shortSaid.size() + " reports <> " + longSaid.size() + " reports "
                + (shortSaid.size() > longSaid.size() ? shortSaid : longSaid);
    }
}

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

package de.splatgames.aether.xini.script.internal.key;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.Deduplication;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.CheckedScript;
import de.splatgames.aether.xini.script.KeyDependencies;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.name.ScriptScopes;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Loads configurations and asks for the scripts of their keys.
 *
 * <p>The first file is the root.
 *
 * @param load the load
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record KeyLoads(@NotNull ScriptLoads.Load load) {
    /**
     * Header of a file whose scripts run.
     */
    public static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * Loads one file whose scripts run.
     *
     * @param body text below the header
     * @return the load
     */
    @NotNull
    public static KeyLoads script(@NotNull final String body) {
        return files("root.xini", ALLOW + body);
    }

    /**
     * Loads several files.
     *
     * @param namesAndTexts names and texts in turn, the root first
     * @return the load
     */
    @NotNull
    public static KeyLoads files(@NotNull final String... namesAndTexts) {
        final Map<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < namesAndTexts.length; index += 2) {
            files.put(namesAndTexts[index], namesAndTexts[index + 1]);
        }
        return of(ScriptLoads.files(files, namesAndTexts[0]));
    }

    /**
     * Loads several files and lets a listener watch every query execution.
     *
     * @param listener the listener
     * @param namesAndTexts names and texts in turn, the root first
     * @return the load
     */
    @NotNull
    static KeyLoads watched(@NotNull final QueryListener listener, @NotNull final String... namesAndTexts) {
        final Map<String, String> files = new LinkedHashMap<>();
        for (int index = 0; index < namesAndTexts.length; index += 2) {
            files.put(namesAndTexts[index], namesAndTexts[index + 1]);
        }
        return of(ScriptLoads.files(files, namesAndTexts[0]), listener);
    }

    /**
     * Rebuilds a load so that it keeps repeated diagnostics and warnings that are off by default.
     *
     * @param load the load
     * @return the load with a strict policy
     */
    @NotNull
    public static KeyLoads of(@NotNull final ScriptLoads.Load load) {
        return of(load, new QueryListener() {
        });
    }

    /**
     * Rebuilds a load like {@link #of(ScriptLoads.Load)} and lets a listener watch every execution.
     *
     * @param load the load
     * @param listener the listener
     * @return the load with a strict policy
     */
    @NotNull
    public static KeyLoads of(@NotNull final ScriptLoads.Load load, @NotNull final QueryListener listener) {
        final QueryEvaluator.Builder builder = QueryEvaluator.builder().listener(listener)
                .input(XiniModelQueries.LOAD_OPTIONS, load.key(), Objects.requireNonNull(
                        load.evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, load.key()), "options"))
                .cancellation(load.evaluator().cancellation())
                .diagnosticPolicy(DiagnosticPolicy.builder()
                        .deduplication(Deduplication.NONE)
                        .level(XiniScriptCodes.UNDECLARED_KEY_READ, LintLevel.WARN).build());
        final HostGrants grants = load.evaluator().inputOrNull(XiniScriptQueries.HOST_GRANTS, load.key());
        final QueryEvaluator evaluator = (grants == null ? builder
                : builder.input(XiniScriptQueries.HOST_GRANTS, load.key(), grants)).build();
        return new KeyLoads(new ScriptLoads.Load(load.key(), evaluator));
    }

    /**
     * Rebuilds the load so that the model knows the types that the scripts declare, as a host does it.
     *
     * @return the load with a type resolver for every file
     */
    @NotNull
    public KeyLoads withDeclaredTypes() {
        final QueryEvaluator.Builder builder = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, this.load.key(), Objects.requireNonNull(
                        this.load.evaluator().inputOrNull(XiniModelQueries.LOAD_OPTIONS, this.load.key()),
                        "options"))
                .cancellation(this.load.evaluator().cancellation())
                .diagnosticPolicy(DiagnosticPolicy.builder().deduplication(Deduplication.NONE).build());
        final HostGrants grants = this.load.evaluator().inputOrNull(XiniScriptQueries.HOST_GRANTS, this.load.key());
        if (grants != null) {
            builder.input(XiniScriptQueries.HOST_GRANTS, this.load.key(), grants);
        }
        for (final XiniDocument document
                : this.load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, this.load.key()).documents()) {
            final ResourceId file = Objects.requireNonNull(document.image(), "image").resource();
            builder.input(XiniModelQueries.TYPE_RESOLVER, new FileKey(this.load.key(), file),
                    this.load.evaluator().get(XiniScriptQueries.TYPE_TABLE, this.load.key()).resolver(file));
        }
        return new KeyLoads(new ScriptLoads.Load(this.load.key(), builder.build()));
    }

    /**
     * Lists the codes that the model reports for the whole load.
     *
     * @return the codes in report order
     */
    @NotNull
    public List<String> modelCodes() {
        return this.load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, this.load.key(),
                Accumulator.DIAGNOSTICS).stream().filter(found -> found.code() != null)
                .map(found -> found.code().id()).toList();
    }

    /**
     * Finds a loaded file.
     *
     * @param name end of its name
     * @return its key
     */
    @NotNull
    public FileKey file(@NotNull final String name) {
        for (final XiniDocument document
                : this.load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, this.load.key()).documents()) {
            final ResourceId resource = Objects.requireNonNull(document.image(), "image").resource();
            if (resource.toString().endsWith("/" + name)) {
                return new FileKey(this.load.key(), resource);
            }
        }
        throw new AssertionError("no file " + name);
    }

    /**
     * Names a definition.
     *
     * @param name name of the file
     * @param path dotted path
     * @return the definition
     */
    @NotNull
    public KeyDefinition definition(@NotNull final String name, @NotNull final String path) {
        return new KeyDefinition(this.file(name), XiniPath.parse(path));
    }

    /**
     * Checks a key of the root file.
     *
     * @param path dotted path
     * @return the checked script
     */
    @NotNull
    public CheckedScript check(@NotNull final String path) {
        return this.check("root.xini", path);
    }

    /**
     * Checks a key of one file.
     *
     * @param name name of the file
     * @param path dotted path
     * @return the checked script
     */
    @NotNull
    public CheckedScript check(@NotNull final String name, @NotNull final String path) {
        return this.load.evaluator().get(XiniScriptQueries.CHECKED_KEY, this.definition(name, path));
    }

    /**
     * Lists what the paths and the types of a script report.
     *
     * @param name name of the file
     * @param path dotted path
     * @return the diagnostics of the script layer, warnings that are off by default included
     */
    @NotNull
    public List<Diagnostic> diagnostics(@NotNull final String name, @NotNull final String path) {
        final KeyDefinition definition = this.definition(name, path);
        return this.load.evaluator().accumulated(XiniScriptQueries.CHECKED_KEY, definition,
                Accumulator.DIAGNOSTICS).stream().filter(KeyLoads::isOurs).toList();
    }

    /**
     * Connects the scripts of the load.
     *
     * @return what the scripts need
     */
    @NotNull
    KeyDependencies dependencies() {
        return this.load.evaluator().get(XiniScriptQueries.KEY_DEPENDENCIES, this.load.key());
    }

    /**
     * Lists what the script layer reports for the whole load.
     *
     * @return the code, the message and the notes of each diagnostic, followed by the text of every label and, in
     *         parentheses, its place
     */
    @NotNull
    public List<String> problems() {
        return this.lines(this.load.evaluator().accumulated(XiniScriptQueries.KEY_DEPENDENCIES, this.load.key(),
                Accumulator.DIAGNOSTICS));
    }

    /**
     * Lists what the check of all scripts reports for the whole load.
     *
     * @return the code, the message and the notes of each diagnostic, followed by the text of every label and, in
     *         parentheses, its place
     */
    @NotNull
    public List<String> checked() {
        return this.lines(this.load.evaluator().accumulated(XiniScriptQueries.SCRIPT_CHECK, this.load.key(),
                Accumulator.DIAGNOSTICS));
    }

    /**
     * Returns the effects of all scripts of the load.
     *
     * @return the effects
     */
    @NotNull
    ScriptEffects effects() {
        return this.load.evaluator().get(XiniScriptQueries.SCRIPT_EFFECTS, this.load.key());
    }

    /**
     * Renders the diagnostics of the script layer, without undeclared reads.
     *
     * @param diagnostics the diagnostics
     * @return one line each
     */
    @NotNull
    private List<String> lines(@NotNull final List<Diagnostic> diagnostics) {
        return diagnostics.stream().filter(KeyLoads::isOurs)
                .filter(found -> !Objects.requireNonNull(found.code(), "code").id().equals("XINI2511"))
                .map(found -> {
                    final StringBuilder line = new StringBuilder()
                            .append(Objects.requireNonNull(found.code(), "code").id()).append(' ')
                            .append(found.message().toPlainString());
                    found.notes().forEach(note -> line.append(" | ").append(note.message().toPlainString()));
                    found.labels().stream().filter(label -> label.message() != null).forEach(label -> line
                            .append(" | ").append(Objects.requireNonNull(label.message()).toPlainString())
                            .append(" (").append(this.text(label.span())).append(')'));
                    return line.toString();
                }).toList();
    }

    /**
     * Reports whether a check of the load ran into a defect or a language part without support.
     *
     * @return {@code true} if a diagnostic has the code for a bug
     */
    public boolean reportedBug() {
        return this.load.evaluator().accumulated(XiniScriptQueries.KEY_DEPENDENCIES, this.load.key(),
                Accumulator.DIAGNOSTICS).stream().anyMatch(found -> found.code() == null);
    }

    /**
     * Returns the text of a place in any file of the load.
     *
     * @param span the place
     * @return the covered text
     */
    @NotNull
    private String text(@NotNull final Span span) {
        return this.load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, this.load.key()).documents().stream()
                .filter(document -> document.unit().id().equals(span.unit())).findFirst().orElseThrow()
                .text().substring(span.start(), span.end());
    }

    /**
     * Reports whether the script layer, or a read in it, raised a diagnostic.
     *
     * @param diagnostic the diagnostic
     * @return {@code true} for the codes of scripts, deprecation and limits
     */
    private static boolean isOurs(@NotNull final Diagnostic diagnostic) {
        if (diagnostic.code() == null) {
            return false;
        }
        final String code = diagnostic.code().id();
        return (code.startsWith("XINI2") && !code.startsWith("XINI20")) || code.equals("XINI1312")
                || code.equals("XINI0040")
                || code.equals("XINI1041");
    }

    /**
     * Describes a checked key of the root file in one line.
     *
     * @param path dotted path
     * @return {@link #verdict(String, String)} of the root file
     */
    @NotNull
    public String verdict(@NotNull final String path) {
        return this.verdict("root.xini", path);
    }

    /**
     * Describes a checked key in one line.
     *
     * @param name name of the file
     * @param path dotted path
     * @return the type; or every diagnostic except {@code XINI2511}, with its code, message, help and notes
     */
    @NotNull
    public String verdict(@NotNull final String name, @NotNull final String path) {
        final List<String> lines = new ArrayList<>();
        for (final Diagnostic diagnostic : this.diagnostics(name, path)) {
            if (diagnostic.code().id().equals("XINI2511")) {
                continue;
            }
            final StringBuilder line = new StringBuilder().append(diagnostic.code().id()).append(' ')
                    .append(diagnostic.message().toPlainString());
            for (final Note note : diagnostic.notes()) {
                line.append(" | ").append(note.message().toPlainString());
            }
            lines.add(line.toString());
        }
        return lines.isEmpty() ? this.check(name, path).type().toString() : String.join("\n", lines);
    }

    /**
     * Returns the text of a path in the source.
     *
     * @param name name of the file
     * @param span the span
     * @return the covered text
     */
    @NotNull
    public String text(@NotNull final String name, @NotNull final Span span) {
        final XiniDocument document = this.load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, this.load.key())
                .find(this.file(name).resource());
        return Objects.requireNonNull(document, "document").text().substring(span.start(), span.end());
    }

    /**
     * Returns the paths of the load.
     *
     * @return the table
     */
    @NotNull
    public KeyTable table() {
        return this.load.evaluator().get(KeyQueries.KEY_TABLE, this.load.key());
    }

    /**
     * Returns the names of the load.
     *
     * @return the scopes
     */
    @NotNull
    public ScriptScopes scopes() {
        return this.load.evaluator().get(XiniScriptQueries.SCOPES, this.load.key());
    }

    /**
     * Returns the syntax of one script.
     *
     * @param name name of the file
     * @param path dotted path
     * @return the script
     */
    @NotNull
    public KeyScript keyScript(@NotNull final String name, @NotNull final String path) {
        return this.load.evaluator().get(KeyQueries.KEY_SCRIPT, this.definition(name, path));
    }
}

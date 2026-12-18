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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the script groups {@code script/items}, {@code script/access} and {@code script/secrets}, and that an INI
 * file runs no script.
 *
 * <p>The snapshots of the groups run in {@link ScriptHarnessConformanceTest}, which also proves that the secret
 * marker of their sources never reaches a snapshot. This runner checks the layout of each group, lists the skipped
 * cases as known defects that still deviate from their rule, and proves the INI difference: a file of the reference
 * profile whose text looks like script code loads under the most permissive host without a script diagnostic and
 * without a script tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptAccessConformanceTest {

    /**
     * Skipped cases of the groups, by {@code <group>/<corpus>#<case>}, with the deviation each one documents.
     */
    private static final Map<String, String> KNOWN_DEFECTS = Map.of();

    /**
     * Text of an INI file that a script lexer would read as script code.
     */
    private static final Pattern SCRIPT_LIKE = Pattern.compile("\\$\\{|\\bfn\\b|\\bcheck\\b|\\bscript\\b|//|\\\\\\{");

    /**
     * Host that grants everything a script can be granted.
     */
    private static final CaseHost ALL_GRANTS = new CaseHost(ScriptCeiling.of(ScriptMode.ALLOW), false, null,
            XiniLoadOptions.NO_INI_SECTION_SEPARATOR, Collections.emptySortedMap(), Collections.emptySortedSet(),
            CaseHost.Platform.DEFAULT, HostGrants.NONE.withClock().withRandom().withWrites());

    /**
     * Upper bound of files visited below the reference profile's accepted corpus.
     */
    private static final int MAX_FILES = 100_000;

    @Test
    @DisplayName("the item group holds its corpora and directory cases")
    void itemsLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("items"), 30, 6,
                Set.of(ScriptSnapshots.TYPES, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the access group holds its corpora and directory cases")
    void accessLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("access"), 34, 8,
                Set.of(ScriptSnapshots.TYPES, ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("the secret group holds its corpora and directory cases")
    void secretsLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("secrets"), 65, 11,
                Set.of(ScriptSnapshots.DIAGNOSTICS))).isEmpty();
    }

    @Test
    @DisplayName("every skipped case is a listed defect that still deviates from its rule")
    void knownDefectsStillDeviate() {
        final Map<String, String> actual = new TreeMap<>();
        for (final String group : List.of("items", "access", "secrets")) {
            for (final SkippedCases.Skipped one : SkippedCases.below(ScriptGroups.root().resolve(group))) {
                final String id = group + '/' + one.file() + '#' + one.name();
                final String snapshot = ScriptSnapshots.diagnostics(ScriptLoad.single(one.input()));
                assertThat(snapshot).as("%s: %s; remove :skip once repaired", id, KNOWN_DEFECTS.get(id))
                        .isNotEqualTo(one.expected());
                actual.put(id, snapshot);
            }
        }

        assertThat(actual.keySet()).containsExactlyInAnyOrderElementsOf(KNOWN_DEFECTS.keySet());
    }

    @Test
    @DisplayName("an INI file whose text looks like script code runs no script")
    void iniFilesRunNoScript() throws IOException {
        final Path accepted = ConformanceLayout.resolved().resolve("ini-1").resolve("ok");
        final List<Path> files;
        try (Stream<Path> walk = Files.walk(accepted)) {
            files = walk.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".ini"))
                    .limit(MAX_FILES).sorted().toList();
        }
        final List<String> findings = new ArrayList<>();
        int scriptLike = 0;
        for (final Path file : files) {
            final byte[] bytes = Files.readAllBytes(file);
            if (!SCRIPT_LIKE.matcher(new String(bytes, StandardCharsets.UTF_8)).find()) {
                continue;
            }
            scriptLike++;
            final String name = file.getFileName().toString();
            final Map<String, byte[]> sources = new LinkedHashMap<>();
            sources.put(name, bytes);
            final ScriptLoad load = ScriptLoad.of(sources, name, XiniProfile.INI_1, ALL_GRANTS);
            for (final String code : scriptCodes(load.diagnostics())) {
                findings.add(accepted.relativize(file) + ": " + code);
            }
            if (load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX,
                    new FileKey(load.key(), load.key().root())).tree() != null) {
                findings.add(accepted.relativize(file) + ": has a script tree");
            }
            final XiniAuditReport audit = AuditSnapshots.report(load);
            if (audit.containsScripts() || !audit.scripts().isEmpty()) {
                findings.add(accepted.relativize(file) + ": the audit lists a script site");
            }
        }

        assertThat(scriptLike).as("INI files with script-like text").isGreaterThanOrEqualTo(5);
        assertThat(findings).isEmpty();
    }

    @Test
    @DisplayName("the audit of a XINI file with a script lists its script site")
    void auditListsAScriptSite() {
        final XiniAuditReport audit = AuditSnapshots.report(ScriptLoad.single("#xini 1\n#scripts allow\nk = ${ 1 }\n"));

        assertThat(audit.containsScripts()).isTrue();
        assertThat(audit.scripts()).hasSize(1);
    }

    @Test
    @DisplayName("no audit of a script case shows the secret marker")
    void auditsHoldNoSecret() throws IOException {
        final AuditLeaks.Result result = AuditLeaks.below(ScriptGroups.root());

        assertThat(result.audited()).as("script cases with the secret marker").isGreaterThanOrEqualTo(30);
        assertThat(result.leaks()).isEmpty();
    }

    @Test
    @DisplayName("the audit leak check finds the value of a symbol that no secret reaches")
    void auditLeakCheckFindsTheMarker() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put(ScriptLoad.CORPUS_FILE, "#xini 1\n#define OPEN \"HUSH-open\"\nk = ${OPEN}\n"
                .getBytes(StandardCharsets.UTF_8));
        final Map<String, byte[]> named = new LinkedHashMap<>();
        named.put(ScriptLoad.CORPUS_FILE, "#xini 1\n#define HUSH_NAME 1\nk = ${HUSH_NAME}\n"
                .getBytes(StandardCharsets.UTF_8));

        assertThat(AuditLeaks.leaks("open", files, ScriptLoad.CORPUS_FILE, XiniProfile.INI_1, ScriptLoad.CORPUS_HOST))
                .isNotEmpty().noneMatch(leak -> leak.contains("snapshot"));
        assertThat(AuditLeaks.leaks("named", named, ScriptLoad.CORPUS_FILE, XiniProfile.INI_1,
                ScriptLoad.CORPUS_HOST)).contains("named: the audit snapshot shows the marker");
    }

    @Test
    @DisplayName("the script code filter tolerates a diagnostic without a code")
    void scriptCodeFilterToleratesInternalErrors() {
        final Diagnostic internal = Diagnostic.builder(Severity.BUG, Message.text("internal")).build();
        final List<Diagnostic> mismatch = ScriptLoad.single("#xini 1\n#scripts allow\na: int = ${ \"x\" }\n")
                .diagnostics();
        final List<Diagnostic> both = new ArrayList<>(mismatch);
        both.add(internal);

        assertThat(scriptCodes(List.of(internal))).isEmpty();
        assertThat(scriptCodes(mismatch)).containsExactly("XINI2301");
        assertThat(scriptCodes(both)).containsExactly("XINI2301");
    }

    /**
     * Lists the identifiers of the script diagnostics among the given diagnostics.
     *
     * @param diagnostics diagnostics of a load
     * @return identifiers of the diagnostics whose code is in the script range, in order
     */
    @NotNull
    private static List<String> scriptCodes(@NotNull final List<Diagnostic> diagnostics) {
        final List<String> result = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics) {
            final String code = ScriptSnapshots.codeOf(diagnostic);
            if (code.startsWith("XINI2")) {
                result.add(code);
            }
        }
        return result;
    }

    @Test
    @DisplayName("the script tree probe of the INI check finds the tree of a XINI file")
    void scriptTreeProbeFindsATree() {
        final ScriptLoad load = ScriptLoad.single("#xini 1\n#scripts allow\nv = ${ 1 }\n");

        assertThat(load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX,
                new FileKey(load.key(), load.key().root())).tree()).isNotNull();
    }
}

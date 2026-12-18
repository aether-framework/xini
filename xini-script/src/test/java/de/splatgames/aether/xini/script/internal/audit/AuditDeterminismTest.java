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

package de.splatgames.aether.xini.script.internal.audit;

import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import de.splatgames.aether.nodes.pipeline.query.QueryListener;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import de.splatgames.aether.xini.script.audit.XiniAuditReport;
import de.splatgames.aether.xini.script.internal.AuditLoads;
import de.splatgames.aether.xini.script.internal.key.KeyQueries;
import de.splatgames.aether.xini.script.name.KeyDefinition;
import de.splatgames.aether.xini.script.type.HostGrants;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the audit is a function of its input: equal loads give equal reports and texts, a second request runs
 * nothing, and a change of one file leaves the rows of another file alone.
 *
 * <p>The tests compare the rows of the unchanged file. They do not count the queries that run for it: a query of a
 * file reads the key table and the masked symbols of the load, which run again when any file changes, and a listener
 * that reports the executed frames does not tell which parent demanded a frame. Exact attribution of the work needs a
 * parent-aware listener, which the framework does not offer.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class AuditDeterminismTest {

    /**
     * The root of the two-file fixture; it reads nothing of the included file.
     */
    private static final String ROOT = AuditLoads.ALLOW + """
            #include "b.xini"
            #ifdef b
            #endif
            #ifdef aZ
            #endif
            script { extern fn b() -> int; extern fn aZ() -> int; fn h() -> int = 1; }
            x = 1
            total = ${ host::b() + host::aZ() + h() }
            """;

    /**
     * The included file.
     */
    private static final String INCLUDED = AuditLoads.ALLOW + """
            y = 1
            z = ${ self.y + 1 }
            fn twice(v: int) -> int = v * 2
            """;

    /**
     * Scripts and host calls that the included file gains.
     */
    private static final String ADDED = """
            script { extern fn q() -> int; fn extra() -> int = host::q(); }
            w = ${ extra() + host::q() }
            v = ${ host::q() }
            """;

    /**
     * Records the frames that run while it is armed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Recorder implements QueryListener {

        /**
         * The frames recorded so far.
         */
        @NotNull
        private final List<QueryFrame> frames = new ArrayList<>();
        /**
         * Whether frames are recorded.
         */
        private boolean armed;

        /**
         * Records a frame while armed.
         *
         * @param frame executed frame
         * @param nanos execution time
         */
        @Override
        public void executed(@NotNull final QueryFrame frame, final long nanos) {
            if (this.armed) {
                this.frames.add(frame);
            }
        }
    }

    @Test
    @DisplayName("two evaluators over equal inputs give equal reports and equal text")
    void repeats() {
        final XiniAuditReport first = AuditLoads.files("a.xini", ROOT, "b.xini", INCLUDED).audit();
        final XiniAuditReport second = AuditLoads.files("a.xini", ROOT, "b.xini", INCLUDED).audit();

        assertAll(
                () -> assertThat(second).isEqualTo(first).hasSameHashCodeAs(first),
                () -> assertThat(second.render()).isEqualTo(first.render()),
                () -> assertThat(first.scripts()).isNotEmpty());
    }

    @Test
    @DisplayName("names that a hash map reorders still come out sorted")
    void sortsNames() {
        final XiniAuditReport report = AuditLoads.files("a.xini", ROOT, "b.xini", INCLUDED).audit();
        final String text = report.render();

        assertAll(
                () -> assertThat(new ArrayList<>(new HashSet<>(List.of("aZ", "b")))).containsExactly("b", "aZ"),
                () -> assertThat(report.files().getLast().symbols()).extracting(AuditedFile.Symbol::name)
                        .containsExactly("aZ", "b"),
                () -> assertThat(report.scripts()).filteredOn(script -> script.name() == null)
                        .extracting(script -> script.hostFunctions()).contains(List.of("aZ", "b")),
                () -> assertThat(text.indexOf("symbol \"aZ\"")).isPositive().isLessThan(text.indexOf("symbol \"b\"")),
                () -> assertThat(text).contains("host-functions [\"aZ\", \"b\"]"));
    }

    @Test
    @DisplayName("a second request runs no query")
    void memoizes() {
        final Recorder recorder = new Recorder();
        final AuditLoads loads = AuditLoads.files("a.xini", ROOT, "b.xini", INCLUDED).granted(HostGrants.NONE,
                recorder);
        final XiniAuditReport first = loads.audit();
        recorder.armed = true;

        assertThat(loads.audit()).isSameAs(first);
        assertThat(recorder.frames).isEmpty();
    }

    @Test
    @DisplayName("a changed data value of the included file leaves the root's row alone and is not read for it")
    void isolatesFiles() {
        final AuditLoads before = AuditLoads.files("a.xini", ROOT, "b.xini", INCLUDED);
        final Recorder recorder = new Recorder();
        final AuditLoads after = AuditLoads.files("a.xini", ROOT, "b.xini", INCLUDED.replace("y = 1", "y = 7"))
                .granted(HostGrants.NONE, recorder);
        final FileKey root = new FileKey(after.key(), AuditLoads.id("a.xini"));
        after.evaluator().get(XiniModelQueries.SOURCE_GRAPH, after.key());
        after.evaluator().get(KeyQueries.KEY_TABLE, after.key());
        after.evaluator().get(AuditQueries.MASKED_SYMBOLS, after.key());
        after.evaluator().get(XiniScriptQueries.TYPE_TABLE, after.key());
        after.evaluator().get(XiniScriptQueries.EXTERN_BINDINGS, after.key());
        recorder.armed = true;
        final AuditedFile changed = after.evaluator().get(AuditQueries.AUDIT_FILE, root);
        recorder.armed = false;

        assertAll(
                () -> assertThat(changed).isEqualTo(before.evaluator().get(AuditQueries.AUDIT_FILE,
                        new FileKey(before.key(), AuditLoads.id("a.xini")))),
                () -> assertThat(before.file("b.xini").contentHash()).isNotEqualTo(after.file("b.xini")
                        .contentHash()),
                () -> assertThat(recorder.frames).isNotEmpty().allSatisfy(frame -> {
                    if (frame.key() instanceof final FileKey file) {
                        assertThat(file.resource()).isEqualTo(AuditLoads.id("a.xini"));
                    }
                    if (frame.key() instanceof final KeyDefinition definition) {
                        assertThat(definition.file().resource()).isEqualTo(AuditLoads.id("a.xini"));
                    }
                    assertThat(frame.key().toString()).doesNotContain("b.xini");
                }));
    }

    @Test
    @DisplayName("added scripts and host calls in the included file leave the root's row equal")
    void ignoresScriptsOfOtherFiles() {
        final String changedIncluded = INCLUDED + ADDED;
        final AuditLoads before = AuditLoads.files("a.xini", ROOT, "b.xini", INCLUDED);
        final AuditLoads after = AuditLoads.files("a.xini", ROOT, "b.xini", changedIncluded);

        assertAll(
                () -> assertThat(after.evaluator().get(AuditQueries.AUDIT_FILE,
                        new FileKey(after.key(), AuditLoads.id("a.xini")))).isEqualTo(before.evaluator()
                        .get(AuditQueries.AUDIT_FILE, new FileKey(before.key(), AuditLoads.id("a.xini")))),
                () -> assertThat(after.file("b.xini")).isNotEqualTo(before.file("b.xini")),
                () -> assertThat(after.file("b.xini").scripts()).hasSizeGreaterThan(before.file("b.xini")
                        .scripts().size()));
    }

    @Test
    @DisplayName("a changed byte of the root changes its hash and no other row")
    void changesOnlyTheHash() {
        final XiniAuditReport before = AuditLoads.files("a.xini", ROOT, "b.xini", INCLUDED).audit();
        final XiniAuditReport after = AuditLoads.files("a.xini", ROOT.replace("x = 1", "x = 2"), "b.xini", INCLUDED)
                .audit();
        final AuditedFile was = before.files().getLast();
        final AuditedFile is = after.files().getLast();

        assertAll(
                () -> assertThat(is.contentHash()).isNotNull().isNotEqualTo(was.contentHash()),
                () -> assertThat(new AuditedFile(is.resource(), is.rank(), is.level(), is.module(), is.requested(),
                        is.requestWritten(), is.grant(), is.effective(), was.contentHash(), is.rawBytes(), is.externs(),
                        is.capabilities(), is.symbols(), is.symbolReferences(), is.secrets(), is.scripts(),
                        is.truncated())).isEqualTo(was),
                () -> assertThat(after.files().getFirst()).isEqualTo(before.files().getFirst()),
                () -> assertThat(after.includes()).isEqualTo(before.includes()),
                () -> assertThat(after.overrides()).isEqualTo(before.overrides()),
                () -> assertThat(after.secrets()).isEqualTo(before.secrets()));
    }
}

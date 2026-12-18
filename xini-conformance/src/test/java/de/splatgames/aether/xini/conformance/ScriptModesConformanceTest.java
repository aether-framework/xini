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

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the mode groups: {@code script/modes}, what every script form does in {@code deny}, {@code text} and
 * {@code allow}, and {@code security/modes}, the lattice of header requests and host ceilings seen through the facade.
 *
 * <p>The corpora and directory cases of {@code script/modes} run with every script group; a layout test pins
 * their shape. The lattice cases run here, and a layout test proves that every pair of request and ceiling has its
 * case.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptModesConformanceTest {

    /**
     * Directory of the lattice cases.
     */
    private static final Path LATTICE = ConformanceLayout.resolved().resolve("security").resolve("modes");

    /**
     * Header requests of the lattice, a silent header first.
     */
    private static final List<String> REQUESTS = List.of("silent", "deny", "text", "allow");

    /**
     * Snapshot kinds of the script mode group.
     */
    private static final Set<String> KINDS = Set.of(ScriptSnapshots.DIAGNOSTICS, ExecutionSnapshots.RESULTS);

    /**
     * Creates the test instance.
     */
    ScriptModesConformanceTest() {
    }

    /**
     * Runs every lattice case against its snapshots.
     *
     * @return one dynamic node per case
     */
    @TestFactory
    @DisplayName("mode lattice cases match their snapshots")
    @NotNull
    Stream<DynamicNode> lattice() {
        return AetherDynamicTests.toDynamicNodes(ScriptGroups.directories(LATTICE));
    }

    /**
     * Requires a case for every pair of header request and host ceiling, the data-only cases and the include paths.
     */
    @Test
    @DisplayName("the lattice holds every pair of request and ceiling, the data-only cases and the include paths")
    void latticeLayout() {
        final List<String> names = caseNames(LATTICE);
        for (final String request : REQUESTS) {
            for (final String ceiling : REQUESTS) {
                assertThat(names).contains("request-" + request + "-host-" + ceiling);
            }
            assertThat(names).contains("data-only-" + request);
        }
        assertThat(names).hasSize(24).filteredOn(name -> name.startsWith("path-")).hasSize(4);
        for (final String name : names) {
            assertThat(LATTICE.resolve(name).resolve("expected.facade")).as(name).isRegularFile();
        }
    }

    /**
     * Requires the script mode group to hold its corpora and directory cases.
     */
    @Test
    @DisplayName("the script mode group holds its corpora and directory cases")
    void modesLayout() {
        assertThat(ScriptGroups.layout(ScriptGroups.root().resolve("modes"), 14, 7, KINDS)).isEmpty();
    }

    /**
     * Keeps the secret marker out of every expectation of both mode groups.
     */
    @Test
    @DisplayName("no expectation of the mode groups shows the secret marker")
    void secretsStayMasked() {
        assertThat(ScriptGroups.scanMarker(ScriptGroups.root().resolve("modes"), AuditLeaks.MARKER).leaks()).isEmpty();
        assertThat(ScriptGroups.scanMarker(LATTICE, AuditLeaks.MARKER).leaks()).isEmpty();
    }

    /**
     * Proves that the facade snapshot names the denial reason and reads data the same way under every ceiling.
     */
    @Test
    @DisplayName("the facade snapshot reads data alike and names the denial of a computed value")
    void facadeSnapshot() {
        final byte[] text = "#xini 1\n#scripts text\n[a]\nd = 1\nv: int = ${ 1 }\n"
                .getBytes(StandardCharsets.UTF_8);
        final Map<String, byte[]> files = Map.of("input.xini", text);

        assertThat(FacadeSnapshots.facade(files, "input.xini", XiniLevel.XINI, XiniProfile.INI_1, ScriptMode.ALLOW))
                .isEqualTo("a.d computed=false text=throws XINI5008 get=\"1\"\n"
                        + "a.v computed=true text=5:12 \" 1 \" get=denied XINI5004 header-requests-text\n");
        assertThat(FacadeSnapshots.facade(files, "input.xini", XiniLevel.XINI, XiniProfile.INI_1, ScriptMode.DENY))
                .isEqualTo("a.d computed=false text=throws XINI5008 get=\"1\"\n"
                        + "a.v computed=true text=throws XINI5004 get=denied XINI5004 host-grants-deny\n");
    }

    /**
     * Lists the case directory names below a group, sorted.
     *
     * @param root group directory
     * @return sorted directory names
     */
    @NotNull
    private static List<String> caseNames(@NotNull final Path root) {
        final List<String> names = new ArrayList<>();
        try (Stream<Path> children = Files.list(root)) {
            for (final Path child : children.toList()) {
                if (Files.isDirectory(child)) {
                    names.add(child.getFileName().toString());
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        names.sort(String::compareTo);
        return names;
    }
}

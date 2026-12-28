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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.LspInitializeParams;
import de.splatgames.aether.nodes.lsp.protocol.workspace.LspWorkspaceFolder;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that {@code xini/uses} says when its list is not complete, and that it knows the uses that a load as
 * written passes over: in branches that are not active, and in values that a later line of the file replaces.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class UsesRequestTest {

    /**
     * The file that declares the function, in its line 4.
     */
    private static final String STEPS = "#xini 1\n#module steps\n#scripts allow\n"
            + "script { pub fn stride() -> int = 1; }\n";

    /**
     * The first lines of a file that includes the declaring one.
     */
    private static final String HEAD = "#xini 1\n#include 'steps.xini'\n#scripts allow\n";

    /**
     * The workspace.
     */
    @TempDir
    private Path folder;

    @Test
    @DisplayName("a file that includes the declaring one and cannot be read makes the list incomplete")
    void unreadFile() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", HEAD + "a = ${ steps::stride() }\n");
        this.write("big.xini", HEAD + "b = ${ steps::stride() }\n"
                + "# a comment that fills the file\n".repeat(40_000));

        final Answer answer = this.ask("steps.xini", STEPS, "stride");

        assertThat(answer.places()).containsExactly("steps.xini 4:17", "walker.xini 4:15");
        assertThat(answer.complete()).isFalse();
        assertThat(answer.reason()).contains("big.xini` may use this name and cannot be read");
    }

    @Test
    @DisplayName("more including files than one search reads give what was found and name a file that was not read")
    void tooManyRoots() throws IOException {
        this.write("steps.xini", STEPS);
        for (int index = 0; index < 300; index++) {
            this.write("r%03d.xini".formatted(index),
                    HEAD + (index == 0 || index == 150 || index == 299 ? "a = ${ steps::stride() }\n" : "a = 1\n"));
        }

        final Answer answer = this.ask("steps.xini", STEPS, "stride");

        assertThat(answer.places()).contains("steps.xini 4:17", "r000.xini 4:15").hasSizeLessThan(4);
        assertThat(answer.complete()).isFalse();
        assertThat(answer.reason()).contains("one search reads at most 256", ".xini`");
    }

    @Test
    @DisplayName("a workspace with too many include lines is no error, also for a key that nothing uses")
    void tooManyFiles() throws IOException {
        this.write("alone.xini", "#xini 1\nlonely = 1\n");
        for (int index = 0; index < 2_300; index++) {
            this.write("d" + index % 20 + "/f" + index + ".xini", "#xini 1\n#include 'other.xini'\n");
        }

        final Answer answer = this.ask("alone.xini", "#xini 1\nlonely = 1\n", "lonely");

        assertThat(answer.places()).containsExactly("alone.xini 2:1");
        assertThat(answer.complete()).isFalse();
        assertThat(answer.reason()).contains("more than 2000 files with include lines", "alone.xini`");
    }

    @Test
    @DisplayName("a use in a value that a later line of the file replaces is a use")
    void replacedValue() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("plain.xini", HEAD + "a = ${ steps::stride() }\na = 2\n");
        this.write("over.xini", HEAD + "a = ${ steps::stride() }\noverride a = 2\n");
        this.write("thrice.xini", HEAD + "script { use steps::stride; }\na = ${ stride() }\na = ${ stride() + 1 }\n"
                + "a = ${ stride() + 2 }\n");
        this.write("local.xini", HEAD + "a = ${ let stride = 1; stride }\na = 2\n");

        final Answer answer = this.ask("steps.xini", STEPS, "stride");

        assertThat(answer.places()).containsExactly("over.xini 4:15", "plain.xini 4:15", "steps.xini 4:17",
                "thrice.xini 4:21", "thrice.xini 5:8", "thrice.xini 6:8", "thrice.xini 7:8");
        assertThat(answer.reason()).isNull();
        assertThat(answer.complete()).isTrue();
    }

    @Test
    @DisplayName("a use in a branch that is not active is listed as such, with its meaning in that branch")
    void inactiveBranch() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", HEAD + "#ifdef WIN\nscript { use steps::stride; }\n#else\n"
                + "script { fn stride() -> int = 2; }\n#endif\na = 1\n#ifdef WIN\nb = ${ stride() }\n#else\n"
                + "c = ${ stride() }\n#endif\n");

        final Answer answer = this.ask("steps.xini", STEPS, "stride");

        assertThat(answer.places()).containsExactly("steps.xini 4:17", "walker.xini 5:21 inactive",
                "walker.xini 11:8 inactive");
        assertThat(answer.reason()).isNull();
        assertThat(answer.complete()).isTrue();
    }

    @Test
    @DisplayName("a use in an elifdef or elifndef branch is listed with its meaning in that branch")
    void inactiveElifdefBranch() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", HEAD.replace("#xini 1\n", "#xini 1.1\n")
                + "#ifdef Z\n#elifdef WIN\nscript { use steps::stride; }\n#else\n"
                + "script { fn stride() -> int = 2; }\n#endif\na = 1\n#ifdef Z\n#elifndef WIN\n#else\n"
                + "b = ${ stride() }\n#endif\n#ifdef Z\n#elifndef WIN\nc = ${ stride() }\n#endif\n");

        final Answer answer = this.ask("steps.xini", STEPS, "stride");

        assertThat(answer.places()).containsExactly("steps.xini 4:17", "walker.xini 6:21 inactive",
                "walker.xini 14:8 inactive");
        assertThat(answer.reason()).isNull();
        assertThat(answer.complete()).isTrue();
    }

    @Test
    @DisplayName("what an elifdef or elifndef branch says about its symbol decides the other conditions on it")
    void elifdefBranchDecidesElsewhere() throws IOException {
        this.write("steps.xini", STEPS);
        final String head = HEAD.replace("#xini 1\n", "#xini 1.1\n");
        this.write("walker.xini", head + "#ifdef OTHER\n#elifdef WIN\nb = ${ stride() }\n#endif\n"
                + "#ifndef WIN\nscript { use steps::stride; }\n#endif\n");
        this.write("runner.xini", head + "#define MAC 1\n#ifdef OTHER\n#elifndef MAC\nb = ${ stride() }\n#endif\n"
                + "#ifdef MAC\nscript { use steps::stride; }\n#endif\n");

        final Answer answer = this.ask("steps.xini", STEPS, "stride");

        // where the use stands, the import does not, so only the imports are places of the function
        assertThat(answer.places()).containsExactlyInAnyOrder("steps.xini 4:17", "walker.xini 9:21",
                "runner.xini 10:21");
    }

    @Test
    @DisplayName("the branches of nested conditions and of one condition are all searched")
    void nestedBranches() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", HEAD + "#ifdef A\na = ${ steps::stride() }\n#ifdef B\nb = ${ steps::stride() }\n"
                + "#else\nc = ${ steps::stride() }\n#endif\n#elif defined(C)\nd = ${ steps::stride() }\n#else\n"
                + "e = ${ steps::stride() }\n#endif\ne = 2\n");

        assertThat(this.ask("steps.xini", STEPS, "stride").places()).containsExactly("steps.xini 4:17",
                "walker.xini 5:15 inactive", "walker.xini 7:15 inactive", "walker.xini 9:15 inactive",
                "walker.xini 12:15 inactive", "walker.xini 14:15");
    }

    @Test
    @DisplayName("a file that includes the declaring one in a branch that is not active is searched")
    void inactiveInclude() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", "#xini 1\n#scripts allow\n#ifdef WIN\n#include 'steps.xini'\n#endif\n"
                + "#ifdef WIN\na = ${ steps::stride() }\n#endif\n");

        final Answer answer = this.ask("steps.xini", STEPS, "stride");

        assertThat(answer.places()).containsExactly("steps.xini 4:17", "walker.xini 7:15 inactive");
        assertThat(answer.complete()).isTrue();
    }

    @Test
    @DisplayName("a name in a branch that is not active has its declaration and its uses in all files")
    void caretInInactiveBranch() throws IOException {
        final String text = "#xini 1\n#module steps\n#scripts allow\n#ifdef WIN\n"
                + "script { pub fn stride() -> int = 1; }\nwidth = ${ stride() }\n#endif\n";
        this.write("steps.xini", text);
        this.write("walker.xini", HEAD + "a = ${ steps::stride() }\n");

        final List<String> all = List.of("steps.xini 5:17 inactive", "steps.xini 6:12 inactive", "walker.xini 4:15");
        assertThat(this.ask("steps.xini", text, "stride").places()).isEqualTo(all);
        assertThat(this.ask("steps.xini", text, "stride() }").places()).isEqualTo(all);
        assertThat(this.ask("steps.xini", text, "width").places()).containsExactly("steps.xini 6:1 inactive");
    }

    @Test
    @DisplayName("a name in a branch that is not active leads to a declaration that is active")
    void inactiveUseOfActiveName() throws IOException {
        this.write("steps.xini", STEPS);
        final String text = HEAD + "#ifdef WIN\na = ${ steps::stride() }\n#endif\n";
        this.write("walker.xini", text);

        assertThat(this.ask("walker.xini", text, "stride").places())
                .containsExactly("steps.xini 4:17", "walker.xini 5:15 inactive");
    }

    @Test
    @DisplayName("a name in a value that a later line of the file replaces leads to its declaration")
    void caretInReplacedValue() throws IOException {
        this.write("steps.xini", STEPS);
        final String text = HEAD + "a = ${ steps::stride() }\na = 2\n";
        this.write("walker.xini", text);

        assertThat(this.ask("walker.xini", text, "stride").places())
                .containsExactly("steps.xini 4:17", "walker.xini 4:15");
    }

    @Test
    @DisplayName("a list that a branch leaves open ends before the next branch, whose uses are found")
    void unclosedListBeforeAnotherBranch() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", HEAD + "#ifndef A\nl = [1,\n#else\nb = ${ steps::stride() }\n#endif\n");

        assertThat(this.ask("steps.xini", STEPS, "stride").places())
                .containsExactly("steps.xini 4:17", "walker.xini 7:15 inactive");
    }

    @Test
    @DisplayName("a name in a branch that nobody can read has no uses and a reason")
    void unclearBranch() throws IOException {
        this.write("steps.xini", STEPS);
        this.write("walker.xini", HEAD + "#ifdef WIN\na = ${ missing::stride() }\n#endif\n");

        final Answer answer = this.ask("steps.xini", STEPS, "stride");

        assertThat(answer.places()).containsExactly("steps.xini 4:17");
        assertThat(answer.complete()).isFalse();
        assertThat(answer.reason()).contains("walker.xini`", "line 5");

        final String text = HEAD + "#ifdef WIN\na = ${ missing::stride() }\n#endif\n";
        final Answer there = this.ask("walker.xini", text, "stride");
        assertThat(there.places()).isEmpty();
        assertThat(there.reason()).contains("not known what `stride` means", "walker.xini`");
    }

    @Test
    @DisplayName("the reads and declarations of a key in branches that are not active are listed")
    void keyInInactiveBranch() throws IOException {
        final String text = "#xini 1\n#scripts allow\nport = 1\nnow = ${ root.port }\n#ifdef WIN\nport = 2\n"
                + "next = ${ root.port + 1 }\n#endif\n";
        this.write("server.xini", text);

        final Answer answer = this.ask("server.xini", text, "port");

        assertThat(answer.places()).containsExactly("server.xini 3:1", "server.xini 4:10",
                "server.xini 6:1 inactive", "server.xini 7:11 inactive");
        assertThat(answer.complete()).isTrue();
    }

    @Test
    @DisplayName("the places of a symbol are marked where the branch is not active")
    void symbolInInactiveBranch() throws IOException {
        final String text = "#xini 1\n#define SIZE 3\na = ${SIZE}\n#ifdef WIN\nb = ${SIZE}\n#endif\n";
        this.write("server.xini", text);

        assertThat(this.ask("server.xini", text, "SIZE").places()).containsExactly("server.xini 2:9",
                "server.xini 3:7", "server.xini 5:7 inactive");
    }

    @Test
    @DisplayName("a type parameter has its declaration and its uses in its item")
    void typeParameter() throws IOException {
        final String text = "#xini 1\n#scripts allow\nscript {\nfn same<Item>(x: Item) -> Item { x }\n"
                + "fn other(x: Item) -> int = 1;\n}\n";
        this.write("server.xini", text);

        final List<String> all = List.of("server.xini 4:9", "server.xini 4:18", "server.xini 4:27");
        assertThat(this.ask("server.xini", text, "Item").places()).isEqualTo(all);
        assertThat(this.ask("server.xini", text, "Item)").places()).isEqualTo(all);
    }

    /**
     * Opens one file in a fresh server and asks for the uses of a name in it.
     *
     * @param file the file
     * @param text its text
     * @param name the text at whose first occurrence the caret stands
     * @return the answer
     */
    @NotNull
    private Answer ask(@NotNull final String file, @NotNull final String text, @NotNull final String name) {
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(20))) {
            client.initialize(new LspInitializeParams(null, null, null, null, ClientCapabilityPresets.vscodeLike(),
                    null, null, List.of(new LspWorkspaceFolder(ResourceId.file(this.folder).canonical(), "w"))));
            client.open(this.uri(file), "xini", text);
            final String before = text.substring(0, text.indexOf(name) + 1);
            final JsonObject answer = JsonFields.requireObject(client.request("xini/uses", JsonObject.builder()
                    .put("textDocument", JsonObject.builder().put("uri", this.uri(file)).build())
                    .put("position", JsonObject.builder()
                            .put("line", (int) before.chars().filter(c -> c == '\n').count())
                            .put("character", before.length() - before.lastIndexOf('\n') - 1).build()).build()));
            final List<String> places = new ArrayList<>();
            for (final JsonValue value : JsonFields.require(answer, "places", JsonCodecs.listOf(JsonCodecs.RAW))) {
                final JsonObject place = JsonFields.requireObject(value);
                final JsonObject start = JsonFields.requireObject(JsonFields.require(JsonFields.requireObject(
                        JsonFields.require(place, "range", JsonCodecs.RAW)), "start", JsonCodecs.RAW));
                places.add(JsonFields.require(place, "uri", JsonCodecs.STRING).substring(this.uri("").length()) + ' '
                        + (JsonFields.require(start, "line", JsonCodecs.INT) + 1) + ':'
                        + (JsonFields.require(start, "character", JsonCodecs.INT) + 1)
                        + (JsonFields.require(place, "inactive", JsonCodecs.BOOLEAN) ? " inactive" : ""));
            }
            assertThat(client.shutdownAndExit()).isZero();
            return new Answer(places, JsonFields.require(answer, "complete", JsonCodecs.BOOLEAN),
                    JsonFields.find(answer, "reason", JsonCodecs.STRING));
        }
    }

    /**
     * Writes a file of the workspace.
     *
     * @param name its path
     * @param text its text
     * @throws IOException if it cannot be written
     */
    private void write(@NotNull final String name, @NotNull final String text) throws IOException {
        final Path file = this.folder.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    /**
     * Returns the address of a file.
     *
     * @param name its path, empty for the folder with a slash at its end
     * @return the address
     */
    @NotNull
    private String uri(@NotNull final String name) {
        return ResourceId.file(this.folder).canonical() + '/' + name;
    }

    /**
     * One answer.
     *
     * @param places file, line and column of each place, counted from one, and whether its branch is inactive
     * @param complete whether every use is listed
     * @param reason why not, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Answer(@NotNull List<String> places, boolean complete, @Nullable String reason) {
    }
}

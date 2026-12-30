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

import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sweeps files with a {@code secret} key through the editor analysis, which shows every message in full.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class EditorMessagesBesideSecretsTest {

    /**
     * The mask of a secret value.
     */
    private static final String MASK = "***";

    /**
     * Start of an entry line, before which the modifier is put.
     */
    private static final Pattern ENTRY = Pattern.compile(
            "(?m)^([ \\t]*)((?:[A-Za-z_][A-Za-z0-9_-]*\\.)*[A-Za-z_][A-Za-z0-9_-]*[ \\t]*(?::[^=\\r\\n]*)?=)");

    /**
     * Files whose messages quote a value or a name of a secret; each line that has {@code secret} is compared with the
     * same line without it.
     */
    private static final List<String> CASES = List.of(
            "#xini 1\nsecret port: int = \"hunter2\"\n",
            "#xini 1\nsecret port: int = hunter2\n",
            "#xini 1\nsecret port: u8 = 4711\n",
            "#xini 1\nsecret port: int = 1.5\n",
            "#xini 1\nsecret c: char = 'hunter2'\n",
            "#xini 1\nenum Color { RED, GREEN }\nsecret c: Color = REDD\n",
            "#xini 1\nsecret d: duration = 5h hunter2\n",
            "#xini 1\nsecret d: duration = 5s 3h\n",
            "#xini 1\nsecret d: duration = 1.5h 3s\n",
            "#xini 1\nsecret d: duration = 5parsec\n",
            "#xini 1\nsecret l: list<int> = [1, \"hunter2\"]\n",
            "#xini 1\nsecret l = [1, \"hunter2\"]\n",
            "#xini 1\nsecret m = { hunter2 = 1, hunter2 = 2 }\n",
            "#xini 1\nsecret m: map<string, int> = { a = \"hunter2\" }\n",
            "#xini 1\nsecret s = \"hunter2\\q\"\n",
            "#xini 1\nsecret s = \"hunter2\\u{FFFFFFF}\"\n",
            "#xini 1\nsecret s = 007\n",
            "#xini 1\nsecret s = 5 KB\n",
            "#xini 1\nsecret s = 1_000_\n",
            "#xini 1\nsecret s = 2026-13-40\n",
            "secret port: int = \"hunter2\"\n",
            "#xini 1\nsecret d = 5h\n",
            "#xini 1\nunit Ticks: long { t = 1 }\nsecret delay = 40t\n",
            "#xini 1\nsecret s = 1l\n",
            "#xini 1\nsecret host_name = 42\n",
            "#xini 1\nsecret host: string = localhost\n",
            "#xini 1\nsecret w = localhost\n",
            "#xini 1\n#define A \"hunter2\"\nsecret port: int = %{A}\n",
            "#xini 1\n#scripts allow\nsecret k = ${ let hunter2 = 1; 2 }\n",
            "#xini 1\n#scripts allow\nsecret k = ${ let hunter2 = 1; let hunter2 = \"x\"; hunter2 }\n",
            "#xini 1\n#scripts allow\nsecret k: int = ${ \"hunter2\" }\n",
            "#xini 1\n#scripts allow\nsecret k = ${ 1 + \"hunter2\" }\n",
            "#xini 1\n#scripts allow\nsecret k: char = ${ 'hunter2' }\n",
            "#xini 1\n#scripts allow\nsecret k: u8 = ${ 4711 }\n",
            "#xini 1\n#scripts allow\nsecret k = ${ match 3 { 1 => 2 } }\n",
            "#xini 1\n#scripts allow\nsecret k = ${ \"hunter2\".nope() }\n",
            "#xini 1\n#scripts allow\nsecret k = ${ hunter2(1) }\n",
            "#xini 1\n#scripts allow\nsecret k: duration = ${ 5parsec }\n");

    @Test
    @DisplayName("the editor says beside a secret what it says without the word")
    void messagesBesideASecretAreThoseWithoutIt() {
        final List<String> differences = new ArrayList<>();
        int reported = 0;
        for (final String text : CASES) {
            final List<String> open = shown(text.replace("secret ", ""));
            final List<String> secret = shown(text);
            reported += secret.size();
            if (!secret.equals(open)) {
                differences.add(text + "\n  secret: " + secret + "\n  open:   " + open);
            }
        }
        assertThat(reported).isGreaterThan(20);
        assertThat(differences).isEmpty();
    }

    @Test
    @DisplayName("no conformance file, with every entry made secret, gets a masked message in the editor")
    void noConformanceFileGetsAMaskedMessage() throws InterruptedException {
        final ParallelSweep.Findings found = ParallelSweep.run(corpus(), (file, _) -> {
            final String text = Files.readString(file, StandardCharsets.ISO_8859_1);
            final String secret = ENTRY.matcher(text).replaceAll("$1secret $2");
            if (secret.equals(text)) {
                return ParallelSweep.Findings.NONE;
            }
            final String decoded = new String(secret.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
            final List<String> masked = shown(decoded).stream()
                    .filter(message -> message.contains(MASK) && !decoded.contains(MASK))
                    .toList();
            return new ParallelSweep.Findings(1, masked.isEmpty() ? Map.of()
                    : Map.of(masked.getFirst(), file.toString()));
        });
        assertThat(found.counted()).isGreaterThan(500);
        assertThat(found.leaks()).isEmpty();
    }

    /**
     * Returns every text of the editor diagnostics of a file, each with what its first label covers.
     *
     * @param text file text
     * @return the texts in order
     */
    @NotNull
    private static List<String> shown(@NotNull final String text) {
        try (EditorHost host = EditorHost.open("file:///input.xini", text)) {
            final List<String> shown = new ArrayList<>();
            for (final FileDiagnostic item : host.diagnostics()) {
                final List<Label> labels = item.diagnostic().labels();
                final String covered = labels.isEmpty() ? "" : text.substring(
                        labels.getFirst().span().start(), labels.getFirst().span().end()).replace("secret ", "");
                shown.add(item.diagnostic().code() + " " + ToolViews.texts(item).replaceAll("Span\\[[^\\]]*]", "")
                        + " @ " + covered);
            }
            return shown.stream().sorted().toList();
        }
    }

    /**
     * Returns the configuration files of the conformance cases.
     *
     * @return the files in a fixed order
     */
    @NotNull
    @Unmodifiable
    private static List<Path> corpus() {
        final URL root = Objects.requireNonNull(
                EditorMessagesBesideSecretsTest.class.getResource("/conformance"), "conformance");
        try (Stream<Path> files = Files.walk(Path.of(root.toURI()))) {
            return files.filter(file -> file.toString().endsWith(".xini") && Files.isRegularFile(file))
                    .sorted().toList();
        } catch (final IOException failure) {
            throw new UncheckedIOException(failure);
        } catch (final URISyntaxException failure) {
            throw new IllegalStateException(failure);
        }
    }
}

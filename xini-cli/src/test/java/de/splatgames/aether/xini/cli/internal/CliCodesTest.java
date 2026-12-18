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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.xini.cli.diagnostic.XiniCliCodes;
import de.splatgames.aether.xini.diagnostic.XiniCodeCatalog;
import de.splatgames.aether.xini.format.diagnostic.XiniFormatCodes;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the command line's registry knows every XINI code the conformance corpus expects and the facade lists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CliCodesTest {

    /**
     * Matches one XINI identifier.
     */
    private static final Pattern ID = Pattern.compile("\\bXINI(\\d{4})\\b");

    @Test
    @DisplayName("every XINI code of the conformance expectations is registered")
    void corpusCodesAreRegistered() throws IOException {
        final Path corpus = Path.of("..", "xini-conformance", "src", "test", "resources", "conformance");
        final Set<String> expected = new TreeSet<>();
        try (Stream<Path> files = Files.walk(corpus)) {
            for (final Path file : files.filter(path -> path.getFileName().toString().equals("expected.diagnostics"))
                    .toList()) {
                final Matcher match = ID.matcher(Files.readString(file));
                while (match.find()) {
                    expected.add(match.group());
                }
            }
        }
        final List<String> missing = expected.stream().filter(id -> CliCodes.registry().find(id) == null).toList();
        assertThat(expected).hasSizeGreaterThan(80).contains("XINI0001", "XINI1102", "XINI1404");
        assertThat(missing).isEmpty();
    }

    @Test
    @DisplayName("every code of the facade's catalog is registered, and so is every command-line and format code")
    void catalogCodesAreRegistered() {
        final List<String> missing = XiniCodeCatalog.codes().stream().map(DiagnosticCode::id)
                .filter(id -> CliCodes.registry().find(id) == null).toList();
        assertThat(missing).isEmpty();
        assertThat(CliCodes.registry().find("XINI3002")).isNotNull();
        assertThat(CliCodes.registry().find("XINI7000")).isNotNull();
        assertThat(CliCodes.registry().find("XINI7100")).isNotNull();
        assertThat(CliCodes.registry().codes()).hasSize(XiniCodeCatalog.codes().size()
                + XiniFormatCodes.values().length + XiniCliCodes.values().length);
    }
}

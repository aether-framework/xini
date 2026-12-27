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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.architecture.support.LibraryComment;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Declared;
import de.splatgames.aether.xini.architecture.support.LibraryDeclarations.Kind;
import de.splatgames.aether.xini.architecture.support.LibrarySources;
import de.splatgames.aether.xini.architecture.support.Repository;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import de.splatgames.aether.xini.model.library.LibraryPart;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the library modules that are written in XINI: what their texts may hold, what their functions answer, what
 * their units are worth, and that their examples load.
 *
 * <p>A file reaches such a module with {@code #include 'xini:units'}. Until the loader resolves that request, these
 * tests load a stand-in: the parts of the module as one ordinary file named {@code probe.units}, and each example with
 * its request and its paths pointed at that file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class LibraryModulesTest {

    /**
     * Modules that are written in XINI, in the order of the library.
     */
    private static final List<String> MODULES = List.of("checks", "units");

    /**
     * Loader that lets the scripts of every file run, as the host of a file with checks must.
     */
    private static final XiniLoader LOADER = Xini.loader().scripts(ScriptMode.ALLOW).build();

    /**
     * Header line of a part that the stand-in replaces by its own header.
     */
    private static final Pattern HEADER = Pattern.compile("#xini .*|#module .*|#scripts .*|#!\\[.*|//!.*");

    /**
     * Include request of a library module.
     */
    private static final Pattern REQUEST = Pattern.compile("#include '([^']*)'");

    /**
     * A form that would run when a file loads, or that reaches outside the script.
     */
    private static final Pattern LOAD_TIME_FORM = Pattern.compile(
            "\\$\\{|^\\s*(?:pub\\s+)?(?:const|extern|mut\\s+fn)\\b|^\\s*check\\s|^\\s*\\[", Pattern.MULTILINE);

    @Test
    @Timeout(60)
    @DisplayName("each module loads as an ordinary file without a diagnostic")
    void loadsClean() {
        for (final String module : MODULES) {
            final XiniLoadResult result = load("#xini 1.1\n#include '" + module + ".xini'\n");
            assertThat(result.codes()).as(module).isEmpty();
        }
    }

    @Test
    @Timeout(60)
    @DisplayName("every example of a module loads without a diagnostic")
    void examplesLoad() {
        final List<LibraryPart> parts = written();
        int examples = 0;
        for (final LibraryComment comment : LibraryComment.read(parts, LibraryDeclarations.read(parts))) {
            for (final LibraryDoc.Example example : comment.doc().examples()) {
                examples++;
                assertThat(load(pointed(example.text())).codes())
                        .as("%s, example at line %d", comment.part().resource().canonical(),
                                LibraryComment.lineAt(comment.part(), example.range().start()) + 1)
                        .isEmpty();
            }
        }
        assertThat(examples).isEqualTo(9);
    }

    @Test
    @Timeout(60)
    @DisplayName("the check functions give the answers and the reasons of their documentation")
    void checksAnswer() {
        final XiniLoadResult result = load("""
                #xini 1.1
                #scripts allow
                #include 'checks.xini'

                [t]
                low = 80
                edge = 1023
                first = 1024
                repeated: List<int> = [8080, 8081, 8080, 8081]
                unique: List<int> = [8080, 8081]
                gaps: List<string> = ["a", "", "b", ""]
                full: List<string> = ["a"]
                low_ok = ${ probe.checks::unprivileged(self.low) }
                edge_ok = ${ probe.checks::unprivileged(self.edge) }
                first_ok = ${ probe.checks::unprivileged(self.first) }
                repeated_reason = ${ match probe.checks::distinct_ports(self.repeated) { Ok(_) => "ok", Err(e) => e } }
                unique_reason = ${ match probe.checks::distinct_ports(self.unique) { Ok(_) => "ok", Err(e) => e } }
                swapped = ${ match probe.checks::ordered(40, 32) { Ok(_) => "ok", Err(e) => e } }
                equal = ${ match probe.checks::ordered(5, 5) { Ok(_) => "ok", Err(e) => e } }
                negative = ${ match probe.checks::ordered(-3, 2) { Ok(_) => "ok", Err(e) => e } }
                gaps_reason = ${ match probe.checks::non_empty(self.gaps) { Ok(_) => "ok", Err(e) => e } }
                empty_reason = ${ match probe.checks::non_empty([]) { Ok(_) => "ok", Err(e) => e } }
                full_reason = ${ match probe.checks::non_empty(self.full) { Ok(_) => "ok", Err(e) => e } }
                """);
        assertThat(result.codes()).isEmpty();
        final XiniConfig config = result.config();
        assertThat(config.getBoolean("t.low_ok")).isFalse();
        assertThat(config.getBoolean("t.edge_ok")).isFalse();
        assertThat(config.getBoolean("t.first_ok")).isTrue();
        assertThat(config.getString("t.repeated_reason")).isEqualTo("port 8080 occurs more than once");
        assertThat(config.getString("t.unique_reason")).isEqualTo("ok");
        assertThat(config.getString("t.swapped")).isEqualTo("40 is above 32");
        assertThat(config.getString("t.equal")).isEqualTo("ok");
        assertThat(config.getString("t.negative")).isEqualTo("ok");
        assertThat(config.getString("t.gaps_reason")).isEqualTo("element 1 is empty");
        assertThat(config.getString("t.empty_reason")).isEqualTo("the list is empty");
        assertThat(config.getString("t.full_reason")).isEqualTo("ok");
    }

    @Test
    @Timeout(60)
    @DisplayName("the check functions take undeclared and int keys, and a u16 key with a conversion")
    void checksTakeIntKeys() {
        final XiniLoadResult result = load("""
                #xini 1.1
                #scripts allow
                #include 'checks.xini'

                [t]
                plain = 8080
                declared: int = 8081
                narrow: u16 = 8082
                too_big = 70000
                last = 65535
                list: List<int> = [1, 2]
                plain_ok = ${ probe.checks::unprivileged(self.plain) }
                declared_ok = ${ probe.checks::unprivileged(self.declared) }
                narrow_ok = ${ probe.checks::unprivileged(self.narrow.to<int>()) }
                too_big_ok = ${ probe.checks::unprivileged(self.too_big) }
                last_ok = ${ probe.checks::unprivileged(self.last) }
                both: List<int> = [8080, 8081]
                ports = ${ match probe.checks::distinct_ports(self.both) { Ok(_) => "ok", Err(e) => e } }
                listed = ${ match probe.checks::distinct_ports(self.list) { Ok(_) => "ok", Err(e) => e } }
                order = ${ match probe.checks::ordered(self.plain, self.declared) { Ok(_) => "ok", Err(e) => e } }
                """);
        assertThat(result.codes()).isEmpty();
        final XiniConfig config = result.config();
        assertThat(config.getBoolean("t.plain_ok")).isTrue();
        assertThat(config.getBoolean("t.declared_ok")).isTrue();
        assertThat(config.getBoolean("t.narrow_ok")).isTrue();
        assertThat(config.getBoolean("t.too_big_ok")).isFalse();
        assertThat(config.getBoolean("t.last_ok")).isTrue();
        assertThat(config.getString("t.ports")).isEqualTo("ok");
        assertThat(config.getString("t.listed")).isEqualTo("ok");
        assertThat(config.getString("t.order")).isEqualTo("ok");
    }

    @Test
    @Timeout(60)
    @DisplayName("each unit is worth the stated number of base units")
    void unitsHaveTheirFactors() {
        final XiniLoadResult result = load("""
                #xini 1.1
                #include 'units.xini'

                [u]
                mile: probe.units::Length = 1mi
                inch: probe.units::Length = 1inch
                metre: probe.units::Length = 1m
                pound: probe.units::Mass = 1lb
                tonne: probe.units::Mass = 1t
                line: probe.units::DataRate = 1Tbps
                disk: probe.units::ByteRate = 1GBps
                share: probe.units::Ratio = 12.5pct
                """);
        assertThat(result.codes()).isEmpty();
        final XiniConfig config = result.config();
        assertThat(config.getQuantity("u.mile").count()).isEqualTo(1_609_344_000_000L);
        assertThat(config.getQuantity("u.inch").count()).isEqualTo(25_400_000L);
        assertThat(config.getQuantity("u.metre").count()).isEqualTo(1_000_000_000L);
        assertThat(config.getQuantity("u.pound").count()).isEqualTo(453_592_370L);
        assertThat(config.getQuantity("u.tonne").count()).isEqualTo(1_000_000_000_000L);
        assertThat(config.getQuantity("u.line").count()).isEqualTo(1_000_000_000_000L);
        assertThat(config.getQuantity("u.disk").count()).isEqualTo(1_000_000_000L);
        assertThat(config.getQuantity("u.share").count()).isEqualTo(1_250L);
    }

    @Test
    @Timeout(60)
    @DisplayName("two quantities of different types do not mix, also not two scales of one kind")
    void typesDoNotMix() {
        final XiniLoadResult scales = load("""
                #xini 1.1
                #scripts allow
                #include 'units.xini'

                [u]
                bits: probe.units::DataRate = 8bps
                bytes: probe.units::ByteRate = 1Bps
                sum = ${ self.bits + self.bytes }
                """);
        assertThat(scales.codes()).containsExactly("XINI2302");

        final XiniLoadResult kinds = load("""
                #xini 1.1
                #scripts allow
                #include 'units.xini'

                [u]
                distance: probe.units::Length = 1m
                weight: probe.units::Mass = 1kg
                sum = ${ self.distance + self.weight }
                """);
        assertThat(kinds.codes()).containsExactly("XINI2302");
    }

    @Test
    @Timeout(60)
    @DisplayName("a number without a unit is no quantity")
    void numberWithoutUnitIsRefused() {
        final XiniLoadResult result = load("""
                #xini 1.1
                #include 'units.xini'

                [u]
                x: probe.units::Length = 5
                """);
        assertThat(result.codes()).containsExactly("XINI1102");
    }

    @Test
    @DisplayName("a module includes only the library, runs nothing at load and arrives with version 1.1")
    void textsFollowTheRules() {
        final List<LibraryPart> parts = written();
        final List<Declared> declared = LibraryDeclarations.read(parts);
        assertThat(declared).extracting(Declared::kind).contains(Kind.FUNCTION, Kind.QUANTITY, Kind.UNIT);
        for (final LibraryPart part : parts) {
            final Matcher request = REQUEST.matcher(part.text());
            while (request.find()) {
                assertThat(request.group(1)).as(part.resource().canonical()).matches("xini:[a-z][a-z0-9_]*");
            }
            final String code = part.text().lines().filter(line -> !line.strip().startsWith("//"))
                    .reduce("", (text, line) -> text + line + '\n');
            assertThat(LOAD_TIME_FORM.matcher(code).find()).as(part.resource().canonical()).isFalse();
            if (part.resource().canonical().endsWith("/module")) {
                assertThat(part.text()).as(part.resource().canonical()).contains("#![stable(version = \"1.1\")]");
            }
        }
        assertThat(declared).allSatisfy(each -> assertThat(each.minor()).as(each.id()).isZero());
    }

    @Test
    @DisplayName("no two units of the modules have the same name")
    void unitsHaveNoTies() {
        final Set<String> names = new HashSet<>();
        for (final Declared each : LibraryDeclarations.read(written())) {
            if (each.kind() == Kind.UNIT) {
                assertThat(names.add(each.id().substring(each.id().indexOf('.') + 1))).as(each.id()).isTrue();
            }
        }
        assertThat(names).hasSize(28);
    }

    /**
     * Reads the parts of the modules that are written in XINI.
     *
     * @return the parts, module by module
     */
    @NotNull
    private static List<LibraryPart> written() {
        final List<LibraryPart> parts = LibrarySources.read(Repository.current()).stream()
                .filter(part -> MODULES.contains(part.module())).toList();
        assertThat(parts).extracting(LibraryPart::module).containsAll(MODULES);
        return parts;
    }

    /**
     * Loads a file next to the stand-ins of the modules.
     *
     * @param text text of the file
     * @return the result of the load
     */
    @NotNull
    private static XiniLoadResult load(@NotNull final String text) {
        final Map<String, String> files = new HashMap<>();
        for (final String module : MODULES) {
            files.put(module + ".xini", standIn(module));
        }
        files.put("file.xini", text);
        return LOADER.tryLoad(XiniSource.memory(XiniMemoryFiles.of(files), "file.xini"));
    }

    /**
     * Writes the parts of a module as one ordinary file named {@code probe.<module>}.
     *
     * @param module id of the module
     * @return the text of the file
     */
    @NotNull
    private static String standIn(@NotNull final String module) {
        final List<String> lines = new ArrayList<>(List.of("#xini 1.1", "#module probe." + module, "#scripts allow"));
        for (final LibraryPart part : written()) {
            if (part.module().equals(module)) {
                part.text().lines().filter(line -> !HEADER.matcher(line).matches()).forEach(lines::add);
            }
        }
        return String.join("\n", lines) + '\n';
    }

    /**
     * Points the requests and the paths of an example at the stand-ins.
     *
     * @param example text of the example
     * @return the text with {@code 'xini:units'} as {@code 'units.xini'} and {@code xini.units::} as
     *         {@code probe.units::}
     */
    @NotNull
    private static String pointed(@NotNull final String example) {
        String result = example;
        for (final String module : MODULES) {
            result = result.replace("#include 'xini:" + module + "'", "#include '" + module + ".xini'")
                    .replace("xini." + module + "::", "probe." + module + "::");
        }
        return result;
    }
}

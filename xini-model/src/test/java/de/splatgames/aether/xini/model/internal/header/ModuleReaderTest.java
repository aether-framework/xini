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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.xini.model.header.ModuleName;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.directive.ModuleDirectiveView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies interpretation of the parser-counted first module directive.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleReaderTest {

    @Test
    @DisplayName("a module in an earlier conditional group consumes the naming position")
    void conditionalModuleStopsReading() {
        final Result result = read("""
                #xini 1
                #if defined(X)
                #module a.b
                #endif
                #module c-d
                """);
        assertAll(
                () -> assertThat(result.header().moduleName()).isNull(),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a first direct module wins before a conditional one")
    void directModuleWinsBeforeConditionalModule() {
        final Result result = read("""
                #xini 1
                #module c.d
                #if defined(X)
                #module a.b
                #endif
                """);
        assertAll(
                () -> assertThat(result.header().moduleName()).isEqualTo(ModuleName.of("c.d")),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("a conditional group without a module does not consume the naming position")
    void unrelatedConditionalGroupDoesNotStopReading() {
        final Result result = read("""
                #xini 1
                #if defined(X)
                #define Y 1
                #endif
                #module app
                """);
        assertThat(result.header().moduleName()).isEqualTo(ModuleName.of("app"));
    }

    @Test
    @DisplayName("the first direct module decides whether valid or invalid")
    void firstDirectModuleDecides() {
        final Result valid = read("#xini 1\n#module app.base\n#module other\n");
        final Result invalid = read("#xini 1\n#module app-base\n#module other\n");
        assertAll(
                () -> assertThat(valid.header().moduleName()).isEqualTo(ModuleName.of("app.base")),
                () -> assertThat(valid.diagnostics()).isEmpty(),
                () -> assertThat(invalid.header().moduleName()).isNull(),
                () -> assertThat(describe(invalid.diagnostics())).containsExactly("XINI1500@16..24"));
    }

    @Test
    @DisplayName("valid names retain exact LF and CRLF spans")
    void retainsExactNameSpan() {
        final Result lf = read("#xini 1\n#module app.base\n");
        final Result crlf = read("#xini 1\r\n#module app.base\r\n");
        assertAll(
                () -> assertThat(lf.header().moduleNameSpan().range().start()).isEqualTo(16),
                () -> assertThat(lf.header().moduleNameSpan().range().end()).isEqualTo(24),
                () -> assertThat(crlf.header().moduleNameSpan().range().start()).isEqualTo(17),
                () -> assertThat(crlf.header().moduleNameSpan().range().end()).isEqualTo(25));
    }

    @Test
    @DisplayName("body placement and malformed arguments remain unnamed without local reports")
    void ignoresBodyAndMalformedPlacement() {
        final Result body = read("#xini 1\nk=1\n#module a.b\n");
        final Result malformed = read("#xini 1\n#module a b\n");
        final Result comment = read("#xini 1\n#module = app\n");
        assertAll(
                () -> assertThat(body.header().moduleName()).isNull(),
                () -> assertThat(body.diagnostics()).isEmpty(),
                () -> assertThat(malformed.header().moduleName()).isNull(),
                () -> assertThat(malformed.diagnostics()).isEmpty(),
                () -> assertThat(comment.header().moduleName()).isNull(),
                () -> assertThat(comment.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("quoted names report their complete token with a dedicated reason")
    void rejectsQuotedNames() {
        final Result basic = read("#xini 1\n#module \"app.base\"\n");
        final Result raw = read("#xini 1\n#module 'app.base'\n");
        assertAll(
                () -> assertThat(describe(basic.diagnostics())).containsExactly("XINI1500@16..26"),
                () -> assertThat(describe(raw.diagnostics())).containsExactly("XINI1500@16..26"),
                () -> assertThat(basic.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("invalid module name `\"app.base\"`: the name is written without quotes"),
                () -> assertThat(raw.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("invalid module name `'app.base'`: the name is written without quotes"));
    }

    @Test
    @DisplayName("attached semicolon belongs to the name while separated text does not")
    void semicolonTokenBoundary() {
        final Result attached = read("#xini 1\n#module app.base;c\n");
        final Result separated = read("#xini 1\n#module app.base ; c\n");
        assertAll(
                () -> assertThat(describe(attached.diagnostics())).containsExactly("XINI1500@16..26"),
                () -> assertThat(separated.header().moduleName()).isEqualTo(ModuleName.of("app.base")),
                () -> assertThat(separated.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("reserved and Unicode names use separate local diagnostics")
    void invalidNameKinds() {
        final Result reserved = read("#xini 1\n#module Xini.core\n");
        final Result unicode = read("#xini 1\n#module Key\n");
        assertAll(
                () -> assertThat(describe(reserved.diagnostics())).containsExactly("XINI1501@16..25"),
                () -> assertThat(describe(unicode.diagnostics())).containsExactly("XINI1500@16..19"),
                () -> assertThat(reserved.header().moduleName()).isNull(),
                () -> assertThat(unicode.header().moduleName()).isNull());
    }

    @Test
    @DisplayName("an overlong module token is represented by 63 units in its diagnostic")
    void boundsLongInvalidNameInMessage() {
        final Result result = read("#xini 1\n#module " + "a-".repeat(500_000) + "\n");

        assertAll(
                () -> assertThat(result.header().moduleName()).isNull(),
                () -> assertThat(describe(result.diagnostics())).containsExactly("XINI1500@16..1000016"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString()).isEqualTo(
                        "invalid module name `a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-a-...`: "
                                + "it is longer than 255 characters"));
    }

    @Test
    @DisplayName("unsupported XINI and INI documents stay unnamed")
    void unsupportedAndIniStayUnnamed() {
        final XiniDocument unsupported = XiniDocument.parse("app.xini", "#xini 2\n#module app.base\n");
        final XiniDocument ini = XiniDocument.parse("app.ini", "#module app.base\n");
        final Diagnostics diagnostics = Diagnostics.create();
        assertAll(
                () -> assertThat(ModuleReader.read(unsupported, XiniHeader.xini(2, 0, true, false), diagnostics,
                        Cancellation.NONE).moduleName()).isNull(),
                () -> assertThat(ModuleReader.read(ini, XiniHeader.ini(), diagnostics,
                        Cancellation.NONE).moduleName()).isNull(),
                () -> assertThat(diagnostics.finish()).isEmpty());
    }

    @Test
    @DisplayName("argument validity mirrors direct module acceptance")
    void validatesDirectiveArguments() {
        assertAll(
                () -> assertThat(ModuleReader.isValidArguments(module("#module app.base\n"))).isTrue(),
                () -> assertThat(ModuleReader.isValidArguments(module("#module \"app.base\"\n"))).isFalse(),
                () -> assertThat(ModuleReader.isValidArguments(module("#module app other\n"))).isFalse(),
                () -> assertThat(ModuleReader.isValidArguments(module("#module xini.core\n"))).isFalse());
    }

    @Test
    @DisplayName("direct header traversal observes cancellation")
    void observesCancellation() {
        final String source = "#xini 1\n" + "#define A 1\n".repeat(2_000);
        final XiniDocument document = XiniDocument.parse("app.xini", source);
        final AtomicInteger polls = new AtomicInteger();
        assertThatThrownBy(() -> ModuleReader.read(document, XiniHeader.xini(1, 0, true, true),
                Diagnostics.create(), () -> polls.incrementAndGet() >= 2))
                .isInstanceOf(CancelledException.class);
        assertThat(polls.get()).isEqualTo(2);
    }

    /**
     * Parses and reads a supported XINI document.
     *
     * @param source complete source text
     * @return interpreted header and local diagnostics
     */
    @NotNull
    private static Result read(@NotNull final String source) {
        final XiniDocument document = XiniDocument.parse("app.xini", source);
        final Diagnostics diagnostics = Diagnostics.create();
        final XiniHeader header = ModuleReader.read(
                document, XiniHeader.xini(1, 0, true, true), diagnostics, Cancellation.NONE);
        return new Result(header, diagnostics.finish());
    }

    /**
     * Finds the sole module directive of a one-line marker-less header.
     *
     * @param source source containing the directive
     * @return typed directive view
     */
    @NotNull
    private static ModuleDirectiveView module(@NotNull final String source) {
        final XiniDocument document = XiniDocument.parse("app.xini", source);
        final HeaderView header = Objects.requireNonNull(
                Objects.requireNonNull(document.view(), "file").header(), "header");
        for (final SyntaxElement element : header.syntax().elements()) {
            if (element instanceof final SyntaxNode node && node.kind().equals(XiniKind.MODULE_DIRECTIVE.kind())) {
                return new ModuleDirectiveView(node);
            }
        }
        throw new AssertionError("module directive not parsed");
    }

    /**
     * Describes diagnostics with exact UTF-16 anchor ranges.
     *
     * @param diagnostics local diagnostics
     * @return stable descriptions
     */
    @NotNull
    private static List<String> describe(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.stream()
                .map(diagnostic -> diagnostic.code().id() + '@' + diagnostic.anchorSpan().start() + ".."
                        + diagnostic.anchorSpan().end())
                .toList();
    }

    /**
     * Carries one module-reader result.
     *
     * @param header interpreted header
     * @param diagnostics local diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Result(@NotNull XiniHeader header, @NotNull DiagnosticList diagnostics) {
    }
}

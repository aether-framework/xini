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

package de.splatgames.aether.xini.store.document;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies public document editing, placement, conflicts and lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniDocumentEditorTest {

    @Test
    @DisplayName("setValue preserves literal style and unchanged document identity")
    void preservesOldLiteralStyleAndIdentity() {
        final XiniDocument document = xini("p = 0x10\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> editor.setValue("p", 16));

        assertThat(result).isSameAs(document);
    }

    @Test
    @DisplayName("edits keep the documentation of the file and of the other keys")
    void keepsDocumentation() {
        final String text = "#xini 1.1\n//! The shop.\n/// The port.\nport = 1\n/// The host.\nhost = a\n[s]\n";
        final XiniDocument document = XiniDocument.parse("app.xini", text);
        assertThat(document.diagnostics()).isEmpty();

        assertAll(
                () -> assertThat(edited("#xini 1.1\n//! f\n[s]\nk = 1\n", editor -> editor.add("a", 1)))
                        .isEqualTo("#xini 1.1\n//! f\na = 1\n[s]\nk = 1\n"),
                () -> assertThat(edited(text, editor -> editor.remove("port", CommentPolicy.ATTACHED)))
                        .isEqualTo("#xini 1.1\n//! The shop.\n/// The host.\nhost = a\n[s]\n"),
                () -> assertThat(edited(text, editor -> editor.remove("port", CommentPolicy.SAME_LINE)))
                        .isEqualTo("#xini 1.1\n//! The shop.\n/// The host.\nhost = a\n[s]\n"),
                () -> assertThat(edited(text, editor -> editor.remove("host", CommentPolicy.NONE)))
                        .isEqualTo("#xini 1.1\n//! The shop.\n/// The port.\nport = 1\n[s]\n"),
                () -> assertThat(edited(text, editor -> editor.setComment("host", List.of("c"))))
                        .isEqualTo("#xini 1.1\n//! The shop.\n/// The port.\nport = 1\n; c\n"
                                + "/// The host.\nhost = a\n[s]\n"),
                () -> assertThat(edited(text, editor -> editor.setComment("host", List.of()))).isEqualTo(text));
    }

    @Test
    @DisplayName("a text that looks like a doc comment is written so that it reads back equal")
    void writesListTextsThatLookLikeDocumentation() {
        final XiniDocument document = XiniDocument.parse("app.xini",
                "#xini 1.1\nk = [\n  \"b\",\n]\nj = b\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.setValue("k", XiniValue.of(List.of(XiniValue.of("///a"), XiniValue.of("//!b"))));
            editor.setValue("j", "/// c");
        });

        assertThat(result.diagnostics()).isEmpty();
        assertThat(result.options().docComments()).isTrue();
        assertThat(result.text()).contains("\"///a\"", "\"//!b\"", "\nj = /// c\n");
    }

    @Test
    @DisplayName("value edits bypass read-only and preserve same-line comments")
    void replacesReadOnlyAndCommentedValues() {
        final XiniDocument document = xini("read-only port = 8080\nk = abc ; c\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.setValue("port", 9090);
            editor.setLiteral("k", "\"x y\"");
        });

        assertThat(result.text()).isEqualTo("#xini 1\nread-only port = 9090\nk = \"x y\" ; c\n");
    }

    @Test
    @DisplayName("XINI literal edits reject incomplete and injected source")
    void validatesCompleteXiniLiterals() {
        final XiniDocument document = xini("k = 1\n");

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.setLiteral("k", "1\n[s]")))
                        .withMessage("the literal for k is not one complete value")
                        .withMessageNotContaining("[s]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.setLiteral("k", "[1")))
                        .withMessage("the literal for k is not one complete value"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.setLiteral("k", "abc ; c")))
                        .withMessage("the literal for k is not one complete value"));
    }

    @Test
    @DisplayName("INI literal edits require an exact plain value")
    void validatesCompleteIniLiterals() {
        final XiniDocument document = ini("k=old\n");
        final XiniDocument changed = XiniDocumentEditor.edit(document,
                editor -> editor.setLiteral("k", "abc ; c"));

        assertAll(
                () -> assertThat(changed.text()).isEqualTo("k=abc ; c\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.setLiteral("k", " a")))
                        .withMessage("the literal for k is not one complete value"));
    }

    @Test
    @DisplayName("INI additions preserve terminators and logical end markers")
    void addsAtLogicalFileEnd() {
        final XiniDocument crlf = XiniDocumentEditor.edit(ini("a=1\r\nb=2\r\n"),
                editor -> editor.add("c", 3));
        final XiniDocument unterminated = XiniDocumentEditor.edit(ini("a=1"), editor -> editor.add("b", 2));
        final XiniDocument marker = XiniDocumentEditor.edit(ini("a=1\n\u001A"), editor -> editor.add("b", 2));

        assertAll(
                () -> assertThat(crlf.text()).isEqualTo("a=1\r\nb=2\r\nc=3\r\n"),
                () -> assertThat(unterminated.text()).isEqualTo("a=1\nb=2"),
                () -> assertThat(marker.text()).isEqualTo("a=1\nb=2\n\u001A"));
    }

    @Test
    @DisplayName("comment edits and removal preserve a standalone byte-order mark")
    void keepsStandaloneByteOrderMark() {
        final XiniDocument commented = XiniDocumentEditor.edit(ini("﻿k=1\n"),
                editor -> editor.setComment("k", List.of("c")));
        final XiniDocument removed = XiniDocumentEditor.edit(ini("﻿; c\nk=1\nj=2\n"),
                editor -> editor.remove("k", CommentPolicy.ATTACHED));

        assertAll(
                () -> assertThat(commented.text()).isEqualTo("﻿; c\nk=1\n"),
                () -> assertThat(removed.text()).isEqualTo("﻿j=2\n"));
    }

    @Test
    @DisplayName("a marker-less line-one shebang is an attached comment")
    void processesMarkerlessShebangAsAnAttachedComment() {
        final XiniDocument commentDocument = XiniDocument.parse("script.xini", "#!/bin/x\nk = 1\n");
        final XiniDocument removalDocument = XiniDocument.parse("script.xini", "#!/bin/x\nk = 1\nj = 2\n");
        final XiniDocument commented = XiniDocumentEditor.edit(commentDocument,
                editor -> editor.setComment("k", List.of("c")));
        final XiniDocument removed = XiniDocumentEditor.edit(removalDocument,
                editor -> editor.remove("k", CommentPolicy.ATTACHED));

        assertAll(
                () -> assertThat(commented.text()).isEqualTo("# c\nk = 1\n"),
                () -> assertThat(removed.text()).isEqualTo("j = 2\n"));
    }

    @Test
    @DisplayName("comment edits reject lexer errors at the call")
    void rejectsInvalidCommentCharactersAtTheCall() {
        final XiniDocument document = xini("k = 1\n");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setComment("k", List.of("a" + Character.toString(0x202e) + "b"))))
                        .withMessage("comment text at index 0 is not accepted by the XINI lexer"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setComment("k", List.of("a\u0000b"))))
                        .withMessage("comment text at index 0 is not accepted by the XINI lexer"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setComment("k", List.of("a\u001Ab"))))
                        .withMessage("comment text at index 0 is not accepted by the XINI lexer"));
    }

    @Test
    @DisplayName("new comments precede modifiers inserted at the same line start")
    void ordersCommentBeforeLeadingModifier() {
        final XiniDocument document = xini("k = 1\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.addModifier("k", XiniModifier.SECRET);
            editor.setComment("k", List.of("comment"));
        });

        assertThat(result.text()).isEqualTo("#xini 1\n; comment\nsecret k = 1\n");
    }

    @Test
    @DisplayName("new entries precede modifiers inserted at the same offset")
    void ordersWholeLineBeforeLeadingModifier() {
        final XiniDocument document = xini("[a]\nx = 1\n[b]\ny = 2\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.add("a.n", 1);
            editor.addSectionModifier("b", XiniModifier.SECRET);
        });

        assertThat(result.text()).isEqualTo("#xini 1\n[a]\nx = 1\nn = 1\nsecret [b]\ny = 2\n");
    }

    @Test
    @DisplayName("root additions follow an entry modified in the same batch")
    void addsAfterModifiedRootEntry() {
        final XiniDocument document = xini("port = 1\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.add("newkey", "v");
            editor.addModifier("port", XiniModifier.READ_ONLY);
        });

        assertThat(result.text()).isEqualTo("#xini 1\nread-only port = 1\nnewkey = \"v\"\n");
    }

    @Test
    @DisplayName("modifier edits preserve formatter order and argument extents")
    void editsModifiersInFormatterOrder() {
        final XiniDocument document = xini("secret token = \"x\"\n  open(app.x) k = 1\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.addModifier("token", XiniModifier.READ_ONLY);
            editor.addModifier("token", XiniModifier.OVERRIDE);
            editor.removeModifier("k", XiniModifier.OPEN);
        });

        assertThat(result.text()).isEqualTo(
                "#xini 1\noverride secret read-only token = \"x\"\n  k = 1\n");
    }

    @Test
    @DisplayName("conditional definitions require line selection and retain directives")
    void selectsConditionalDefinitionSites() {
        final String body = "[a]\nx = 0\n#if X\n  ; c\nk = 1\n#elif Y\n[b]\nk = 3\n#else\nk = 2\n#endif\nr = 2\n";
        final XiniDocument document = xini(body);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setLiteral("a.k", "9")))
                .withMessageContaining("lines 6, 11");

        final XiniDocument selected = XiniDocumentEditor.edit(document,
                editor -> editor.atLine(6).atLine(11).setLiteral("a.k", "9"));
        final XiniDocument removed = XiniDocumentEditor.edit(document,
                editor -> editor.remove("a.k", CommentPolicy.ATTACHED));

        assertAll(
                () -> assertThat(selected.text()).isEqualTo("#xini 1\n" + body.replace("k = 2", "k = 9")),
                () -> assertThat(removed.text()).isEqualTo("""
                        #xini 1
                        [a]
                        x = 0
                        #if X
                        #elif Y
                        [b]
                        k = 3
                        #else
                        #endif
                        r = 2
                        """),
                () -> assertThat(XiniDocumentEditor.edit(document,
                        editor -> editor.setValue("a.r", 4)).text()).endsWith("r = 4\n"));
    }

    @Test
    @DisplayName("INI replacement selects the last duplicate and removal selects all")
    void handlesIniDuplicates() {
        final XiniDocument document = ini("k=1\nk=2\n");
        final XiniDocument changed = XiniDocumentEditor.edit(document, editor -> editor.setLiteral("k", "3"));
        final XiniDocument removed = XiniDocumentEditor.edit(document,
                editor -> editor.remove("k", CommentPolicy.ATTACHED));

        assertAll(
                () -> assertThat(changed.text()).isEqualTo("k=1\nk=3\n"),
                () -> assertThat(removed.text()).isEmpty());
    }

    @Test
    @DisplayName("key and section modifier targets remain distinct")
    void distinguishesKeyAndSectionModifierTargets() {
        final XiniDocument document = xini("[a]\nb = 1\n[a.b]\nc = 2\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.addModifier("a.b", XiniModifier.SECRET);
            editor.addSectionModifier("a.b", XiniModifier.SECRET);
        });

        assertThat(result.text()).isEqualTo("#xini 1\n[a]\nsecret b = 1\nsecret [a.b]\nc = 2\n");
    }

    @Test
    @DisplayName("section modifier operations retain their last requested state")
    void combinesSectionModifierOperationsIntoFinalState() {
        final XiniDocument initiallySecret = xini("secret [s]\nk = 1\n");
        final XiniDocument initiallyPlain = xini("[s]\nk = 1\n");
        final XiniDocument restored = XiniDocumentEditor.edit(initiallySecret, editor -> {
            editor.removeSectionModifier("s", XiniModifier.SECRET);
            editor.addSectionModifier("s", XiniModifier.SECRET);
        });
        final XiniDocument removed = XiniDocumentEditor.edit(initiallyPlain, editor -> {
            editor.addSectionModifier("s", XiniModifier.SECRET);
            editor.removeSectionModifier("s", XiniModifier.SECRET);
        });

        assertAll(
                () -> assertThat(restored).isSameAs(initiallySecret),
                () -> assertThat(removed).isSameAs(initiallyPlain));
    }

    @Test
    @DisplayName("multi-segment INI sections require a configured separator")
    void spellsMultiSegmentIniSectionWithConfiguredSeparator() {
        final XiniDocument withoutSeparator = loadedIni("k=0\n",
                XiniLoadOptions.NO_INI_SECTION_SEPARATOR);
        final XiniDocument withSeparator = loadedIni("k=0\n", '.');

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(withoutSeparator,
                                editor -> editor.add("x.y.z", 1)))
                        .withMessage("x.y.z cannot be spelled at INI level"),
                () -> assertThat(XiniDocumentEditor.edit(withSeparator,
                        editor -> editor.add("x.y.z", 1)).text())
                        .isEqualTo("k=0\n\n[x.y]\nz=1\n"));
    }

    @Test
    @DisplayName("conditional-only sections do not receive unconditional additions")
    void doesNotInsertIntoConditionalOnlySection() {
        final XiniDocument document = xini("#if X\n[s]\na = 1\n#endif\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> editor.add("s.b", 2));

        assertThat(result.text()).isEqualTo("#xini 1\n#if X\n[s]\na = 1\n#endif\n\n[s]\nb = 2\n");
    }

    @Test
    @DisplayName("new-section additions share one header and preserve call order")
    void groupsNewSectionAdditions() {
        final XiniDocument document = xini("k = 0\n");
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.add("s.first", 1);
            editor.add("s.second", 2);
        });

        assertThat(result.text()).isEqualTo("#xini 1\nk = 0\n\n[s]\nfirst = 1\nsecond = 2\n");
    }

    @Test
    @DisplayName("the first root key follows the marker and deduplicates modifiers")
    void addsRootKeyAfterHeader() {
        final XiniDocument document = XiniDocument.parse("app.xini", "#xini 1\n");
        final XiniDocument result = XiniDocumentEditor.edit(document,
                editor -> editor.add("q", 1, XiniModifier.SECRET, XiniModifier.SECRET));

        assertAll(
                () -> assertThat(result.text()).isEqualTo("#xini 1\nsecret q = 1\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.add("q", 1, XiniModifier.DEPRECATED)))
                        .withMessage("deprecated cannot be added without its argument"));
    }

    @Test
    @DisplayName("the first root key precedes sections without a header")
    void addsRootKeyBeforeSectionsWithoutAHeader() {
        final XiniDocument ini = ini("[a]\nk=1\n");
        final XiniDocument bomIni = ini("﻿[a]\nk=1\n");
        final XiniDocument markerlessXini = XiniDocument.parse("app.xini", "[a]\nk = 1\n");

        assertAll(
                () -> assertThat(XiniDocumentEditor.edit(ini, editor -> editor.add("n", 1)).text())
                        .isEqualTo("n=1\n[a]\nk=1\n"),
                () -> assertThat(XiniDocumentEditor.edit(bomIni, editor -> editor.add("n", 1)).text())
                        .isEqualTo("﻿n=1\n[a]\nk=1\n"),
                () -> assertThat(XiniDocumentEditor.edit(markerlessXini, editor -> editor.add("n", 1)).text())
                        .isEqualTo("n = 1\n[a]\nk = 1\n"));
    }

    @Test
    @DisplayName("a quantity replaces a value whose line is annotated with the name of its type")
    void replacesAnnotatedQuantity() {
        final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
        final XiniQuantity quantity = XiniQuantity.of(ticks, 80);

        assertAll(
                () -> assertThat(XiniDocumentEditor.edit(xini("k: Ticks = 60t ; c\n"),
                        editor -> editor.setValue("k", quantity)).text()).isEqualTo("#xini 1\nk: Ticks = 80t ; c\n"),
                () -> assertThat(XiniDocumentEditor.edit(xini("k: app.game::Ticks? = 1sec\n"),
                        editor -> editor.setValue("k", quantity)).text())
                        .isEqualTo("#xini 1\nk: app.game::Ticks? = 4sec\n"));
        for (final String line : List.of("k = 60t\n", "k: Hits = 60t\n", "k: List<Ticks> = [60t]\n")) {
            final XiniDocument document = xini(line);
            assertThatIllegalArgumentException().as(line)
                    .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> editor.setValue("k", quantity)));
        }
    }

    @Test
    @DisplayName("unsupported carriers and bare quantities are rejected safely")
    void rejectsUnsupportedAddedValues() {
        final XiniDocument document = xini("k = 1\n");
        final XiniType quantityType = XiniType.quantity("Measure", XiniType.LONG,
                List.of(XiniUnit.of("ms", 1)));
        final XiniQuantity quantity = XiniQuantity.of(quantityType, 1);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.setValue("k", List.of(1))))
                        .withMessageContaining("java.util.ImmutableCollections")
                        .withMessageNotContaining("[1]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.add("q", quantity)))
                        .withMessage("a quantity value cannot be added as a bare literal"));
    }

    @Test
    @DisplayName("remove and value intents conflict in either order")
    void rejectsRemovalConflictsAtTheCall() {
        final XiniDocument document = xini("k = 1\n");

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> {
                    editor.remove("k", CommentPolicy.ATTACHED);
                    editor.setLiteral("k", "2");
                })),
                () -> assertThatIllegalStateException().isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> {
                    editor.setLiteral("k", "2");
                    editor.remove("k", CommentPolicy.ATTACHED);
                })));
    }

    @Test
    @DisplayName("line-selected, duplicate, and existing-path additions are rejected")
    void rejectsConflictingAdditions() {
        final XiniDocument document = xini("k = 1\n");

        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.atLine(2).add("q", 2)))
                        .withMessage("add places keys by section and takes no line"),
                () -> assertThatIllegalStateException().isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> {
                    editor.add("q", 2);
                    editor.add("q", 3);
                })),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> editor.add("k", 2)))
                        .withMessage("k is already defined at line 2; use setValue"));
    }

    @Test
    @DisplayName("a required declaration without equals cannot take a value at the call")
    void refusesRequiredEntryValueAtTheCall() {
        final XiniDocument document = xini("required port: int\n");

        final XiniDocument unused = XiniDocumentEditor.edit(document, editor -> assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> editor.setLiteral("port", "8080"))
                        .withMessage("the definition of port at line 2 cannot take a value: it has no '='"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> editor.setValue("port", 8080))
                        .withMessage("the definition of port at line 2 cannot take a value: it has no '='")));
        assertThat(unused).isSameAs(document);
    }

    @Test
    @DisplayName("an optional declaration without equals takes a value behind its type")
    void givesOptionalDeclarationAValue() {
        final XiniDocument document = xini("port: int? ; c\n");

        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> editor.setValue("port", 8080));

        assertThat(result.text()).isEqualTo("#xini 1\nport: int? = 8080 ; c\n");
    }

    @Test
    @DisplayName("new-section additions infer the fallback style once per edit")
    void cachesFallbackStyleForNewSectionAdditions() {
        final StringBuilder text = new StringBuilder("#xini 1\n");
        for (int index = 0; index < 2_048; index++) {
            text.append("[existing").append(index).append("]\nk = 0\n");
        }
        final XiniDocument document = XiniDocument.parse("app.xini", text.toString());
        final AtomicInteger one = new AtomicInteger();
        final AtomicInteger many = new AtomicInteger();

        addSections(document, 1, one);
        final XiniDocument result = addSections(document, 64, many);

        // an addition asks about 33 times, and about 45 times when it looks for the style of the file again
        assertAll(
                () -> assertThat(result.text()).endsWith("[added63]\nk = 63\n"),
                () -> assertThat(many.get() - one.get()).isLessThan(63 * 40));
    }

    /**
     * Adds sections with one key each in a single edit.
     *
     * @param document document to edit
     * @param count number of sections
     * @param checks receives how often the edit asked whether it is cancelled
     * @return the edited document
     */
    @NotNull
    private static XiniDocument addSections(@NotNull final XiniDocument document, final int count,
                                            @NotNull final AtomicInteger checks) {
        return XiniDocumentEditor.edit(document, editor -> {
            for (int index = 0; index < count; index++) {
                editor.add("added" + index + ".k", index);
            }
        }, () -> {
            checks.incrementAndGet();
            return false;
        });
    }

    @Test
    @DisplayName("modifier operations preserve a multi-line entry value")
    void preservesMultiLineValueDuringModifierEdits() {
        final XiniDocument document = xini("secret k = [\n  1\n]\n");
        final XiniDocument added = XiniDocumentEditor.edit(document,
                editor -> editor.addModifier("k", XiniModifier.READ_ONLY));
        final XiniDocument removed = XiniDocumentEditor.edit(document,
                editor -> editor.removeModifier("k", XiniModifier.SECRET));

        assertAll(
                () -> assertThat(added.text()).isEqualTo("#xini 1\nsecret read-only k = [\n  1\n]\n"),
                () -> assertThat(removed.text()).isEqualTo("#xini 1\nk = [\n  1\n]\n"));
    }

    @Test
    @DisplayName("INI declarations without a delimiter receive standard value spacing")
    void addsValueToBareIniEntry() {
        final XiniDocument document = ini("flag\n");
        final XiniDocument result = XiniDocumentEditor.edit(document,
                editor -> editor.setLiteral("flag", "yes"));

        assertThat(result.text()).isEqualTo("flag = yes\n");
    }

    @Test
    @DisplayName("removing an absent path is an identity-preserving no-op")
    void ignoresAbsentRemoval() {
        final XiniDocument document = ini("k=1\n");
        final XiniDocument result = XiniDocumentEditor.edit(document,
                editor -> editor.remove("missing", CommentPolicy.NONE));

        assertThat(result).isSameAs(document);
    }

    @Test
    @DisplayName("an addition creates the first section in empty text")
    void addsToEmptyText() {
        final XiniDocument result = XiniDocumentEditor.edit(ini(""), editor -> editor.add("a.k", 1));

        assertThat(result.text()).isEqualTo("[a]\nk = 1\n");
    }

    @Test
    @DisplayName("malformed path failures bound caller-controlled text")
    void boundsPathFailures() {
        final String path = "a".repeat(100_000) + "..";
        final XiniDocument document = ini("k=1\n");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> editor.setValue(path, 1)))
                .satisfies(failure -> assertThat(failure.getMessage()).hasSizeLessThanOrEqualTo(116));
    }

    @Test
    @DisplayName("frontend-limited documents are rejected before callbacks")
    void rejectsIncompleteDocumentBeforeCallback() {
        final SourceText source = SourceText.of("limited.ini", "a=1\nb=2\n");
        final XiniFileImage image = XiniFileImage.ofText(ResourceId.parse("mem:/limited.ini"), OriginKind.HOST,
                new LoadResult.Loaded(source, StandardCharsets.UTF_8, false));
        final XiniLoadOptions options = XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()))
                .withSyntaxLimits(SyntaxLimits.defaults().withMaxTokens(1));
        final XiniDocument document = XiniDocument.parse(image, SourceUnit.standalone(source), options,
                Cancellation.NONE);
        final AtomicReference<Boolean> called = new AtomicReference<>(false);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> called.set(true)))
                .withMessage("the document was cut by a parser limit and cannot be edited");
        assertThat(called.get()).isFalse();
    }

    @Test
    @DisplayName("editor views are thread-confined and callback-confined")
    void confinesEditorToCallbackThreadAndLifetime() throws InterruptedException {
        final XiniDocument document = xini("k = 1\n");
        final AtomicReference<XiniDocumentEditor> leaked = new AtomicReference<>();
        final AtomicReference<Throwable> crossThread = new AtomicReference<>();
        final XiniDocument unchanged = XiniDocumentEditor.edit(document, editor -> {
            leaked.set(editor.atLine(2));
            final Thread worker = Thread.ofPlatform().start(() -> {
                try {
                    editor.setLiteral("k", "2");
                } catch (final Throwable failure) {
                    crossThread.set(failure);
                }
            });
            try {
                worker.join(60_000);
            } catch (final InterruptedException failure) {
                Thread.currentThread().interrupt();
                throw new AssertionError("test interrupted", failure);
            }
            assertThat(worker.isAlive()).as("worker completed before the bounded join").isFalse();
        });

        assertAll(
                () -> assertThat(unchanged).isSameAs(document),
                () -> assertThat(crossThread.get()).isInstanceOf(IllegalStateException.class)
                        .hasMessage("the document editor is used outside its callback"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> Objects.requireNonNull(leaked.get(), "leaked").setLiteral("k", "2"))
                        .withMessage("the document editor is used outside its callback"));
    }

    @Test
    @DisplayName("callback failures and cancellation propagate unchanged")
    void propagatesCallbackFailureAndCancellation() {
        final XiniDocument document = xini("k = 1\n");
        final RuntimeException sentinel = new RuntimeException("sentinel");
        final CancellationSource source = CancellationSource.create();
        final AtomicReference<XiniDocumentEditor> leaked = new AtomicReference<>();

        assertThatThrownBy(() -> XiniDocumentEditor.edit(document, editor -> {
            leaked.set(editor);
            throw sentinel;
        })).isSameAs(sentinel);
        assertThatIllegalStateException()
                .isThrownBy(() -> Objects.requireNonNull(leaked.get(), "leaked").setLiteral("k", "2"))
                .withMessage("the document editor is used outside its callback");
        assertThatThrownBy(() -> XiniDocumentEditor.edit(document, editor -> {
            source.cancel();
            editor.setLiteral("k", "2");
        }, source.token())).isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
    }

    @Test
    @DisplayName("accepted calls consume the bounded operation budget")
    void enforcesOperationLimit() {
        final DocumentEditSession session = new DocumentEditSession(xini("k = 1\n"), Cancellation.NONE, 3);
        session.setLiteral("k", "2");
        session.setLiteral("k", "3");
        session.setLiteral("k", "4");

        assertThatIllegalStateException()
                .isThrownBy(() -> session.setLiteral("k", "5"))
                .withMessage("the document edit exceeds 3 operations");
    }

    @Test
    @DisplayName("public editor methods identify null arguments")
    void rejectsNullArguments() {
        final XiniDocument document = xini("k = 1\n[s]\na = 2\n");
        final List<String> comments = new ArrayList<>();
        comments.add("ok");
        comments.add(null);

        assertAll(
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(null, editor -> {
                })).isInstanceOf(NullPointerException.class).hasMessage("document"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("edits"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document, editor -> {
                }, null)).isInstanceOf(NullPointerException.class).hasMessage("cancellation"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setLiteral(null, "1")))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setLiteral("k", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("literal"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setValue(null, 1)))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setValue("k", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.add(null, 1)))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.add("q", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("value"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.add("q", 1, (XiniModifier[]) null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("modifiers"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.add("q", 1, XiniModifier.SECRET, null)))
                        .isInstanceOf(NullPointerException.class).hasMessageContaining("index 1"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.remove(null, CommentPolicy.ATTACHED)))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.remove("k", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("comments"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setComment(null, List.of())))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setComment("k", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("lines"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.setComment("k", comments)))
                        .isInstanceOf(NullPointerException.class).hasMessageContaining("index 1"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.addModifier(null, XiniModifier.SECRET)))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.addModifier("k", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("modifier"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.removeModifier(null, XiniModifier.SECRET)))
                        .isInstanceOf(NullPointerException.class).hasMessage("path"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.removeModifier("k", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("modifier"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.addSectionModifier(null, XiniModifier.SECRET)))
                        .isInstanceOf(NullPointerException.class).hasMessage("section"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.addSectionModifier("s", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("modifier"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.removeSectionModifier(null, XiniModifier.SECRET)))
                        .isInstanceOf(NullPointerException.class).hasMessage("section"),
                () -> assertThatThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.removeSectionModifier("s", null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("modifier"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> XiniDocumentEditor.edit(document,
                        editor -> editor.atLine(0))).withMessage("line must be positive: 0"));
    }

    @Test
    @DisplayName("windows edits find every spelling of a name and change the definition that counts")
    void findsWindowsSpellings() {
        final XiniDocument document = profileIni("[Net]\nPort=1\nPORT=2\n", XiniProfile.WINDOWS);

        assertAll(
                () -> assertThat(XiniDocumentEditor.edit(document, editor -> editor.setValue("NET.port", 9)).text())
                        .isEqualTo("[Net]\nPort=9\nPORT=2\n"),
                () -> assertThat(XiniDocumentEditor.edit(document,
                        editor -> editor.atLine(3).setValue("net.port", 9)).text())
                        .isEqualTo("[Net]\nPort=1\nPORT=9\n"),
                () -> assertThat(XiniDocumentEditor.edit(document,
                        editor -> editor.remove("net.PORT", CommentPolicy.ATTACHED)).text())
                        .isEqualTo("[Net]\n"));
    }

    @Test
    @DisplayName("configparser edits find a lower-case key and keep its spelling in the file")
    void findsConfigparserKeys() {
        final XiniDocument document = profileIni("[Net]\nPORT=1\n", XiniProfile.CONFIGPARSER);

        assertAll(
                () -> assertThat(XiniDocumentEditor.edit(document, editor -> editor.setValue("Net.port", 9)).text())
                        .isEqualTo("[Net]\nPORT=9\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> editor.setValue("net.port", 9)))
                        .withMessage("no key net.port"));
    }

    @Test
    @DisplayName("additions never append a second spelling and refuse a key that reads differently")
    void refusesSecondSpellings() {
        final XiniDocument windows = profileIni("[Net]\nPort=1\n", XiniProfile.WINDOWS);
        final XiniDocument configparser = profileIni("[Net]\nPORT=1\n", XiniProfile.CONFIGPARSER);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(windows, editor -> editor.add("net.PORT", 2)))
                        .withMessage("Net.Port is already defined at line 2; use setValue"),
                () -> assertThat(XiniDocumentEditor.edit(windows, editor -> editor.add("net.Host", "h")).text())
                        .isEqualTo("[Net]\nPort=1\nHost=h\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(configparser, editor -> editor.add("Net.HOST", 2)))
                        .withMessage("Net.HOST cannot be spelled at INI level"));
    }

    @Test
    @DisplayName("a key the profile does not accept at its place is refused before the text changes")
    void refusesUnacceptedPlaces() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(profileIni("[s]\na=1\n", XiniProfile.CONFIGPARSER),
                                editor -> editor.add("k", 2)))
                        .withMessage("k cannot be spelled at INI level"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(profileIni("[s]\n    x", XiniProfile.CONFIGPARSER),
                                editor -> editor.add("s.k", 2)))
                        .withMessage("s.k cannot be spelled at INI level"));
    }

    @ParameterizedTest
    @EnumSource(XiniProfile.class)
    @DisplayName("a single line without a line ending can be edited under every profile")
    void editsLoneLines(@NotNull final XiniProfile profile) {
        final String added = XiniDocumentEditor.edit(profileIni("[s]", profile), editor -> editor.add("s.k", 2)).text();

        assertThat(added).startsWith("[s]\nk").endsWith("2").containsOnlyOnce("[");
        if (profile == XiniProfile.INI_1) {
            final XiniDocument entry = profileIni("k=1", profile);
            assertThat(XiniDocumentEditor.edit(entry, editor -> editor.setValue("k", 2)).text()).isEqualTo("k=2");
            assertThat(XiniDocumentEditor.edit(entry, editor -> editor.remove("k", CommentPolicy.ATTACHED)).text())
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("windows edits never reach an entry the profile ignores")
    void leavesWindowsIgnoredEntries() {
        final String text = "lead=0\n[S]\na=1\n[T]\nt=1\n[s]\na=2\nb=3\n";
        final XiniDocument document = profileIni(text, XiniProfile.WINDOWS);

        assertAll(
                () -> assertThat(XiniDocumentEditor.edit(document, editor -> editor.setValue("s.a", 9)).text())
                        .isEqualTo("lead=0\n[S]\na=9\n[T]\nt=1\n[s]\na=2\nb=3\n"),
                () -> assertThat(XiniDocumentEditor.edit(document, editor -> editor.add("s.b", 9)).text())
                        .isEqualTo("lead=0\n[S]\na=1\nb=9\n[T]\nt=1\n[s]\na=2\nb=3\n"),
                () -> assertThat(XiniDocumentEditor.edit(document,
                        editor -> editor.remove("S.a", CommentPolicy.ATTACHED)).text())
                        .isEqualTo("lead=0\n[S]\n[T]\nt=1\n[s]\na=2\nb=3\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> editor.setValue("s.b", 9)))
                        .withMessage("no key S.b"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> editor.setValue("lead", 9)))
                        .withMessage("no key lead"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document,
                                editor -> editor.atLine(7).setValue("s.a", 9)))
                        .withMessage("no key S.a at line 7"));
    }

    @Test
    @DisplayName("windows edits change the first definition that has a value")
    void changesWindowsFirstValue() {
        final XiniDocument document = profileIni("[s]\nflag\nflag=1\nflag=2\n", XiniProfile.WINDOWS);
        final XiniDocument lone = profileIni("[s]\nflag\n", XiniProfile.WINDOWS);

        assertAll(
                () -> assertThat(XiniDocumentEditor.edit(document, editor -> editor.setValue("s.flag", 9)).text())
                        .isEqualTo("[s]\nflag\nflag=9\nflag=2\n"),
                () -> assertThat(XiniDocumentEditor.edit(lone, editor -> editor.setValue("s.flag", 9)).text())
                        .isEqualTo("[s]\nflag = 9\n"));
    }

    @Test
    @DisplayName("windows places a new root key below the first header without a name or refuses it")
    void placesWindowsRootKeys() {
        final XiniDocument document = profileIni("a=0\n[s]\nx=1\n[]\na=1\n[t]\n[ ]\nc=1\n", XiniProfile.WINDOWS);
        final XiniDocument empty = profileIni("[]", XiniProfile.WINDOWS);

        assertAll(
                () -> assertThat(XiniDocumentEditor.edit(document, editor -> editor.add("c", 2)).text())
                        .isEqualTo("a=0\n[s]\nx=1\n[]\na=1\nc=2\n[t]\n[ ]\nc=1\n"),
                () -> assertThat(XiniDocumentEditor.edit(document, editor -> editor.setValue("a", 2)).text())
                        .isEqualTo("a=0\n[s]\nx=1\n[]\na=2\n[t]\n[ ]\nc=1\n"),
                () -> assertThat(XiniDocumentEditor.edit(empty, editor -> editor.add("k", 2)).text())
                        .startsWith("[]\nk").endsWith("2"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(profileIni("a=0\n[s]\n", XiniProfile.WINDOWS),
                                editor -> editor.add("k", 2)))
                        .withMessage("k cannot be spelled at INI level"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(profileIni("", XiniProfile.WINDOWS),
                                editor -> editor.add("k", 2)))
                        .withMessage("k cannot be spelled at INI level"));
    }

    @Test
    @DisplayName("windows refuses two new spellings of one key or section in one edit")
    void refusesTwoNewSpellings() {
        final XiniDocument document = profileIni("[Net]\nPort=1\n", XiniProfile.WINDOWS);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> {
                            editor.add("Net.Host", "a");
                            editor.add("Net.HOST", "b");
                        }))
                        .withMessage("Net.HOST cannot be spelled at INI level"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> XiniDocumentEditor.edit(document, editor -> {
                            editor.add("Db.user", "a");
                            editor.add("DB.name", "b");
                        }))
                        .withMessage("DB.name cannot be spelled at INI level"));
    }

    /**
     * Parses a marker-bearing XINI document from body text.
     *
     * @param body text following the marker
     * @return parsed document
     */
    @NotNull
    private static XiniDocument xini(@NotNull final String body) {
        return XiniDocument.parse("app.xini", "#xini 1\n" + body);
    }

    /**
     * Creates a loaded INI document retaining one section-separator choice.
     *
     * @param text complete source text
     * @param separator configured separator or disabled sentinel
     * @return loaded document
     */
    @NotNull
    private static XiniDocument loadedIni(@NotNull final String text, final int separator) {
        final SourceText source = SourceText.of("app.ini", text);
        final XiniFileImage image = XiniFileImage.ofText(ResourceId.parse("mem:/app.ini"), OriginKind.HOST,
                new LoadResult.Loaded(source, StandardCharsets.UTF_8, false));
        final XiniLoadOptions defaults = XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()));
        final XiniLoadOptions options = separator == XiniLoadOptions.NO_INI_SECTION_SEPARATOR
                ? defaults : defaults.withIniSectionSeparator(separator);
        return XiniDocument.parse(image, SourceUnit.standalone(source), options, Cancellation.NONE);
    }

    /**
     * Parses a marker-less INI document.
     *
     * @param text complete source text
     * @return parsed document
     */
    @NotNull
    private static XiniDocument ini(@NotNull final String text) {
        return XiniDocument.parse("app.ini", text);
    }

    /**
     * Creates a loaded INI document under one profile.
     *
     * @param text complete source text
     * @param profile INI profile
     * @return loaded document
     */
    @NotNull
    private static XiniDocument profileIni(@NotNull final String text, @NotNull final XiniProfile profile) {
        final SourceText source = SourceText.of("app.ini", text);
        final XiniFileImage image = XiniFileImage.ofText(ResourceId.parse("mem:/app.ini"), OriginKind.HOST,
                new LoadResult.Loaded(source, StandardCharsets.UTF_8, false));
        final XiniLoadOptions options = XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()))
                .withProfile(profile);
        return XiniDocument.parse(image, SourceUnit.standalone(source), options, Cancellation.NONE);
    }

    /**
     * Edits one file and returns its text.
     *
     * @param text complete source text
     * @param edit edit to apply
     * @return text of the edited document, which has no diagnostics
     */
    @NotNull
    private static String edited(@NotNull final String text, @NotNull final Consumer<XiniDocumentEditor> edit) {
        final XiniDocument result = XiniDocumentEditor.edit(XiniDocument.parse("app.xini", text), edit);
        assertThat(result.diagnostics()).isEmpty();
        return result.text();
    }
}

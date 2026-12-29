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
package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies standalone parsed model documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniDocumentTest {
    @Test
    @DisplayName("standalone parsing is lossless and detects language level")
    void parsesLosslessly() {
        final String text = "[s]\r\na = 1\r\n";
        final XiniDocument document = XiniDocument.parse("app.xini", text);
        assertAll(
                () -> assertThat(document.text()).isEqualTo(text),
                () -> assertThat(document.syntax().text()).isEqualTo(text),
                () -> assertThat(document.level()).isEqualTo(XiniLevel.XINI),
                () -> assertThat(document.options().profile().id()).isEqualTo("ini-1"),
                () -> assertThat(document.view()).isNotNull(),
                () -> assertThat(document.diagnostics()).isSameAs(document.diagnostics()));
    }

    @Test
    @DisplayName("an edit without a token gives the text and the findings of an edit with a never-cancelled token")
    void editsWithoutToken() {
        final XiniDocument original = XiniDocument.parse("plain.ini", "[a]\nk = 1\n");
        final XiniDocument edited = original.withText("[a]\nk = 2\n[\n");
        final XiniDocument withToken = original.withText("[a]\nk = 2\n[\n", Cancellation.NONE);

        assertAll(
                () -> assertThat(edited.unit().text().asString()).isEqualTo("[a]\nk = 2\n[\n"),
                () -> assertThat(edited.diagnostics()).isNotEmpty(),
                () -> assertThat(edited.diagnostics()).hasSameSizeAs(withToken.diagnostics()),
                () -> assertThat(original.unit().text().asString()).isEqualTo("[a]\nk = 1\n"));
    }

    @Test
    @DisplayName("marker-less xini input reports XINI0005 at 1:1")
    void reportsMissingXiniMarker() {
        final XiniDocument standalone = XiniDocument.parse("markerless.xini", "k = 1\n");
        final SourceText text = SourceText.of("loaded.xini", "#xini 1\nk = 1\n");
        final XiniFileImage image = XiniFileImage.ofText(ResourceId.parse("mem:/loaded.xini"), OriginKind.HOST,
                new LoadResult.Loaded(text, StandardCharsets.UTF_8, false));
        final XiniLoadOptions options = XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()));
        final XiniDocument loaded = XiniDocument.parse(image, SourceUnit.standalone(text), options,
                Cancellation.NONE);
        final XiniDocument edited = loaded.withText("k = 1\n", Cancellation.NONE);

        assertAll(
                () -> assertThat(standalone.diagnostics())
                        .filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0005"))
                        .singleElement()
                        .satisfies(diagnostic -> assertThat(diagnostic.anchorSpan().range().start()).isZero()),
                () -> assertThat(edited.diagnostics())
                        .filteredOn(diagnostic -> diagnostic.code().id().equals("XINI0005"))
                        .singleElement()
                        .satisfies(diagnostic -> assertThat(diagnostic.anchorSpan().range().start()).isZero()));
    }

    @Test
    @DisplayName("edited marker diagnostics retain forced-level and marker-required choices")
    void retainsMarkerDiagnosticChoices() {
        final SourceText forcedText = SourceText.of("forced.xini", "k = 1\n");
        final XiniFileImage forcedImage = XiniFileImage.ofText(ResourceId.parse("mem:/forced.xini"), OriginKind.HOST,
                new LoadResult.Loaded(forcedText, StandardCharsets.UTF_8, false));
        final XiniLoadOptions defaults = XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()));
        final XiniDocument forced = XiniDocument.parse(forcedImage, SourceUnit.standalone(forcedText),
                defaults.withForcedLevel(XiniLevel.XINI), Cancellation.NONE).withText("k = 2\n", Cancellation.NONE);
        final SourceText requiredText = SourceText.of("required.xini", "k = 1\n");
        final XiniFileImage requiredImage = XiniFileImage.ofText(ResourceId.parse("mem:/required.xini"),
                OriginKind.HOST, new LoadResult.Loaded(requiredText, StandardCharsets.UTF_8, false));
        final XiniDocument required = XiniDocument.parse(requiredImage, SourceUnit.standalone(requiredText),
                defaults.withMarkerRequired(true), Cancellation.NONE).withText("k = 2\n", Cancellation.NONE);

        assertAll(
                () -> assertThat(forced.diagnostics().codeIds()).doesNotContain("XINI0005", "XINI0006"),
                () -> assertThat(required.diagnostics().codeIds()).containsExactly("XINI0006"));
    }

    @Test
    @DisplayName("standalone parsing selects the grammar of the detected level")
    void selectsGrammarByLevel() {
        final XiniDocument xini = XiniDocument.parse("app.xini", "[a.\"b\"]\nk = 1\n");
        final XiniDocument ini = XiniDocument.parse("app.ini", "[a.\"b\"]\nk = 1\n");

        assertAll(
                () -> assertThat(xini.view().sections().getFirst().path()).isNotNull(),
                () -> assertThat(xini.view().sections().getFirst().nameToken()).isNull(),
                () -> assertThat(ini.view().sections().getFirst().path()).isNull(),
                () -> assertThat(ini.view().sections().getFirst().name()).isEqualTo("a.\"b\""));
    }

    @Test
    @DisplayName("edited copies re-detect automatic levels and retain parse choices")
    void reparsesEditedText() {
        final XiniDocument original = XiniDocument.parse("app.ini", "k=1\n");
        final XiniDocument edited = original.withText("#xini 1\nk = 2\n", Cancellation.NONE);

        assertAll(
                () -> assertThat(edited.text()).isEqualTo("#xini 1\nk = 2\n"),
                () -> assertThat(edited.level()).isEqualTo(XiniLevel.XINI),
                () -> assertThat(edited.options().limits()).isSameAs(original.options().limits()),
                () -> assertThat(edited.iniSectionSeparator())
                        .isEqualTo(XiniLoadOptions.NO_INI_SECTION_SEPARATOR),
                () -> assertThat(edited.image()).isNull());
    }

    @Test
    @DisplayName("an edited version decides anew about documentation comments")
    void editedVersionDecidesAboutDocumentation() {
        final XiniDocument old = XiniDocument.parse("app.xini", "#xini 1.0\n/// d\nk = 1\n");
        final XiniDocument raised = old.withText("#xini 1.1\n/// d\nk = 1\n", Cancellation.NONE);
        final XiniDocument lowered = raised.withText(old.text(), Cancellation.NONE);
        final XiniDocument plain = raised.withText("/// d\nk = 1\n", Cancellation.NONE);

        assertAll(
                () -> assertThat(old.diagnostics().codeIds()).contains("XINI0029"),
                () -> assertThat(old.options().docComments()).isFalse(),
                () -> assertThat(raised.diagnostics()).isEmpty(),
                () -> assertThat(raised.options().docComments()).isTrue(),
                () -> assertThat(lowered.diagnostics().codeIds()).contains("XINI0029"),
                () -> assertThat(lowered.options()).isEqualTo(old.options()),
                () -> assertThat(plain.diagnostics().codeIds()).contains("XINI0029"));
    }

    @Test
    @DisplayName("edited loaded copies retain source and language choices")
    void retainsLoadedParseChoices() {
        final SourceText text = SourceText.of("app.ini", "[a.b]\r\nk=1\r\n", 3);
        final XiniFileImage image = XiniFileImage.ofText(ResourceId.parse("mem:/app.ini"), OriginKind.HOST,
                new LoadResult.Loaded(text, StandardCharsets.UTF_8, false));
        final XiniLoadOptions options = XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()))
                .withForcedLevel(XiniLevel.INI)
                .withProfile(XiniProfile.WINDOWS)
                .withIniSectionSeparator('.');
        final XiniDocument original = XiniDocument.parse(image, SourceUnit.standalone(text), options,
                Cancellation.NONE);
        final XiniDocument edited = original.withText("#xini 1\r\n[a.b]\r\nk=2\r\n", Cancellation.NONE);
        final XiniDocument sameText = original.withText(original.text(), Cancellation.NONE);

        assertAll(
                () -> assertThat(edited.image()).isSameAs(image),
                () -> assertThat(edited.unit().text().bomLength()).isEqualTo(3),
                () -> assertThat(edited.level()).isEqualTo(XiniLevel.INI),
                () -> assertThat(edited.options().profile()).isEqualTo(XiniProfile.WINDOWS),
                () -> assertThat(edited.options().limits()).isSameAs(original.options().limits()),
                () -> assertThat(edited.iniSectionSeparator()).isEqualTo('.'),
                () -> assertThat(edited.text()).isEqualTo("#xini 1\r\n[a.b]\r\nk=2\r\n"),
                () -> assertThat(sameText).isEqualTo(original),
                () -> assertThat(sameText.hashCode()).isEqualTo(original.hashCode()));
    }

    @Test
    @DisplayName("edited copies retain the loader profile across repeated level changes")
    void retainsProfileAcrossLevelChanges() {
        final SourceText text = SourceText.of("app.ini", "#xini 1\n#name=value\n");
        final XiniFileImage image = XiniFileImage.ofText(ResourceId.parse("mem:/app.ini"), OriginKind.HOST,
                new LoadResult.Loaded(text, StandardCharsets.UTF_8, false));
        final XiniLoadOptions options = XiniLoadOptions.of(XiniResolvers.snapshot(ResourceResolvers.denyAll()))
                .withProfile(XiniProfile.WINDOWS);
        final XiniDocument original = XiniDocument.parse(image, SourceUnit.standalone(text), options,
                Cancellation.NONE);
        final XiniDocument firstIni = original.withText("#name=value\n", Cancellation.NONE);
        final XiniDocument secondXini = firstIni.withText("#xini 1\n#name=value\n", Cancellation.NONE);
        final XiniDocument secondIni = secondXini.withText("#name=value\n", Cancellation.NONE);

        assertAll(
                () -> assertThat(original.options().profile()).isEqualTo(XiniProfile.INI_1),
                () -> assertThat(firstIni.options().profile()).isEqualTo(XiniProfile.WINDOWS),
                () -> assertThat(secondXini.options().profile()).isEqualTo(XiniProfile.INI_1),
                () -> assertThat(secondIni.options().profile()).isEqualTo(XiniProfile.WINDOWS),
                () -> assertThat(secondIni.view().rootSection().entries()).hasSize(1));
    }

    @Test
    @DisplayName("edited copies compare and hash by their edited text")
    void editedEqualityIncludesText() {
        final XiniDocument original = XiniDocument.parse("app.ini", "k=1\n");
        final XiniDocument first = original.withText("k=2\n", Cancellation.NONE);
        final XiniDocument same = original.withText("k=2\n", Cancellation.NONE);
        final XiniDocument different = original.withText("k=3\n", Cancellation.NONE);
        final XiniDocument sameTextAsOriginal = original.withText(original.text(), Cancellation.NONE);

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()),
                () -> assertThat(first).isNotEqualTo(original),
                () -> assertThat(sameTextAsOriginal).isEqualTo(original),
                () -> assertThat(sameTextAsOriginal.hashCode()).isEqualTo(original.hashCode()));
    }

    @Test
    @DisplayName("edited copies reject null and observe cancellation")
    void validatesEditedTextArguments() {
        final XiniDocument document = XiniDocument.parse("app.ini", "k=1\n");
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertAll(
                () -> assertThatThrownBy(() -> document.withText(null, Cancellation.NONE))
                        .isInstanceOf(NullPointerException.class).hasMessage("text"),
                () -> assertThatThrownBy(() -> document.withText("k=2\n", null))
                        .isInstanceOf(NullPointerException.class).hasMessage("cancellation"),
                () -> assertThatThrownBy(() -> document.withText("k=2\n", source.token()))
                        .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class));
    }

    @Test
    @DisplayName("standalone parsing observes an already cancelled token")
    void observesCancellation() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        assertThatThrownBy(() -> XiniDocument.parse("app.ini", "a=1", source.token()))
                .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
    }
}

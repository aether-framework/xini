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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.syntax.SyntaxLimits;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests aggregate limit presets, copies, validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniLimitsTest {

    @Test
    void defaultPresetHasDocumentedFiniteValuesAndSingletonIdentity() {
        final XiniLimits limits = XiniLimits.defaults();
        assertAll(
                () -> assertThat(XiniLimits.defaults()).isSameAs(limits),
                () -> assertThat(limits.maxIncludeDepth()).isEqualTo(16),
                () -> assertThat(limits.maxFiles()).isEqualTo(256),
                () -> assertThat(limits.maxFileBytes()).isEqualTo(1_048_576),
                () -> assertThat(limits.maxTotalBytes()).isEqualTo(16_777_216L),
                () -> assertThat(limits.maxKeys()).isEqualTo(100_000),
                () -> assertThat(limits.maxPathDepth()).isEqualTo(32),
                () -> assertThat(limits.maxErrors()).isEqualTo(100),
                () -> assertThat(limits.maxScriptSteps()).isEqualTo(1_000_000L),
                () -> assertThat(limits.maxScriptCallDepth()).isEqualTo(200),
                () -> assertThat(limits.maxScriptAllocation()).isEqualTo(16_777_216L),
                () -> assertThat(limits.scriptDeadline()).isEqualTo(Duration.ofSeconds(5)),
                () -> assertThat(limits.followsSymbolicLinks()).isTrue());
    }

    @Test
    void strictPresetHasDocumentedFiniteValuesAndSingletonIdentity() {
        final XiniLimits limits = XiniLimits.strict();
        assertAll(
                () -> assertThat(XiniLimits.strict()).isSameAs(limits),
                () -> assertThat(limits.maxIncludeDepth()).isEqualTo(4),
                () -> assertThat(limits.maxFiles()).isEqualTo(32),
                () -> assertThat(limits.maxFileBytes()).isEqualTo(131_072),
                () -> assertThat(limits.maxTotalBytes()).isEqualTo(2_097_152L),
                () -> assertThat(limits.maxKeys()).isEqualTo(10_000),
                () -> assertThat(limits.maxPathDepth()).isEqualTo(8),
                () -> assertThat(limits.maxErrors()).isEqualTo(10),
                () -> assertThat(limits.maxScriptSteps()).isEqualTo(100_000L),
                () -> assertThat(limits.maxScriptCallDepth()).isEqualTo(32),
                () -> assertThat(limits.maxScriptAllocation()).isEqualTo(1_048_576L),
                () -> assertThat(limits.scriptDeadline()).isEqualTo(Duration.ofSeconds(1)),
                () -> assertThat(limits.followsSymbolicLinks()).isFalse());
    }

    @Test
    void scalarCopiesChangeOnlyTheirSelectedValues() {
        final XiniLimits base = XiniLimits.defaults();
        assertAll(
                () -> assertThat(base.withMaxIncludeDepth(7).load())
                        .isEqualTo(base.load().withMaxIncludeDepth(7)),
                () -> assertThat(base.withMaxFiles(7).load()).isEqualTo(base.load().withMaxFiles(7)),
                () -> assertThat(base.withMaxFileBytes(7).load()).isEqualTo(base.load().withMaxFileBytes(7)),
                () -> assertThat(base.withMaxTotalBytes(7).load()).isEqualTo(base.load().withMaxTotalBytes(7)),
                () -> assertThat(base.withMaxKeys(7).load()).isEqualTo(base.load().withMaxKeys(7)),
                () -> assertThat(base.withMaxPathDepth(7).syntax())
                        .isEqualTo(base.syntax().withMaxPathDepth(7)),
                () -> assertThat(base.withMaxScriptSteps(7).script())
                        .isEqualTo(base.script().withMaxSteps(7)),
                () -> assertThat(base.withMaxScriptCallDepth(7).script())
                        .isEqualTo(base.script().withMaxCallDepth(7)),
                () -> assertThat(base.withMaxScriptAllocation(7).script())
                        .isEqualTo(base.script().withMaxAllocationUnits(7)),
                () -> assertThat(base.withScriptDeadline(Duration.ofNanos(7)).script())
                        .isEqualTo(base.script().withDeadline(Duration.ofNanos(7))));
        assertThat(base.withMaxKeys(base.maxKeys())).isNotSameAs(base).isEqualTo(base);
    }

    @Test
    void aggregateCopiesKeepReportAndSymbolicLinkPolicy() {
        final XiniLimits strict = XiniLimits.strict();
        final XiniLimits syntax = strict.withSyntax(SyntaxLimits.defaults());
        final XiniLimits load = strict.withLoad(LoadLimits.defaults());
        final XiniLimits script = strict.withScript(ScriptLimits.defaults());
        assertAll(
                () -> assertThat(syntax.maxErrors()).isEqualTo(10),
                () -> assertThat(load.maxErrors()).isEqualTo(10),
                () -> assertThat(script.maxErrors()).isEqualTo(10),
                () -> assertThat(syntax.followsSymbolicLinks()).isFalse(),
                () -> assertThat(load.followsSymbolicLinks()).isFalse(),
                () -> assertThat(script.followsSymbolicLinks()).isFalse(),
                () -> assertThatThrownBy(() -> strict.withSyntax(null)).isInstanceOf(NullPointerException.class)
                        .hasMessage("limits"),
                () -> assertThatThrownBy(() -> strict.withLoad(null)).isInstanceOf(NullPointerException.class)
                        .hasMessage("limits"),
                () -> assertThatThrownBy(() -> strict.withScript(null)).isInstanceOf(NullPointerException.class)
                        .hasMessage("limits"));
    }

    @Test
    void boundariesDelegateToTheirOwningLayer() {
        assertAll(
                () -> assertThat(XiniLimits.defaults().withMaxIncludeDepth(0).maxIncludeDepth()).isZero(),
                () -> assertThat(XiniLimits.defaults().withMaxIncludeDepth(1_024).maxIncludeDepth()).isEqualTo(1_024),
                () -> assertThat(XiniLimits.defaults().withMaxFiles(65_536).maxFiles()).isEqualTo(65_536),
                () -> assertThat(XiniLimits.defaults().withMaxFileBytes(2_147_483_639).maxFileBytes())
                        .isEqualTo(2_147_483_639),
                () -> assertThat(XiniLimits.defaults().withMaxTotalBytes(Long.MAX_VALUE).maxTotalBytes())
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(XiniLimits.defaults().withMaxKeys(1_000_000).maxKeys()).isEqualTo(1_000_000),
                () -> assertThat(XiniLimits.defaults().withMaxPathDepth(1_024).maxPathDepth()).isEqualTo(1_024),
                () -> assertThat(XiniLimits.defaults().withMaxErrors(100_000).maxErrors()).isEqualTo(100_000),
                () -> assertThat(XiniLimits.defaults().withMaxScriptSteps(Long.MAX_VALUE).maxScriptSteps())
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(XiniLimits.defaults().withMaxScriptCallDepth(100_000).maxScriptCallDepth())
                        .isEqualTo(100_000),
                () -> assertThat(XiniLimits.defaults().withMaxScriptAllocation(Long.MAX_VALUE).maxScriptAllocation())
                        .isEqualTo(Long.MAX_VALUE),
                () -> assertThat(XiniLimits.defaults().withScriptDeadline(Duration.ofNanos(1)).scriptDeadline())
                        .isEqualTo(Duration.ofNanos(1)),
                () -> assertThat(XiniLimits.defaults().withScriptDeadline(Duration.ofHours(1)).scriptDeadline())
                        .isEqualTo(Duration.ofHours(1)));
    }

    @Test
    void onePastEveryBoundaryIsRefused() {
        assertAll(
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxIncludeDepth(-1))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxIncludeDepth(1_025))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxFiles(65_537))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxFileBytes(0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxTotalBytes(0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxKeys(1_000_001))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxPathDepth(1_025))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxErrors(100_001))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("maxErrors must be in [1, 100000]: 100001"),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxScriptSteps(0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxScriptCallDepth(100_001))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withMaxScriptAllocation(0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withScriptDeadline(Duration.ZERO))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults()
                        .withScriptDeadline(Duration.ofHours(1).plusNanos(1)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniLimits.defaults().withScriptDeadline(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("deadline"));
    }

    @Test
    void valueSemanticsCoverEveryPart() {
        final XiniLimits copy = XiniLimits.defaults().withSyntax(SyntaxLimits.defaults())
                .withLoad(LoadLimits.defaults()).withScript(ScriptLimits.defaults());
        assertAll(
                () -> assertThat(copy).isEqualTo(XiniLimits.defaults()),
                () -> assertThat(copy.hashCode()).isEqualTo(XiniLimits.defaults().hashCode()),
                () -> assertThat(copy).isNotEqualTo(XiniLimits.strict()),
                () -> assertThat(copy).hasToString("XiniLimits[syntax=" + copy.syntax() + ", load=" + copy.load()
                        + ", script=" + copy.script() + ", maxErrors=100, symbolicLinks=follow]"));
    }
}

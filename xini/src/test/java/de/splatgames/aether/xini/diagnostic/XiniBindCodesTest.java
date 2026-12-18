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

package de.splatgames.aether.xini.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies binding diagnostic declarations, lock ranges, templates and explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniBindCodesTest {

    @Test
    void matchesTheCommittedRangesAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniBindCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniBindCodes.codes"),
                new CodeRange(5_050, 5_056, "record binding"),
                new CodeRange(5_057, 5_057, "binding depth"));
    }

    @Test
    void declarationsAndSeveritiesRemainOrdered() {
        assertAll(
                () -> assertThat(XiniBindCodes.values()).containsExactly(
                        XiniBindCodes.NOT_BINDABLE,
                        XiniBindCodes.COMPONENT_MISSING,
                        XiniBindCodes.COMPONENT_AMBIGUOUS,
                        XiniBindCodes.UNKNOWN_KEY,
                        XiniBindCodes.COMPONENT_UNSUPPORTED,
                        XiniBindCodes.CODEC_REJECTED,
                        XiniBindCodes.QUANTITY_RECORD_TOO_NARROW,
                        XiniBindCodes.TOO_DEEP),
                () -> assertThat(XiniBindCodes.values()).extracting(XiniBindCodes::id)
                        .containsExactly("XINI5050", "XINI5051", "XINI5052", "XINI5053", "XINI5054", "XINI5055",
                                "XINI5056", "XINI5057"),
                () -> assertThat(XiniBindCodes.values()).extracting(XiniBindCodes::defaultSeverity)
                        .containsExactly(Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.WARNING,
                                Severity.ERROR, Severity.ERROR, Severity.ERROR, Severity.ERROR));
    }

    @Test
    void everyMessageTemplateRendersLiteralArguments() {
        assertAll(
                () -> assertThat(XiniBindCodes.NOT_BINDABLE.message(
                        Arg.type("type", "example.Server"), Arg.text("reason", "not a record")).toPlainString())
                        .isEqualTo("`example.Server` cannot be bound: not a record"),
                () -> assertThat(XiniBindCodes.COMPONENT_MISSING.message(
                        Arg.code("component", "port"), Arg.type("record", "example.Server")).toPlainString())
                        .isEqualTo("no key for component `port` of `example.Server`"),
                () -> assertThat(XiniBindCodes.COMPONENT_AMBIGUOUS.message(
                        Arg.code("first", "maxPlayers"), Arg.code("second", "max_players"),
                        Arg.code("component", "maxPlayers"), Arg.type("record", "example.Server")).toPlainString())
                        .isEqualTo("`maxPlayers` and `max_players` both match component `maxPlayers` of "
                                + "`example.Server`"),
                () -> assertThat(XiniBindCodes.UNKNOWN_KEY.message(
                        Arg.code("key", "extra"), Arg.type("record", "example.Server")).toPlainString())
                        .isEqualTo("`extra` is not bound by any component of `example.Server`"),
                () -> assertThat(XiniBindCodes.COMPONENT_UNSUPPORTED.message(
                        Arg.code("component", "data"), Arg.type("record", "example.Server"),
                        Arg.type("type", "java.lang.Object")).toPlainString())
                        .isEqualTo("component `data` of `example.Server` has type `java.lang.Object`, which binding "
                                + "does not support"),
                () -> assertThat(XiniBindCodes.CODEC_REJECTED.message(
                        Arg.code("node", "server.port"), Arg.text("what", "the codec refused it")).toPlainString())
                        .isEqualTo("`server.port` was rejected: the codec refused it"),
                () -> assertThat(XiniBindCodes.QUANTITY_RECORD_TOO_NARROW.message(
                        Arg.type("record", "example.Ticks"), Arg.type("type", "Ticks"),
                        Arg.code("component", "count"), Arg.type("java", "int"),
                        Arg.type("base", "i64")).toPlainString())
                        .isEqualTo("record `example.Ticks` cannot hold every value of quantity type `Ticks`: "
                                + "component `count` is `int`, the base type is `i64`"),
                () -> assertThat(XiniBindCodes.TOO_DEEP.message(
                        Arg.code("path", "node.child"), Arg.number("limit", 64)).toPlainString())
                        .isEqualTo("binding of `node.child` nests deeper than 64 records and codecs"));
    }

    @Test
    void everyDeclarationHasABundledExplanation() {
        for (final XiniBindCodes code : XiniBindCodes.values()) {
            assertThat(XiniCodeSpace.SPACE.explanation(code)).startsWith("# " + code.id());
        }
    }
}

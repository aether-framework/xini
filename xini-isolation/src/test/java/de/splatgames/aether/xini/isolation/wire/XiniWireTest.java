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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.json.codec.JsonPointer;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies public wire constants, codec identities and diagnostic translation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniWireTest {

    /**
     * Pins the protocol version, resource bounds and codec singleton names.
     */
    @Test
    void exposesStableProtocolConstants() {
        assertThat(XiniWire.VERSION).isEqualTo(1);
        assertThat(XiniWire.MAX_VALUE_NODES).isEqualTo(4_194_304);
        assertThat(XiniWire.MAX_VALUE_TYPES).isEqualTo(65_536);
        assertThat(XiniWire.MAX_VALUE_TYPE_DEPTH_SUM).isEqualTo(1_048_576);
        assertThat(XiniWire.MAX_LEXEME_CHARS).isEqualTo(65_536);
        assertThat(XiniWire.MAX_NUMBER_CHARS).isEqualTo(4_097);
        assertThat(XiniWire.MAX_FILES).isEqualTo(65_536);
        assertThat(XiniWire.REQUEST.toString()).isEqualTo("XiniWire.REQUEST");
        assertThat(XiniWire.RESPONSE.toString()).isEqualTo("XiniWire.RESPONSE");
        assertThat(XiniWire.VALUE.toString()).isEqualTo("XiniWire.VALUE");
    }

    /**
     * Classifies any failure ending in a version pointer as a version mismatch.
     */
    @Test
    void classifiesVersionFailures() {
        final String[] malformed = {
                "{\"version\":2,\"kind\":\"evaluate\",\"targets\":[],\"arguments\":[],\"limits\":{},"
                        + "\"overlay\":[],\"files\":[]}",
                "{\"version\":\"1\",\"kind\":\"evaluate\",\"targets\":[],\"arguments\":[],"
                        + "\"limits\":{},\"overlay\":[],\"files\":[]}",
                "{\"kind\":\"evaluate\",\"targets\":[],\"arguments\":[],\"limits\":{},"
                        + "\"overlay\":[],\"files\":[]}"
        };
        for (final String text : malformed) {
            try {
                XiniWire.REQUEST.decode(Json.parse(text));
                throw new AssertionError("request unexpectedly decoded");
            } catch (final JsonDecodeException failure) {
                final Diagnostic diagnostic = XiniWire.diagnostic(failure);
                assertThat(failure.path().segments().getLast()).isEqualTo("version");
                assertThat(diagnostic.code().id()).isEqualTo("XINI6001");
                assertThat(diagnostic.message().toPlainString()).contains(failure.reason());
            }
        }
    }

    /**
     * Classifies newer messages before rejecting their members that this version does not know.
     */
    @Test
    void classifiesNewerVersionsBeforeTheirMembers() {
        final String[] messages = {
                "{\"version\":2,\"kind\":\"evaluate\",\"targets\":[],\"arguments\":[],\"limits\":{},"
                        + "\"overlay\":[],\"files\":[],\"workerOptions\":{}}",
                "{\"version\":2,\"outcomes\":[],\"newMember\":1}"
        };
        final de.splatgames.aether.nodes.json.codec.JsonCodec<?>[] codecs = {
                XiniWire.REQUEST, XiniWire.RESPONSE
        };
        for (int index = 0; index < messages.length; index++) {
            try {
                codecs[index].decode(Json.parse(messages[index]));
                throw new AssertionError("message unexpectedly decoded");
            } catch (final JsonDecodeException failure) {
                assertThat(failure.path().segments()).containsExactly("version");
                assertThat(XiniWire.diagnostic(failure).code().id()).isEqualTo("XINI6001");
            }
        }
    }

    /**
     * Converts ordinary structural failures to malformed-message diagnostics.
     */
    @Test
    void classifiesMalformedPayloadFailures() {
        final JsonDecodeException failure = new JsonDecodeException(
                "the node is not part of the value", JsonPointer.of("nodes", "0"));
        final Diagnostic diagnostic = XiniWire.diagnostic(failure);

        assertThat(diagnostic.code().id()).isEqualTo("XINI6000");
        assertThat(diagnostic.message().toPlainString())
                .isEqualTo("the isolation message is malformed: the node is not part of the value at /nodes/0");
    }

    /**
     * Rejects null codec and diagnostic input according to API misuse contracts.
     */
    @Test
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullInputs() {
        assertThatExceptionOfType(NullPointerException.class).isThrownBy(() -> XiniWire.VALUE.encode(null));
        assertThatExceptionOfType(NullPointerException.class).isThrownBy(() -> XiniWire.VALUE.decode(null));
        assertThatExceptionOfType(NullPointerException.class).isThrownBy(() -> XiniWire.diagnostic(null));
    }
}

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

package de.splatgames.aether.xini.model.load.internal;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies how an include request with a prefix is classified at language version 1.1.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class PrefixedRequestTest {

    @ParameterizedTest
    @ValueSource(strings = {"base.xini", "c:/conf/base.xini", "12:x", "x:", "a-b:c", "/xini:units", ""})
    @DisplayName("a request without a prefix of two letters or more stays a path")
    void leavesPathsAlone(@NotNull final String written) {
        assertThat(PrefixedRequest.classify(written, Set.of())).isNull();
    }

    @Test
    @DisplayName("an includable module is a module request")
    void readsModules() {
        assertThat(PrefixedRequest.classify("xini:units", Set.of())).isEqualTo(new PrefixedRequest.Module("units"));
        assertThat(PrefixedRequest.classify("xini:checks", Set.of())).isEqualTo(new PrefixedRequest.Module("checks"));
    }

    @Test
    @DisplayName("an always loaded module and an unknown module are told apart")
    void readsOtherModules() {
        assertThat(PrefixedRequest.classify("xini:prelude", Set.of()))
                .isEqualTo(new PrefixedRequest.AlwaysLoaded("prelude"));
        assertThat(PrefixedRequest.classify("xini:clock", Set.of()))
                .isEqualTo(new PrefixedRequest.AlwaysLoaded("clock"));
        assertThat(PrefixedRequest.classify("xini:unit", Set.of()))
                .isEqualTo(new PrefixedRequest.UnknownModule("unit"));
    }

    @Test
    @DisplayName("a part of a module names the module; every other malformed request does not")
    void readsMalformedRequests() {
        assertThat(PrefixedRequest.classify("xini:units/length", Set.of()))
                .isEqualTo(new PrefixedRequest.Malformed("xini:units/length", "units"));
        assertThat(PrefixedRequest.classify("xini:prelude/core/display", Set.of()))
                .isEqualTo(new PrefixedRequest.Malformed("xini:prelude/core/display", "prelude"));
        assertThat(PrefixedRequest.classify("xini:units/x", Set.of()))
                .isEqualTo(new PrefixedRequest.Malformed("xini:units/x", null));
        assertThat(PrefixedRequest.classify("XINI:units", Set.of()))
                .isEqualTo(new PrefixedRequest.Malformed("XINI:units", null));
        assertThat(PrefixedRequest.classify("xini:units.xini", Set.of()))
                .isEqualTo(new PrefixedRequest.Malformed("xini:units.xini", null));
        assertThat(PrefixedRequest.classify("xini:/units", Set.of()))
                .isEqualTo(new PrefixedRequest.Malformed("xini:/units", null));
        assertThat(PrefixedRequest.classify("xini:", Set.of()))
                .isEqualTo(new PrefixedRequest.Malformed("xini:", null));
    }

    @Test
    @DisplayName("a registered prefix is a host request; an unregistered one gets the help that fits it")
    void readsHostPrefixes() {
        assertThat(PrefixedRequest.classify("acme:conf/base.xini", Set.of("acme")))
                .isEqualTo(new PrefixedRequest.Host("acme", "conf/base.xini"));
        assertThat(PrefixedRequest.classify("acme:conf/base.xini", Set.of()))
                .isEqualTo(new PrefixedRequest.UnknownPrefix("acme",
                        "an include names a relative path, or `xini:` and a module of the standard library"));
        assertThat(PrefixedRequest.classify("Acme:base.xini", Set.of("acme")))
                .isEqualTo(new PrefixedRequest.UnknownPrefix("Acme", "include prefixes are lower case"));
        assertThat(PrefixedRequest.classify("https://example.org/base.xini", Set.of()))
                .isEqualTo(new PrefixedRequest.UnknownPrefix("https", "include requests are not URLs"));
    }
}

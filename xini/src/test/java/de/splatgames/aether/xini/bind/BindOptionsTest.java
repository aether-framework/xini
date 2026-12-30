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

package de.splatgames.aether.xini.bind;

import de.splatgames.aether.xini.XiniSection;
import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins immutable binding option semantics and exact codec registration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BindOptionsTest {

    @Test
    void defaultsAreSharedPublicAndRelaxed() {
        final BindOptions defaults = BindOptions.defaults();
        final MethodHandles.Lookup publicLookup = MethodHandles.publicLookup();
        assertAll(
                () -> assertThat(BindOptions.defaults()).isSameAs(defaults),
                () -> assertThat(defaults.lookup().lookupClass()).isEqualTo(publicLookup.lookupClass()),
                () -> assertThat(defaults.lookup().lookupModes()).isEqualTo(publicLookup.lookupModes()),
                () -> assertThat(defaults.relaxedNames()).isTrue(),
                () -> assertThat(defaults.isStrict()).isTrue(),
                () -> assertThat(defaults.warnsUnknownKeys()).isFalse(),
                () -> assertThat(defaults.ignoresUnknownKeys()).isFalse(),
                () -> assertThat(defaults.codec(String.class)).isNull(),
                () -> assertThat(defaults.toString()).isEqualTo(
                        "BindOptions[lookup=public, names=relaxed, enums=exact, unknownKeys=error, codecs=[]]"));
    }

    @Test
    void withersCreateIndependentLastWinsValues() {
        final BindOptions defaults = BindOptions.defaults();
        final BindOptions strict = defaults.strict();
        final BindOptions ignored = strict.ignoreUnknownKeys();
        final BindOptions strictAgain = ignored.strict();
        final BindOptions exact = defaults.exactNames();
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final BindOptions lookedUp = defaults.withLookup(lookup);
        assertAll(
                () -> assertThat(strict).isNotSameAs(defaults),
                () -> assertThat(strict.isStrict()).isTrue(),
                () -> assertThat(ignored.ignoresUnknownKeys()).isTrue(),
                () -> assertThat(ignored.isStrict()).isFalse(),
                () -> assertThat(strictAgain.isStrict()).isTrue(),
                () -> assertThat(strictAgain.ignoresUnknownKeys()).isFalse(),
                () -> assertThat(exact.relaxedNames()).isFalse(),
                () -> assertThat(defaults.relaxedNames()).isTrue(),
                () -> assertThat(lookedUp.lookup()).isSameAs(lookup));
    }

    @Test
    void codecsAreBoxedReplacedAndComparedByIdentity() {
        final XiniCodec<Integer> first = XiniCodecs.INT;
        final XiniCodec<Integer> second = XiniCodecs.INT.map(value -> value, value -> value);
        final BindOptions initial = BindOptions.defaults().withCodec(int.class, first);
        final BindOptions replaced = initial.withCodec(Integer.class, second);
        final BindOptions equal = BindOptions.defaults().withCodec(Integer.class, second);
        assertAll(
                () -> assertThat(initial.codec(Integer.class)).isSameAs(first),
                () -> assertThat(initial.codec(int.class)).isSameAs(first),
                () -> assertThat(replaced.codec(int.class)).isSameAs(second),
                () -> assertThat(initial.codec(int.class)).isSameAs(first),
                () -> assertThat(replaced).isEqualTo(equal),
                () -> assertThat(replaced.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(initial).isNotEqualTo(replaced));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void refusesContainerAndFacadeRegistrationsAndChecksNullsInOrder() {
        final XiniCodec raw = XiniCodecs.STRING;
        assertAll(
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec(Optional.class, raw))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec(List.class, raw))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec(Map.class, raw))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec(Object.class, raw))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec(XiniSection.class, raw))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec(XiniNode.class, raw))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec((Class) void.class, raw))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withLookup(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("lookup"),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec(null, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("type"),
                () -> assertThatThrownBy(() -> BindOptions.defaults().withCodec(String.class, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("codec"),
                () -> assertThatThrownBy(() -> BindOptions.defaults().codec(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("type"));
    }
}

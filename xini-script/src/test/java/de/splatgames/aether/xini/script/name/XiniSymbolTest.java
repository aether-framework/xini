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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.condition.SymbolType;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies normalized, value-free, and deterministic script symbols.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniSymbolTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/app.xini");

    @Test
    @DisplayName("symbol variants select the namespace fixed by their declaration")
    void selectsNamespaces() {
        final XiniSymbol.Item item = new XiniSymbol.Item(Name.of("Endpoint"), ItemKind.STRUCT, FILE);
        final XiniSymbol.Constant constant = new XiniSymbol.Constant(Name.of("PORT"), SymbolType.LONG,
                XiniSymbols.Origin.FILE, FILE);
        final XiniSymbol.Import binding = new XiniSymbol.Import(Name.of("Remote"), item, FILE);

        assertThat(item.namespace()).isEqualTo(XiniNamespace.TYPE);
        assertThat(constant.namespace()).isEqualTo(XiniNamespace.VALUE);
        assertThat(binding.namespace()).isEqualTo(XiniNamespace.TYPE);
    }

    @Test
    @DisplayName("capability items are descriptors for the non-scope capability list")
    void representsCapabilityDescriptors() {
        final XiniSymbol.Item capability = new XiniSymbol.Item(Name.of("clock"), ItemKind.EXTERN_CAPABILITY, FILE);

        assertThat(capability.namespace()).isEqualTo(XiniNamespace.EXTERN);
    }

    @Test
    @DisplayName("symbols reject non-NFC and invalid conditional names")
    void rejectsInvalidNames() {
        assertThatIllegalArgumentException().isThrownBy(() ->
                new XiniSymbol.Item(Name.of("Café"), ItemKind.STRUCT, FILE));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new XiniSymbol.Constant(Name.of("bad-name"), SymbolType.STRING, XiniSymbols.Origin.HOST, FILE));
        assertThatIllegalArgumentException().isThrownBy(() ->
                new XiniSymbol.Import(Name.of("Café"),
                        new XiniSymbol.Item(Name.of("Café"), ItemKind.STRUCT, FILE), FILE));
    }

    @Test
    @DisplayName("constant descriptions contain type and origin but no value")
    void describesConstantsWithoutValues() {
        final XiniSymbol.Constant constant = new XiniSymbol.Constant(Name.of("REGION"), SymbolType.STRING,
                XiniSymbols.Origin.HOST, FILE);

        assertThat(constant.toString()).isEqualTo("Constant[name=REGION, type=string, origin=HOST]");
    }

    @Test
    @DisplayName("hash codes use enum ordinals rather than JVM identities")
    void hashCodesUseEnumOrdinals() {
        final Name name = Name.of("Endpoint");
        final XiniSymbol.Item item = new XiniSymbol.Item(name, ItemKind.STRUCT, FILE);
        final XiniSymbol.Constant constant = new XiniSymbol.Constant(Name.of("PORT"), SymbolType.LONG,
                XiniSymbols.Origin.HOST, FILE);
        final XiniSymbol.Import binding = new XiniSymbol.Import(Name.of("Remote"), item, FILE);
        final int itemExpected = 31 * (31 * name.hashCode() + 2) + FILE.hashCode();
        final int constantExpected = 31 * (31 * (31 * Name.of("PORT").hashCode() + 1) + 1)
                + FILE.hashCode();
        final int importExpected = 31 * (31 * Name.of("Remote").hashCode() + itemExpected) + FILE.hashCode();

        assertThat(item.hashCode()).isEqualTo(itemExpected);
        assertThat(constant.hashCode()).isEqualTo(constantExpected);
        assertThat(binding.hashCode()).isEqualTo(importExpected);
    }

    @Test
    @DisplayName("distinct declaration names retain well-distributed hashes")
    void hashesDistinguishNames() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new XiniSymbol.Item(Name.of("a" + index), ItemKind.STRUCT, FILE).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThan(990);
    }

    @Test
    @DisplayName("symbol records reject null components")
    void rejectsNullComponents() {
        final XiniSymbol.Item item = new XiniSymbol.Item(Name.of("Endpoint"), ItemKind.STRUCT, FILE);

        assertThatNullPointerException().isThrownBy(() -> new XiniSymbol.Item(null, ItemKind.STRUCT, FILE))
                .withMessage("name");
        assertThatNullPointerException().isThrownBy(() -> new XiniSymbol.Import(Name.of("E"), item, null))
                .withMessage("file");
    }
}

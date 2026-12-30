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

package de.splatgames.aether.xini.lsp.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;


import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies which files count as source files of the standard library.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class LibrarySourceRuleTest {

    @Test
    @DisplayName("the module line of the header decides, whatever the file holds")
    void moduleLineDecides() {
        assertThat(LibraryDocument.isSource("#xini 1.1\n#module xini.zed\nk = 1\n")).isTrue();
        assertThat(LibraryDocument.isSource("#xini 1.1\n#module xini.zed\nsecret k = 1\n")).isTrue();
        assertThat(LibraryDocument.isSource("#xini 1.1\n#module acme.x\n")).isFalse();
        assertThat(LibraryDocument.isSource("#xini 1.1\n// #module xini.zed\nk = 1\n")).isFalse();
    }
}

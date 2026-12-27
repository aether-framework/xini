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
package de.splatgames.aether.xini.syntax.lifecycle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that readers cannot copy the release line of this build into their own classes.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(30)
final class ReleaseLineTest {

    /**
     * Verifies that no field of the holder is a compile-time constant, which the compiler would inline into a module
     * built against this one, so a class path of two release lines could not be told apart.
     *
     * @throws IOException if the class file cannot be read
     */
    @Test
    @DisplayName("the release line is read at run time, not inlined")
    void releaseLineIsNotInlined() throws IOException {
        final ClassModel model;
        try (InputStream bytes = Objects.requireNonNull(
                ReleaseLine.class.getResourceAsStream("ReleaseLine.class"))) {
            model = ClassFile.of().parse(bytes.readAllBytes());
        }
        assertThat(model.fields())
                .noneMatch(field -> field.findAttribute(Attributes.constantValue()).isPresent());
    }
}

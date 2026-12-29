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


package de.splatgames.aether.xini.script.internal.access;

import de.splatgames.aether.xini.script.EffectSet;
import de.splatgames.aether.xini.script.ScriptEffects;
import de.splatgames.aether.xini.script.check.internal.CheckAccess;
import de.splatgames.aether.xini.script.name.internal.NameAccess;
import de.splatgames.aether.xini.script.type.ExternDeclarations;
import de.splatgames.aether.xini.script.type.internal.TypeAccess;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests that the script bridges reach their owners on the first call and accept no implementation from another package.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ScriptBridgeRegistrationTest {

    @Test
    @DisplayName("the first call through a script bridge initializes its owner, in a fresh class loader")
    void firstCallInitializesTheOwner() throws Exception {
        final List<URL> urls = new ArrayList<>();
        for (final String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            urls.add(Path.of(entry).toUri().toURL());
        }
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(URL[]::new),
                ClassLoader.getPlatformClassLoader())) {
            final Class<?> types = Class.forName(TypeAccess.class.getName(), true, loader);
            final Object declarations = types.getMethod("declarations", Set.class, Set.class,
                    Class.forName("de.splatgames.aether.nodes.source.Span", false, loader),
                    Class.forName("de.splatgames.aether.nodes.source.Span", false, loader), List.class)
                    .invoke(null, Set.of(), Set.of(), null, null, List.of());
            final Class<?> scripts = Class.forName(ScriptAccess.class.getName(), true, loader);
            final Object effects = scripts.getMethod("effects", Map.class, Map.class, Set.class, Map.class,
                    Map.class).invoke(null, Map.of(), Map.of(), Set.of(), Map.of(), Map.of());

            assertAll(
                    () -> assertThat(declarations.getClass())
                            .isSameAs(Class.forName(ExternDeclarations.class.getName(), false, loader)),
                    () -> assertThat(effects.getClass())
                            .isSameAs(Class.forName(ScriptEffects.class.getName(), false, loader)));
        }
    }

    @Test
    @DisplayName("an implementation from another package is refused and leaves the script bridges working")
    void foreignImplementationIsRefused() {
        assertAll(
                () -> assertThrows(IllegalArgumentException.class,
                        () -> TypeAccess.register(foreign(TypeAccess.Calls.class))),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> NameAccess.register(foreign(NameAccess.Calls.class))),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> ScriptAccess.register(foreign(ScriptAccess.Calls.class))),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> CheckAccess.register(foreign(CheckAccess.Calls.class))),
                () -> assertThrows(NullPointerException.class, () -> TypeAccess.register(null)),
                () -> assertThat(TypeAccess.declarations(Set.of(), Set.of(), null, null, List.of()).variables())
                        .isEmpty(),
                () -> assertThat(ScriptAccess.effects(Map.of(), Map.of(), Set.of(), Map.of(), Map.of()))
                        .isNotNull(),
                () -> assertThat(EffectSet.NONE.readsSecret()).isFalse());
    }

    /**
     * Creates an implementation of a bridge interface outside the owner's package that fails when it is called.
     *
     * @param type bridge interface
     * @param <T> type of the interface
     * @return implementation from a proxy class
     */
    @NotNull
    private static <T> T foreign(@NotNull final Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, method, arguments) -> {
                    throw new AssertionError("a foreign implementation was called");
                }));
    }
}

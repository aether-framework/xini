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

package de.splatgames.aether.xini.model.internal.access;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.query.LoadKey;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests that a bridge reaches its owner on the first call and accepts no implementation from another package.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class BridgeRegistrationTest {

    @Test
    @DisplayName("the first call through a bridge initializes its owner and is answered, in a fresh class loader")
    void firstCallInitializesTheOwner() throws Exception {
        final List<URL> urls = new ArrayList<>();
        for (final String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            urls.add(Path.of(entry).toUri().toURL());
        }
        try (URLClassLoader loader = new URLClassLoader(urls.toArray(URL[]::new),
                ClassLoader.getPlatformClassLoader())) {
            final Class<?> resourceId = Class.forName(ResourceId.class.getName(), true, loader);
            final Object root = resourceId.getMethod("parse", String.class).invoke(null, "mem:/a.xini");
            final Class<?> loadKey = Class.forName(LoadKey.class.getName(), true, loader);
            final Object key = loadKey.getMethod("of", resourceId).invoke(null, root);
            final Class<?> access = Class.forName(SnapshotAccess.class.getName(), true, loader);
            final Object snapshot = access.getMethod("snapshot", loadKey, boolean.class, boolean.class, List.class,
                    List.class).invoke(null, key, false, false, List.of(), List.of());

            assertAll(
                    () -> assertThat(access).isNotSameAs(SnapshotAccess.class),
                    () -> assertThat(snapshot.getClass())
                            .isSameAs(Class.forName(XiniResolvedSnapshot.class.getName(), false, loader)));
        }
    }

    @Test
    @DisplayName("an implementation from another package is refused and leaves the bridge working")
    void foreignImplementationIsRefused() {
        final SnapshotAccess.Calls foreign = (SnapshotAccess.Calls) Proxy.newProxyInstance(
                SnapshotAccess.Calls.class.getClassLoader(), new Class<?>[] {SnapshotAccess.Calls.class},
                (proxy, method, arguments) -> {
                    throw new AssertionError("a foreign implementation was called");
                });
        final LoadKey key = LoadKey.of(ResourceId.parse("mem:/a.xini"));

        assertAll(
                () -> assertThrows(IllegalArgumentException.class, () -> SnapshotAccess.register(foreign)),
                () -> assertThrows(IllegalArgumentException.class, () -> EntryAccess.register(
                        (EntryAccess.Calls) Proxy.newProxyInstance(EntryAccess.Calls.class.getClassLoader(),
                                new Class<?>[] {EntryAccess.Calls.class}, (proxy, method, arguments) -> null))),
                () -> assertThrows(NullPointerException.class, () -> SnapshotAccess.register(null)),
                () -> assertThat(SnapshotAccess.snapshot(key, false, false, List.of(), List.of()).isLoaded())
                        .isFalse());
    }
}

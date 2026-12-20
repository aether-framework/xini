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

package de.splatgames.aether.xini.script.type;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.MalformedURLException;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that any class of the built-in table can be the first that a program initialises.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class BuiltinInitialisationTest {

    /**
     * Package of the table.
     */
    private static final String PACKAGE = "de.splatgames.aether.xini.script.type.";

    /**
     * Classes that a program can touch first.
     */
    private static final List<String> ENTRIES = List.of(PACKAGE + "CheckType", PACKAGE + "BuiltinSignatures",
            PACKAGE + "BuiltinSignature$Receiver", PACKAGE + "CapabilityFunction",
            "de.splatgames.aether.xini.script.hir.ValueVariant");

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3, 4})
    @DisplayName("each class can come first")
    void initialisesInAnyOrder(final int first) throws Exception {
        try (URLClassLoader loader = isolated()) {
            initialise(loader, ENTRIES.get(first));
            for (final String name : ENTRIES) {
                initialise(loader, name);
            }
            requireComplete(loader);
        }
    }

    @Test
    @DisplayName("two threads can start at both ends")
    void initialisesFromTwoThreads() throws Exception {
        final ExecutorService threads = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
        try (URLClassLoader loader = isolated()) {
            final CountDownLatch ready = new CountDownLatch(2);
            final List<Future<?>> runs = new ArrayList<>();
            for (final String name : List.of(ENTRIES.get(0), ENTRIES.get(3))) {
                runs.add(threads.submit(() -> {
                    ready.countDown();
                    assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
                    initialise(loader, name);
                    return null;
                }));
            }
            for (final Future<?> run : runs) {
                run.get(60, TimeUnit.SECONDS);
            }
            requireComplete(loader);
        } finally {
            threads.shutdownNow();
        }
    }

    /**
     * Initialises a class.
     *
     * @param loader loader that has not initialised it yet
     * @param name name of the class
     * @throws ClassNotFoundException if the class path has no such class
     */
    private static void initialise(@NotNull final ClassLoader loader, @NotNull final String name)
            throws ClassNotFoundException {
        assertThat(Class.forName(name, true, loader).getClassLoader()).isSameAs(loader);
    }

    /**
     * Requires that no class kept a {@code null} from a class that was not ready.
     *
     * @param loader loader with the initialised classes
     * @throws ReflectiveOperationException if a member is missing
     */
    private static void requireComplete(@NotNull final ClassLoader loader) throws ReflectiveOperationException {
        for (final Field field : Class.forName(ENTRIES.getFirst(), true, loader).getFields()) {
            if (Modifier.isStatic(field.getModifiers())) {
                assertThat(field.get(null)).as(field.getName()).isNotNull();
            }
        }
        final Class<?> table = Class.forName(ENTRIES.get(1), true, loader);
        assertThat((List<?>) table.getMethod("all").invoke(table.getMethod("standard").invoke(null))).hasSize(194);
        final Class<?> functions = Class.forName(ENTRIES.get(3), true, loader);
        for (final Object function : functions.getEnumConstants()) {
            assertThat(functions.getMethod("result").invoke(function)).as(function.toString()).isNotNull();
        }
        final Class<?> variants = Class.forName(ENTRIES.get(4), true, loader);
        for (final Object variant : variants.getEnumConstants()) {
            assertThat(variants.getMethod("payload").invoke(variant)).as(variant.toString()).isNotNull();
        }
    }

    /**
     * Opens the test class path in a loader that shares only the JDK with this test.
     *
     * @return a loader in which no class is initialised
     * @throws IOException if an entry of the class path has no address
     */
    @NotNull
    private static URLClassLoader isolated() throws IOException {
        final List<URL> entries = new ArrayList<>();
        for (final String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
            entries.add(address(entry));
        }
        return new URLClassLoader(entries.toArray(new URL[0]), ClassLoader.getPlatformClassLoader());
    }

    /**
     * Returns the address of a class path entry.
     *
     * @param entry file or directory
     * @return its address
     * @throws MalformedURLException if it has none
     */
    @NotNull
    private static URL address(@NotNull final String entry) throws MalformedURLException {
        return new File(entry).toURI().toURL();
    }
}

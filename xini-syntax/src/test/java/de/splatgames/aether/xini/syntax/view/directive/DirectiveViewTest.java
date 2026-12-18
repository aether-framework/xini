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

package de.splatgames.aether.xini.syntax.view.directive;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.HeaderView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies common directive view contracts and union dispatch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DirectiveViewTest {

    @Test
    @Timeout(60)
    @DisplayName("initializing a directive record and its union concurrently does not deadlock")
    void initializesRecordsAndUnionConcurrently() throws Exception {
        final URL classes = ReservedDirectiveView.class.getProtectionDomain().getCodeSource().getLocation();
        try (FreshViewClassLoader loader = new FreshViewClassLoader(new URL[]{classes},
                DirectiveView.class.getClassLoader())) {
            final CyclicBarrier barrier = new CyclicBarrier(2);
            final AtomicReference<Throwable> failure = new AtomicReference<>();
            final String recordClass = "de.splatgames.aether.xini.syntax.view.directive.ReservedDirectiveView";
            final String unionClass = "de.splatgames.aether.xini.syntax.view.directive.DirectiveView";
            final Thread record = new Thread(() -> initializeAfterBarrier(barrier, recordClass, loader, failure),
                    "directive-record-initializer");
            final Thread union = new Thread(
                    () -> initializeAfterBarrier(barrier, unionClass, loader, failure), "directive-union-initializer");
            record.setDaemon(true);
            union.setDaemon(true);

            record.start();
            union.start();
            record.join(60_000);
            union.join(60_000);

            assertThat(record.isAlive()).as("record initializer completed").isFalse();
            assertThat(union.isAlive()).as("union initializer completed").isFalse();
            assertThat(failure.get()).isNull();
        }
    }

    @Test
    @DisplayName("directive union dispatch covers every directive node and rejects other nodes")
    void dispatchesEveryDirectiveKind() {
        final FileView file = file("""
                #xini 1
                #module app
                #include 'a'
                #scripts deny
                #define A 1
                #undef A
                #error "x"
                #warning 'w'
                #region r
                #endregion
                #pragma
                value = 1
                """);
        final HeaderView header = file.header();

        assertThat(header).isNotNull();
        assertThat(header.directives()).extracting(Object::getClass).containsExactly(
                XiniDirectiveView.class, ModuleDirectiveView.class, IncludeDirectiveView.class,
                ScriptsDirectiveView.class, DefineDirectiveView.class, UndefDirectiveView.class,
                MessageDirectiveView.class, MessageDirectiveView.class, RegionDirectiveView.class,
                RegionDirectiveView.class, ReservedDirectiveView.class);
        assertThat(DirectiveView.TYPE.cast(file.syntax())).isNull();
        assertThat(DirectiveView.TYPE.cast(header.syntax())).isNull();
        assertThat(DirectiveView.TYPE.cast(file.rootSection().entries().getFirst().syntax())).isNull();
    }

    @Test
    @DisplayName("common accessors exclude recovered tokens and return fresh lists")
    void accessorsAreTotalOnRecoveredNodes() {
        final HeaderView header = file("#scripts maybe\n").header();
        final DirectiveView directive = header.directives().getFirst();

        assertThat(directive.keyword().text()).isEqualTo("#scripts");
        assertThat(directive.arguments()).isEmpty();
        assertThat(directive.arguments()).isNotSameAs(directive.arguments());
        assertThat(directive.isWellFormed()).isFalse();
        assertThat(((ScriptsDirectiveView) directive).mode()).isNull();
    }

    @Test
    @DisplayName("placement-rejected directives retain their syntax view without taking effect")
    void placementRejectedDirectivesRemainWellFormed() {
        final FileView file = file("#module first\n#module second\n[a]\n#include 'late.xini'\n");
        final HeaderView header = file.header();
        final SectionView section = file.sections().getFirst();

        assertThat(header).isNotNull();
        assertThat(header.directives()).allSatisfy(directive -> assertThat(directive.isWellFormed()).isTrue());
        assertThat(section.directives()).singleElement().satisfies(directive -> {
            assertThat(directive).isInstanceOf(IncludeDirectiveView.class);
            assertThat(directive.isWellFormed()).isTrue();
        });
    }

    @Test
    @DisplayName("foreign node rejection contains positions but no source text")
    void rejectsForeignKindsWithoutSourceText() {
        final FileView file = file("private-value = marker\n");

        assertThatIllegalArgumentException().isThrownBy(() -> new XiniDirectiveView(file.syntax()))
                .withMessageContaining("expected XINI_DIRECTIVE")
                .withMessageNotContaining("private-value")
                .withMessageNotContaining("marker");
    }

    /**
     * Starts class initialization after both initializer threads are ready.
     *
     * @param barrier coordinates both initializers
     * @param className fully qualified class to initialize
     * @param failure receives the first unexpected initialization failure
     */
    private static void initializeAfterBarrier(@NotNull final CyclicBarrier barrier, @NotNull final String className,
                                               @NotNull final ClassLoader loader,
                                               @NotNull final AtomicReference<Throwable> failure) {
        try {
            barrier.await(60, TimeUnit.SECONDS);
            Class.forName(className, true, loader);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            failure.compareAndSet(null, exception);
        } catch (final BrokenBarrierException | ClassNotFoundException | TimeoutException exception) {
            failure.compareAndSet(null, exception);
        }
    }

    /**
     * Reloads directive views so their static initializers run even after the normal test loader has initialized them.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FreshViewClassLoader extends URLClassLoader {

        /**
         * View package whose classes must not be delegated to the already initialized parent loader.
         */
        private static final String VIEW_PACKAGE = "de.splatgames.aether.xini.syntax.view.";

        /**
         * Creates one loader that defines fresh directive view classes and delegates their framework dependencies.
         *
         * @param urls compiled syntax-class locations
         * @param parent class loader that owns framework and non-view types
         */
        FreshViewClassLoader(@NotNull final URL @NotNull [] urls, @NotNull final ClassLoader parent) {
            super(urls, parent);
        }

        /**
         * Loads view classes from this loader while preserving ordinary parent delegation for every dependency.
         *
         * @param name binary class name
         * @param resolve whether to resolve the returned class
         * @return the loaded class
         * @throws ClassNotFoundException if neither this loader nor its parent provides the class
         */
        @NotNull
        @Override
        protected Class<?> loadClass(@NotNull final String name, final boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith(VIEW_PACKAGE)) {
                return super.loadClass(name, resolve);
            }
            synchronized (this.getClassLoadingLock(name)) {
                Class<?> result = this.findLoadedClass(name);
                if (result == null) {
                    result = this.findClass(name);
                }
                if (resolve) {
                    this.resolveClass(result);
                }
                return result;
            }
        }
    }

    /**
     * Parses XINI text and wraps its file root.
     *
     * @param text complete source text
     * @return the file view
     */
    @NotNull
    private static FileView file(@NotNull final String text) {
        return new FileView(XiniLanguage.xini().parse(
                SourceUnit.standalone(SourceText.of("test.xini", text))).tree().root());
    }
}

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

package de.splatgames.aether.xini.host;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.xini.exception.XiniCancelledException;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.edit.XiniEditResult;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.model.XiniCancellation;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.host.HostResult;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import de.splatgames.aether.xini.script.type.FunctionResultType;
import de.splatgames.aether.xini.script.type.HostSignature;
import de.splatgames.aether.xini.store.XiniWritability;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the host options of a loader: resolvers behind every other resolver and a cancellation token.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniHostOptionsTest {

    /**
     * Root file that includes one class-path file and one file only the host resolver has.
     */
    private static final String ROOT = "#xini 1\n#include 'resource-root.xini'\n#include 'host-only.xini'\n";

    @Test
    @DisplayName("a text root takes its includes from the one host resolver and its keys are never written")
    void textRootTakesItsIncludesFromTheOneHostResolver() {
        final XiniConfig config = Xini.loader()
                .host(XiniHostOptions.none().resolver(hostFiles()))
                .load(root());

        final XiniEditResult refused = config.trySet("hostKey", 2);
        final XiniWriteException failure = assertThrows(XiniWriteException.class, refused::orThrow);
        assertAll(
                () -> assertThat(config.getString("origin")).isEqualTo("host"),
                () -> assertThat(config.getInt("hostKey")).isEqualTo(1),
                () -> assertThat(refused.changed()).isFalse(),
                () -> assertThat(failure.reason()).isEqualTo(XiniWritability.SOURCE_IS_RESOURCE),
                () -> assertThat(config.getInt("hostKey")).isEqualTo(1));
    }

    @Test
    @DisplayName("a text root is refused when the class path and a host resolver could both answer its includes")
    void textRootWithClassPathAndHostIsRefused() {
        final XiniLoadResult result = Xini.loader()
                .resources(Xini.class)
                .host(XiniHostOptions.none().resolver(hostFiles()))
                .tryLoad(root());

        assertThat(result.diagnostics()).extracting(XiniDiagnostic::code).containsOnly("XINI1423");
    }

    @Test
    @DisplayName("a text root is refused when two host resolvers could answer its includes")
    void textRootWithTwoHostResolversIsRefused() {
        final ResourceResolver first = ResourceResolvers.inMemory(Map.of("/host-only.xini", "hostKey = 7\n"));
        final XiniLoadResult result = Xini.loader()
                .host(XiniHostOptions.none().resolver(first).resolver(hostFiles()))
                .tryLoad(root());

        assertThat(result.diagnostics()).extracting(XiniDiagnostic::code).containsOnly("XINI1423");
    }

    @Test
    @DisplayName("a memory root never takes a missing include from a host resolver")
    void memoryRootDoesNotReachTheHost() {
        final XiniLoadResult result = Xini.loader()
                .host(XiniHostOptions.none().resolver(hostFiles()))
                .tryLoad(XiniSource.memory(XiniMemoryFiles.of(Map.of("app.xini", ROOT)), "app.xini"));

        assertThat(result.diagnostics()).extracting(XiniDiagnostic::code).containsExactly("XINI1403", "XINI1403");
    }

    @Test
    @DisplayName("without host options a file only the host has is not found")
    void withoutHostOptionsTheHostFileIsNotFound() {
        final XiniLoadResult result = Xini.loader().resources(Xini.class).tryLoad(root());

        assertThat(result.hasErrors()).isTrue();
    }

    @Test
    @DisplayName("a second host call replaces the options of the first")
    void secondHostCallReplacesTheFirst() {
        final XiniLoader replacedResolver = Xini.loader()
                .resources(Xini.class)
                .host(XiniHostOptions.none().resolver(hostFiles()))
                .host(XiniHostOptions.none())
                .build();
        final XiniLoader replacedCancellation = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(() -> true))
                .host(XiniHostOptions.none())
                .build();

        assertAll(
                () -> assertThat(replacedResolver.tryLoad(root()).hasErrors()).isTrue(),
                () -> assertThat(replacedCancellation.load(XiniSource.text("a.xini", "k = 1\n")).getInt("k"))
                        .isEqualTo(1));
    }

    @Test
    @DisplayName("a cancelled token ends a load as cancelled")
    void cancelledTokenEndsLoad() {
        final XiniLoader loader = Xini.loader().host(XiniHostOptions.none().cancelWhen(() -> true)).build();

        assertAll(
                () -> assertThrows(XiniCancelledException.class,
                        () -> loader.load(XiniSource.text("a.xini", "k = 1\n"))),
                () -> assertThrows(XiniCancelledException.class,
                        () -> loader.tryLoad(XiniSource.text("a.xini", "k = 1\n"))));
    }

    @Test
    @SuppressWarnings("removal")
    @DisplayName("a cancelled load throws a facade exception that keeps the host's signal as its cause")
    void cancelledLoadThrowsFacadeException() {
        final CancelledException signal = new CancelledException("stopped by the host", false) {
            @Serial
            private static final long serialVersionUID = 1L;
        };
        final XiniLoader loader = Xini.loader().host(XiniHostOptions.none().cancellation(new Cancellation() {
            @Override
            public boolean isCancelled() {
                return true;
            }

            @Override
            public void checkCancelled() {
                throw signal;
            }
        })).build();

        final XiniException failure = catchThrowableOfType(XiniException.class,
                () -> loader.load(XiniSource.text("a.xini", "k = 1\n")));

        assertAll(
                () -> assertThat(failure).isInstanceOf(XiniCancelledException.class),
                () -> assertThat(failure.code()).isEqualTo("XINI5014"),
                () -> assertThat(failure.summary()).contains("the operation was cancelled"),
                () -> assertThat(failure.diagnostics()).extracting(XiniDiagnostic::code).containsExactly("XINI5014"),
                () -> assertThat(failure.getCause()).isSameAs(signal));
    }

    @Test
    @SuppressWarnings("removal")
    @DisplayName("the framework token and the token of XINI convert into each other and keep their identity")
    void tokensKeepTheirIdentity() {
        final XiniCancellation own = () -> false;
        final Cancellation framework = () -> false;

        assertAll(
                () -> assertThat(XiniHostOptions.none().cancelWhen(own).cancelledWhen()).isSameAs(own),
                () -> assertThat(XiniHostOptions.none().cancellation(framework).cancellation()).isSameAs(framework),
                () -> assertThat(XiniHostOptions.none().cancellation(Cancellation.NONE).cancelledWhen())
                        .isSameAs(XiniCancellation.NONE),
                () -> assertThat(XiniHostOptions.none().cancelWhen(XiniCancellation.NONE).cancellation())
                        .isSameAs(Cancellation.NONE),
                () -> assertThat(XiniHostOptions.none().cancelWhen(() -> true).cancellation().isCancelled()).isTrue(),
                () -> assertThat(XiniHostOptions.none().cancellation(() -> true).cancelledWhen().isCancelled())
                        .isTrue());
    }

    @Test
    @SuppressWarnings("removal")
    @DisplayName("the framework view of a token of XINI is the same object on every call")
    void frameworkViewOfATokenIsStable() {
        final XiniHostOptions options = XiniHostOptions.none().cancelWhen(() -> false);

        assertAll(
                () -> assertThat(options.cancellation()).isSameAs(options.cancellation()),
                () -> assertThat(options.cancellation()).isNotSameAs(Cancellation.NONE),
                () -> assertThat(options.cancellation().isCancelled()).isFalse());
    }

    @Test
    @DisplayName("an exception of the token reaches the caller of a load and a reload unchanged")
    void throwingTokenReachesTheCallerOfLoadAndReload() {
        final IllegalStateException fault = new IllegalStateException("token broke");
        final AtomicBoolean broken = new AtomicBoolean(true);
        final XiniCancellation token = () -> {
            if (broken.get()) {
                throw fault;
            }
            return false;
        };
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "#xini 1\nk = 1\n"));
        final XiniLoader loader = Xini.loader().host(XiniHostOptions.none().cancelWhen(token)).build();

        final Throwable loaded = catchThrowable(() -> loader.load(XiniSource.memory(files, "app.xini")));
        final Throwable tried = catchThrowable(() -> loader.tryLoad(XiniSource.memory(files, "app.xini")));
        broken.set(false);
        final XiniConfig config = loader.load(XiniSource.memory(files, "app.xini"));
        final long revision = config.snapshot().revision();
        broken.set(true);
        final Throwable reloaded = catchThrowable(config::reload);
        final Throwable triedReload = catchThrowable(config::tryReload);

        assertAll(
                () -> assertThat(loaded).isSameAs(fault),
                () -> assertThat(tried).isSameAs(fault),
                () -> assertThat(reloaded).isSameAs(fault),
                () -> assertThat(triedReload).isSameAs(fault),
                () -> assertThat(config.getInt("k")).isEqualTo(1),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision));
    }

    @Test
    @DisplayName("an exception of the token reaches the caller of a save unchanged and no file is written")
    void throwingTokenReachesTheCallerOfSave(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("app.xini");
        Files.writeString(file, "#xini 1\nk = 1\nsecret password = \"hunter2\"\n", StandardCharsets.UTF_8);
        final IllegalStateException fault = new IllegalStateException("token broke");
        final AtomicBoolean broken = new AtomicBoolean();
        final XiniConfig config = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(() -> {
                    if (broken.get()) {
                        throw fault;
                    }
                    return false;
                }))
                .load(XiniSource.file(file));
        config.set("k", 2);

        broken.set(true);
        final Throwable saved = catchThrowable(config::save);
        final Throwable tried = catchThrowable(config::trySave);
        broken.set(false);

        assertAll(
                () -> assertThat(saved).isSameAs(fault),
                () -> assertThat(tried).isSameAs(fault),
                () -> assertThat(fault.getSuppressed()).isEmpty(),
                () -> assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("k = 1"),
                () -> assertThat(config.hasUnsavedChanges()).isTrue());
        config.save();
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("k = 2");
    }

    @Test
    @DisplayName("an exception of the token at any of its questions reaches the caller unchanged")
    void throwingTokenReachesTheCallerAtEveryQuestion(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("app.xini");
        final String text = "#xini 1\n#scripts allow\n#include? \"more.xini\"\nsecret password = \"hunter2\"\n"
                + "[s]\na: int = 1\nd: int = ${ self.a + 1 }\nlimit: duration = 5s\nhosts = [\"a\", \"b\"]\n";
        Files.writeString(file, text, StandardCharsets.UTF_8);
        Files.writeString(directory.resolve("more.xini"), "#xini 1\n[t]\nb: int = 2\n", StandardCharsets.UTF_8);
        final List<String> findings = new ArrayList<>();
        int questions = 0;
        boolean threw = true;
        for (int breakAt = 1; threw && breakAt <= 5_000; breakAt++) {
            final IllegalStateException fault = new IllegalStateException("token broke");
            final AtomicInteger asked = new AtomicInteger();
            final AtomicInteger limit = new AtomicInteger(Integer.MAX_VALUE);
            final AtomicBoolean thrown = new AtomicBoolean();
            final XiniLoader loader = Xini.loader().scripts(ScriptMode.ALLOW)
                    .host(XiniHostOptions.none().cancelWhen(() -> {
                        if (asked.incrementAndGet() >= limit.get()) {
                            thrown.set(true);
                            throw fault;
                        }
                        return false;
                    })).build();
            limit.set(breakAt);
            final int at = breakAt;
            final ThrowingCallable operation = () -> {
                final XiniConfig config = loader.load(XiniSource.file(file));
                config.getInt("s.d");
                config.reload();
                config.set("s.a", 3);
                config.save();
            };
            final Throwable failure = catchThrowable(operation);
            threw = thrown.get();
            questions = asked.get();
            if (threw && failure != fault) {
                findings.add("question " + at + ": " + failure);
            }
            if (!threw && failure != null) {
                findings.add("without a broken token: " + failure);
            }
            if (fault.getSuppressed().length != 0 || fault.getCause() != null) {
                findings.add("question " + at + " changed the exception of the token");
            }
            Files.writeString(file, text, StandardCharsets.UTF_8);
        }

        assertThat(findings).isEmpty();
        assertThat(threw).as("the sweep reached the end of the operation").isFalse();
        assertThat(questions).as("questions of one load, reload and save").isGreaterThan(3);
    }

    @Test
    @DisplayName("the last cancellation call of the options wins")
    void lastCancellationCallWins() {
        final XiniLoader loader = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(() -> true).cancelWhen(XiniCancellation.NONE))
                .build();

        assertThat(loader.load(XiniSource.text("a.xini", "k = 1\n")).getInt("k")).isEqualTo(1);
    }

    @Test
    @DisplayName("a cancelled token ends a reload as cancelled and keeps the previous state")
    void cancelledTokenEndsReloadAndKeepsState() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("app.xini", "#xini 1\nk = 1\n"));
        final XiniConfig config = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(cancelled::get))
                .load(XiniSource.memory(files, "app.xini"));
        final long revision = config.snapshot().revision();

        cancelled.set(true);
        assertAll(
                () -> assertThrows(XiniCancelledException.class, config::reload),
                () -> assertThrows(XiniCancelledException.class, config::tryReload),
                () -> assertThat(config.getInt("k")).isEqualTo(1),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision));
    }

    @Test
    @DisplayName("reads of a loaded configuration never observe the token")
    void readsNeverObserveTheToken() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final XiniConfig config = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(cancelled::get))
                .load(XiniSource.text("a.xini", "#xini 1\n[s]\nk = 1\nm: int = 2\n"));

        cancelled.set(true);
        assertAll(
                () -> assertThat(config.getInt("s.k")).isEqualTo(1),
                () -> assertThat(config.getInt("s.m")).isEqualTo(2),
                () -> assertThat(config.snapshot().getInt("s.k")).isEqualTo(1));
    }

    @Test
    @DisplayName("a cancelled token ends a save as cancelled before a file is written")
    void cancelledTokenEndsSave(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("app.xini");
        Files.writeString(file, "#xini 1\nk = 1\n", StandardCharsets.UTF_8);
        final AtomicBoolean cancelled = new AtomicBoolean();
        final XiniConfig config = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(cancelled::get))
                .load(XiniSource.file(file));
        config.set("k", 2);

        cancelled.set(true);
        assertAll(
                () -> assertThrows(XiniCancelledException.class, config::save),
                () -> assertThrows(XiniCancelledException.class, config::trySave),
                () -> assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("#xini 1\nk = 1\n"),
                () -> assertThat(config.getInt("k")).isEqualTo(2));

        cancelled.set(false);
        config.save();
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("#xini 1\nk = 2\n");
    }

    @Test
    @DisplayName("a token that turns true after the first file of a save keeps that file written and its change saved")
    void tokenCancelledAfterTheFirstFileKeepsThatFile(@TempDir @NotNull final Path directory) throws IOException {
        final Path base = directory.resolve("base.xini");
        final Path root = directory.resolve("app.xini");
        final String baseBefore = "#xini 1\nbase = 1\n";
        final String rootBefore = "#xini 1\n#include 'base.xini'\nport = 8080\n";
        Files.writeString(base, baseBefore, StandardCharsets.UTF_8);
        Files.writeString(root, rootBefore, StandardCharsets.UTF_8);
        final AtomicBoolean armed = new AtomicBoolean();
        final XiniCancellation afterFirstFile = () -> armed.get()
                && (!baseBefore.equals(textOrNull(base)) || !rootBefore.equals(textOrNull(root)));
        final XiniConfig config = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(afterFirstFile))
                .load(XiniSource.file(root));
        config.set("base", 2);
        config.set("port", 9090);

        armed.set(true);
        assertThrows(XiniCancelledException.class, config::save);

        final boolean baseWritten = !baseBefore.equals(Files.readString(base, StandardCharsets.UTF_8));
        final boolean rootWritten = !rootBefore.equals(Files.readString(root, StandardCharsets.UTF_8));
        final String left = baseWritten ? "port" : "base";
        assertAll(
                () -> assertThat(baseWritten ^ rootWritten).as("exactly one file written").isTrue(),
                () -> assertThat(config.unsavedChanges()).extracting(XiniPath::toString).containsExactly(left),
                () -> assertThat(config.isStale()).isFalse(),
                () -> assertThat(config.getInt("base")).isEqualTo(2),
                () -> assertThat(config.getInt("port")).isEqualTo(9090));

        armed.set(false);
        config.save();
        assertAll(
                () -> assertThat(Files.readString(base, StandardCharsets.UTF_8)).isEqualTo("#xini 1\nbase = 2\n"),
                () -> assertThat(Files.readString(root, StandardCharsets.UTF_8))
                        .isEqualTo("#xini 1\n#include 'base.xini'\nport = 9090\n"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a cancelled token ends a copy to another path and a document save before a file is written")
    void cancelledTokenEndsSaveToAndSaveDocument(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("app.xini");
        final Path copy = directory.resolve("copy.xini");
        Files.writeString(file, "#xini 1\nk = 1\n", StandardCharsets.UTF_8);
        final AtomicBoolean cancelled = new AtomicBoolean();
        final XiniConfig config = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(cancelled::get))
                .load(XiniSource.file(file));
        final XiniDocument document = config.document();
        final XiniDocument edited = document.withText(document.text().replace("k = 1", "k = 5"), Cancellation.NONE);

        cancelled.set(true);
        final XiniException copied = catchThrowableOfType(XiniException.class, () -> config.saveTo(copy));
        final XiniException saved = catchThrowableOfType(XiniException.class, () -> config.saveDocument(edited));

        assertAll(
                () -> assertThat(copied).isInstanceOf(XiniCancelledException.class),
                () -> assertThat(copied.getCause()).isInstanceOf(CancelledException.class),
                () -> assertThat(saved).isInstanceOf(XiniCancelledException.class),
                () -> assertThat(saved.getCause()).isInstanceOf(CancelledException.class),
                () -> assertThat(Files.exists(copy)).isFalse(),
                () -> assertThat(Files.readString(file, StandardCharsets.UTF_8)).isEqualTo("#xini 1\nk = 1\n"),
                () -> assertThat(config.getInt("k")).isEqualTo(1));
    }

    @Test
    @DisplayName("a cancelled reload keeps the framework signal as its cause")
    void cancelledReloadKeepsTheSignalAsItsCause() {
        final AtomicBoolean cancelled = new AtomicBoolean();
        final XiniConfig config = Xini.loader()
                .host(XiniHostOptions.none().cancelWhen(cancelled::get))
                .load(XiniSource.text("a.xini", "#xini 1\nk = 1\n"));

        cancelled.set(true);
        final XiniException failure = catchThrowableOfType(XiniException.class, config::tryReload);

        assertAll(
                () -> assertThat(failure).isInstanceOf(XiniCancelledException.class),
                () -> assertThat(failure.code()).isEqualTo("XINI5014"),
                () -> assertThat(failure.getCause()).isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("a staleness check on an interrupted thread ends as cancelled and keeps the interrupt flag")
    void interruptedStalenessCheckEndsAsCancelled(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("app.xini");
        Files.writeString(file, "#xini 1\nk = 1\n", StandardCharsets.UTF_8);
        final XiniConfig config = Xini.loader().load(XiniSource.file(file));

        final XiniException failure;
        final boolean flag;
        Thread.currentThread().interrupt();
        try {
            failure = catchThrowableOfType(XiniException.class, config::isStale);
        } finally {
            flag = Thread.interrupted();
        }

        assertAll(
                () -> assertThat(failure).isInstanceOf(XiniCancelledException.class),
                () -> assertThat(failure.code()).isEqualTo("XINI5014"),
                () -> assertThat(failure.getCause()).isInstanceOf(CancelledException.class),
                () -> assertThat(flag).isTrue());
    }

    @Test
    @DisplayName("a cancellation survives serialization with its code and message")
    void cancellationSurvivesSerialization() throws IOException, ClassNotFoundException {
        final XiniLoader loader = Xini.loader().host(XiniHostOptions.none().cancelWhen(() -> true)).build();
        final XiniException failure = catchThrowableOfType(XiniException.class,
                () -> loader.load(XiniSource.text("a.xini", "k = 1\n")));
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(failure);
        }

        final Object copy;
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = input.readObject();
        }

        assertAll(
                () -> assertThat(copy).isInstanceOf(XiniCancelledException.class),
                () -> assertThat(((XiniException) copy).code()).isEqualTo("XINI5014"),
                () -> assertThat(((XiniException) copy).getMessage())
                        .isEqualTo("error[XINI5014]: the operation was cancelled"));
    }

    @Test
    @DisplayName("options are immutable, compare by identity and print counts only")
    void optionsAreImmutableAndPrintCountsOnly() {
        final XiniHostOptions none = XiniHostOptions.none();
        final XiniHostOptions withResolver = none.resolver(hostFiles());
        final XiniHostOptions both = withResolver.cancelWhen(() -> false);

        assertAll(
                () -> assertThat(none.toString()).isEqualTo("XiniHostOptions[resolvers=0, cancellation=none]"),
                () -> assertThat(withResolver.toString())
                        .isEqualTo("XiniHostOptions[resolvers=1, cancellation=none]"),
                () -> assertThat(both.toString()).isEqualTo("XiniHostOptions[resolvers=1, cancellation=set]"),
                () -> assertThat(none.resolvers()).isEmpty(),
                () -> assertThat(withResolver.resolvers()).hasSize(1),
                () -> assertThat(withResolver.cancelledWhen()).isSameAs(XiniCancellation.NONE),
                () -> assertThat(withResolver).isNotEqualTo(none.resolver(withResolver.resolvers().getFirst())),
                () -> assertThat(XiniHostOptions.none()).isSameAs(none),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> withResolver.resolvers().add(hostFiles())));
    }

    @Test
    @DisplayName("removed keys are absent from the first read on, are never evaluated and leave nothing to save")
    void removedKeysAreAbsentAndNeverEvaluated() {
        final AtomicInteger calls = new AtomicInteger();
        final ScriptPolicy policy = ScriptPolicy.allow()
                .function(HostSignature.of("poke", FunctionResultType.of(XiniType.INT)), call -> {
                    calls.incrementAndGet();
                    return HostResult.of(XiniValue.of(1));
                })
                .build();
        final String text = "#xini 1\n#scripts allow\nscript { extern fn poke() -> int; }\nx: int = ${ host::poke() }\n"
                + "y: int = 2\nz: int = ${ self.y + 1 }\ncheck ok = self.x > 0\n[s]\nk = 1\n";
        final XiniConfig plain = Xini.loader().scripts(policy).load(XiniSource.text("a.xini", text));
        final int before = calls.getAndSet(0);

        final XiniConfig config = Xini.loader().scripts(policy)
                .host(XiniHostOptions.none().live(_ -> Map.of(), List.of(XiniPath.parse("s.k"),
                        XiniPath.parse("x"), XiniPath.parse("unknown.key"))))
                .load(XiniSource.text("a.xini", text));

        assertAll(
                () -> assertThat(plain.has("x")).isTrue(),
                () -> assertThat(before).isEqualTo(1),
                () -> assertThat(config.has("x")).isFalse(),
                () -> assertThat(config.has("s.k")).isFalse(),
                () -> assertThat(config.getInt("z")).isEqualTo(3),
                () -> assertThat(config.hasUnsavedChanges()).isFalse(),
                () -> assertThat(calls).hasValue(0));
    }

    @Test
    @DisplayName("live values, inserted and secret ones among them, are one state for getters, listings and scripts")
    void liveValuesArePartOfTheState() {
        final String text = "#xini 1\n#scripts allow\n[s]\na: int = 1\nc: int = ${ 1 / 0 }\nd: int = ${ self.a + 1 }\n"
                + "n = ${ self.keys() }\ncheck ok = self.a < 10\n";
        final Map<XiniPath, XiniValue> values = new LinkedHashMap<>();
        values.put(XiniPath.parse("s.z"), XiniValue.of(7));
        values.put(XiniPath.parse("s.b.k"), XiniValue.secret(XiniValue.of("hidden-marker")));
        values.put(XiniPath.parse("s.a"), XiniValue.of(41));
        values.put(XiniPath.parse("s.c"), XiniValue.of(3));
        values.put(XiniPath.parse("s.e"), XiniValue.of(8));
        final AtomicInteger asked = new AtomicInteger();

        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW)
                .host(XiniHostOptions.none().live(types -> {
                    asked.addAndGet(types.size());
                    return values;
                }, List.of(XiniPath.parse("s.gone"))))
                .load(XiniSource.text("a.xini", text));

        assertAll(
                () -> assertThat(asked).hasValue(1),
                () -> assertThat(config.getInt("s.a")).isEqualTo(41),
                () -> assertThat(config.getInt("s.c")).isEqualTo(3),
                () -> assertThat(config.getInt("s.d")).isEqualTo(42),
                () -> assertThat(config.getList("s.n", String.class))
                        .containsExactly("a", "c", "d", "n", "z", "e"),
                () -> assertThat(config.getString("s.b.k")).isEqualTo("hidden-marker"),
                () -> assertThat(config.toString()).doesNotContain("hidden-marker"),
                () -> assertThat(config.getValue("s.b.k").toString()).doesNotContain("hidden-marker"),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("live changes are replaced by a later call, ordered by key when removed and never root")
    void liveChangesAreOrderedAndReplaced() {
        final XiniHostOptions options = XiniHostOptions.none()
                .live(_ -> Map.of(), List.of(XiniPath.parse("b"), XiniPath.parse("a"), XiniPath.parse("b")));
        final XiniHostOptions root = XiniHostOptions.none()
                .live(_ -> Map.of(XiniPath.root(), XiniValue.of(1)), List.of());
        final XiniHostOptions both = XiniHostOptions.none()
                .live(_ -> Map.of(XiniPath.parse("a"), XiniValue.of(1)), List.of(XiniPath.parse("a")));

        assertAll(
                () -> assertThat(options.liveRemovals()).containsExactly(XiniPath.parse("a"), XiniPath.parse("b")),
                () -> assertThat(options.cancelWhen(() -> false).resolver(hostFiles()).settings(Map.of())
                        .liveRemovals()).hasSize(2),
                () -> assertThat(options.cancelWhen(() -> false).liveValues()).isSameAs(options.liveValues()),
                () -> assertThat(options.live(_ -> Map.of(), List.of()).liveRemovals()).isEmpty(),
                () -> assertThat(XiniHostOptions.none().liveValues()).isNull(),
                () -> assertThat(XiniHostOptions.none().liveRemovals()).isEmpty(),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> XiniHostOptions.none().live(_ -> Map.of(), List.of(XiniPath.root()))),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> Xini.loader().host(root).load(XiniSource.text("a.xini", "a = 1\n"))),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> Xini.loader().host(both).load(XiniSource.text("a.xini", "a = 1\n"))),
                () -> assertThrows(NullPointerException.class,
                        () -> XiniHostOptions.none().live(null, List.of())),
                () -> assertThrows(NullPointerException.class,
                        () -> XiniHostOptions.none().live(_ -> Map.of(), null)));
    }

    @Test
    @SuppressWarnings("removal")
    @DisplayName("null arguments are rejected")
    void nullArgumentsAreRejected() {
        final XiniHostOptions none = XiniHostOptions.none();
        final XiniLoader.Builder builder = Xini.loader();

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> none.resolver(null)),
                () -> assertThrows(NullPointerException.class, () -> none.cancelWhen(null)),
                () -> assertThrows(NullPointerException.class, () -> none.cancellation(null)),
                () -> assertThrows(NullPointerException.class, () -> builder.host(null)));
    }

    /**
     * Returns a resolver with one file of its own and one file the class path has as well.
     *
     * @return a new host resolver
     */
    @NotNull
    private static ResourceResolver hostFiles() {
        return ResourceResolvers.inMemory(Map.of(
                "/resource-root.xini", "#xini 1\norigin = host\n",
                "/host-only.xini", "hostKey = 1\n"));
    }

    /**
     * Returns the text root that includes both files; text has no place of its own, so its one include member answers.
     *
     * @return a new source
     */
    @NotNull
    private static XiniSource root() {
        return XiniSource.text("app.xini", ROOT);
    }

    /**
     * Reads a file for a token that must not throw.
     *
     * @param file the file
     * @return its text, or {@code null} when it cannot be read
     */
    @Nullable
    private static String textOrNull(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException unreadable) {
            return null;
        }
    }
}

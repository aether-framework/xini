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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.XiniWritability;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;

/**
 * Reports that a requested live change cannot be represented by a valid source edit.
 *
 * <p>The exception covers write diagnostics {@code XINI4002}-{@code XINI4008} and {@code XINI4012}. The absolute path
 * identifies the requested key. {@link #reason()} describes a writability verdict when the refusal has one; failures
 * such as an INI representation or charset error return {@code null}. Messages, diagnostics, and the bounded string
 * representation inherited from {@link XiniException} never carry a configuration value.
 *
 * <p>A key defined in a class-path resource can be read but never changed, while a key of an included disk file is
 * saved into that file:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scenarioIncludes :
 * final XiniConfig config = Xini.loader()
 *         .root(root)                                     // includes may not leave this directory
 *         .limits(XiniLimits.defaults().withMaxIncludeDepth(4))
 *         .load(root.resolve("app.xini"));
 * final List<Object> output = new ArrayList<>();
 *
 * output.add(config.getInt("server.port"));               // 9000: the includer overrides the include
 * output.add(config.getString("server.host"));            // 0.0.0.0, from defaults.xini
 * final List<String> modules = config.snapshot().files().stream().map(XiniFile::module).toList();
 * output.add(modules);                                    // [app.main, app.database, app.defaults]
 *
 * config.set("database.pool", 16);                        // defined in conf.d/database.xini
 * final XiniSaveResult saved = config.trySave();          // writes conf.d/database.xini, nothing else
 * output.add(saved.writtenFiles().stream().map(root::relativize).toList());    // [conf.d/database.xini]
 *
 * final XiniConfig packaged = Xini.loader()               // the same defaults, packaged on the class path
 *         .load(XiniSource.resource(IncludesScenario.class, "includes/defaults.xini"));
 * output.add(packaged.writability("server.host"));        // SOURCE_IS_RESOURCE
 * try {
 *     packaged.set("server.host", "127.0.0.1");
 * } catch (final XiniWriteException exception) {
 *     output.add(exception.code());                       // XINI4003: a resource is never written
 * }
 * return output;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Exception state is immutable after construction. As with other exceptions, applications should not share a mutable
 * stack trace between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniReadOnlyException
 */
public class XiniWriteException extends XiniException {

    /**
     * Serialization version for the initial representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Reparseable canonical path text.
     */
    @NotNull
    private final String path;

    /**
     * Writability verdict behind the refusal, or null for another write failure.
     */
    @Nullable
    private final XiniWritability reason;

    /**
     * Stores one failed live change.
     *
     * @param failure complete safe failure
     * @param path requested absolute path
     * @param reason refusal verdict, or {@code null} when no verdict describes the failure
     * @throws NullPointerException if {@code failure} or {@code path} is {@code null}
     */
    XiniWriteException(@NotNull final Failure failure, @NotNull final XiniPath path,
                       @Nullable final XiniWritability reason) {
        super(Objects.requireNonNull(failure, "failure"));
        this.path = Objects.requireNonNull(path, "path").toString();
        this.reason = reason;
    }

    /**
     * Returns the complete absolute path whose change was refused.
     *
     * @return a newly parsed immutable path
     */
    @NotNull
    public XiniPath path() {
        return XiniPath.parse(this.path);
    }

    /**
     * Returns the writability verdict behind the refusal when one exists.
     *
     * @return the planner verdict, or {@code null} for representation, charset, required-key, graph, or quantity errors
     */
    @Nullable
    public XiniWritability reason() {
        return this.reason;
    }
}

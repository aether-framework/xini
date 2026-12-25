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

package de.splatgames.aether.xini.live;

import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.exception.XiniExportException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.model.XiniFile;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides an immutable view of one published configuration revision.
 *
 * <p>Files are ordered with the root first. Reads never observe another revision through the same snapshot. The
 * snapshot and every section view obtained from it are immutable and thread-safe, retain no open file handles and
 * expose no source text through their summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface XiniSnapshot extends XiniSection {

    /**
     * Returns loaded files with the root first.
     *
     * @return the immutable non-empty file list
     */
    @NotNull
    @Unmodifiable
    List<XiniFile> files();

    /**
     * Returns non-error diagnostics retained from the load that published this snapshot.
     *
     * @return immutable warnings and notes in report order
     */
    @NotNull
    @Unmodifiable
    List<XiniDiagnostic> warnings();

    /**
     * Renders retained warnings and notes with deterministic plain options.
     *
     * @return safe rendering, or an empty string when no warning was reported
     */
    @NotNull
    String renderWarnings();

    /**
     * Returns the positive revision within the owning configuration.
     *
     * @return {@code 1} for the state published by a load
     */
    @Range(from = 1, to = Long.MAX_VALUE)
    long revision();

    /**
     * Returns the quantity types that the loaded files declare.
     *
     * <p>The types of the root file come first, then those of the other files in load order, in which an included file
     * precedes the one that includes it. Inside a file they have the order of their {@code unit} declarations. Types
     * that are not public are included. Two files may declare
     * the same name, and then both types are listed, even if they are equal. A file without a XINI header declares
     * none. The list belongs to this snapshot; a later reload does not change it.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=declaredQuantityTypes :
     * final XiniConfig config = Xini.parse("""
     *         #xini 1
     *         unit Ticks: long { t = 1, sec = 20t }
     *         unit Health: int { hp = 1, heart = 2hp }
     *         """);
     * final List<String> names = new ArrayList<>();
     * for (final XiniType type : config.snapshot().quantityTypes()) {
     *     names.add(type.name() + " over " + type.baseType().name());
     * }
     * return names;
     * }
     * <!-- @formatter:on -->
     *
     * @return immutable types, empty if no file declares one
     */
    @NotNull
    @Unmodifiable
    List<XiniType> quantityTypes();

    /**
     * Finds the first declared quantity type of a name.
     *
     * @param name type name without a module, matched exactly
     * @return the first type of {@link #quantityTypes()} with that name, or null if there is none
     * @throws NullPointerException if {@code name} is null
     */
    @Nullable
    XiniType findQuantityType(@NotNull final String name);

    /**
     * Finds a quantity type that a file of one module declares.
     *
     * <p>This form tells two types of one name apart. A module of several files exports what any of its files declares
     * with {@code pub}, so the public type of the name answers before one that a file keeps to itself. A type of a
     * file without {@code #module} is found with {@link #findQuantityType(String)} only.
     *
     * @param module module name of the declaring file, matched exactly
     * @param name type name, matched exactly
     * @return the declared type, or null if no loaded file has that module name and declares the type
     * @throws NullPointerException if {@code module}, {@code name} is null
     */
    @Nullable
    XiniType findQuantityType(@NotNull final String module, @NotNull final String name);

    /**
     * Writes the values of this state as JSON or as one flattened XINI file.
     *
     * <p>The values are those this snapshot reads, unsaved changes included. Nothing is written to a file and no file
     * is read. The same snapshot and the same options always give the same text.
     *
     * <p>Values of secret keys are replaced by a fixed text unless the options ask for them with
     * {@link XiniExport.Secrets#REVEAL}. The values of volatile keys are those of the files unless the options ask for
     * the current ones. Even then a volatile key that exists in memory only is left out, and one that was removed in
     * memory only is written with the value of its file. Under {@link XiniExport.Computed#EVALUATE} a computed key is
     * written with its result, evaluated as a getter of this snapshot evaluates it; a secret key that the options mask
     * is not evaluated. A computed key whose file does not run its scripts, or whose result is {@code None}, makes the
     * export fail; choose another treatment with {@link XiniExport#withComputed(XiniExport.Computed)}.
     * <!-- @formatter:off -->
     * {@snippet lang=java id=liveExport :
     * final XiniConfig config = Xini.parse("#xini 1\n[server]\nport = 8080\nsecret token = \"abc\"\n");
     * config.set("server.port", 9090);
     * final String json = config.snapshot().export(XiniExport.json());
     * final String xini = config.snapshot().export(
     *         XiniExport.flatXini().withSecrets(XiniExport.Secrets.REVEAL));
     * return List.of(json.contains("9090"), json.contains("abc"), Xini.parse(xini).getString("server.token"));
     * }
     * <!-- @formatter:on -->
     *
     * @param options format and treatment of secret, volatile and computed keys
     * @return complete text
     * @throws NullPointerException if {@code options} is {@code null}
     * @throws XiniExportException if a value cannot be written with these options
     * @throws XiniScriptFailedException if the script of an evaluated computed key fails
     */
    @NotNull
    String export(@NotNull final XiniExport options);
}

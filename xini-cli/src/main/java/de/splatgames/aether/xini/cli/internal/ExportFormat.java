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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.xini.store.export.XiniExport;
import org.jetbrains.annotations.NotNull;

/**
 * Names the output formats of {@code xini export}, spelled {@code json} and {@code xini} on the command line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ExportFormat {

    /**
     * A JSON document per unit, written with the extension {@code .json}.
     */
    JSON(".json"),

    /**
     * One flattened XINI file per unit, without includes, symbols, conditionals and overrides, written with the
     * extension {@code .xini}.
     */
    XINI(".xini");

    /**
     * Extension of the output file, with its dot.
     */
    @NotNull
    private final String extension;

    /**
     * Creates one format.
     *
     * @param extension extension of the output file, with its dot
     */
    ExportFormat(@NotNull final String extension) {
        this.extension = extension;
    }

    /**
     * Returns the extension that replaces the unit's own in the output name.
     *
     * @return {@code .json} or {@code .xini}
     */
    @NotNull
    public String extension() {
        return this.extension;
    }

    /**
     * Returns the default export options of this format.
     *
     * @return the store's JSON or flattened-XINI defaults
     */
    @NotNull
    XiniExport options() {
        return this == JSON ? XiniExport.json() : XiniExport.flatXini();
    }
}

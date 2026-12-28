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
 * Names what {@code xini export} does with the value of a {@code secret} key, spelled {@code redact} and {@code omit}.
 *
 * <p>The command line offers no policy that writes a secret value: a secret leaves a configuration only through the
 * typed getters and binding of the Java API, so every export of the command line is masked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ExportSecrets {

    /**
     * The key is written without its value: JSON writes the mask {@code ***}, flattened XINI the placeholder
     * {@code <redacted>}, which no XINI file loads. This is the default.
     */
    REDACT,

    /**
     * The key is not written.
     */
    OMIT;

    /**
     * Returns the store's policy for this choice.
     *
     * @return {@link XiniExport.Secrets#REDACT} or {@link XiniExport.Secrets#OMIT}
     */
    @NotNull
    XiniExport.Secrets policy() {
        return this == REDACT ? XiniExport.Secrets.REDACT : XiniExport.Secrets.OMIT;
    }
}

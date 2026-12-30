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

package de.splatgames.aether.xini.intellij.lang;

import com.intellij.lang.Language;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;

/**
 * The XINI language of the IntelliJ Platform.
 *
 * <p>The platform writes the id into the settings of its users, so it never changes.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class XiniPsiLanguage extends Language {

    /**
     * The only instance.
     */
    @NotNull
    public static final XiniPsiLanguage INSTANCE = new XiniPsiLanguage();

    /**
     * Version of the serialized form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Registers the language with its id.
     */
    private XiniPsiLanguage() {
        super("XINI");
    }
}

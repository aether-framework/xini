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

package de.splatgames.aether.xini.model.library;

import org.jetbrains.annotations.NotNull;

/**
 * Carries library texts of the module {@code env}. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * <p>Each text is returned by a method and not held in a constant: the compiler would copy a constant
 * into every class that names it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class EnvTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private EnvTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:env}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String envText() {
        return """
#xini 1.1
#module xini.env
#![stable(version = "1.0")]
//! Environment variables.
//!
//! A file lists the names that it reads with `extern env("NAME");`, and the host must grant each of them.
//!
//! @author Erik Pförtner

script {
    /// Returns the value of the environment variable `name`, or `None` when it is not set.
    ///
    /// `name` is written as a plain text in quotes, not computed, and must be one of the names that the file lists.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern env("DB_HOST"); }
    ///
    /// [demo]
    /// host = ${ env::get("DB_HOST").unwrap_or("localhost") }
    /// ```
    ///
    /// @param name the name of the variable
    /// @return the value, or `None`
    #[intrinsic]
    pub fn get(name: string) -> string?;
}
""";
    }

    // @formatter:on
}

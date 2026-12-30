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
     * Returns the text of {@code xini:env/module}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String moduleText() {
        return """
#xini 1.1
#module xini.env
#![stable(version = "1.0")]
//! Environment variables of the process that loads the file.
//!
//! Begin with [get], the only function here.
//!
//! The environment is a capability: a script sees a variable only when the file asks for it and the host agrees. The
//! file lists each name in a `script` block, as in `extern env("DB_HOST", "DB_PORT");`. The host grants names with
//! `ScriptPolicy.allow().environment(Set.of("DB_HOST", "DB_PORT"))`, or passes a map with names and values. When the
//! scripts of a file may run but a listed name is not granted, the file does not load and reports `XINI2613`.
//!
//! The values are read once, when the host creates the grant. A later change of the environment is not seen.
//!
//! @author Erik Pförtner
""";
    }

    /**
     * Returns the text of {@code xini:env/variables}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String variablesText() {
        return """
#xini 1.1
#module xini.env
//! Reading an environment variable by its name.
//!
//! @author Erik Pförtner

script {
    /// Returns the value of the environment variable `name`, or `None` when it is not set.
    ///
    /// `name` is written as a plain text in quotes, not computed, and must be one of the names that the file lists. Any
    /// other name is the error `XINI2614` when the file loads.
    ///
    /// A variable that is set to nothing gives `Some("")`, not `None`, so `unwrap_or` does not replace it. The value is
    /// always text. For a number or a duration use `parse`, which gives a result to unwrap.
    ///
    /// ```
    /// #xini 1
    /// #scripts allow
    ///
    /// script { extern env("DB_HOST", "DB_PORT"); }
    ///
    /// [database]
    /// host = ${ env::get("DB_HOST").unwrap_or("localhost") }
    /// port = ${ env::get("DB_PORT").unwrap_or("5432").parse<int>().unwrap_or(5432) }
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

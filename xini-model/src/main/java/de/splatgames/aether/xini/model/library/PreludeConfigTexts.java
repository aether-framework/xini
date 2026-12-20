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
 * Carries library texts of the module {@code prelude}. Generated from {@code xini-model/src/main/stdlib}, never edited.
 *
 * <p>Each text is returned by a method and not held in a constant: the compiler would copy a constant
 * into every class that names it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class PreludeConfigTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeConfigTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/config/section}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String sectionText() {
        return """
#xini 1.1
#module xini.prelude
//! Sections of the configuration as values.
//!
//! A script has a section as `self`, the section it stands in, and as `root`, the whole file. Write `self.port` when
//! the key is known: its name and its type are checked when the file loads. Use [Section::get] when the script
//! computes the name; it returns a [Value] in a `Some`, or `None` for a key that is missing.
//!
//! @author Erik Pförtner

script {
    /// A section of the configuration, as `self` and `root` give it when they stand alone.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// port: int = 80
    /// known = ${ self.has("port") } # true
    /// ```
    #[intrinsic]
    pub type Section;

    impl Section {
        /// Returns the names of the keys that stand directly in the section, in the order of the file.
        ///
        /// Functions, checks and sections are not listed. Names of `secret` keys are.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// port: int = 80
        /// host: string = "a"
        /// count = ${ self.keys().len() } # 3
        /// ```
        ///
        /// @return a new list of names
        #[intrinsic]
        fn keys(self) -> List<string>;

        /// Returns the names of the sections directly below this one, in the order of the file.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// port: int = 80
        /// result = ${ root.sections() } # ["demo"]
        /// ```
        ///
        /// @return a new list of names
        #[intrinsic]
        fn sections(self) -> List<string>;

        /// Returns whether `path` names a key that can be read.
        ///
        /// The path starts at this section, such as `"tls.port"`. A path that names a section or a function gives
        /// `false`, and so does an empty or malformed one. A key counts even when it has no value.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// port: int = 80
        /// result = ${ self.has("host") } # false
        /// ```
        ///
        /// @param path the path of the key, seen from this section
        /// @return `true` when the key is there
        #[intrinsic]
        fn has(self, path: string) -> bool;

        /// Returns the value of the key that `path` names, or `None` when there is none.
        ///
        /// A key without a value, a section, a function and an empty or malformed path give `None` as well. A key that
        /// is computed is computed now, and a trap in its script stops this one too.
        ///
        /// Use it only when the path is not known while writing. `self.port` is checked when the file loads and keeps
        /// its type; `get` gives a [Value].
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 2 for Some + 2 per Value + 1 + elements per
        /// list + 1 + 2 per entry per map + UTF-16 length of each Other.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// port: int = 80
        /// result = ${ self.get("port").is_some() } # true
        /// ```
        ///
        /// @param path the path of the key, seen from this section
        /// @return the value, or `None`
        /// @trap XINI3010 when the key needs the value that is being computed
        /// @trap XINI3019 when the key is computed by a script in a file whose scripts do not run
        /// @trap XINI3020 when the key is `secret` and the calling script is not
        #[intrinsic]
        fn get(self, path: string) -> Value?;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/config/value}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String valueText() {
        return """
#xini 1.1
#module xini.prelude
//! Values whose type is known only at run time.
//!
//! [Section::get] returns one in a `Some`, or `None` for a missing key, because the name of the key is not known
//! when the file loads. A `match` finds out
//! which type it holds. A key that the script names directly, as in `self.port`, has its own type and needs none of \
this.
//!
//! @author Erik Pförtner

script {
    /// A value whose type is known only at run time, as [Section::get] returns it inside a `Some`.
    ///
    /// `Int` holds a value of any integer type but `u64`, `UInt` a `u64` and `Float` a `float` or a `double`. `Other`
    /// holds the text of a value of any other type, such as a `bigint`, a `path` or a `date`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// port: int = 80
    /// found = ${ match self.get("port") { Some(Value::Int(p)) => p, _ => 0L } } # 80L
    /// ```
    #[intrinsic]
    pub enum Value {
        Bool(bool), Int(long), UInt(u64), Float(double), Char(char), Text(string), Duration(duration), Size(size),
        List(List<Value>), Map(Map<string, Value>), Other(string),
    }
}
""";
    }

    // @formatter:on
}

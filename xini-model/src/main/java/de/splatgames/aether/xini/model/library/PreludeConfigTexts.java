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
//! the key is known: its name and its type are checked when the file loads. Use [Section::get] when the script computes
//! the name; it returns a [Value] in a [Option::Some], or [Option::None] for a key that is missing.
//!
//! [Section::keys] and [Section::sections] list what a section holds, for a script that works on names it does not
//! know.
//!
//! @author Erik Pförtner

script {
    /// A section of the configuration, as `self` and `root` give it when they stand alone.
    ///
    /// `self` is the section in which the script stands, `root` is the whole file. A dot goes one step down, so
    /// `root.server` is the section `[server]` and `root.server.port` the value of its key.
    ///
    /// There are two ways to read a key:
    ///
    /// - By its name in the script, as in `self.port`, which has the type of the key.
    /// - By a computed name, as in `self.get(name)`, which gives a [Value] in a [Option::Some].
    ///
    /// Take the first way whenever the name is known: a missing key is then the error `XINI2501` when the file loads.
    /// With `get` it is [Option::None], and the script finds out the type with `match`.
    ///
    /// A path in a text starts at the section it is given to and separates its steps with dots:
    /// `root.get("server.port")`. Upper and lower case count. A name that needs quotes in the file needs them in the
    /// path as well: `self.has("\\"my key\\"")`.
    ///
    /// A section can only be read. It can be passed to a function that has a parameter of type `Section`, but it is not
    /// compared with `==`, has no `[]`, and is not the type of a key.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// port: int = 80
    /// known = ${ self.has("port") } # true
    /// ```
    ///
    /// Each section below `[servers]` is one server, and the script does not know their names:
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    /// script {
    ///     fn port_of(servers: Section, name: string) -> long {
    ///         match servers.get("\\{name}.port") {
    ///             Some(Value::Int(port)) => port,
    ///             _ => 25565L,
    ///         }
    ///     }
    /// }
    ///
    /// [servers.lobby]
    /// port = 25570
    ///
    /// [servers.arena]
    /// motd = "Fight!"
    ///
    /// [proxy]
    /// names = ${ root.servers.sections() } # ["lobby", "arena"]
    /// ports = ${ root.servers.sections().map(|name| port_of(root.servers, name)) } # [25570L, 25565L]
    /// ```
    ///
    /// A Java host has a `XiniSection` with the same role, for example from `config.section("server")`.
    ///
    /// @see Value
    #[intrinsic]
    pub type Section;

    impl Section {
        /// Returns the names of the keys that stand directly in the section, in the order of the file.
        ///
        /// Functions, checks and sections are not listed. Names of `secret` keys are, and so is the key whose script
        /// calls this method. An empty section gives an empty list.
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
        /// names = ${ self.keys() } # ["port", "host", "names"]
        /// ```
        ///
        /// @return a new list of names
        /// @see Section::sections
        #[intrinsic]
        fn keys(self) -> List<string>;

        /// Returns the names of the sections directly below this one, in the order of the file.
        ///
        /// Only the next step is listed: for `[servers.lobby]`, `root` has `"servers"` and `root.servers` has
        /// `"lobby"`. A section without any below it gives an empty list.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [servers.lobby]
        /// port: int = 80
        ///
        /// [demo]
        /// result = ${ root.sections() } # ["servers", "demo"]
        /// below = ${ root.servers.sections() } # ["lobby"]
        /// ```
        ///
        /// @return a new list of names
        /// @see Section::keys
        #[intrinsic]
        fn sections(self) -> List<string>;

        /// Returns whether `path` names a key that can be read.
        ///
        /// The path starts at this section, such as `"tls.port"`. A path that names a section or a function gives
        /// `false`, and so does an empty or malformed one. A key counts even when it has no value, as `note: string?`
        /// without a `=`.
        ///
        /// The key is not read: a computed one is not computed, and a `secret` one is no error.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [server.tls]
        /// port: int = 443
        ///
        /// [demo]
        /// result = ${ self.has("host") } # false
        /// key = ${ root.has("server.tls.port") } # true
        /// section = ${ root.has("server.tls") } # false
        /// ```
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// empty =
        /// there = ${ self.has("empty") } # true
        /// missing = ${ self.get("empty").is_none() } # false
        /// length = ${ match self.get("empty") { Some(Value::Text(text)) => text.len(), _ => -1 } } # 0
        /// ```
        ///
        /// @param path the path of the key, seen from this section
        /// @return `true` when the key is there
        /// @see Section::get
        #[intrinsic]
        fn has(self, path: string) -> bool;

        /// Returns the value of the key that `path` names, or [Option::None] when there is none.
        ///
        /// A key without a value, such as `note: string?` without a `=`, a section, a function and an empty or
        /// malformed path give [Option::None] as well. A key that is computed is computed now, and a trap in its
        /// script stops this one too. A key with an empty value, as in `empty =`, is not missing: it gives an empty
        /// `Text`.
        ///
        /// Use it only when the path is not known while writing. `self.port` is checked when the file loads and keeps
        /// its type; `get` gives a [Value], whose `match` needs an arm for the types that do not fit.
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
        /// The value of one key chooses the section from which another is read:
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// region: string = "eu"
        /// limit = ${ match root.get("\\{self.region}.limit") { Some(Value::Int(n)) => n, _ => 50L } } # 200L
        ///
        /// [eu]
        /// limit = 200
        /// ```
        ///
        /// @param path the path of the key, seen from this section
        /// @return the value, or [Option::None]
        /// @trap XINI3010 when the key needs the value that is being computed
        /// @trap XINI3019 when the key is computed by a script in a file whose scripts do not run
        /// @trap XINI3020 when the key is `secret` and the calling script is not
        /// @see Section::has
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
//! [Section::get] returns one in a [Option::Some], or [Option::None] for a missing key, because the name of the key is
//! not known when the file loads. A `match` finds out which type it holds. A key that the script names directly, as in
//! `self.port`, has its own type and needs none of this.
//!
//! @author Erik Pförtner

script {
    /// A value whose type is known only at run time, as [Section::get] returns it inside a [Option::Some].
    ///
    /// Each variant holds a value of the type in its parentheses:
    ///
    /// - `Bool`, `Char`, `Duration` and `Size` hold a value of the type they are named after.
    /// - `Text` holds a [string].
    /// - `Int` holds any integer type but `u64`, as a [long]. `UInt` holds a `u64`.
    /// - `Float` holds a [float] or a [double], as a `double`.
    /// - [List] and [Map] hold values that are of type `Value` again.
    /// - `Other` holds the text of a value of any other type, such as a [bigint], a [path], a [date], a quantity or the
    ///   value of an enum of the file.
    ///
    /// Read it with `match`. The key can always be missing or have another type, so a `match` needs an arm for
    /// [Option::None] and one for the remaining variants; `_` covers both. When a single type is of interest, `if let`
    /// is shorter.
    ///
    /// Later versions add variants, such as one for dates or for decimal numbers. Outside the standard library a
    /// `match` over a `Value` therefore needs an arm that takes every variant, such as `_` or `Some(_)`; a `match` that
    /// names each variant of today without one gets the warning XINI2409. `Other` is no permanent home for any type: a
    /// type whose values arrive in `Other` today may get a variant of its own in a later version.
    ///
    /// The number in `Int` is a [long], whatever the type of the key. For a key of type [int], convert it with
    /// `n.to<int>()`.
    ///
    /// A script cannot make a `Value` itself, and no key can have this type: take out what it holds first.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// port: int = 80
    /// found = ${ match self.get("port") { Some(Value::Int(p)) => p, _ => 0L } } # 80L
    /// ```
    ///
    /// This function turns any key into a text for a status line:
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    /// script {
    ///     fn show(value: Value?) -> string {
    ///         match value {
    ///             Some(Value::Text(text)) => text,
    ///             Some(Value::Int(number)) => number.to_string(),
    ///             Some(Value::List(items)) => "\\{items.len()} items",
    ///             Some(Value::Other(text)) => text,
    ///             Some(_) => "another type",
    ///             None => "missing",
    ///         }
    ///     }
    /// }
    ///
    /// [event]
    /// name = "Winter"
    /// start = 2026-12-19
    /// maps: List<string> = ["ice", "snow"]
    /// wait = 30s
    ///
    /// [status]
    /// title = ${ show(root.event.get("name")) } # "Winter"
    /// begins = ${ show(root.event.get("start")) } # "2026-12-19"
    /// arenas = ${ show(root.event.get("maps")) } # "2 items"
    /// pause = ${ show(root.event.get("wait")) } # "another type"
    /// prize = ${ show(root.event.get("prize")) } # "missing"
    /// ```
    ///
    /// A Java host never meets a `Value`. It reads each key with the getter of its type, and a key of unknown type with
    /// `getValue`, which returns a `XiniValue`.
    ///
    /// @see Section::get
    #[intrinsic]
    #[non_exhaustive]
    pub enum Value {
        Bool(bool), Int(long), UInt(u64), Float(double), Char(char), Text(string), Duration(duration), Size(size),
        List(List<Value>), Map(Map<string, Value>), Other(string),
    }
}
""";
    }

    // @formatter:on
}

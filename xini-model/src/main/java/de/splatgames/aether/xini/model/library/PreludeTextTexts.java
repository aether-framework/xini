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
final class PreludeTextTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeTextTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/text/char}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String charText() {
        return """
#xini 1.1
#module xini.prelude
//! Single characters.
//!
//! A [char] is one Unicode character. A text literal of one character, such as `"a"`, becomes a `char` where one is
//! expected.
//!
//! [char::is_digit], [char::is_alphabetic] and their relatives ask what kind of character it is. To check a whole
//! text, ask them for each of [string::chars].
//!
//! @author Erik Pförtner

script {
    /// One Unicode character.
    ///
    /// An emoji that is made of several characters does not fit.
    ///
    /// In a file declare the type: `sep: char = ';'`. Quotes are needed for a blank and for `"`, `'`, `[` and `{`:
    /// write `' '`, `'"'` or `"'"`. `"\\t"` is a tab. Without the type the value is a text. An empty value or one of
    /// two characters is an error.
    ///
    /// A script has no form of its own for a character: a text of one character in double quotes, such as `"a"`,
    /// becomes a `char` where one is expected, as in `let c: char = "a"` or in an arm of `match`. Next to `==` it
    /// stays a text, so compare with a variable or write `c.to_string() == "a"`.
    ///
    /// `==` tells upper and lower case apart, and `<` goes by the Unicode numbers: `Z` stands before `a`.
    ///
    /// `+` does not join characters. Write `"\\{a}\\{b}"`, or [Any::to_string]. [string::char_at] and [string::chars]
    /// take the characters out of a text, and [char::to] gives the number of one. No method turns a number into a
    /// character.
    ///
    /// Take a [string] for anything that may be longer or empty.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [import]
    /// separator: char = ';'
    /// row: string = "tea;4;12"
    /// cells = ${ self.row.split(self.separator.to_string()) } # ["tea", "4", "12"]
    /// ```
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [shop]
    /// code: string = "A7-20"
    /// digits = ${ self.code.chars().filter(|c| c.is_digit()).len() } # 3
    /// ```
    ///
    /// The host reads it as a `java.lang.Character`, with `get("import.separator", Character.class)`. A `Character`
    /// holds one UTF-16 unit, so an emoji such as `👍` does not fit into it; read that as a `String`.
    ///
    /// @see string
    #[intrinsic]
    pub type char;

    impl char {
        /// Returns whether the character is a letter of any script.
        ///
        /// Characters that Unicode counts as alphabetic are included, such as the Roman numeral `Ⅷ`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = 'ä'
        /// result = ${ self.c.is_alphabetic() } # true
        /// ```
        ///
        /// @return `true` for a letter
        /// @see char::is_alphanumeric
        #[intrinsic]
        fn is_alphabetic(self) -> bool;

        /// Returns whether the character is a decimal digit of any script.
        ///
        /// To accept only `0` to `9`, ask [char::is_ascii] as well.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = '7'
        /// result = ${ self.c.is_digit() } # true
        /// ```
        ///
        /// @return `true` for a digit
        /// @see char::is_alphanumeric
        #[intrinsic]
        fn is_digit(self) -> bool;

        /// Returns whether the character is a letter or a decimal digit of any script, as [char::is_alphabetic] and
        /// [char::is_digit] count them.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = '_'
        /// result = ${ self.c.is_alphanumeric() } # false
        /// ```
        ///
        /// @return `true` for a letter or a digit
        /// @see char::is_alphabetic
        /// @see char::is_digit
        #[intrinsic]
        fn is_alphanumeric(self) -> bool;

        /// Returns whether the character is a blank, a tab, a line break or another space of Unicode.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = ' '
        /// result = ${ self.c.is_whitespace() } # true
        /// ```
        ///
        /// @return `true` for white space
        #[intrinsic]
        fn is_whitespace(self) -> bool;

        /// Returns whether the character is one of the first 128 of Unicode, such as `a`, `7` or `;`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = 'ä'
        /// result = ${ self.c.is_ascii() } # false
        /// ```
        ///
        /// @return `true` for an ASCII character
        #[intrinsic]
        fn is_ascii(self) -> bool;

        /// Returns the character in upper case.
        ///
        /// A character without a single upper-case character, such as `ß`, stays as it is. [string::to_upper] gives
        /// `"SS"` for it.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = 'a'
        /// result = ${ self.c.to_upper() } # "A"
        /// ```
        ///
        /// @return the character in upper case
        /// @see char::to_lower
        #[intrinsic]
        fn to_upper(self) -> char;

        /// Returns the character in lower case.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = 'A'
        /// result = ${ self.c.to_lower() } # "a"
        /// ```
        ///
        /// @return the character in lower case
        /// @see char::to_upper
        #[intrinsic]
        fn to_lower(self) -> char;

        /// Returns the number of the character in Unicode, as a `u32`.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = 'A'
        /// result = ${ self.c.to<u32>() } # 65
        /// ```
        ///
        /// @return the number of the character
        /// @see char::try_to
        #[intrinsic]
        fn to<R: u32>(self) -> R;

        /// Returns the number of the character in Unicode, as [char::to] does. It is never [Option::None].
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// c: char = 'A'
        /// result = ${ self.c.try_to<u32>().is_some() } # true
        /// ```
        ///
        /// @return the number of the character
        /// @see char::to
        #[intrinsic]
        fn try_to<R: u32>(self) -> R?;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/text/path}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String pathText() {
        return """
#xini 1.1
#module xini.prelude
//! Paths of the file system.
//!
//! A path is kept as it was written. Nothing here looks at the disk, so a path in a file says nothing about whether
//! the file exists.
//!
//! Scripts cannot open, read or list files. They can only turn a path into a text.
//!
//! @author Erik Pförtner

script {
    /// A path of the file system, kept as written.
    ///
    /// It is never empty, and nothing checks whether it exists.
    ///
    /// Declare the type: `home: path = /srv/app`. Quotes are needed for blanks at the ends, for a `#` or `;` after a
    /// blank, and when it begins with `[`, `{` or a quote. Write a Windows path in single quotes, `'C:\\srv\\new'`,
    /// because double quotes read `\\n` as a line break.
    ///
    /// Nothing is made absolute or shortened, and `~` and `..` stay as they are. Two paths are equal when their texts
    /// are: `/srv/app` and `/srv/app/` differ.
    ///
    /// A script can compare two paths with `==` and turn one into a text with [Any::to_string] or \
`"\\{self.home}/log"`.
    /// It cannot make a path, so a computed path is a [string].
    ///
    /// Take [uri] for an address with a scheme, such as `https:`.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// home: path = /srv/app
    /// log = ${ "\\{self.home}/log/web.log" } # "/srv/app/log/web.log"
    /// ```
    ///
    /// The host reads it as a `java.nio.file.Path`, with `get("server.home", Path.class)`. Whether a relative path
    /// starts at the right folder is up to the host.
    ///
    /// @see uri
    /// @see string
    #[intrinsic]
    pub type path;
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/text/string}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String stringText() {
        return """
#xini 1.1
#module xini.prelude
//! Text.
//!
//! A text never changes: every method returns a new value and leaves the old one as it is. Positions count Unicode
//! characters from `0`.
//!
//! To look into a text, begin with [string::contains], [string::starts_with] and [string::find]. [string::split] and
//! [List::join] take a text apart and put it together again, [string::trim] removes blanks at its ends, and
//! [string::parse] reads a number or another value out of it.
//!
//! [string::char_at] and [string::find] return [Option::None] when there is nothing to return, and [string::substring]
//! traps with `XINI3004` on a position outside the text.
//!
//! @author Erik Pförtner

script {
    /// A text: a sequence of Unicode characters that never changes.
    ///
    /// A file writes it in one of these forms:
    ///
    /// - `Main server` is bare text. It ends with the line, or before a `#` or `;` after a word and a blank.
    /// - `"a\\tb"` stands on one line and reads escapes: `\\n`, `\\t`, `\\"`, `\\\\`, `\\u{20AC}` and a few more.
    /// - `'C:\\new'` stands on one line and keeps every backslash. It suits paths and patterns.
    /// - `""\"` and `'''` hold several lines, the first form with escapes and the second without.
    ///
    /// Bare text loses the blanks at its ends. Quotes are needed to keep them, and for a text that begins with a
    /// quote, `[` or `{`. Declare the type, as in `version: string = 1.10`: without it `1.10` is a number, `true` a
    /// [bool] and `5s` a duration.
    ///
    /// The text of a block begins on the line after the opening mark, and the indentation that its lines share is
    /// removed. With the closing mark on a line of its own the text ends with a line break; directly behind the last
    /// word it does not.
    ///
    /// A script takes only the quoted forms. There `"port \\{self.port}"` and a `""\"` block insert a value, which
    /// `'...'` does not. Inside a quoted text `${ }` is ordinary text, and in a file `\\{` is an error.
    ///
    /// [string::len] and every position count Unicode characters, not bytes and not what the eye takes for one sign:
    /// `"👍🏽"` has the length 2. There is no `s[0]`; use [string::char_at] or [string::substring].
    ///
    /// `==` compares character by character, so `"Web"` and `"web"` differ, and so do two spellings of `é` in
    /// Unicode. `<` and [List::sorted] go by the Unicode numbers: `"B"` stands before `"a"`, and `"10"` before `"9"`.
    ///
    /// `+` joins two texts. For any other value use `\\{ }` or its [Any::to_string]. Lists, maps and optionals have no
    /// text of their own.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// host: string = example.org
    /// port: int = 8080
    /// log: string = 'C:\\logs\\new'
    /// url = ${ "https://\\{self.host}:\\{self.port}" } # "https://example.org:8080"
    /// file = ${ self.log + "\\\\web.log" } # "C:\\\\logs\\\\new\\\\web.log"
    /// ```
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [shop]
    /// tags: string = "sale, new,summer"
    /// list = ${ self.tags.split(",").map(|t| t.trim()) } # ["sale", "new", "summer"]
    /// line = ${ self.list.join(" | ") } # "sale | new | summer"
    /// ```
    ///
    /// The host reads it as a `java.lang.String`, with `getString`. Java counts UTF-16 units, so its `length()` can
    /// be larger.
    ///
    /// @see char
    /// @see List::join
    /// @see path
    #[intrinsic]
    pub type string;

    impl string {
        /// Returns the number of characters.
        ///
        /// A character is a Unicode scalar value. Some emoji count as several: `"👍"` has the length 1, `"👍🏽"` the
        /// length 2. Blanks and line breaks count as well.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.len() } # 5
        /// ```
        ///
        /// @return the number of characters
        #[intrinsic]
        fn len(self) -> int;

        /// Returns whether the text has no characters.
        ///
        /// A text of blanks is not empty. Ask `s.trim().is_empty()` to count it as empty too.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = ""
        /// result = ${ self.s.is_empty() } # true
        /// ```
        ///
        /// @return `true` for `""`
        #[intrinsic]
        fn is_empty(self) -> bool;

        /// Returns the character at position `i`, or [Option::None] when the text has no such position.
        ///
        /// A negative position gives [Option::None]; it does not count from the end.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.char_at(1).unwrap_or("?") } # "e"
        /// ```
        ///
        /// @param i the position, counted from `0`
        /// @return the character, or [Option::None]
        /// @see string::chars
        #[intrinsic]
        fn char_at(self, i: int) -> char?;

        /// Returns the characters as a list.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.chars().len() } # 5
        /// ```
        ///
        /// @return a new list of the characters, in order
        /// @see string::char_at
        #[intrinsic]
        fn chars(self) -> List<char>;

        /// Returns the characters from position `start` up to, but not including, position `end`.
        ///
        /// Equal positions give `""`. For the rest of a text, take [string::len] as `end`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.substring(1, 3) } # "el"
        /// ```
        ///
        /// @param start the position of the first character taken
        /// @param end the position after the last character taken
        /// @return the part of the text
        /// @trap XINI3004 when `end` lies outside `0` to the length, or `start` outside `0` to `end`
        #[intrinsic]
        fn substring(self, start: int, end: int) -> string;

        /// Returns whether the text contains `s`. Every text contains `""`.
        ///
        /// Upper and lower case differ. Call [string::to_lower] on both texts to ignore the case.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.contains("ell") } # true
        /// ```
        ///
        /// @param s the text to look for
        /// @return `true` when `s` occurs
        /// @see string::find
        #[intrinsic]
        fn contains(self, s: string) -> bool;

        /// Returns whether the text begins with `s`. Every text begins with `""`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.starts_with("He") } # true
        /// ```
        ///
        /// @param s the text to look for
        /// @return `true` when `s` stands at the start
        /// @see string::ends_with
        #[intrinsic]
        fn starts_with(self, s: string) -> bool;

        /// Returns whether the text ends with `s`. Every text ends with `""`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.ends_with("lo") } # true
        /// ```
        ///
        /// @param s the text to look for
        /// @return `true` when `s` stands at the end
        /// @see string::starts_with
        #[intrinsic]
        fn ends_with(self, s: string) -> bool;

        /// Returns the position at which `s` occurs first, or [Option::None] when it does not occur.
        ///
        /// `""` is found at position `0`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.find("l").unwrap_or(-1) } # 2
        /// ```
        ///
        /// @param s the text to look for
        /// @return the position, counted from `0`, or [Option::None]
        /// @see string::contains
        #[intrinsic]
        fn find(self, s: string) -> int?;

        /// Returns whether the whole text matches `pattern`.
        ///
        /// In a pattern `*` stands for any text, `?` for one character and `[a-z_]` for one of the listed characters.
        /// `[*]` matches a star itself. Upper and lower case differ, and `*` matches `/` and the empty text as well.
        ///
        /// Cost: steps (1 + units of the text) * (1 + units of the pattern); allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "api.example.org"
        /// result = ${ self.s.matches_glob("*.example.org") } # true
        /// ```
        ///
        /// @param pattern the pattern
        /// @return `true` when the whole text matches
        /// @trap XINI3009 when the pattern is malformed, such as `[` without `]` or `[z-a]`, or negates a class, as
        /// `[!a]` and `[^a]` do
        #[intrinsic]
        fn matches_glob(self, pattern: string) -> bool;

        /// Returns the text with every occurrence of `from` replaced by `to`.
        ///
        /// It searches from left to right and goes on behind each match, so `"aaa".replace("aa", "b")` gives `"ba"`. An
        /// empty `to` removes every occurrence, and a text without `from` stays as it is.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.replace("l", "L") } # "HeLLo"
        /// ```
        ///
        /// @param from the text to look for
        /// @param to the text to put in its place
        /// @return the new text
        /// @trap XINI3009 when `from` is empty
        /// @see string::find
        #[intrinsic]
        fn replace(self, from: string, to: string) -> string;

        /// Returns the text without white space at both ends.
        ///
        /// White space is every character for which [char::is_whitespace] is `true`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "  a b  "
        /// result = ${ self.s.trim() } # "a b"
        /// ```
        ///
        /// @return the text without white space at its ends
        /// @see char::is_whitespace
        /// @see string::trim_start
        /// @see string::trim_end
        #[intrinsic]
        fn trim(self) -> string;

        /// Returns the text without the white space at its start.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "  a  "
        /// result = ${ self.s.trim_start() } # "a  "
        /// ```
        ///
        /// @return the text without white space at its start
        /// @see string::trim
        #[intrinsic]
        fn trim_start(self) -> string;

        /// Returns the text without the white space at its end.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "  a  "
        /// result = ${ self.s.trim_end() } # "  a"
        /// ```
        ///
        /// @return the text without white space at its end
        /// @see string::trim
        #[intrinsic]
        fn trim_end(self) -> string;

        /// Returns the text in upper case, by the rules of Unicode and not of a language.
        ///
        /// The result can be longer: `"ß"` becomes `"SS"`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.to_upper() } # "HELLO"
        /// ```
        ///
        /// @return the text in upper case
        /// @see string::to_lower
        #[intrinsic]
        fn to_upper(self) -> string;

        /// Returns the text in lower case, by the rules of Unicode and not of a language.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "Hello"
        /// result = ${ self.s.to_lower() } # "hello"
        /// ```
        ///
        /// @return the text in lower case
        /// @see string::to_upper
        #[intrinsic]
        fn to_lower(self) -> string;

        /// Returns the text `n` times in a row.
        ///
        /// Cost: steps 1 + result length; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "ab"
        /// result = ${ self.s.repeat(3) } # "ababab"
        /// ```
        ///
        /// @param n how often
        /// @return the repeated text, `""` for `0`
        /// @trap XINI3009 when `n` is negative
        #[intrinsic]
        fn repeat(self, n: int) -> string;

        /// Puts `fill` in front of the text until it has `n` characters.
        ///
        /// A text that is long enough stays as it is, so it is never cut. That includes a negative `n`.
        ///
        /// Cost: steps 1 + result length; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "7"
        /// result = ${ self.s.pad_start(3, "0") } # "007"
        /// ```
        ///
        /// @param n the length to reach
        /// @param fill the character to add
        /// @return a text of at least `n` characters
        /// @see string::pad_end
        #[intrinsic]
        fn pad_start(self, n: int, fill: char) -> string;

        /// Puts `fill` behind the text until it has `n` characters.
        ///
        /// A text that is long enough stays as it is, so it is never cut. That includes a negative `n`.
        ///
        /// Cost: steps 1 + result length; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "7"
        /// result = ${ self.s.pad_end(3, ".") } # "7.."
        /// ```
        ///
        /// @param n the length to reach
        /// @param fill the character to add
        /// @return a text of at least `n` characters
        /// @see string::pad_start
        #[intrinsic]
        fn pad_end(self, n: int, fill: char) -> string;

        /// Cuts the text at every `sep` and returns the parts without it.
        ///
        /// Two separators in a row give an empty part between them, and one at the start or end an empty part there. An
        /// empty text gives one empty part. Blanks around a part stay; remove them with `.map(|p| p.trim())`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + elements + UTF-16 length of the elements.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "a,b,,c"
        /// result = ${ self.s.split(",") } # ["a", "b", "", "c"]
        /// ```
        ///
        /// @param sep the text to cut at
        /// @return a new list with at least one part
        /// @trap XINI3009 when `sep` is empty
        /// @see List::join
        /// @see string::lines
        #[intrinsic]
        fn split(self, sep: string) -> List<string>;

        /// Returns the lines of the text, without their line breaks.
        ///
        /// A line ends with `\\n` or `\\r\\n`. A line break at the end of the text starts no further line, and an empty
        /// text has no lines.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + elements + UTF-16 length of the elements.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "a\\nb"
        /// result = ${ self.s.lines() } # ["a", "b"]
        /// ```
        ///
        /// @return a new list of the lines
        /// @see string::split
        #[intrinsic]
        fn lines(self) -> List<string>;

        /// Reads the text as a value of the type `R`.
        ///
        /// `R` is an integer type, [float], [double], [bool], [char], [duration], [size] or a quantity type. The text
        /// must be written as a file would write it for a key of that type, a character without quotes. Nothing is
        /// trimmed or repaired, and a number outside the range of `R` gives [Result::Err]. So does a text of more than
        /// 4096 UTF-16 units.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 2 + UTF-16 length of an error.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// s: string = "8080"
        /// result = ${ self.s.parse<int>().unwrap_or(0) } # 8080
        /// ```
        ///
        /// @return [Result::Ok] with the value, or [Result::Err] with the reason
        #[intrinsic]
        fn parse<R: parsable>(self) -> Result<R, string>;
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/text/uri}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String uriText() {
        return """
#xini 1.1
#module xini.prelude
//! Addresses.
//!
//! The form is checked when the file loads, and the address is kept as it was written. Nothing connects to it.
//!
//! A script cannot take an address apart. The host can, with the methods of `java.net.URI`.
//!
//! @author Erik Pförtner

script {
    /// An address such as `https://example.org/a` or `mailto:admin@example.org`, kept as written.
    ///
    /// Nothing connects to it.
    ///
    /// Declare the type: `site: uri = https://example.org/a`. Without it the value is a text and nothing checks it.
    ///
    /// Its form is checked when the file loads. It follows RFC 3986, but letters such as `ä` are allowed too. A blank
    /// must be written as `%20`. A relative address such as `img/logo.png` is valid, and so is `""`.
    ///
    /// Two addresses are equal when their texts are, so `http://example.org` and `HTTP://example.org` differ.
    ///
    /// A script can compare two addresses with `==` and turn one into a text with [Any::to_string] or
    /// `"\\{self.site}/b"`. It cannot make an address, so a computed one is a [string].
    ///
    /// Take [path] for a file on the machine.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [shop]
    /// site: uri = https://example.org
    /// cart = ${ "\\{self.site}/cart" } # "https://example.org/cart"
    /// ```
    ///
    /// The host reads it as a `java.net.URI`, with `get("shop.site", URI.class)`.
    ///
    /// @see path
    /// @see string
    #[intrinsic]
    pub type uri;
}
""";
    }

    // @formatter:on
}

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
//! A `char` is one Unicode character. A text literal of one character, such as `"a"`, becomes a `char` where one is
//! expected.
//!
//! @author Erik Pförtner

script {
    /// One Unicode character. An emoji that is made of several characters does not fit.
    ///
    /// A script has no form of its own for a character: a text of one character in double quotes, such as `"a"`,
    /// becomes a `char` where one is expected.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// sep: char = ';'
    /// text = ${ self.sep.to_string() } # ";"
    /// ```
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
        #[intrinsic]
        fn to<R: u32>(self) -> R;

        /// Returns the number of the character in Unicode, as [char::to] does. It is never `None`.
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
//! @author Erik Pförtner

script {
    /// A path of the file system, kept as written. It is never empty. Nothing checks whether it exists.
    ///
    /// Two paths are equal when their texts are: `/srv/app` and `/srv/app/` differ.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// home: path = "/srv/app"
    /// text = ${ self.home.to_string() } # "/srv/app"
    /// ```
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
//! A text never changes: every method returns a new value. Positions count Unicode characters from `0`.
//! [string::char_at] and [string::find] return `None` when there is nothing to return, and [string::substring] traps
//! with `XINI3004` on a position outside the text.
//!
//! @author Erik Pförtner

script {
    /// A text: a sequence of Unicode characters that never changes.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// host: string = "example.org"
    /// url = ${ "https://\\{self.host}" } # "https://example.org"
    /// ```
    #[intrinsic]
    pub type string;

    impl string {
        /// Returns the number of characters.
        ///
        /// A character is a Unicode scalar value. Some emoji count as several: `"👍"` has the length 1, `"👍🏽"` the
        /// length 2.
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

        /// Returns the character at position `i`, or `None` when the text has no such position.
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
        /// @return the character, or `None`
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
        #[intrinsic]
        fn chars(self) -> List<char>;

        /// Returns the characters from position `start` up to, but not including, position `end`.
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
        #[intrinsic]
        fn ends_with(self, s: string) -> bool;

        /// Returns the position at which `s` occurs first, or `None` when it does not occur.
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
        /// @return the position, counted from `0`, or `None`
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
        /// It searches from left to right and goes on behind each match, so `"aaa".replace("aa", "b")` gives `"ba"`.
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
        /// A text that is long enough stays as it is.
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
        #[intrinsic]
        fn pad_start(self, n: int, fill: char) -> string;

        /// Puts `fill` behind the text until it has `n` characters.
        ///
        /// A text that is long enough stays as it is.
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
        #[intrinsic]
        fn pad_end(self, n: int, fill: char) -> string;

        /// Cuts the text at every `sep` and returns the parts without it.
        ///
        /// Two separators in a row give an empty part between them, and one at the start or end an empty part there. An
        /// empty text gives one empty part.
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
        #[intrinsic]
        fn lines(self) -> List<string>;

        /// Reads the text as a value of the type `R`.
        ///
        /// `R` is an integer type, `float`, `double`, `bool`, `char`, `duration`, `size` or a quantity type. The text
        /// must be written as a file would write it for a key of that type, a character without quotes. Nothing is
        /// trimmed or repaired, and a number outside the range of `R` gives `Err`. So does a text of more than 4096
        /// UTF-16 units.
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
        /// @return `Ok` with the value, or `Err` with the reason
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
//! @author Erik Pförtner

script {
    /// An address such as `https://example.org/a` or `mailto:admin@example.org`, kept as written. Nothing connects to
    /// it.
    ///
    /// Its form is checked when the file loads. It follows RFC 3986, but letters such as `ä` are allowed too. A
    /// relative address such as `img/logo.png` is valid, and so is an empty one.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [demo]
    /// site: uri = "https://example.org/a"
    /// text = ${ self.site.to_string() } # "https://example.org/a"
    /// ```
    #[intrinsic]
    pub type uri;
}
""";
    }

    // @formatter:on
}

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
final class PreludeCollectionsTexts {

    /**
     * Rejects instantiation.
     *
     * @throws AssertionError always
     */
    private PreludeCollectionsTexts() {
        throw new AssertionError("no instances");
    }

    // @formatter:off

    /**
     * Returns the text of {@code xini:prelude/collections/list}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String listText() {
        return """
#xini 1.1
#module xini.prelude
//! Methods of `List<T>`.
//!
//! [List::push], [List::insert] and [List::remove] change the list that a `let mut` variable holds. A copy taken
//! before stays as it was. Every other method leaves the list as it is and returns a new value.
//!
//! Three groups cover most work: [List::filter], [List::map] and [List::sorted] make a new list, [List::fold],
//! [List::sum] and [List::join] make one value of it, and [List::find], [List::any] and [List::contains] ask a
//! question about it.
//!
//! Some methods take a function. They call it in the order of the elements, and a trap in it stops the script.
//!
//! [List::get], [List::first] and [List::last] return [Option::None] when there is no element. `xs[i]` traps instead.
//!
//! @author Erik Pförtner

script {
    /// Values of one type in a fixed order, counted from `0`.
    ///
    /// A file writes a list in brackets, with commas between the elements: `[80, 443]`. It may span several lines,
    /// hold comments and end with a comma. Texts need quotes, and every element has the same type; whole and decimal
    /// numbers together become [double]. Write the type of an empty list, `ports: List<int> = []`: without it a file
    /// takes `[]` for a list of texts, and a script reports an error.
    ///
    /// The order is the one you write, and a value may occur more than once. [List::sorted] gives a sorted copy. No
    /// method removes duplicates.
    ///
    /// `xs[0]` reads an element and traps with `XINI3004` when there is none at that position. [List::get] gives
    /// [Option::None] instead. Negative positions do not count from the end; use [List::last].
    ///
    /// `for x in xs { }` walks the elements, and `for (i, x) in xs.enumerate() { }` their positions as well. The loop
    /// walks the list as it was at the start, even when its body changes the variable.
    ///
    /// A list is a value of its own. `let mut b = a` gives a second list, and `b.push(1)` or `b[0] = 1` leaves `a` as
    /// it was. Only a `let mut` variable can change; the value of a key cannot.
    ///
    /// Two lists are equal when they have the same length and equal elements at every position. There is no `<` for
    /// lists.
    ///
    /// Take a [Map] to find values by a name.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [server]
    /// ports: List<int> = [8080, 443, 8443]
    /// first = ${ self.ports[0] } # 8080
    /// secure = ${ self.ports.filter(|p| p != 8080).sorted() } # [443, 8443]
    /// text = ${ self.ports.map(|p| p.to_string()).join(", ") } # "8080, 443, 8443"
    /// ```
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [game]
    /// maps: List<string> = ["harbour", "castle"]
    /// rotation = ${ let mut all = self.maps; all.push("desert"); all } # ["harbour", "castle", "desert"]
    /// count = ${ self.maps.len() } # 2
    /// ```
    ///
    /// The host reads it as a `java.util.List` that cannot be changed, with `getList("server.ports", Integer.class)`.
    ///
    /// @see Map
    /// @see string::split
    #[intrinsic]
    pub type List<T>;

    impl<T> List<T> {
        /// Returns the number of elements.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// count = ${ self.ports.len() } # 2
        /// ```
        ///
        /// @return the number of elements, `0` for an empty list
        #[intrinsic]
        fn len(self) -> int;

        /// Returns whether the list has no elements.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = []
        /// none = ${ self.hosts.is_empty() } # true
        /// ```
        ///
        /// @return `true` when the list is empty
        #[intrinsic]
        fn is_empty(self) -> bool;

        /// Returns the element at position `i`, or [Option::None] when the list has no such position.
        ///
        /// Use `xs[i]` when a missing position is a mistake: it traps where `get` gives [Option::None]. A negative
        /// position gives `None` too.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// second = ${ self.ports.get(1).unwrap_or(0) } # 443
        /// tenth = ${ self.ports.get(9).unwrap_or(0) } # 0
        /// ```
        ///
        /// @param i the position, counted from `0`
        /// @return the element, or [Option::None] when `i` is negative or not below the length
        /// @see List::first
        #[intrinsic]
        fn get(self, i: int) -> T?;

        /// Returns the first element, or [Option::None] when the list is empty.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// main = ${ self.ports.first().unwrap_or(0) } # 80
        /// ```
        ///
        /// @return the first element, or [Option::None]
        #[intrinsic]
        fn first(self) -> T?;

        /// Returns the last element, or [Option::None] when the list is empty.
        ///
        /// Cost: steps 1; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// spare = ${ self.ports.last().unwrap_or(0) } # 443
        /// ```
        ///
        /// @return the last element, or [Option::None]
        #[intrinsic]
        fn last(self) -> T?;

        /// Returns whether an element equals `x`.
        ///
        /// Elements are compared with `==`, so `NaN` is never found and `-0.0` finds `0.0`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// secure = ${ self.ports.contains(443) } # true
        /// ```
        ///
        /// @param x the value to look for
        /// @return `true` when an element equals `x`
        /// @see List::index_of
        #[intrinsic]
        fn contains(self, x: T) -> bool where T: equal;

        /// Returns the position of the first element that equals `x`, or [Option::None] when there is none.
        ///
        /// Elements are compared with `==`, as [List::contains] compares them.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443, 80]
        /// at = ${ self.ports.index_of(443).unwrap_or(-1) } # 1
        /// ```
        ///
        /// @param x the value to look for
        /// @return the position, counted from `0`, or [Option::None]
        /// @see List::contains
        /// @see List::find
        #[intrinsic]
        fn index_of(self, x: T) -> int? where T: equal;

        /// Returns the first element for which `p` is `true`, or [Option::None] when there is none.
        ///
        /// Calls `p` for the elements in order and stops at the first match.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 8080, 9090]
        /// open = ${ self.ports.find(|p| p >= 1024).unwrap_or(0) } # 8080
        /// ```
        ///
        /// @param p the condition
        /// @return the first matching element, or [Option::None]
        /// @see List::filter
        /// @see List::index_of
        #[intrinsic]
        fn find(self, p: fn(T) -> bool) -> T?;

        /// Returns whether `p` is `true` for at least one element.
        ///
        /// Calls `p` in order and stops at the first `true`. An empty list gives `false`.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 8080]
        /// privileged = ${ self.ports.any(|p| p < 1024) } # true
        /// ```
        ///
        /// @param p the condition
        /// @return `true` when an element satisfies `p`
        /// @see List::all
        #[intrinsic]
        fn any(self, p: fn(T) -> bool) -> bool;

        /// Returns whether `p` is `true` for every element.
        ///
        /// Calls `p` in order and stops at the first `false`. An empty list gives `true`.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [8080, 9090]
        /// unprivileged = ${ self.ports.all(|p| p >= 1024) } # true
        /// ```
        ///
        /// @param p the condition
        /// @return `true` when no element fails `p`
        /// @see List::any
        #[intrinsic]
        fn all(self, p: fn(T) -> bool) -> bool;

        /// Returns the elements for which `p` is `true`, in their order.
        ///
        /// Calls `p` once for each element. When none matches, the result is an empty list.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 8080, 9090]
        /// open = ${ self.ports.filter(|p| p >= 1024) } # [8080, 9090]
        /// ```
        ///
        /// @param p the condition
        /// @return a new list with the matching elements
        /// @see List::find
        #[intrinsic]
        fn filter(self, p: fn(T) -> bool) -> List<T>;

        /// Returns the first `n` elements, or the whole list when it has fewer.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = ["a", "b", "c"]
        /// two = ${ self.hosts.take(2) } # ["a", "b"]
        /// ```
        ///
        /// @param n how many elements to keep
        /// @return a new list with at most `n` elements
        /// @trap XINI3009 when `n` is negative
        /// @see List::skip
        /// @see List::slice
        #[intrinsic]
        fn take(self, n: int) -> List<T>;

        /// Returns the elements after the first `n`, or an empty list when it has no more than `n`.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = ["a", "b", "c"]
        /// rest = ${ self.hosts.skip(1) } # ["b", "c"]
        /// ```
        ///
        /// @param n how many elements to leave out
        /// @return a new list without the first `n` elements
        /// @trap XINI3009 when `n` is negative
        /// @see List::take
        /// @see List::slice
        #[intrinsic]
        fn skip(self, n: int) -> List<T>;

        /// Returns the elements from position `start` up to, but not including, position `end`.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = ["a", "b", "c", "d"]
        /// middle = ${ self.hosts.slice(1, 3) } # ["b", "c"]
        /// ```
        ///
        /// @param start the position of the first element taken
        /// @param end the position after the last element taken
        /// @return a new list with `end - start` elements
        /// @trap XINI3004 when `end` lies outside `0` to the length, or `start` outside `0` to `end`
        /// @see List::take
        /// @see List::skip
        #[intrinsic]
        fn slice(self, start: int, end: int) -> List<T>;

        /// Returns the elements of this list followed by those of `other`.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// base: List<int> = [80]
        /// extra: List<int> = [8080, 9090]
        /// every = ${ self.base.concat(self.extra) } # [80, 8080, 9090]
        /// ```
        ///
        /// @param other the list to append
        /// @return a new list with the elements of both
        /// @see List::push
        #[intrinsic]
        fn concat(self, other: List<T>) -> List<T>;

        /// Returns the elements in reverse order.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// back = ${ self.ports.reverse() } # [443, 80]
        /// ```
        ///
        /// @return a new list, last element first
        #[intrinsic]
        fn reverse(self) -> List<T>;

        /// Returns the elements in ascending order.
        ///
        /// Equal elements keep their order. Texts are sorted by the Unicode numbers of their characters, so `"B"`
        /// stands before `"a"`. On floats `-0.0` stands before `0.0` and `NaN` at the end.
        ///
        /// Cost: steps 1 + (n + UTF-16 units of strings) * ceil(log2 n); allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [443, 80, 8080]
        /// up = ${ self.ports.sorted() } # [80, 443, 8080]
        /// ```
        ///
        /// @return a new, sorted list
        /// @see List::sorted_by_key
        #[intrinsic]
        fn sorted(self) -> List<T> where T: ord;

        /// Returns the elements in ascending order of the key that `f` gives for each.
        ///
        /// Calls `f` once for each element. Elements with equal keys keep their order. To sort in descending order,
        /// negate a key with a sign, as in `|h| -h.len()`.
        ///
        /// Cost: steps 1 + n + function calls + (n + UTF-16 units of string keys) * ceil(log2 n); allocation 1 +
        /// elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = ["gamma", "pi", "eta"]
        /// short_first = ${ self.hosts.sorted_by_key(|h| h.len()) } # ["pi", "eta", "gamma"]
        /// ```
        ///
        /// @param f gives the key of an element
        /// @return a new, sorted list
        /// @see List::sorted
        #[intrinsic]
        fn sorted_by_key<U: ord>(self, f: fn(T) -> U) -> List<T>;

        /// Returns pairs of the elements at equal positions of both lists.
        ///
        /// The result is as long as the shorter list; the rest of the longer one is left out.
        ///
        /// Cost: steps 1 + result length; allocation 1 + 4 per element of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = ["a", "b"]
        /// ports: List<int> = [80, 443]
        /// urls = ${ self.hosts.zip(self.ports).map(|e| "\\{e.0}:\\{e.1}") } # ["a:80", "b:443"]
        /// ```
        ///
        /// @param other the list that gives the second part of each pair
        /// @return a new list of pairs
        #[intrinsic]
        fn zip<U>(self, other: List<U>) -> List<(T, U)>;

        /// Returns each element with its position, counted from `0`.
        ///
        /// Cost: steps 1 + result length; allocation 1 + 4 per element of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = ["a", "b"]
        /// named = ${ self.hosts.enumerate().map(|e| "\\{e.0}=\\{e.1}") } # ["0=a", "1=b"]
        /// ```
        ///
        /// @return a new list of pairs of position and element
        /// @see List::zip
        #[intrinsic]
        fn enumerate(self) -> List<(int, T)>;

        /// Returns the results of calling `f` for every element, in order.
        ///
        /// The result is as long as this list, and its elements may have another type.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// shifted = ${ self.ports.map(|p| p + 8000) } # [8080, 8443]
        /// ```
        ///
        /// @param f gives the new element for an old one
        /// @return a new list of the same length
        /// @see List::flat_map
        #[intrinsic]
        fn map<U>(self, f: fn(T) -> U) -> List<U>;

        /// Calls `f` for every element and returns the elements of all the lists it gives, in order.
        ///
        /// An empty list from `f` leaves the element out, so one call can both change elements and drop some.
        ///
        /// Cost: steps 1 + elements walked + function calls + elements of the returned lists; allocation 1 + elements
        /// of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 90]
        /// pairs = ${ self.ports.flat_map(|p| [p, p + 1]) } # [80, 81, 90, 91]
        /// ```
        ///
        /// @param f gives a list for an element
        /// @return a new list with the elements of every list `f` returned
        /// @see List::map
        #[intrinsic]
        fn flat_map<U>(self, f: fn(T) -> List<U>) -> List<U>;

        /// Combines the elements into one value.
        ///
        /// Starts with `init` and replaces it by `f(value, element)` for each element in order. An empty list gives
        /// `init`.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// weights: List<int> = [2, 3, 4]
        /// total = ${ self.weights.fold(1, |acc, w| acc * w) } # 24
        /// ```
        ///
        /// @param init the first value
        /// @param f combines the value so far with the next element
        /// @return the last value
        /// @see List::sum
        #[intrinsic]
        fn fold<U>(self, init: U, f: fn(U, T) -> U) -> U;

        /// Returns the sum of the elements. An empty list gives `0`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// sizes: List<int> = [1, 2, 3]
        /// total = ${ self.sizes.sum() } # 6
        /// ```
        ///
        /// @return the sum, in the type of the elements
        /// @trap XINI3001 when a sum of integers leaves the range of their type on the way, even if the total fits
        /// @see List::fold
        /// @see List::product
        #[intrinsic]
        fn sum(self) -> T where T: numeric;

        /// Returns the product of the elements. An empty list gives `1`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// sizes: List<int> = [2, 3, 4]
        /// total = ${ self.sizes.product() } # 24
        /// ```
        ///
        /// @return the product, in the type of the elements
        /// @trap XINI3001 when a product of integers leaves the range of their type on the way, even if the
        /// total fits
        /// @see List::fold
        /// @see List::sum
        #[intrinsic]
        fn product(self) -> T where T: numeric;

        /// Returns the smallest element, or [Option::None] when the list is empty.
        ///
        /// On floats a `NaN` element gives `NaN`, as the function [min()] does.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [443, 80]
        /// low = ${ self.ports.min().unwrap_or(0) } # 80
        /// ```
        ///
        /// @return the smallest element, or [Option::None]
        #[intrinsic]
        fn min(self) -> T? where T: ord;

        /// Returns the largest element, or [Option::None] when the list is empty.
        ///
        /// On floats a `NaN` element gives `NaN`, as the function [max()] does.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [443, 80]
        /// high = ${ self.ports.max().unwrap_or(0) } # 443
        /// ```
        ///
        /// @return the largest element, or [Option::None]
        #[intrinsic]
        fn max(self) -> T? where T: ord;

        /// Returns the strings in order as one string, with `sep` between them. An empty list gives `""`.
        ///
        /// It works on a `List<string>` only. Turn other elements into texts first: `xs.map(|x| x.to_string())`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation UTF-16 length of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// hosts: List<string> = ["a", "b", "c"]
        /// line = ${ self.hosts.join(", ") } # "a, b, c"
        /// ```
        ///
        /// @param sep the text between two elements
        /// @return the joined text
        /// @see string::split
        #[intrinsic]
        fn join(self, sep: string) -> string where T: string;

        /// Appends `x` to the list that a `let mut` variable holds.
        ///
        /// Cost: steps 1; allocation min(16, 1 + size) per container on the path.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443]
        /// more = ${ let mut xs = self.ports; xs.push(8080); xs } # [80, 443, 8080]
        /// ```
        ///
        /// @param x the element to append
        /// @see List::concat
        /// @see List::insert
        #[intrinsic]
        fn push(mut self, x: T);

        /// Inserts `x` at position `i` of the list that a `let mut` variable holds and moves the later elements up.
        ///
        /// A position equal to the length appends `x`.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation min(16, 1 + size) per container on the path +
        /// elements moved.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 8080]
        /// more = ${ let mut xs = self.ports; xs.insert(1, 443); xs } # [80, 443, 8080]
        /// ```
        ///
        /// @param i the position of the new element
        /// @param x the element to insert
        /// @trap XINI3004 when `i` lies outside `0` to the length
        /// @see List::push
        #[intrinsic]
        fn insert(mut self, i: int, x: T);

        /// Removes the element at position `i` from the list that a `let mut` variable holds and moves the later
        /// elements down.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation min(16, 1 + size) per container on the path +
        /// elements moved.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// ports: List<int> = [80, 443, 8080]
        /// fewer = ${ let mut xs = self.ports; xs.remove(1); xs } # [80, 8080]
        /// ```
        ///
        /// @param i the position of the element to remove
        /// @trap XINI3004 when the list has no position `i`
        #[intrinsic]
        fn remove(mut self, i: int);
    }
}
""";
    }

    /**
     * Returns the text of {@code xini:prelude/collections/map}.
     *
     * @return the text, with lines that end in U+000A
     */
    @NotNull
    static String mapText() {
        return """
#xini 1.1
#module xini.prelude
//! Maps from keys to values.
//!
//! A map keeps the order in which its keys were added. [Map::insert] and [Map::remove] change the map itself, and the
//! variable must be declared `let mut`; a copy taken before stays as it was. Every other method leaves the map as it
//! is.
//!
//! [Map::get] returns [Option::None] for a missing key, while `m[k]` traps. [Map::keys], [Map::values] and
//! [Map::entries] turn a map into a list, which has the methods for sorting and searching. [Map::merge] lays one map
//! over another, such as own settings over defaults.
//!
//! @author Erik Pförtner

script {
    /// Values that are found by a key.
    ///
    /// Each key occurs once, and the entries keep the order in which they were added.
    ///
    /// A file writes a map in braces: `{ web = 100, "api.v2" = 20 }`. The keys are texts, and one that is no plain
    /// name needs quotes. A key that occurs twice is an error. Write the type of an empty map: `{}` without one
    /// becomes a `Map<string, string>`.
    ///
    /// A script writes `["web": 100, "api": 20]`, and `[:]` for an empty map, which needs a type as well. When a key
    /// occurs twice there, the last value counts. Keys in a script may also be integers, [bool], characters,
    /// durations, sizes, quantity types and enums without fields. Such a map stays inside the script: the value of a
    /// key needs texts as keys.
    ///
    /// Keys are compared exactly, so `"web"` and `"Web"` are two keys.
    ///
    /// `m["web"]` reads a value and traps with `XINI3005` when the key is missing. [Map::get] gives [Option::None]
    /// instead, and `m.get("web") ?? 10` puts a default in its place. In a `let mut` variable `m["web"] = 5` sets a
    /// value or adds the key.
    ///
    /// `for (k, v) in m { }` walks the entries in their order. A new value leaves a key at its place; a key that was
    /// removed and added again comes last. For another order sort the keys: `m.keys().sorted()`.
    ///
    /// A map is a value of its own: after `let mut b = a`, a change of `b` leaves `a` as it was.
    ///
    /// Two maps are equal when they have equal entries in the same order.
    ///
    /// When the names are known beforehand and each has its own type, a section with one key each fits better. A
    /// script that uses a name the section does not have is reported before it runs. A missing key of a map shows
    /// only when it is read.
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [limits]
    /// requests: Map<string, int> = { web = 100, api = 20 }
    /// api = ${ self.requests["api"] } # 20
    /// mail = ${ self.requests.get("mail") ?? 10 } # 10
    /// ```
    ///
    /// ```xini
    /// #xini 1
    /// #scripts allow
    ///
    /// [shop]
    /// prices: Map<string, int> = { tea = 4, coffee = 6 }
    /// winter = ${ self.prices.merge(["tea": 5, "punch": 7]) } # { tea = 5, coffee = 6, punch = 7 }
    /// names = ${ self.winter.keys().sorted().join(", ") } # "coffee, punch, tea"
    /// ```
    ///
    /// The host reads it as a `java.util.Map` with `String` keys in the order of the file, which cannot be changed:
    /// `getMap("limits.requests", Integer.class)`.
    ///
    /// @see List
    #[intrinsic]
    pub type Map<K, V>;

    impl<K, V> Map<K, V> {
        /// Returns the number of entries.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.len() } # 2
        /// ```
        ///
        /// @return the number of entries
        #[intrinsic]
        fn len(self) -> int;

        /// Returns whether the map has no entries.
        ///
        /// Cost: steps 1; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.is_empty() } # false
        /// ```
        ///
        /// @return `true` when the map is empty
        #[intrinsic]
        fn is_empty(self) -> bool;

        /// Returns the value of the key `k`, or [Option::None] when the map has no such key.
        ///
        /// Use `m[k]` when a missing key is a mistake: it traps where `get` gives [Option::None].
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + fields.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.get("b").unwrap_or(0) } # 2
        /// ```
        ///
        /// @param k the key
        /// @return the value, or [Option::None]
        /// @see Map::contains_key
        #[intrinsic]
        fn get(self, k: K) -> V?;

        /// Returns whether the map has the key `k`.
        ///
        /// To read the value as well, take [Map::get], which answers both questions in one call.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 0.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.contains_key("c") } # false
        /// ```
        ///
        /// @param k the key
        /// @return `true` when the key is there
        #[intrinsic]
        fn contains_key(self, k: K) -> bool;

        /// Returns the keys in the order in which they were added.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.keys() } # ["a", "b"]
        /// ```
        ///
        /// @return a new list of the keys
        /// @see Map::values
        /// @see Map::entries
        #[intrinsic]
        fn keys(self) -> List<K>;

        /// Returns the values in the order in which their keys were added.
        ///
        /// Cost: steps 1 + result length; allocation 1 + elements of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.values() } # [1, 2]
        /// ```
        ///
        /// @return a new list of the values
        /// @see Map::keys
        /// @see Map::entries
        #[intrinsic]
        fn values(self) -> List<V>;

        /// Returns the entries as pairs of key and value, in the order in which the keys were added.
        ///
        /// Cost: steps 1 + result length; allocation 1 + 4 per element of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.entries().map(|e| e.1 * 10) } # [10, 20]
        /// ```
        ///
        /// @return a new list of pairs
        /// @see Map::keys
        /// @see Map::values
        #[intrinsic]
        fn entries(self) -> List<(K, V)>;

        /// Returns the entries of both maps. For a key that both have, the value of `other` wins.
        ///
        /// A key keeps the place at which it was added first. Neither of the two maps changes.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation 1 + 2 per entry of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.merge(["b": 5, "c": 6]).values() } # [1, 5, 6]
        /// ```
        ///
        /// @param other the map whose values win
        /// @return a new map with the entries of both
        #[intrinsic]
        fn merge(self, other: Map<K, V>) -> Map<K, V>;

        /// Returns a map with the same keys and the results of calling `f` for every value, in order.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 1 + 2 per entry of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.map_values(|v| v * 10).values() } # [10, 20]
        /// ```
        ///
        /// @param f gives the new value for an old one
        /// @return a new map with the new values
        /// @see List::map
        #[intrinsic]
        fn map_values<U>(self, f: fn(V) -> U) -> Map<K, U>;

        /// Returns the entries for which `p` is `true`, in their order.
        ///
        /// Cost: steps 1 + elements walked + function calls; allocation 1 + 2 per entry of the result.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let m = ["a": 1, "b": 2]; m.filter(|k, v| v > 1).keys() } # ["b"]
        /// ```
        ///
        /// @param p the condition on key and value
        /// @return a new map with the matching entries
        /// @see List::filter
        #[intrinsic]
        fn filter(self, p: fn(K, V) -> bool) -> Map<K, V>;

        /// Gives the key `k` the value `v` in the map that a `let mut` variable holds.
        ///
        /// A key that is already there keeps its place and gets the new value. A new key is added at the end. Writing
        /// `m[k] = v` does the same.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation min(16, 1 + size) per container on the path.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let mut m = ["a": 1, "b": 2]; m.insert("c", 3); m.values() } # [1, 2, 3]
        /// ```
        ///
        /// @param k the key
        /// @param v the value
        /// @see Map::remove
        #[intrinsic]
        fn insert(mut self, k: K, v: V);

        /// Removes the key `k` from the map that a `let mut` variable holds. A key that is not there changes nothing.
        ///
        /// Cost: steps 1 + elements or UTF-16 units walked; allocation min(16, 1 + size) per outer container + 1 + 2
        /// per remaining entry; 0 for an absent key.
        ///
        /// ```xini
        /// #xini 1
        /// #scripts allow
        ///
        /// [demo]
        /// result = ${ let mut m = ["a": 1, "b": 2]; m.remove("a"); m.keys() } # ["b"]
        /// ```
        ///
        /// @param k the key
        /// @see Map::insert
        #[intrinsic]
        fn remove(mut self, k: K);
    }
}
""";
    }

    // @formatter:on
}

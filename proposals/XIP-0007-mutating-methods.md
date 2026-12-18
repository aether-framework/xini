# XIP-0007: Mutating methods (`mut self`)

| Field | Value |
|---|---|
| XIP | 0007 |
| Title | Mutating methods (`mut self`) |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.3.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A method in an `impl` block of a user `struct` or `enum` can declare its receiver `mut self` and then change the
value it was called on, as the built-ins `push`, `insert` and `remove` already do. It is called only on a `let mut`
local or a part of one, and the change reaches that one variable and nothing else: no other binding, no key, no
other script. It arrives as the preview feature `scripts.mut_self` in release line `0.3`, at language version 1.1.

## Motivation

A method in XINI takes `self` by value, and `self` cannot change. A script that collects values in a struct
therefore returns a new struct from every method and assigns it back. This file loads today and gives
`db1,db2,db3` for `cluster.joined`:

```xini
#xini 1
#scripts allow
script {
    struct Hosts { names: List<string>, skipped: int }
    impl Hosts {
        fn with(self, name: string) -> Hosts {
            if self.names.contains(name) {
                return Hosts { skipped: self.skipped + 1, ..self };
            }
            let mut names = self.names;
            names.push(name);
            Hosts { names, ..self }
        }
    }
}

[cluster]
primary = "db1"
replicas: List<string> = ["db2", "db1", "db3"]
all: List<string> = ${ {
    let mut h = Hosts { names: [], skipped: 0 };
    h = h.with(self.primary);
    for r in self.replicas { h = h.with(r); }
    h.names
} }
joined = ${ self.all.join(",") }
```

Three things are awkward:

- **Every call site names the variable twice**, `h = h.with(r)`. Forgetting `h =` still loads, with a different
  result (`db2,db1,db3`, probed) and only the warning `XINI2801` "unused value".
- **The method rebuilds what it does not change.** Each branch writes a struct update `..self`, and a list field
  needs a temporary `let mut names = self.names` before `push`.
- **User types are second class.** The language already has the other style for its own types: `xs.push(x)`
  changes `xs` in place. A user type cannot offer `h.add(x)`. With XIP-0001 the prelude declares `push` as
  `fn push(mut self, x: T);`, a form that a user file cannot write (`XINI2105`, "`mut self` is reserved for a later
  version of XINI").

For a reader who comes from Java: XINI values behave like Java records whose fields are records and immutable lists
all the way down. The workaround above is the "wither" pattern of records. This proposal gives XINI the convenience
of `list.add(x)` on a local `ArrayList` that nobody else holds, without giving up value semantics.

## Design

### Value semantics today, stated exactly

This proposal keeps every rule of this section. Each rule is behaviour of 0.1.0, probed:

- **Values never change.** Strings, lists, maps, tuples, structs and enum values are immutable. Lists and maps are
  persistent structures: a changed copy shares with the original everything that is equal in both.
- **Assignment and calls copy.** `let ys = xs;` and passing `xs` as an argument give the other side the value as it
  is now. In memory nothing is copied; the immutable value is shared. Because it never changes, sharing cannot be
  observed. A Java reader can think "every value is a deeply immutable record".
- **A `let mut` binding can be changed.** `x = e;`, `p.field = e;`, `xs[i] = e;`, `m[k] = e;` and the five mutating
  built-ins `List.push`, `List.insert`, `List.remove`, `Map.insert` and `Map.remove` each build a new value and store
  it in the variable. No other binding sees the change: after `let mut xs = [1]; let ys = xs; xs.push(2);` the
  length of `xs` is 2 and of `ys` is 1. The same holds for a part of a struct and for an entry of a map
  (`a.items.push(2)`, `m["k"].push(5)`).
- **How a built-in reaches its receiver.** The receiver of a mutating built-in must be a *place*: a local, or a
  chain of field accesses and indexes that starts at a local. The local must be declared `let mut`, be declared in
  the current body and not be captured by a closure. Otherwise the call is `XINI2311` ("cannot assign to `x`: it is
  not declared mut") or, inside a closure, `XINI2312`. The order of a call is: the indexes of the place, left to
  right; the arguments, left to right; one step; then the variable is read, the path is walked to the part, the new
  part is built, every container on the path is rebuilt from the inside out, and the outermost value is stored in
  the variable last. A trap anywhere leaves the variable as it was.
- **What is not a place.** A `let` binding, a function parameter (parameters are never `mut`), a loop variable of
  `for`, a pattern binding, a `const`, a temporary such as `[1].push(2)`, `self` in a method, and every key path
  (`self.hosts`, `root.a.b`) in every body, a `mut fn` included. Keys are written only by assignment to a static key
  path in a `mut fn`.
- **Closures capture by copy.** A closure created before `xs.push(2)` still sees the old `xs`. Changing a captured
  variable inside a closure is `XINI2312`.

### Declaring a mutating method

```
method-params = "(" receiver [ "," param { "," param } ] [ "," ] ")" ;
receiver      = [ "mut" ] "self" ;
```

`param` is the production of the script chapter. `mut self` is allowed as the receiver of a method in an inherent
`impl` block of a user `struct` or `enum`, in a file that enables `scripts.mut_self`. Anywhere else, `mut` keeps its
0.1.0 meaning: `fn f(mut self)` outside an `impl` block and `mut` before any other parameter stay `XINI2100`
"expected a parameter name, found `mut`" (probed).

```xini
#xini 1.1
#feature preview scripts.mut_self for 0.3
#scripts allow
script {
    struct Hosts { names: List<string>, skipped: int }
    impl Hosts {
        fn add(mut self, name: string) {
            if self.names.contains(name) {
                self.skipped += 1;
            } else {
                self.names.push(name);
            }
        }
    }
}

[cluster]
primary = "db1"
replicas: List<string> = ["db2", "db1", "db3"]
all: List<string> = ${ {
    let mut h = Hosts { names: [], skipped: 0 };
    h.add(self.primary);
    for r in self.replicas { h.add(r); }
    h.names
} }
```

Inside the body of a `mut self` method, `self` is a `let mut` local of the method:

- its fields and elements can be assigned (`self.skipped += 1`, `self.names[0] = "a"`);
- the whole value can be replaced (`self = Hosts { names: [], skipped: 0 };`), which is how an `enum` changes its
  variant;
- the mutating built-ins and other `mut self` methods can be called on it and on its parts
  (`self.names.push(name)`, `self.inner.reset()`);
- a closure captures it by copy, like any local, and cannot change it (`XINI2312`).

A `mut self` method can return a value of any type. `fn next_id(mut self) -> int { self.last += 1; self.last }`
both changes the receiver and returns the new number.

```xini
script {
    enum Phase { Idle, Running(int), Done }
    impl Phase {
        fn advance(mut self) {
            self = match self {
                Phase::Idle => Phase::Running(1),
                Phase::Running(n) => if n < 3 { Phase::Running(n + 1) } else { Phase::Done },
                Phase::Done => Phase::Done,
            };
        }
    }
}
```

A method that takes `self` by value is unchanged: `self` is immutable there, and changing it stays `XINI2311`. The
help of that report changes from "a method cannot change its receiver; return the changed value" to "declare the
method `fn {name}(mut self, ...)` to change the value it is called on, or return the changed value" in a file that
enables the feature.

### Calling a mutating method

A call `place.name(args)` of a `mut self` method follows exactly the receiver rule of the mutating built-ins:

| Receiver | Result |
|---|---|
| a `let mut` local of the current body: `h.add(x)` | allowed |
| a part of one: `cfg.pools[i].add(x)`, `by_zone["eu"].add(x)` | allowed |
| `self`, or a part of it, inside a `mut self` method | allowed |
| a `let` local, a parameter, a `for` variable, a pattern binding | `XINI2311`, help "declare it `let mut {name}`" |
| `self` inside a method that takes `self` by value | `XINI2311`, help "declare the method `mut self`" |
| a `const` | `XINI2311`, help "only a local declared `let mut` and its parts can be changed" |
| a temporary: `h.with(x).add(y)`, as `[1].push(2)` today | `XINI2311` "cannot assign to this expression" |
| a key path, in any body, `mut fn` included: `self.hosts.add(x)` | `XINI2311`, help "keys are written by assignment in a `mut fn`: `let mut v = self.hosts; v.add(x); self.hosts = v;`" |
| a variable captured by a closure | `XINI2312` |

**Order and write-back.** A call runs in this order:

1. The index expressions of the place are evaluated, left to right, once each.
2. The arguments are evaluated, left to right.
3. The variable is read and the path is walked to the part. An index out of range or a missing map key traps here,
   with the code it has for a read.
4. The call level is entered and one step is charged, as for every method call.
5. The body runs with `self` bound, as a `let mut` local, to the part read in step 3.
6. When the body ends - by its tail expression, by `return`, or by a `?` that returns an `Err` or `None` - the value
   that `self` has then is the new part. Every container on the path is rebuilt from the inside out and charged as
   an assignment to the place, and the variable is stored last.
7. The value of the call is the method's result.

A trap in any step ends the evaluation, as every trap does; the variable is never stored half-changed. Because the
arguments are values (step 2) and the body cannot name the caller's variables (it is another function, and closures
hold copies), nothing can read or change the caller's variable while the method runs. XINI therefore needs no
exclusivity rule of the kind Swift has: the order above is the whole specification. `h.merge(h)` passes the old
value of `h` as the argument and then changes `h`.

In Java terms, `h.add(x)` behaves as if the compiler wrote `h = h.add'(x)` for you, where `add'` returns the
changed copy of `h` along with the result; no Java object is shared with anyone.

**Use as a value.** A `mut self` method is called only with method-call syntax on a place. Naming it in any other
way - as a function value, or through its path `Hosts::add` - is `XINI8060`, as a `mut fn` used as a value is
`XINI2618` today. Closures and `map`, `filter` and `fold` therefore never change anything.

**A file in which the feature is off.** Calling a `mut self` method of a type declared in another file (a `pub` type
of a module) is a use of the feature: it is `XINI0228` at the call unless the calling file enables
`scripts.mut_self` too. The five built-ins need nothing; they keep their 0.1.0 behaviour in every file.

### Purity, memoisation and determinism

A `mut self` call changes one local variable of the running body, as `x += 1` does. That is why nothing outside the
body changes:

- **Purity.** A `fn`, a computed value `${ }`, a `check` and a closure stay pure: their result is a function of
  their arguments and the keys they read. They may call `mut self` methods on their own `let mut` locals, as they
  may call `push` today.
- **Memoisation** is unchanged. A computed value is memoised per definition and invalidated through its read set; a
  `mut self` call adds nothing to the read set and nothing to the write set (`ReadSet.writes()`,
  `XiniAudit` script rows). Functions stay unmemoised.
- **Determinism.** The order above is fixed, there is no aliasing, and no clock, random source or host is reached.
  The same program on the same keys gives the same result and the same charges.
- **The write path of keys is untouched.** Keys change only through assignment to a static key path in a `mut fn`,
  with the host's write capability (`XINI2601`, `XINI2609`, `XINI2610`), and only in a transaction. A `mut self`
  method is an item, and items contain no key write. A key path is never a receiver (table above). A `mut self`
  method is not a `mut fn`: it can be called from every body, needs no write capability, and is not host-callable.

### Interaction with other proposals

- **XIP-0001 (standard library).** The prelude declares `push`, `insert` and `remove` of `List` and `insert` and
  `remove` of `Map` with `mut self`. Until this feature is stable, `mut self` there is a form that only the
  intrinsic modules may write, and its meaning comes from the reviewed table of built-ins. With this proposal the
  prelude and user code use one form with one meaning: the receiver rule, the order, the write-back and the charge
  of a user `mut self` method are those of the five built-ins. The prelude's text does not change, and no
  built-in's behaviour or cost changes. A build test checks that the five are exactly the intrinsics with a
  `mut self` receiver.
- **XIP-0002 (unsafe).** Orthogonal. A `mut self` method can be marked `unsafe` like any item; the mark is about
  risk, `mut self` about the receiver.
- **XIP-0004 (attributes).** No attribute is added. Attributes on a `mut self` method work as on any method.
- **XIP-0005 (documentation comments).** A `///` comment documents a `mut self` method like any method. Hover,
  signature help and the generated pages show the receiver as written, `fn add(mut self, name: string)`, and the
  generated page adds the sentence "Changes the value it is called on." `self` takes no `@param` tag, with or
  without `mut`.
- **XIP-0006 (traits).** When both features are enabled, a trait may declare a method with a `mut self` receiver.
  An `impl Trait for Type` must declare each method with the same receiver as the trait: `self` against `mut self`
  in either direction is `XINI8061`. A call of a trait method with `mut self`, whether it resolves statically or
  through a bound, needs a place as its receiver by the table above, and the write-back stores into that place. A
  `where` bound adds no way to reach a receiver that is not a place.

### Java API, command line and language server

- **Java API.** None. The facade exposes no script syntax. Inside `xini-script`, the experimental HIR gains a node
  `HirExpr.UpdateMethod`, the counterpart of `HirExpr.UpdateBuiltin`, with the method, the root local, the path, the
  arguments, the type and the span; `HirMethod` reports whether its receiver is `mut`. The runtime compiles it with
  the place machinery that compiles `UpdateBuiltin` today.
- **Command line.** `xini check` reports the new codes. `--enable-preview=scripts.mut_self` grants the feature.
  `xini fmt` prints `mut self` as written. When the feature becomes stable, `xini migrate` removes its `#feature`
  lines.
- **Language server.** Hover and signature help show `mut self`. Completion offers a `mut self` method on every
  receiver and marks it "changes the receiver"; on a receiver that is not a place, choosing it is followed by the
  `XINI2311` report with its help. No new semantic token type is added.

### Diagnostics

While `scripts.mut_self` is unfinished, the conditions that only its forms raise have codes in the block
`XINI8060`-`XINI8069`, as XIP-0003 requires. XIP-0002 and XIP-0004 hold `XINI8000`-`XINI8020`, and XIP-0006 starts
at `XINI8030`; this proposal claims the block from `XINI8060` so that both keep room. The last column gives the
permanent number intended at stabilization, in the script block, clear of the `XINI2700` block of XIP-0006.

| Code | Severity | Message | Help | Permanent |
|---|---|---|---|---|
| `XINI8060` | error | `{type}::{name}` changes its receiver and cannot be used as a value | "call it on a `let mut` variable: `v.{name}(...)`" | `XINI2340` |
| `XINI8061` | error | `{name}` takes `{found}` here, but `{trait}` declares it with `{expected}` | "write the receiver as the trait does: `{expected}`" | `XINI2341` |
| `XINI8062` | lint `unused-mut-self`, warn | `{name}` is declared `mut self` but never changes `self` | "take `self` by value: callers then need no `let mut`" | `XINI2342` |

`XINI8060`-`XINI8062` are declared by `XiniScriptFeatureCodes` (`xini-script`). `XINI8062` reports a method body
that contains no assignment to `self` or a part of it and no mutating call on `self` or a part of it; it carries the
lint name `unused-mut-self` for `#[allow]`, `-A` and `-W`. The feature's entry in the feature table lists
`XINI8060` to `XINI8062`.

Existing codes:

- `XINI2311` is raised for a `mut self` call on a receiver that is not a place, with the helps of the table above.
  It is the condition the built-ins raise today, so it keeps its stable code.
- `XINI2312` is raised for a `mut self` call on a captured variable, unchanged.
- `XINI2105` for `mut self` changes its help, in 0.3.0, to "`mut self` needs `#xini 1.1` and the preview feature
  `scripts.mut_self`". Where recognition applies (see Versioning), the report is `XINI0228` instead.

Every diagnostic labels the receiver, the method name or the `mut self` token, never a value; the source line of a
`secret` key is masked as in every diagnostic.

## Versioning

- **Feature entry.** Every form of this proposal is one feature, `scripts.mut_self`, which enters at the stage
  **preview** in release line `0.3`, with the lowest language version 1.1 and the codes `XINI8060` to `XINI8062`. A
  file uses it with `#feature preview scripts.mut_self for 0.3` and the host's grant
  `XiniLoader.Builder.preview("scripts.mut_self")` or `previewAll()`; on the command line
  `--enable-preview=scripts.mut_self`.
- **Why preview.** The semantics are those of the built-ins and are small, but they are new for user code, and the
  interaction with traits (XIP-0006) is not built yet. One release line of use before the form freezes costs
  little. Stable at version 1.1 would freeze the trait rule before anyone used it.
- **Why version 1.1.** Version 1.0 is the surface of XINI 0.1.0 and stays so. Version 1.1 is the version at which
  the prelude declares the five built-ins with `mut self` (XIP-0001), so a reader of the prelude and a writer of user
  code meet the same form at the same version.
- **What an older file sees.** In 0.1.0, `mut self` is `XINI2105` (conformance case
  `script/parsing/special-forms.diagnostics#mut-self`, probed). In 0.3.0, the form in a `#xini 1` file and in a
  `#xini 1.1` file without the `#feature` line is recognised and reported as `XINI0228` naming `scripts.mut_self`,
  with the help "raise the header to `#xini 1.1` and add `#feature preview scripts.mut_self for 0.3`". Recognition
  looks only at the two tokens `mut self` at the start of a parameter list of a method, which the stable grammar
  already rejects. Nothing changes silently: the text is an error with and without the feature line, until the
  file enables it.
- **A file read by 0.1.0 or 0.2.0.** `#feature` and `#xini 1.1` are errors in 0.1.0; 0.2.0 does not know the
  feature, so its `#feature` line is the error for an unknown feature. No release before 0.3.0 loads a `mut self`
  method.
- **Stabilization.** When `scripts.mut_self` becomes stable, it joins the language version of that release, 1.2 or
  later; its codes take `XINI2340` to `XINI2342`, and `xini migrate` removes the `#feature` lines.

## Compatibility

No file that loads today changes meaning:

- Every form of this proposal is an error in 0.1.0: `mut self` is `XINI2105`. A call of a `mut self` method cannot
  exist in a loading file, because no such method can be declared.
- The receiver rule of the five built-ins, their order, their charges and their codes do not change. The conformance
  cases of `script/data`, `script/expressions` and `script/budgets` (`push-is-linear`) keep their expectations.
- The one changed expectation is the code of `script/parsing/special-forms.diagnostics#mut-self`, which becomes
  `XINI0228` with the help above. Both are errors on the same token; only the code and the help change, as the
  recognition rule of XIP-0003 requires of every unfinished feature.
- The help of `XINI2311` for `self` in a method changes only in a file that enables the feature.
- No Java API, no output format and no audit row changes.

`INI-1` is untouched: an INI-level file has no scripts, and its text means what it meant before.

## Security

- **Authority.** None is added. A `mut self` call changes a local variable of the calling body. It reaches no key,
  no file, no host function and no capability. Keys stay writable only through a `mut fn`, by assignment, with the
  host's write capability and in a transaction; a key path is never a receiver.
- **Secrets.** No new channel. A `mut self` method is a `fn` item: when its body reads a `secret` key through
  `root.`, every script that calls it is tainted and must be `secret` (`XINI2506`), as for every item today. A value
  stored in a local never leaves the script except as the script's result, whose secrecy the existing rule decides.
- **Limits.** A call is one step and one call level, like every method call; recursion stays bounded by the call
  depth limit. The write-back is charged as an assignment to the place: for each container on the path a list or map
  `min(16, 1 + size)`, a tuple, struct or variant `1 + fields`. Lists and maps are persistent structures, so the
  work is proportional to the charge, and a `mut self` call in a loop is as cheap as `push` in a loop. The charges
  are normative and deterministic.
- **Supply chain.** None. No dependency, no new module.

## Conformance

A new group `script/mutating/`, and changes in two existing groups:

| Group / case | Expectation |
|---|---|
| `script/mutating/declare` | a `struct` and an `enum` method with `mut self` load; `mut self` in a free `fn` and `mut x` before another parameter keep their 0.1.0 error `XINI2100` |
| `script/mutating/call-local` | `let mut h; h.add("a"); h.add("a")` gives `names.len() == 1` and `skipped == 1` |
| `script/mutating/call-part` | `cfg.pools[1].add(x)` and `by_zone["eu"].add(x)` change only that part; an index out of range traps before the body runs |
| `script/mutating/copies` | `let mut a = ...; let b = a; a.add(x)` leaves `b` unchanged; a closure created before the call sees the old value |
| `script/mutating/self-forms` | inside a `mut self` method: field assignment, `self = ...`, `self.items.push(x)` and a call of another `mut self` method all reach the caller |
| `script/mutating/result` | `fn next_id(mut self) -> int` returns the new id and changes the receiver; the write-back happens before the next read of the variable in the same expression |
| `script/mutating/early-exit` | a `return` and a `?` that returns `Err` both write back the value `self` has at that point |
| `script/mutating/order` | `h.merge(h)` passes the old value; an argument block that assigns `h` runs before the variable is read |
| `script/mutating/not-a-place` | each row of the receiver table that is not allowed gives its code and help: `let`, parameter, `for` variable, `const`, temporary, key path in `${ }` and in a `mut fn`, by-value `self` |
| `script/mutating/closure` | a `mut self` call on a captured variable is `XINI2312`; on a local of the closure it is allowed |
| `script/mutating/as-value` | `xs.map(Hosts::add)` and `let f = Hosts::add;` are `XINI8060` |
| `script/mutating/lint` | a `mut self` method that never changes `self` is `XINI8062`; `#[allow("unused-mut-self")]` silences it |
| `script/mutating/purity` | a `${ }` that calls a `mut self` method on its local has the same read set and memo behaviour as one that does not; the audit lists no write |
| `script/mutating/feature-off` | the form in a `#xini 1` file, and in a `#xini 1.1` file without the `#feature` line, is `XINI0228` naming `scripts.mut_self`; without the host's grant it is `XINI0231` at the line and `XINI0228` at the form; in an inactive branch it is `XINI1716` |
| `script/mutating/cross-file` | a file without the feature calling a `mut self` method of a module's `pub` type is `XINI0228` at the call |
| `script/mutating/traits` | with XIP-0006 enabled: a trait method and its impl with different receivers are `XINI8061`; a call through a bound on a `let` local is `XINI2311` |
| `script/budgets/charges.counts#mut-self-linear` | a `mut self` method that pushes, called 10, 20 and 40 times in a loop, charges as `push-is-linear` plus one step and one call level per call |
| `script/parsing/special-forms.diagnostics#mut-self` | changed: `XINI0228` with the help naming the feature, instead of `XINI2105` |

## Alternatives

- **Do nothing.** The wither pattern works and is explicit. It stays the recommended style for a method that
  builds a new value. It costs a repeated variable name at every call site and a silent wrong result when the
  assignment is forgotten, and it keeps user types second class next to `push`. Rejected because the form is
  already reserved, the prelude already writes it, and the semantics already exist in the runtime.
- **Reference semantics, as Java objects.** Let a method change the object that every holder sees. Rejected: two
  bindings would share changes, a closure would observe later changes, a memoised value could change under its
  readers, and a function's result would depend on more than its arguments and keys. Value semantics is a
  foundation of XINI's purity and memoisation.
- **References, as Rust `&mut`.** Rejected: XINI has no references, rejects `&` and `&mut` with "XINI has value
  semantics; no reference is needed here", and needs no borrow checker. `mut self` gives the useful part, changing
  a receiver, without a reference type.
- **`inout` parameters for every parameter, as Swift.** More general, but it brings a call-site marker (`&x`),
  exclusivity rules, and questions about overlapping arguments. Rejected for now; `mut self` covers the common case
  with one receiver, which needs no exclusivity rule. A later proposal can add it.
- **A `mutating` keyword, as Swift.** `mutating fn add(self, ...)`. Rejected: `mut self` is already reserved, is
  already written in the prelude, and matches `let mut`. One word, `mut`, means "this can change" everywhere.
- **Sugar for the wither: `h.=with(x)` or `h with= ...`.** Rejected: a new operator that only saves the variable
  name, and the method still has to rebuild its value by hand.
- **Calls on temporaries, as Rust.** `make().add(x)` would change a value nobody can read afterwards. Rejected, as
  for the built-ins today: the call is almost always a mistake, and the error says so.

## Prior art

- **Swift.** Structures and enumerations are value types; a method opts in to change them with `mutating`, cannot be
  called on a constant, and may assign a new instance to `self` ([Methods][methods]). SE-0176 later had to forbid
  overlapping accesses, because "calling a mutating method on a value type is a write access that lasts for the duration
  of the method" ([SE-0176][se-0176]). XINI takes the model and `self = ...`; it avoids the exclusivity rule by fixing
  the order and having no aliasing.
- **Rust.** A method that changes its instance takes `&mut self`; methods can also take `self` or `&self`, and the
  compiler adds `&mut` at the call site
  ([Method Syntax](https://raw.githubusercontent.com/rust-lang/book/main/src/ch05-03-method-syntax.md)). XINI takes
  the spelling and the rule that only a `mut` binding is a receiver; it avoids references and borrows.
- **Java.** Objects are shared references, so `list.add(x)` is seen by every holder. A record is "a shallowly immutable,
  transparent carrier" with "a private final field corresponding to each component"
  ([`java.lang.Record`][java-lang-record]), so changing one means a wither. XINI takes the immutability of records,
  deeper than Java's; `mut self` gives the call-site feel of `list.add` without the sharing.
- **Kotlin.** `val` declares variables that "can't be reassigned", `var` variables that can ([Basic
  syntax][basic-syntax]); collections have read-only and mutable interfaces ([Collections
  overview][collections-overview]), so a `val` holding a `MutableList` still accepts `add`. XINI takes the binding-level
  marker (`let` and `let mut` correspond to `val` and `var`); it avoids the split where a read-only binding can hold a
  changeable object.

[methods]: https://raw.githubusercontent.com/swiftlang/swift-book/main/TSPL.docc/LanguageGuide/Methods.md
[se-0176]: https://raw.githubusercontent.com/swiftlang/swift-evolution/main/proposals/0176-enforce-exclusive-access-to-memory.md
[java-lang-record]: https://raw.githubusercontent.com/openjdk/jdk/master/src/java.base/share/classes/java/lang/Record.java
[basic-syntax]: https://raw.githubusercontent.com/JetBrains/kotlin-web-site/master/docs/topics/basic-syntax.md
[collections-overview]: https://raw.githubusercontent.com/JetBrains/kotlin-web-site/master/docs/topics/collections/collections-overview.md

## Open questions

1. **Target release.** XIP-0001 does not depend on this proposal: the prelude writes `mut self` as an intrinsic-only
   form, with the meaning of the reviewed table. Default: 0.3.0, after the prelude and the traits of XIP-0006 have
   landed. The owner may move it to 0.2.0; nothing in the design depends on the release.
2. **Write-back on an early exit.** Default: every normal end of the body, `return` and `?` included, writes back,
   as Swift does. The alternative, writing back only on the tail expression, makes `?` lose the changes made before
   it and is harder to explain.
3. **`mut` parameters.** `fn f(mut xs: List<int>)` stays `XINI2100`; `let mut xs = xs;` in the body does the same.
   Default: not part of this proposal.
4. **The lint `unused-mut-self`.** Default: on, at level warn. It tells the author that every caller pays for a
   `let mut` it does not need.
5. **Trait receivers.** Default: the receiver of an implementation equals the trait's exactly (`XINI8061`). A
   by-value implementation of a `mut self` trait method would be sound, but it is left out until XIP-0006 is
   settled.
6. **Code numbers.** Other proposals add codes at the same time. Default: `XINI8060`-`XINI8062` while the feature is
   preview and `XINI2340`-`XINI2342` at stabilization; a number taken when this is built moves to the next free
   number of the same block, with the messages above.

# XIP-0006: Traits and generic bounds

| Field | Value |
|---|---|
| XIP | 0006 |
| Title | Traits and generic bounds |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.3.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The script language gains traits, which play the part of Java interfaces: a `trait` lists methods, with or without a
default body, and `impl Trait for Type` provides them for a struct, an enum, a quantity type or a built-in type.
Functions in `script { }` blocks gain type parameters with bounds, `fn f<T: Trait>(x: T)` or `where T: Trait`, which
play the part of Java's `<T extends Interface>`; the bounds are user traits or six built-in bounds such as `ord`.
Every call is resolved when the file is checked, there are no trait objects, and the feature enters as preview
`scripts.traits` at language version 1.1.

## Motivation

The script language of XINI 0.1.0 has no user generics and no traits. Both are reserved, and four conformance cases
pin the errors. A function with a type parameter is `XINI2108`:

```xini
#xini 1
#scripts allow
script {
    fn f<T>(x: T) -> T { x }
}
```

`XINI2108` at 4:9, and `XINI2202` (unknown type `T`) at 4:16 and 4:22 (`parsing/special-forms.diagnostics#
generic-parameters`). The other three forms are each one `XINI2105`, "reserved for a later version of XINI":

```xini
#xini 1
#scripts allow
script {
    trait T { }
}
```

```xini
#xini 1
#scripts allow
script {
    struct P { x: int }
    impl P for Q { }
}
```

```xini
#xini 1
#scripts allow
script {
    fn f(x: int) -> int where x: int { x }
}
```

(`#trait`, `#impl-for` and `#where-clause` of the same file, at 4:5, 5:12 and 4:25.)

What this costs a user:

- **The same helper, once per type.** A module that offers "the smaller of two values, but at least a floor" writes
  it for `int`, for `long`, for `u16` and for `duration`, although the prelude's own `clamp` is one generic
  declaration, `clamp<T: ord>(x: T, lo: T, hi: T) -> T`. A user can read that signature but cannot write one like it.
- **No named contract.** A team module `acme.net` that checks listeners - "no two of them share a port", "a
  privileged port needs `tls`" - cannot say "anything that has a port". Each caller copies the check for its own
  struct, and the copies drift. Closures help for one call (`xs.any(|l| l.port < 1024)`), but they cannot express a
  contract that several functions of a library require.
- **User types have no shared behaviour.** A struct cannot be passed where "something that can describe itself" is
  expected; interpolating a struct is `XINI2316` (`script/expressions/rejected.diagnostics#not-displayable`), and
  there is no way to state that a group of types offers a `describe()`.

The need is real for libraries - the standard library modules of XIP-0001, host-prefix modules and a team's shared
modules - and modest for the short scripts most files contain. The design is therefore kept small: what a Java
developer knows as an interface, `implements` and a bounded type parameter, in the Rust spelling the script language
already uses, and nothing else.

## Design

### Overview

| XINI | Java | Meaning |
|---|---|---|
| `trait Listener { fn listen_port(self) -> u16; }` | `interface Listener { int listenPort(); }` | a named set of methods |
| a method with a body in a trait | a `default` method | used unless the impl gives its own |
| `impl Listener for Http { ... }` | `class Http implements Listener { ... }` | `Http` provides the methods |
| `fn f<T: Listener>(x: T)` | `<T extends Listener> void f(T x)` | `T` is any type that implements `Listener` |
| `fn f<T: Listener + Named>(x: T)` | `<T extends Listener & Named>` | both bounds |
| `fn f<T>(x: T) where T: Listener` | (no equivalent; Kotlin's `where`) | the bound written after the signature |
| `T: ord` | `<T extends Comparable<T>>` | a built-in bound: the type has `<` |

Five rules carry the design:

1. **A trait is a set of methods.** No fields, no state, no constructors.
2. **An impl lives with the trait or with the type**, in the file that declares one of them. Each pair of a trait
   and a type has at most one impl in a load, and only one file can hold it.
3. **A generic function is checked once**, against its bounds, where it is declared; a call checks only that the
   type arguments meet the bounds.
4. **Every call is resolved at check time.** No call chooses its target by looking at a value while the script runs.
   There are no trait objects and no `dyn`.
5. **Nothing new reaches outside the script.** A trait method is a pure item function, with the authority, the
   cost and the secrecy rules of one.

The terms: a **trait** is declared with `trait`; an **impl** is an `impl Trait for Type` block, as opposed to the
**inherent impl** `impl Type` of 0.1.0; a **generic function** is an `fn` item or an inherent method with type
parameters; a **bound** limits what a type parameter stands for; a **built-in bound** is one of `equal`, `ord`,
`displayable`, `numeric`, `integer` and `float`.

### Grammar

In the notation of the script chapter. Rules not shown are unchanged; `attribute` is the attribute line of XIP-0004
and `item_mark` the mark of XIP-0002, each only in a file that enables its own feature.

```
item          = { attribute } [ "pub" ] ( fn_item | struct_item | enum_item | const_item | type_item | trait_item )
              | { attribute } ( impl_item | use_item | extern_item ) ;

trait_item    = "trait" IDENT "{" { { attribute } [ item_mark ] trait_method } "}" ;
trait_method  = "fn" IDENT "(" "self" [ "," params ] ")" [ "->" type ] ( ";" | block | "=" expr ";" ) ;

impl_item     = "impl" IDENT "{" { { attribute } [ item_mark ] method } "}"
              | "impl" trait_ref "for" type "{" { { attribute } [ item_mark ] method } "}" ;
trait_ref     = [ module_ref ] IDENT ;

fn_item       = "fn" IDENT [ type_params ] "(" [ params ] ")" [ "->" type ] [ where_clause ]
                ( block | "=" expr ";" ) ;
method        = "fn" IDENT [ type_params ] "(" [ "self" [ "," params ] | params ] ")" [ "->" type ]
                [ where_clause ] ( block | "=" expr ";" ) ;

type_params   = "<" type_param { "," type_param } [ "," ] ">" ;
type_param    = IDENT [ ":" bounds ] ;
where_clause  = "where" where_bound { "," where_bound } [ "," ] ;
where_bound   = IDENT ":" bounds ;
bounds        = bound { "+" bound } ;
bound         = trait_ref ;                            (* a trait, or a built-in bound such as ord *)

type          = ... | "Self" ;                         (* inside a trait or an impl block only *)
path_expr     = ... | trait_ref "::" IDENT ;           (* qualified call of a trait method *)
```

- `trait` and `where` stop being reserved words of the script chapter's list "reserved for later versions" in a file
  that enables the feature; there they are keywords. `Self` is a type name inside a `trait` and inside an `impl`
  block, inherent or not; elsewhere it stays `XINI2105`.
- The built-in bounds are ordinary names of the prelude with the lowest rank (XIP-0001), and only a bound looks for
  them. So `let ord = 1;` and `struct ord` keep working. A file may declare its own `trait ord`: `T: ord` is then that
  trait, and `T: xini.prelude::ord` the built-in bound. A bound that a later version adds therefore takes no name
  either.
- Section-level `fn` and `mut fn`, `extern fn`, `struct`, `enum`, `type` and `const` take no type parameters: a
  parameter list there stays the error it is today (`XINI2108` on a `struct` or an `enum`). Generic structs and
  enums are a later question (Open questions).

### Declaring a trait

```xini
script {
    /// Something that listens on a network port.
    pub trait Listener {
        /// The port the listener binds.
        fn listen_port(self) -> u16;

        /// Whether binding the port needs elevated rights on most systems.
        fn is_privileged(self) -> bool = self.listen_port() < 1024;
    }
}
```

- **Members.** A trait holds methods only. Each takes `self` as its first parameter; `self` has the type `Self`, the
  type that implements the trait, and is passed by value, as in an inherent method. A trait has no fields, no
  associated functions without `self`, no associated constants or types, no type parameters and no supertraits;
  each of these is `XINI8030` with a help that names the form to use instead.
- **Default bodies.** A method with a body is a default, like a Java `default` method: an impl that does not give
  the method gets this body. In the body, `Self` is opaque: `self` and every value of type `Self` offer the methods
  of this trait and nothing else, so a default can call the other methods of its trait but cannot read a field.
- **Pure.** A trait method is an item function: pure, without a section (`self.` names the receiver, never a key),
  and it reads keys only through `root.` and `module::` paths. A trait method with a `mut self` receiver exists
  only in a file that also enables `scripts.mut_self` of XIP-0007, by that proposal's rules (an impl repeats the
  trait's receiver); elsewhere `mut self` keeps the error it has without that feature.
- **Names.** A trait is in the type namespace of its file, beside structs, enums, aliases and quantity types
  (`XINI2203` on a duplicate). Method names are unique in the trait (`XINI2203`).
- **Visibility.** `pub trait` exports the trait from a named file, as `pub struct` does; `use acme.net::Listener;`
  imports it, and `acme.net::Listener` names it qualified. A `pub` signature may mention only `pub` traits
  (`XINI2204`). In an unnamed file `pub` is the warning `XINI2812`, as for every item.
- **Existence.** Like every item, a trait exists only in a file whose effective mode is `allow`.

### Implementing a trait

```xini
script {
    struct Http { port: u16, tls: bool }

    impl Listener for Http {
        fn listen_port(self) -> u16 = self.port;
    }
}
```

- **Complete.** An impl gives every method of the trait that has no default (`XINI8033` names the missing ones) and
  may give a method that has one. It gives no other method (`XINI8034`); a helper belongs in the inherent impl.
- **Same signature.** Each method has the parameter types and the result type of the trait's method, with `Self`
  read as the implementing type (`XINI8035`, which shows both signatures). Parameter names may differ.
- **Target types.** The type after `for` is a named type: a struct, an enum, a data `enum` of version 1.1, a quantity
  type, or a built-in type written as one word (`int`, `string`, `duration`, `Section`, ...). A `type` alias and a
  restricted `type` of XIP-0001 stand for their target, so `impl Listener for i32` and `impl Listener for int` are
  the same impl. `List<...>`, `Map<...>`, `T?`, `Result<...>`, tuples, function types, `()`, a type parameter and a
  trait are `XINI8042` (Open questions).
- **No name clashes in the user's own code.** A trait method has no name of a field or an inherent method of the
  implementing type (`XINI8039`). XINI has no overloading. The rule is for traits of user files only: the methods of a
  library trait can become more, and they rank below those of the type.
- **A built-in method is no clash.** A trait method may have the name of a built-in method of the implementing type,
  such as `len` for `string`. In a file that sees the trait by name, the call is then the trait's (see "Method calls and
  resolution"). An error here would let every new method of the prelude break files.
- **Self.** Inside an impl block `Self` is the implementing type. The same holds in an inherent impl when the
  feature is enabled.

### Where an impl stands

An `impl Trait for Type` stands in the file that declares `Trait` or in the file that declares `Type`. Built-in
types and the types of the standard library are declared by no user file, so their impls stand with the trait. An
impl in any other file is `XINI8031`, with the help "implement the trait in the file of `Listener` or of `Http`".

This is Rust's orphan rule with one file for Rust's crate. In XINI it has a consequence Rust needs more rules for:
**only one file can hold the impl of a pair.** An impl must see the trait and the type, so the impl's file includes
the other one, directly or transitively. If the trait's file and the type's file could both hold it, each would
include the other, which is an include cycle and always the error `XINI1406`. So duplicates are found inside one file
(`XINI8032`), and no load can bring two impls of a pair together, whatever files it combines. A host-prefix module
or a later version of a library can therefore never break a user's impl by adding its own, the failure that made
Swift warn about retroactive conformances.

For Java readers: the impl lives with the class, as `implements` does, or with the interface, which Java does not
allow; the second place is what lets a module implement its own trait for `int` or `duration`.

**Finding an impl.** A file uses the impl of `Trait` for `Type` when the impl's file is in its visible set. Both
candidate files are visible to any file that names both the trait and the type, so this holds in the common case.
When a file holds a value of a type whose file it does not see (a function of another module returned it) and needs
an impl from that file, the use is `XINI8036` with the help to include the file of the impl. Static resolution stays
per file against its visible set, as for every other name.

### Generic functions and bounds

```xini
script {
    /// Returns whether two listeners share a port.
    pub fn has_duplicate_ports<T: Listener>(xs: List<T>) -> bool {
        let ports = xs.map(|l| l.listen_port());
        ports.any(|p| ports.filter(|q| q == p).len() > 1)
    }

    /// Returns `x`, but at least `floor`.
    pub fn at_least<T: ord>(x: T, floor: T) -> T = max(x, floor);
}
```

- **Where type parameters stand.** On `fn` items and on the methods and associated functions of inherent impls.
  Methods of a trait and of a trait impl take none (`XINI8030`, `XINI8035`).
- **Bounds.** `T: A + B` requires both. A bound is a trait or a built-in bound; `T` without a bound accepts every
  type. A name in bound position that is a struct, an enum or another non-trait is `XINI2208` ("expected a trait,
  found struct `Http`"); an unknown name is `XINI2202`. The other bound names of XIP-0001's intrinsic modules (`any`,
  `data`, `cast`, `parsable`, `u32`, `string`) and the receiver group `quantity` are the prelude's own; a bound that
  means one of them in a user file is `XINI8043`. A file's own `trait data` is a bound like any other.
- **`where`.** `fn f<T>(x: T) -> string where T: Listener + displayable` means the same as the bounds written in the
  parameter list. Bounds of one parameter from both places add up. The name before `:` is a type parameter of the
  same function (`XINI8045`; this is what the 0.1.0 case `fn f(x: int) -> int where x: int` reports under the
  feature). Use `where` when a signature with inline bounds gets long, as in Kotlin.
- **Inference only.** A call never writes type arguments: `at_least(5, 1)`. Each type parameter appears in the type
  of at least one parameter (`XINI8040`), so the checker reads the type arguments off the arguments, with the
  ordinary inference of the script chapter (an unsuffixed literal takes its default type unless the other
  arguments fix it). Differing arguments are `XINI2301`. Then every bound is checked; a type that does not meet one
  is `XINI8036`: "`Http` does not implement `Named`, which `T` of `describe_all` requires".
- **Checked once.** The body is checked where it is declared, with each type parameter opaque. It can only do with a
  `T` what the bounds of `T` allow, whatever the call sites:

| A value `x: T` can | when `T` has |
|---|---|
| be passed, returned, bound with `let`, put in `List<T>`, `Map<K, T>`, `T?`, tuples; be matched with `_` or a binding | any bound or none |
| be compared with `==`, `!=`; be found with `contains` and `index_of` | `equal`, or `ord` |
| be compared with `<`, `<=`, `>`, `>=`; be passed to `min`, `max`, `clamp`; be sorted | `ord` |
| be interpolated | `displayable` |
| `x.to_string()`, `x.type_name()` (the members of `Any`, XIP-0001) | any bound or none |
| `+`, `-`, `*`, `/`, `%` with another `T`, giving `T` | `numeric`, `integer` or `float` |
| the methods of the prelude's `impl<T: integer> T` and `impl<T: float> T` | `integer`, `float` |
| the conversions `n.to<T>()`, `n.try_to<T>()` from a number | `numeric`, `integer` or `float` |
| call the methods of a trait | that trait |

  Anything else reports the error it reports for a type without the operation - `XINI2307` for an operator,
  `XINI2209` for a method, `XINI2316` for interpolation - with the help "add the bound `T: ord`" naming the bound
  that would allow it. A literal never has type `T`: `x + 1` is `XINI2302`; write `x + 1.to<T>()`, which traps when
  `1` does not fit `T`, as `to` does today.
- **Not a value.** A generic function cannot be used without a call (`xs.map(at_least)`): `XINI8041`, with the help
  to write a closure, `|x| at_least(x, 1)`. A function value has one type, and a generic function has many.
- **Recursion** is allowed, also with other type arguments, and is bounded by the call-depth limit like every call.

### Built-in bounds

The six built-in bounds are the type groups that the reviewed table of built-ins already uses. They are decided by
the language, not by an impl: a type meets `ord` because it has `<`, as `int` meets it in 0.1.0.

| Bound | Types | Java comparison |
|---|---|---|
| `equal` | every type that has `==`: the atoms, structs and enums whose fields have it, lists, maps, `T?`, tuples, `Result` | every object has `equals` |
| `ord` | numbers, `decimal`, `bigint`, `string`, `char`, `duration`, `size`, quantity types, `date`, `time`, `datetime`, `offsetdatetime` | `Comparable<T>` |
| `displayable` | the atoms that no script declares: numbers, `bool`, `char`, `string`, `duration`, `size`, quantity types, temporal types, `path`, `uri`, ... | `toString()` that means something |
| `numeric` | the eight integer types, `float`, `double` | `Number`, roughly |
| `integer` | `i8` ... `u64` | - |
| `float` | `float`, `double` | - |

- They are written in lower case, like the built-in types; user traits are written like user types. A reader sees
  at once whether a bound is the language's or a library's.
- **A user type cannot implement a built-in bound.** `impl ord for Version` is `XINI8042`, unless `ord` is a trait of
  the file. Opening `ord` and `displayable` to user types, so that `max(v1, v2)` and `"\{endpoint}"` work on them, would
  make reviewed intrinsics run user code; it is left to a later proposal, and the bound names it would use are fixed
  here, so no signature changes then (Open questions).

### Method calls and resolution

`x.name(args)` with `x` of a concrete static type `S` looks for `name` in this order, and the first place that has it
wins:

1. the inherent impl of `S`;
2. the methods of the traits of user files that `S` implements, for each trait that the file sees by name: declared in
   the file or imported with `use`;
3. the methods of the library: those of the library traits (`xini.*`) that the file sees by name, the built-in methods
   of `S`, and the members of `Any`. The one that was available for `S` first wins. For a trait that is the later of two
   versions, that of the method and that of the library's impl for `S`; for an impl of a user it is that of the method.

This is the rank of names of XIP-0001, which also says why the library has no ties. A file of a host-prefix module
counts as a user file.

Two traits of user files that `S` implements with a method of the same name make the call `XINI8038`, listing both. The
qualified form always works and needs no `use`: `Listener::listen_port(h)`, `acme.net::Listener::listen_port(h)`. Its
first argument is the receiver. A built-in method has the same form, with its type in front, so it can be called where a
trait hides it: `string::len(s)`, `xini.prelude::Section::keys(s)`. In 0.1.0 `string::len(s)` is `XINI2208` (probed).

In a generic body, `x.name(args)` with `x: T` looks only at the methods that the bounds of `T` provide, in the same
order: traits of user files, then the library traits, the methods of a built-in bound and the members of `Any`, which
every `T` has. `x.to_string()` without a bound gives the structural text of `Any`, also when the type of the call site
has a `to_string` of its own, because the body knows nothing about that type. Two bounds with user traits that share a
method name make the call `XINI8038`.

### New methods and raised files

A method that XINI adds must not break a file that raises its header, and must not change what a call in it does. Every
way in which an addition can meet a user's name has a rule:

| XINI adds | The file has | What happens |
|---|---|---|
| a method to a built-in type, a group of types or `Any` | an inherent method of the name | the file's method wins (place 1) |
| the same | a trait of a user file with a method of the name | the trait's method wins (place 2) |
| the same | a field of the name | nothing: `x.name` is the field, `x.name()` the method |
| an impl of a library trait for a built-in type | a trait of a user file with a method of the name | the user's trait wins (place 2 before 3) |
| a method with a default body to a library trait | an impl of that trait | the type gets the method; the impl stays complete |
| the same | a method, a field or a user's trait with the name | the file's wins; `Trait::name(x)` is the new one |
| the same, or an impl of a library trait | a call of a library method of the name | the method that was available first wins |
| a trait to a library module | a trait of the same name | nothing: a trait is seen only after a `use`, and by a glob it ranks below the file's |
| a bound | a trait or a type of the same name | nothing: the file's name wins |

So no addition breaks a raised file. **A library trait may grow,** but only by methods with a default body: a required
one would make every impl of a user incomplete (`XINI8033`). Its existing methods keep their signatures within a major
version. The rule has two costs, and they cannot be avoided:

- **A familiar call can be the file's.** After `use acme.text::Measured;` the call `s.len()` can be the method of
  `Measured`. Nothing at the call says so. The editor shows the hint "`len` is also a method of `string`" at the `use`
  and at the trait, and hover names the trait. `xini check` stays silent, as for a function that hides one of the
  prelude.
- **A new built-in method can stay out of reach by its short name.** A raised file whose trait has the name keeps its
  own meaning. It calls the new method as `string::name(s)`, or as `Trait::name(x)` for one of a library trait.

Two changes can still make a raised file fail. They are no additions: a new major version that retires a method the file
calls, and two traits of user modules that get one method name, which is a change of those modules (`XINI8038`).

### Static dispatch

Which method body a call runs is fixed when the file is checked:

- A call on a concrete type, method or qualified, is a direct call of the impl's method, like a call of an inherent
  method today.
- A call of a generic function records, at the call site, the type arguments and, for each trait bound, the impl the
  checker found. A call through a bound inside the generic body runs the method of the impl recorded for the call
  that is running. Nothing looks at a value at run time to choose a method.

XINI has no trait objects. `dyn` stays reserved (`XINI2105`), and a trait name in a type position, `x: Listener` or
`List<Listener>`, is `XINI8037` with the help "use a type parameter: `fn f<T: Listener>(x: T)`; for several types in
one list, use an `enum`". The reasons:

- **The call graph is known.** The secret taint rule, the effect checker and the audit all need, for every body, the
  set of functions it may call. With trait objects that set would depend on values.
- **No ambient authority.** A call reaches only code that the checker saw in the file's visible set and resolved by
  name. Nothing is looked up at run time.
- **Bounded, predictable cost.** A call through a bound is one call: it charges what a call of an `fn` item charges
  (one step and one level of call depth, section 10 of the script chapter) and nothing else. There is no table to
  build, no cache to warm, no instantiation per type.
- **Heterogeneous data already has a form.** A list of different listeners is a list of an `enum` with one variant
  per kind, and `match` checks that every kind is handled. A configuration's set of kinds is closed, which is what an
  enum states.

The implementation passes the recorded impls with the call. It does not copy the body per type argument, so a
generic function costs the same to check and to hold in memory whatever its number of call sites.

### The prelude

XIP-0001 declares the built-ins in `xini:prelude` with bounded receivers, `impl<T: integer> T`, and the bounds of its
reviewed table, `clamp<T: ord>`. It does so **without traits**: its bounds are a closed list that the checker
evaluates from the type alone, and its forms are reserved to the intrinsic modules. This proposal changes nothing
there:

- The prelude declares no trait and no `impl Trait for Type`. `ord`, `equal` and `displayable` are built-in bounds,
  and `Ord`, `Eq` or `Display` are not names of the prelude.
- The six built-in bounds of this proposal are the prelude's bounds with the same names and the same members. A user
  signature `fn f<T: ord>` and the prelude's `clamp<T: ord>` mean the same bound, so a generic user function can call
  the prelude's generic functions and methods with its own `T`.
- The prelude keeps forms a user file does not get: bounded receivers (`impl<T: integer> T`), `impl` blocks of
  built-in types without a trait, generic enums, associated constants and the internal bounds.

Why not declare the capabilities as traits now: it would move the prelude, the reviewed list and their build tests
of XIP-0001 into the same release as a new type system feature, and turn `min`, `max`, `clamp`, `sorted` and
interpolation into calls that may run user code, which changes their cost rows. Keeping built-in bounds closed makes
traits an addition beside the prelude. A later proposal can open `ord` and `displayable` to user impls without
renaming any bound.

### Quantity types

A quantity type takes part like any named type:

- it is a type argument; it meets `equal`, `ord` and `displayable`, and not `numeric`, because `Ticks * Ticks` is no
  `Ticks`;
- it implements a trait in the file of its `unit` declaration or in the trait's file. An impl in the unit's file
  exists only when that file runs scripts (`allow`), as every item there; the quantity type itself exists in every
  mode, so in a `deny` file the type is there and the impl is not, and a use is `XINI8036`;
- an inherent `impl Ticks { }` stays `XINI2208`. A trait impl is the way to give a quantity type methods.

`duration` and `size` are built-in types; their impls stand with the trait.

### Secrets

A trait adds no view of a value and no new path for a secret.

- **Taint follows the resolved calls.** A body is tainted when it reads a secret key or calls, directly or through
  item functions, a function that does. With this proposal "the functions it calls" includes the impl methods
  resolved for a trait call and the impls recorded for each generic call. All are known at check time, so the rule of
  the script chapter (a tainted entry-form script needs `secret`, `XINI2506`) applies unchanged and exactly: calling
  `has_duplicate_ports(xs)` is tainted when the `listen_port` of the chosen impl reads a secret key, and not
  otherwise.
- **A trait method on a secret value** is an ordinary call. The value reached the body through a secret read, so the
  body is already tainted and its result is secret as a whole. Inside, the method sees the real value, as every
  function in a tainted body does.
- **Diagnostics** that show a type argument or an impl never show a value; a `secret` source line is masked as in
  every diagnostic.

### `unsafe`, attributes and documentation

In a file that enables `syntax.unsafe` of XIP-0002:

- A trait method can carry `unsafe("reason")`. Every call that resolves to the trait's declaration needs `unsafe { }`:
  a call through a bound and a qualified call `Trait::m(x)`.
- An impl method may carry a mark only when the trait's method carries one (`XINI8046`): a generic caller sees only
  the trait, and a mark it cannot see would be bypassed. An impl method of a marked trait method may leave the mark
  out; a call on the concrete type then needs no `unsafe` block, a call through the bound still does.
- A mark before `trait` or before an `impl ... for` block is `XINI8005`, as XIP-0002 rules for `impl` blocks.

In a file that enables `syntax.attributes` of XIP-0004:

- `#[deprecated(...)]` takes a trait (warning at each bound, impl and qualified name) and a trait method (warning at
  each call). It does not take an impl block, as XIP-0004 rules for `impl` blocks; on a method of a trait impl it is
  the error XIP-0004 gives a target the attribute does not take, because the trait decides what is deprecated.
- `#[allow(...)]` takes every new target. A declared `attribute` gains the target kind `trait`.

With documentation comments of XIP-0005:

- `///` documents a trait, a trait method and a method of a trait impl. `///` before an `impl ... for` block is the
  dangling-comment lint, as before an inherent impl.
- A method of an impl without its own comment shows the comment of the trait's method, in hover and in `xini doc`.
- Links gain the kind `trait` (`trait@Listener`) and trait methods are linked as `Listener::listen_port()`. The
  lint for an undocumented `pub` member covers a `pub` trait and its methods. `xini doc` lists, on a trait's page,
  the impls in the documented module, and on a type's page the traits it implements there.

### Limits

Checking stays linear in the size of the file:

| Limit | Bound | Diagnostic |
|---|---|---|
| type parameters of one function | 8 | `XINI8043` |
| bounds on one type parameter, inline and `where` together | 8 | `XINI8043` |
| methods of one trait | 64 | `XINI8043` |

The structural limits of the script chapter for types and nesting apply as before. At run time nothing is new: a call
through a bound charges as a call.

### Java API, command line and language server

- **Configuration API.** No change. A trait never crosses the host boundary: a generic function is not an entry-form
  function and cannot be called by the host, and a value of a user type crosses the boundary as it does today.
- **Script module API** (`xini-script`, `@ApiStatus.Experimental`, outside japicmp's check). `ItemKind` gains
  `TRAIT`. The HIR gains a node for a call of a generic function, carrying the type arguments and the chosen impls,
  and a node for a call through a bound; a method of a trait impl is referenced as the pair of its trait and its
  implementing type. These shapes may change while the feature is preview.
- **Audit.** Where the audit names the functions a script calls, a call through a bound names the impl method chosen
  for it.
- **Command line.** `xini check` reports the new codes; `xini explain` explains them; `--enable-preview=
  scripts.traits` grants the feature, as XIP-0003 defines for every feature. The formatter lays out a `trait` like an
  inherent impl, and a `where` clause on its own line when the head does not fit.
- **Language server.** Semantic tokens mark a trait name with the standard token type `interface` and a type
  parameter with `typeParameter`. Go to definition on a call through a bound opens the trait's method; go to
  implementation (`textDocument/implementation`) on a trait or a trait method lists the impls in the visible set.
  Hover on a call of a generic function shows the inferred type arguments. Completion after `x.` offers the trait
  methods that rule 3 of "Method calls and resolution" finds.

### Diagnostics

While `scripts.traits` is preview, every condition that only its forms can raise has a code in
`XINI8000`-`XINI8999`, as XIP-0003 requires, and its text may change between release lines. The last column is the
permanent code this proposal intends, in the unused block `XINI2700`-`XINI2799` of the script language, so that
other proposals leave it free; it is assigned at stabilization.

| Code | Severity | Message | Help | Permanent |
|---|---|---|---|---|
| `XINI8030` | error | {form} is not part of a trait: {detail} | per form: "a trait holds methods with `self`; put an associated function in the inherent impl", "a trait has no fields; declare a method that returns the value", "traits take no type parameters", "supertraits are not supported; add both bounds: `T: A + B`", "trait methods take no type parameters" | `XINI2700` |
| `XINI8031` | error | `impl {trait} for {type}` must stand in the file that declares `{trait}` or `{type}` | "move the impl to `{file of trait}` or `{file of type}`"; for a built-in type: "a built-in type is implemented in the file of the trait" | `XINI2701` |
| `XINI8032` | error | `{type}` implements `{trait}` twice | "remove one impl"; a note at the first one; for an alias: "`{alias}` is `{type}`" | `XINI2702` |
| `XINI8033` | error | `impl {trait} for {type}` is missing {methods} | "add `fn {name}(self...) -> ...`", one line per method, with the trait's signature | `XINI2703` |
| `XINI8034` | error | `{name}` is not a method of `{trait}` | "move it to `impl {type} { }`" | `XINI2704` |
| `XINI8035` | error | `{name}` does not match its declaration in `{trait}`: expected `{expected}`, found `{found}` | "write the signature of the trait, with `Self` as `{type}`" | `XINI2705` |
| `XINI8036` | error | `{type}` does not implement `{bound}`, which `{param}` of `{function}` requires; or: the impl of `{trait}` for `{type}` is in `{file}`, which this file does not see; or: `{file}` does not run scripts | "implement `{trait}` for `{type}`", "include `{file}`", or for a built-in bound "`{type}` has no `<`; `ord` holds for numbers, strings, ...", "user types do not implement built-in bounds" | `XINI2706` |
| `XINI8037` | error | trait `{trait}` used as a type | "use a type parameter: `fn f<T: {trait}>(x: T)`; for several types in one list, use an `enum`" | `XINI2707` |
| `XINI8038` | error | ambiguous method `{name}` on `{type}`: {candidates} | "call it qualified: `{trait}::{name}(x, ...)`" | `XINI2708` |
| `XINI8039` | error | `{trait}::{name}` clashes with {the field / the method} `{name}` of `{type}` | "rename the trait method" | `XINI2709` |
| `XINI8040` | error | type parameter `{param}` does not appear in a parameter of `{function}` | "a call infers type arguments from its arguments; use `{param}` in a parameter or remove it" | `XINI2710` |
| `XINI8041` | error | generic function `{function}` used as a value | "call it in a closure: `\|x\| {function}(x)`" | `XINI2711` |
| `XINI8042` | error | `{type}` cannot implement a trait here: {reason} | per reason: "only named types implement traits; wrap the value in a `struct`", "built-in bounds belong to the language; user types do not implement them", "a trait is not a type" | `XINI2712` |
| `XINI8043` | error | {what} exceeds the limit of {limit}; or: bound `{name}` is internal to the prelude | for a limit: "split the trait or the function"; for a bound: "use `equal`, `ord`, `displayable`, `numeric`, `integer`, `float` or a trait" | `XINI2713` |
| `XINI8045` | error | `{name}` in `where` is not a type parameter of `{function}` | "declare it: `fn {function}<{name}>(...)`" | `XINI2715` |
| `XINI8046` | error | the impl method `{name}` is marked `unsafe`, but `{trait}::{name}` is not | "mark the trait's method, or remove the mark" | `XINI2716` |

All are declared by `XiniScriptFeatureCodes` (`xini-script`), except `XINI8030` and the grammar part of
`XINI8045`, which the parser can raise and which `XiniSyntaxFeatureCodes` (`xini-syntax`) declares. The feature's
entry in the feature table lists `XINI8030` to `XINI8046` without `XINI8044`, which is not used. When the numbers are
built, a number that another feature has taken moves to the next free one, with the messages above.

Existing codes keep their numbers. Their help changes only where the feature is meant:

- At version 1.0, `XINI2105` for `trait`, `where`, `impl ... for` and `Self`, and `XINI2108` for a type parameter
  list on a script item, gain the help "traits and generics need `#xini 1.1` and `#feature preview scripts.traits
  for {line}`".
- At version 1.1 in a file that does not enable the feature, these forms are `XINI0228` of XIP-0003, naming
  `scripts.traits`.
- `XINI2307`, `XINI2209` and `XINI2316` on a value of a type parameter gain the help that names the missing bound.

### Example

`net.xini`, a team module:

```xini
#xini 1.1
#feature preview scripts.traits for 0.3
#module acme.net
#scripts allow

script {
    /// Something that listens on a network port.
    pub trait Listener {
        /// The port the listener binds.
        fn listen_port(self) -> u16;

        /// Whether binding the port needs elevated rights on most systems.
        fn is_privileged(self) -> bool = self.listen_port() < 1024;
    }

    /// Returns whether two listeners share a port.
    pub fn has_duplicate_ports<T: Listener>(xs: List<T>) -> bool {
        let ports = xs.map(|l| l.listen_port());
        ports.any(|p| ports.filter(|q| q == p).len() > 1)
    }

    /// Returns a line for a log, such as `admin=9090`.
    pub fn label<T>(name: string, x: T) -> string where T: displayable = "\{name}=\{x}";

    /// A port is a listener on its own.
    impl Listener for u16 {
        fn listen_port(self) -> u16 = self;
    }
}
```

`app.xini`:

```xini
#xini 1.1
#feature preview scripts.traits for 0.3
#scripts allow
#include 'net.xini'

script {
    use acme.net::Listener;
    use acme.net::has_duplicate_ports;

    struct Http { port: u16, tls: bool }

    impl Listener for Http {
        fn listen_port(self) -> u16 = self.port;
    }
}

[server]
http_port: u16 = 8080
admin_port: u16 = 9090
check distinct_ports = !has_duplicate_ports([Http { port: self.http_port, tls: false },
                                             Http { port: self.admin_port, tls: true }])
check admin_unprivileged = !self.admin_port.is_privileged()
summary = ${ acme.net::label("admin", self.admin_port) }
```

The host grants the feature with `XiniLoader.Builder.preview("scripts.traits")`. Both checks pass, and `summary` is
`admin=9090`. `impl Listener for Http` stands in `app.xini`, the file of `Http`; `impl Listener for u16` stands in
`net.xini`, the file of the trait, because `u16` is built in. `self.admin_port.is_privileged()` calls the default
method through the `u16` impl. Writing `let all: List<Listener> = ...` is `XINI8037`.

## Versioning

- **Feature entry.** All forms of this proposal form one feature, `scripts.traits`, which enters at the stage
  **preview** in release line `0.3`, with the lowest language version 1.1 (XIP-0003). A file uses them only with
  `#feature preview scripts.traits for 0.3` and the host's grant `preview("scripts.traits")` or `previewAll()`. On
  another release line the line is `XINI0224`; the file rebinds after reading the release notes. When the feature
  becomes stable it becomes part of the language version of the release that stabilizes it (1.2 or later), `xini
  migrate` removes its `#feature` lines, and its conditions take the permanent codes `XINI2700`-`XINI2716`.
- **Why preview.** Traits change name resolution and the checker more than any form of version 1.1. Preview lets the
  rules meet real modules for a release line before they are frozen, as XIP-0002 does for `unsafe`.
- **Why version 1.1 is enough.** The feature needs nothing of 1.1 except the `#feature` line; it gives meaning only
  to text that is an error at 1.0 and at 1.1 without the feature: `XINI2105` for `trait`, `where`, `impl A for B` and
  `Self`, and `XINI2108` for type parameter lists (the four cases of Motivation). A file at version 1.0 that requests
  the feature is `XINI0008` at its `#feature` line.
- **The file that writes the form decides, and calls count.** A file uses a form of the feature when it declares a
  trait, an impl or a generic function, writes a bound, and also when it calls a generic function or a trait method,
  or calls a method that exists for its receiver only through an impl. Each of these needs the `#feature` line in
  the calling file; otherwise it is `XINI0228`, which fails closed. A file without the feature may include a file
  with it, read and override its keys and call its non-generic functions; it cannot reach its traits.
- **Inactive branches.** At 1.0, and at 1.1 without the feature, the forms in an inactive branch are the warning
  `XINI1716` as every reserved form there. In a file that enables the feature they are parsed and not checked.
- **What 0.2.0 and 0.1.0 see.** In 0.2.0 the line `#feature preview scripts.traits for 0.3` names a newer release
  line and is `XINI0224` ("this file was written for XINI 0.3"); in 0.1.0 `#xini 1.1` is `XINI0001`. No release reads
  such a file with another meaning.
- **Later members.** A prelude method added in a later language version never takes a call from a user's method or
  trait: a file that raises its header keeps every call (see "New methods and raised files").
  Supertraits, generic types, generic impls and associated items enter, if ever, as features of their own.

## Compatibility

- **Existing files.** Every form gives meaning only to text that is an error today. A file that loads under 0.2.0
  loads with the same values, the same diagnostics and the same cost: a file without the feature has no trait in
  scope, so no method call changes its target, and only a bound looks for the names of the built-in bounds.
- **Conformance cases of 0.1.0.** `parsing/special-forms.diagnostics#generic-parameters`, `#where-clause`, `#trait`
  and `#impl-for` keep their expectations; they declare `#xini 1`. New cases cover the same text under the feature.
- **The prelude** of XIP-0001 is unchanged, with its bound list, its intrinsic forms and its build tests.
- **Java API.** The configuration API is unchanged. The additions to `xini-script` are on types marked
  `@ApiStatus.Experimental`.
- **Output.** No export, audit field or saved file changes for a file without the feature. The formatter output of
  existing files is unchanged.
- **`INI-1`.** Untouched: an INI-level file has no scripts, no directives and no features, so none of this text can
  stand in one.

## Security

- **Authority.** None is added. A trait method is a pure item function; it reads keys only as item functions do, and
  writes none. The packages that parse, check and run scripts import nothing new, and the list of built-in functions
  is unchanged: traits add no intrinsic.
- **Dispatch.** Every call target is resolved at check time from names in the file's visible set; there is no lookup
  by name or by value at run time, no reflection and no trait object.
- **Secrets.** No new view of a value; taint follows the resolved calls, including the impls chosen at each generic
  call, so a secret cannot leave through a generic function unseen. Diagnostics show types, never values.
- **`unsafe`.** An impl cannot add a mark the trait does not show (`XINI8046`), so a generic caller never bypasses one.
- **Limits.** A call through a bound charges as a call; call depth bounds recursion, also with changing type
  arguments. Checking is linear: bodies are checked once, not per type argument, and the caps of "Limits" bound the
  work per signature. Recognising the forms when the feature is off reads at most 8 tokens of a node the stable
  grammar already rejects, as XIP-0003 requires.
- **Coherence.** One impl per pair, in a file determined by the include graph; no combination of files, host-prefix
  modules or library versions can introduce a second impl that changes which code a call runs.
- **Supply chain.** None: no dependency, no new artifact.

## Conformance

While the feature is preview the cases form the group `preview/scripts.traits/`, with a `provisional.tsv` that marks
the expectations that may still change; at stabilization they move to `script/traits/`, take the permanent codes and
lose the mark. Unless a case says otherwise, its files declare `#xini 1.1`, `#scripts allow` and `#feature preview
scripts.traits for` the running release line, and the host grants the feature.

| Group / case | Expectation |
|---|---|
| `traits/declare/methods` | a trait with a required and a default method loads; the default calls the required one |
| `traits/declare/not-members` | a field, a method without `self`, `const`, a type parameter on the trait or on a method, `trait A: B` are each `XINI8030` |
| `traits/declare/default-opaque` | a default body that reads a field of `self` is `XINI2209` |
| `traits/declare/names` | a trait named like a struct of the file is `XINI2203`; beside a `trait ord`, `T: ord` is that trait and `T: xini.prelude::ord` the built-in bound; `let ord = 1` and `struct ord` load |
| `traits/declare/pub` | a `pub trait` of a named file is imported with `use` and named qualified; a private one is `XINI2204` |
| `traits/impl/complete` | an impl without a required method is `XINI8033`; with an extra method `XINI8034`; with another result type `XINI8035` |
| `traits/impl/default-override` | an impl that gives a default method runs its own body; one that does not runs the default |
| `traits/impl/targets` | impls for a struct, an enum, a quantity type, `int`, `duration` load; for `List<int>`, `int?`, `(int, int)`, `fn(int)`, `()`, a trait, `ord` are `XINI8042` |
| `traits/impl/alias` | `impl A for int` and `impl A for i32` in one file are `XINI8032`; an impl for a `type` alias of `int` is the impl for `int` |
| `traits/impl/clash` | a trait method named like a field or an inherent method is `XINI8039`; one named like the built-in method `len` of `string` loads; a method of a library trait named like a field or an inherent method loads, and `x.name()` is the inherent one |
| `traits/coherence/home` | impl in the trait's file and in the type's file load; in a third file that sees both it is `XINI8031`; for `int` outside the trait's file `XINI8031` |
| `traits/coherence/single-home` | the trait's file and the type's file each attempt the impl: the include that would make both possible is `XINI1406` |
| `traits/coherence/not-visible` | a value of a type whose file, holding the impl, is not visible: the call is `XINI8036` with the include help |
| `traits/coherence/deny-file` | an impl in a `deny` file does not exist: the use is `XINI8036`; the quantity type of that file is still nameable |
| `traits/generic/bounds` | `at_least(5, 1)`, `at_least(2s, 1s)` give `5`, `2s`; `at_least(P {..}, P {..})` is `XINI8036` naming `ord` |
| `traits/generic/where` | bounds inline, in `where`, and split between both mean the same; `where x: int` on a non-parameter is `XINI8045` |
| `traits/generic/inference` | a type parameter used only in the result is `XINI8040`; `f(1, 2L)` with `(T, T)` is `XINI2301` |
| `traits/generic/opaque` | in a body, `x == y` without `equal` is `XINI2307`, `x < y` without `ord` is `XINI2307`, `"\{x}"` without `displayable` is `XINI2316`, each with the bound in the help; `x + 1` is `XINI2302` and `x + 1.to<T>()` loads |
| `traits/generic/prelude-calls` | a body with `T: ord` calls `max`, `clamp` and `xs.sorted()`; with `T: integer` calls `checked_add` |
| `traits/generic/not-a-value` | `xs.map(at_least)` is `XINI8041`; `xs.map(\|x\| at_least(x, 1))` loads |
| `traits/generic/recursion` | a generic function that calls itself with another type argument loads; deep recursion traps at the call-depth limit |
| `traits/generic/limits` | 9 type parameters, 9 bounds on one parameter, a trait of 65 methods are each `XINI8043`; `T: cast` and `T: data` are `XINI8043`; beside an own `trait data`, `T: data` loads |
| `traits/generic/where-not-allowed` | a type parameter list on a `struct` and an `enum` stays `XINI2108`; on a section-level `fn` it keeps its 0.1.0 error |
| `traits/call/resolution` | inherent methods, trait methods, built-in methods and the members of `Any` are found in that order; a trait not imported is not searched; the qualified form works without `use` |
| `traits/call/hides-built-in` | with a trait method `len` for `string`, `"abc".len()` is the trait's in a file that imports the trait and `3` in a file that does not; `string::len("abc")` is `3` in both |
| `traits/call/later-built-in` | with a test method `string.shout` at 1.2, a file whose trait gives `shout` to `string` has the same result at 1.1 and at 1.2; the same for a trait bound beside `integer` in a generic body |
| `traits/call/library-trait` | with a test library trait that gains an impl for `u16` at 1.2, a user trait with a method of the same name keeps the call; the same for a new library trait behind a glob |
| `traits/call/library-trait-grows` | with a test library trait that gains `label` with a default body at 1.2: an impl without it loads at 1.1 and at 1.2; an own method `label`, a field `label`, a user trait with `label` and an older library method `label` keep their calls; `Trait::label(x)` is the new one |
| `traits/call/library-impl-later` | a test library trait has `label` since 1.1, `string` gets a built-in `label` at 1.2 and the library's impl of the trait at 1.3: `s.label()` is the built-in one at 1.2 and at 1.3 |
| `traits/generic/later-bound` | with a test bound `hashable` at 1.2, a file with its own `trait hashable` and `T: hashable` has the same result at 1.1 and at 1.2 |
| `traits/call/ambiguous` | two imported traits of user files with the same method for one type: `XINI8038`; the qualified calls load |
| `traits/call/no-dyn` | `x: Listener`, `List<Listener>`, `dyn Listener` are `XINI8037`, `XINI8037`, `XINI2105` |
| `traits/call/dispatch` | a generic function called with two types runs each type's impl; the result of each call is pinned |
| `traits/cost/call` | a call through a bound charges the same steps and depth as the equivalent direct call; the step count of a fixed program is pinned |
| `traits/secret/taint` | a generic call whose chosen impl reads a secret key makes the entry-form script tainted: without `secret` `XINI2506`; with another impl that reads none, it loads without `secret` |
| `traits/secret/value` | a trait method called on a value read from a `secret` key in a `secret` computed value: the value is secret; a trap inside shows the summary only |
| `traits/unsafe/marks` | with `syntax.unsafe`: a marked trait method needs `unsafe { }` through a bound and qualified; a mark on an impl method of an unmarked trait method is `XINI8046`; before `trait` and `impl ... for` `XINI8005` |
| `traits/attributes/deprecated` | with `syntax.attributes`: a deprecated trait warns at a bound and an impl, a deprecated trait method at each call; on an impl method it is refused |
| `traits/docs/inherit` | an impl method without `///` shows the trait method's text in the documentation model; `///` before `impl A for B` is the dangling-comment lint |
| `traits/gate/version-1.0` | the four 0.1.0 texts at `#xini 1` keep `XINI2108`, `XINI2105`; the help names `#xini 1.1` and the feature |
| `traits/gate/feature-off` | the same texts at `#xini 1.1` without the `#feature` line are `XINI0228`; a call of a generic `pub fn` of an included file with the feature is `XINI0228` |
| `traits/gate/host-off` | the `#feature` line without the host's grant is the warning `XINI0231`; each form is then `XINI0228` with the host's help |
| `traits/gate/inactive` | the forms in an inactive branch are `XINI1716` without the feature and clean with it |
| `traits/example/listeners` | the two files of the Example load with the values shown |

Fuzz targets: the script parser target runs with the feature on and off; with it off, every input that contains
`trait`, `where`, `for` after `impl` or `<` after an item name gives the same tree as without the recognition step,
apart from the code of the reported error.

## Alternatives

- **Do nothing.** Users copy helpers per type and pass closures where a contract is meant. Rejected: libraries are
  where XINI is going (XIP-0001), and a library without named contracts multiplies copies in its users.
- **Generics without traits.** Type parameters with the six built-in bounds only. Half the size, and it already
  removes the copies per number type. Rejected as the whole answer, because it gives libraries no named contract; it
  remains the fallback if the owner finds traits too large (Open questions).
- **Java's `implements` in the type** (`struct Http implements Listener { ... }`). Familiar, but a type could then
  only implement traits its own file knows, and `int` or `duration` could implement none. XINI already keeps methods
  apart from data in `impl` blocks. Rejected.
- **Structural satisfaction**, as Go interfaces: a type meets a trait when it has methods of those names. No impl to
  write, but two unrelated methods of the same name meet a contract by accident, and the reader cannot see which types
  meet it. Rejected.
- **Trait objects (`dyn`).** Heterogeneous lists without an enum. Rejected for the reasons of "Static dispatch": the
  call graph would depend on values, which the taint rule, the effect checker and the audit cannot follow.
- **Copying the body per type argument** (monomorphisation, Rust and C++). Same behaviour, more memory and check work
  per call site, and polymorphic recursion would need a limit of its own. Rejected for passing the resolved impls.
- **Rust's orphan rule plus a load-wide overlap check.** Unneeded: with acyclic includes the rule already leaves one
  file for each pair.
- **Swift's retroactive conformance with a warning.** Rejected: a warning that a future library may break the impl is
  worse than a rule that makes the break impossible.
- **Prelude traits now (`Ord`, `Eq`, `Display`) and target 0.2.0.** Rejected: XIP-0001 does not need them, and it
  would make reviewed intrinsics run user code in the same release as the prelude itself (see "The prelude").
- **An error when a built-in method and a trait method have one name**, at the impl (`XINI8039`) or at the call
  (`XINI8038`). This was the first design. It never changes a target silently. Rejected: each method that the prelude
  gains would break the raised files that have the name.
- **The built-in method wins over the trait**, as in Kotlin, where "the member function takes precedence" over an
  extension ([Extensions][extensions]). Rejected: a new member would take over the calls of a raised file without a
  message.
- **Explicit type arguments at calls** (`f::<int>(x)`, Rust's turbofish). Not needed when every type parameter
  appears in a parameter, and one less syntax to learn. Rejected for now.
- **Stable at once, no preview.** Faster, but the resolution rules would be frozen before any module used them.
  Rejected.

## Prior art

- **Rust traits.** A trait's body is "a default for any implementation which does not override it", and generic items
  "use traits as bounds on their type parameters" ([Reference, Traits][reference-traits]). An impl needs "the trait or
  at least one of the types" to be local ([Reference, Implementations, Orphan
  rules][reference-implementations-orphan-rules]). XINI takes the spelling, defaults, bounds, `where` and the orphan
  rule; it avoids trait objects and their "dyn compatibility" rules, supertraits, associated items and generic impls.
  New traits in Rust's prelude can make calls ambiguous, so they came with a new edition
  ([Edition Guide][rust-2021-prelude]). XINI gives the user's trait the higher rank instead.
- **Java interfaces and bounded type variables.** Interfaces with `default` methods
  ([JLS 9.4](https://docs.oracle.com/javase/specs/jls/se25/html/jls-9.html#jls-9.4)) and bounds `T extends A & B`
  ([JLS 4.4](https://docs.oracle.com/javase/specs/jls/se25/html/jls-4.html#jls-4.4)). XINI takes the meaning one to
  one and "the implementation lives with the type"; it avoids virtual dispatch on every call and the diamond rules of
  default methods, which cannot arise without supertraits.
- **Kotlin.** An upper bound "corresponds to Java's extends keyword", and several bounds need "a separate where-clause"
  ([Generics][generics]). XINI takes inline bounds for the short case and `where` for the long one; it allows `+` inline
  as well, so `where` is a choice of layout, not of power.
- **Swift protocols.** Protocol extensions "provide a default implementation", and an extension can make an existing
  type conform ([Protocols][protocols]). A conformance of an imported type to an imported protocol may later clash, and
  "it is indeterminate which definition" applies ([SE-0364][se-0364]). XINI takes impls for built-in types and forbids
  the retroactive case outright.
- **Go type constraints.** An interface used as a constraint may list a type set
  ([Specification, Type constraints](https://go.dev/ref/spec#Type_constraints)). XINI's built-in bounds are type sets
  of this kind, written in the same position as trait bounds.

[reference-traits]: https://raw.githubusercontent.com/rust-lang/reference/master/src/items/traits.md
[reference-implementations-orphan-rules]: https://raw.githubusercontent.com/rust-lang/reference/master/src/items/implementations.md
[extensions]: https://raw.githubusercontent.com/JetBrains/kotlin-web-site/master/docs/topics/extensions.md
[rust-2021-prelude]: https://raw.githubusercontent.com/rust-lang/edition-guide/master/src/rust-2021/prelude.md
[generics]: https://raw.githubusercontent.com/JetBrains/kotlin-web-site/master/docs/topics/generics.md
[protocols]: https://raw.githubusercontent.com/swiftlang/swift-book/main/TSPL.docc/LanguageGuide/Protocols.md
[se-0364]: https://raw.githubusercontent.com/swiftlang/swift-evolution/main/proposals/0364-retroactive-conformance-warning.md

## Open questions

1. **Target.** XIP-0001's prelude does not need traits: its bounds are a closed list and its generic forms are
   reserved to the intrinsic modules. Default: 0.3.0, preview, as specified. The owner may move it to 0.2.0; the design
   does not change, only the release line in the `#feature` line.
2. **User impls of built-in bounds.** Should a user type implement `ord` (by a `cmp` method) and `displayable` (by a
   `to_string` method), so that `max`, `sorted` and interpolation accept it? Default: no in this proposal; a later
   proposal, with the cost rows of the affected intrinsics reviewed. The bound names are fixed here so that no
   signature changes then.
3. **Generics only.** If the owner judges traits too large for one step: ship type parameters with built-in bounds
   first, traits later. Default: both together, as specified.
4. **Impl targets that are not named types** (`impl A for List<int>`, generic impls `impl<T: A> A for List<T>`).
   Default: no; a type is wrapped in a struct. Generic impls would need an overlap check that this design avoids.
5. **Associated functions and constants in traits** (`fn default() -> Self`, `const ZERO: Self`). They need paths on
   a type parameter (`T::default()`). Default: no.
6. **Supertraits** (`trait Service: Listener`). Default: no; a function writes `T: Service + Listener`.
7. **Inherent impls of quantity types.** A trait impl gives a quantity type methods while `impl Ticks { }` stays
   `XINI2208`. Default: as specified; whether inherent impls of quantity types follow is a separate question.
8. **Calls from a file without the feature.** Default: a call of a generic function or a trait method needs the
   feature in the calling file (fail closed). The other choice lets a stable file call a preview library without
   consent.
9. **Code numbers.** Default: `XINI8030`-`XINI8046` while preview and `XINI2700`-`XINI2716` at stabilization, without
   `XINI8044` and `XINI2714`; a number taken by another feature when this is built moves to the next free one, with the
   messages above.

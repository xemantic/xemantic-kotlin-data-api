# xemantic-kotlin-data-api

API-friendly data classes for Kotlin

[<img alt="Maven Central Version" src="https://img.shields.io/maven-central/v/com.xemantic.kotlin/xemantic-kotlin-data-api-annotations">](https://central.sonatype.com/artifact/com.xemantic.kotlin/xemantic-kotlin-data-api-annotations)
[<img alt="GitHub Release Date" src="https://img.shields.io/github/release-date/xemantic/xemantic-kotlin-data-api">](https://github.com/xemantic/xemantic-kotlin-data-api/releases)
[<img alt="license" src="https://img.shields.io/github/license/xemantic/xemantic-kotlin-data-api?color=blue">](https://github.com/xemantic/xemantic-kotlin-data-api/blob/main/LICENSE)

[<img alt="GitHub Actions Workflow Status" src="https://img.shields.io/github/actions/workflow/status/xemantic/xemantic-kotlin-data-api/build-main.yml">](https://github.com/xemantic/xemantic-kotlin-data-api/actions/workflows/build-main.yml)
[<img alt="GitHub branch check runs" src="https://img.shields.io/github/check-runs/xemantic/xemantic-kotlin-data-api/main">](https://github.com/xemantic/xemantic-kotlin-data-api/actions/workflows/build-main.yml)
[<img alt="GitHub commits since latest release" src="https://img.shields.io/github/commits-since/xemantic/xemantic-kotlin-data-api/latest">](https://github.com/xemantic/xemantic-kotlin-data-api/commits/main/)
[<img alt="GitHub last commit" src="https://img.shields.io/github/last-commit/xemantic/xemantic-kotlin-data-api">](https://github.com/xemantic/xemantic-kotlin-data-api/commits/main/)

[<img alt="GitHub contributors" src="https://img.shields.io/github/contributors/xemantic/xemantic-kotlin-data-api">](https://github.com/xemantic/xemantic-kotlin-data-api/graphs/contributors)
[<img alt="GitHub commit activity" src="https://img.shields.io/github/commit-activity/t/xemantic/xemantic-kotlin-data-api">](https://github.com/xemantic/xemantic-kotlin-data-api/commits/main/)
[<img alt="GitHub code size in bytes" src="https://img.shields.io/github/languages/code-size/xemantic/xemantic-kotlin-data-api">]()
[<img alt="GitHub Created At" src="https://img.shields.io/github/created-at/xemantic/xemantic-kotlin-data-api">](https://github.com/xemantic/xemantic-kotlin-data-api/commits)
[<img alt="kotlin version" src="https://img.shields.io/badge/dynamic/toml?url=https%3A%2F%2Fraw.githubusercontent.com%2Fxemantic%2Fxemantic-kotlin-data-api%2Fmain%2Fgradle%2Flibs.versions.toml&query=versions.kotlin&label=kotlin">](https://kotlinlang.org/docs/releases.html)
[<img alt="discord users online" src="https://img.shields.io/discord/811561179280965673">](https://discord.gg/vQktqqN2Vn)
[![Bluesky](https://img.shields.io/badge/Bluesky-0285FF?logo=bluesky&logoColor=fff)](https://bsky.app/profile/xemantic.com)

```kotlin
@DataApi
class Person(
    val name: String,
    val age: Int?
)

val ada = Person {
    name = "Ada"
    age = 36
}
```

Everything a `data class` gives you except the parts that freeze your API: the constructor is hidden, a generated builder DSL is the way in, and the class stays free to gain properties without breaking anything already compiled against it.

## Why?

Kotlin's own [backward compatibility guidelines for library authors](https://kotlinlang.org/docs/api-guidelines-backward-compatibility.html#avoid-using-data-classes-in-your-api) state it plainly — **avoid using data classes in your API**:

> In regular development, the strength of data classes is the extra functions that are generated for you.
> In API design, this strength becomes a weakness.

A `data class` publishes its primary constructor *and* its generated `copy` as binary API, which freezes the property list into two signatures at once.
Adding a property changes both, and giving it a default value does not save you — the caller's bytecode is linked against the signature that existed when it was compiled, and that signature is gone:

```kotlin
data class User(val name: String, val email: String)
// public final User copy(java.lang.String, java.lang.String)

data class User(val name: String, val email: String, val active: Boolean = true)
// public final User copy(java.lang.String, java.lang.String, boolean)
```

Callers compiled against the previous version fail at runtime with a `NoSuchMethodError`, so the model cannot grow without a major release — for a payload class that exists precisely to gain fields as the service behind it evolves, that is the whole lifecycle.
The generated `componentN` functions add a second constraint on top: they turn the parameter *order* into behavioral API, so swapping two properties of the same type still compiles, still links, and silently swaps the values at every destructuring call site.

The guidelines' own way out is to hand-write around the generated members:

> It's possible to work around these issues by manually writing a secondary constructor and overriding the `copy` method.
> However, the effort involved negates the convenience of using a data class.

The `@DataApi` annotation, backed by a K2 compiler plugin, *is* that workaround — generated rather than hand-written.
In the `Person` above, `equals`, `hashCode`, `toString` and a `copy` are all still there, but none of them pins the property list down:

* **The constructor is not API.** It is lowered to `private`, so nothing outside the class is linked against its signature and adding a property changes nothing a caller can see.
* **`copy` is not positional.** It takes a builder block — `copy(block: Builder.() -> Unit)` — a signature that does not mention the properties at all, and therefore does not change when they do.
* **Growing the model is purely additive.** A new property adds a new `var` to the generated `Builder`; every previously compiled call site keeps linking to exactly what it linked to before.
* **No `componentN` is generated.** Destructuring is the one `data` class feature deliberately left out, because it is positional by nature and would put the property *order* back into the API the plugin just took it out of. Reorder the constructor freely.

Two things follow for free, once the builder rather than the constructor is the way in:

* **Wide, mostly optional models read well.** API payloads tend to have many properties, most of them optional. Constructing them with named arguments produces a wall of `property = null` noise that looks nothing like the payload it maps to; assigning only what is present does not.
* **Nesting reads structurally.** A nested request object built out of nested constructor calls reads inside-out, while the payload it describes is a tree — and a tree is what nested DSL blocks look like.

### What about `@IntroducedAt`?

`@DataApi` is not the only way to keep a payload class evolving.
Kotlin 2.4 introduced [`@IntroducedAt`](https://kotlinlang.org/docs/api-guidelines-backward-compatibility.html#use-overloads-to-preserve-binary-compatibility) (Experimental, behind `@OptIn(ExperimentalVersionOverloading::class)`), which tags a newly added optional parameter with the version that introduced it and has the compiler emit hidden overloads for the older signatures.
It genuinely fixes the problem above, and it is not JVM-only: annotating `active` in the `User` example lets a client compiled against the previous version keep linking and running, and the klib ABI carries both constructors *and* both `copy` overloads on JS, WasmJs and Native alike.

What it costs is the freedom to shape the constructor:

* the annotated parameter **must have a default** — *"`@IntroducedAt` annotation can only be added to parameters with default values"* — so a genuinely required property can never be added compatibly,
* versioned parameters must come **last** — *"A required parameter appears after an optional parameter annotated with `@IntroducedAt`"* — so the property list becomes append-only, ordered by release history rather than by what the payload looks like,
* every property added after 1.0 carries a version string forever, in a mechanism that is still Experimental,
* it cannot overload `componentN`, which is what makes the append-only restriction load-bearing rather than incidental.

`@DataApi` reaches the same binary stability structurally instead of by bookkeeping: there is no constructor in the API to keep stable, `copy` never mentions the properties, nothing needs annotating, and the property list can be reordered freely because no `componentN` was ever generated.
The trade is the one described under [Required properties](#required-properties) — `@DataApi` *can* add a required property, and reports it at runtime rather than refusing it at compile time.

### What about multi-field value classes?

The better-immutability proposals ([KEEP-0453](https://github.com/Kotlin/KEEP/blob/main/proposals/KEEP-0453-better-immutability-value-classes-motivation.md), [KEEP-0454](https://github.com/Kotlin/KEEP/blob/main/proposals/KEEP-0454-better-immutability-value-classes-MFVC.md)) would lift the single-property restriction on `value class`, and [name-based destructuring](https://github.com/Kotlin/KEEP/blob/main/proposals/KEEP-0438-name-based-destructuring.md) has been Experimental since 2.3.20.
They agree with `@DataApi` on one of the two points and diverge on the other.

A multi-field value class generates **no `componentN`** — *"Unlike data classes, MFVCs do not support positional-based destructuring"* — so property order stops being API there too, reached by the same reasoning.
But the positional primary constructor stays, and KEEP-0454 is explicit that adding a property to an MFVC is not binary compatible, the primary properties being the value's entire state: *"moving a property from or to primary properties is a breaking change, and there is no intended way to preserve compatibility."*
No `copy` is generated either, and its ergonomic replacement — `copy var` — is a separate, also unaccepted proposal.

Neither KEEP is accepted, both give the type `value` rather than reference semantics, and name-based destructuring deliberately leaves `data` classes alone: *"This KEEP does not change the current behavior of data classes. In particular, `componentN` functions are still generated."*
Since those functions stay in the ABI, a reordered `data` class keeps mis-feeding call sites that were compiled earlier, whatever syntax new code uses to destructure.

## Usage

Apply the Gradle plugin next to one of the Kotlin plugins (`multiplatform`, `jvm` or `android`):

```kotlin
plugins {
    kotlin("multiplatform") version "2.4.10"
    id("com.xemantic.kotlin.data.api") version "0.2.0"
}
```

The plugin registers the compiler plugin on every compilation and adds the `@DataApi` annotations dependency to the right source set (`commonMainImplementation` for multiplatform, `implementation` for JVM/Android), so no explicit dependency declaration is needed.
If none of the supported Kotlin plugins is applied, the build fails with an explanation instead of leaving you with an unresolved `@DataApi` reference.

Then annotate a class:

```kotlin
import com.xemantic.kotlin.data.api.DataApi

@DataApi
class Person(
    val name: String,
    val age: Int?
)
```

## What the compiler plugin generates

For every `@DataApi` class the plugin:

* **lowers every constructor to `private`** — primary *and* secondary — so that the builder is the only way in,
* **generates a nested `Builder`** holding a `var` per primary-constructor property, plus `build()`,
* **generates a factory function named after the class**, `fun Person(block: Builder.() -> Unit)`, which is what enables the `Person { … }` form,
* **generates `copy(block: Builder.() -> Unit)`**,
* **generates `equals`, `hashCode` and `toString`** exactly the way the compiler generates them for a `data` class,
* **marks the `Builder` with `@DataApiDsl`** — a `@DslMarker` — so a nested DSL block cannot silently assign a property of the enclosing builder.

`private` rather than `internal`, because `internal` is a Kotlin-only boundary: an internal *function* is name-mangled in the bytecode, but a constructor cannot be, so the JVM backend emits it as `ACC_PUBLIC` and Java callers keep the positional constructor — and with it the parameter order — as binary API.
A private constructor is `ACC_PRIVATE`, and `build()` reaches it through the synthetic accessor the compiler generates for a nested class.

Roughly, `Person` above ends up equivalent to hand-writing:

```kotlin
class Person private constructor(
    val name: String,
    val age: Int?
) {

    @DataApiDsl
    class Builder {
        var name: String? = null
        var age: Int? = null
        fun build(): Person { /* validates, then calls the constructor */ }
    }

    fun copy(block: Builder.() -> Unit): Person { /* … */ }

    override fun equals(other: Any?): Boolean { /* … */ }
    override fun hashCode(): Int { /* … */ }
    override fun toString(): String { /* … */ }

}

fun Person(block: Person.Builder.() -> Unit): Person = Person.Builder().apply(block).build()
```

A top-level function — the same idiom as kotlinx's own `Json { … }` — which leaves the class without a generated companion object, and so free to compose with other compiler plugins; see [kotlinx.serialization](#kotlinxserialization) below.
For a **nested** class the factory is generated into the enclosing type instead — its companion object, or the object itself — so `Payload.Base64 { … }` still reads as the constructor it replaces:

```kotlin
sealed class Payload {
    @DataApi
    class Base64(val mediaType: String, val data: String) : Payload()
}

val payload = Payload.Base64 {
    mediaType = "image/png"
    data = "iVBORw0KGgo="
}
```

The builder can also be used directly, which is handy when the properties are assigned conditionally:

```kotlin
val person = Person.Builder().apply {
    name = "Ada"
    age = 36
}.build()
```

### Required properties

Every builder property is nullable, so any of them can be left unset.
A property whose constructor parameter is **non-nullable and has no default** is required, and `build()` reports *all* the missing ones at once, in declaration order:

```kotlin
Person { age = 42 }
// IllegalArgumentException: Cannot build Person: missing required properties [name]
```

Note what this trades away.
With a `data` class, adding a required property breaks every call site at *compile* time, which is precisely why the constructor cannot evolve; here the same addition leaves callers compiling and moves the failure to `build()` at runtime.
That is the point — the class becomes free to grow — but a property added as required is a change consumers discover when they run the code, not when they build it, so grow the model with nullable or defaulted properties wherever the payload allows it.

### Nesting

Because each `@DataApi` type contributes its own DSL, a nested model reads like the payload it describes:

```kotlin
val company = Company {
    name = "Xemantic"
    headquarters = Address {
        street = "Main St 1"
        city = "Berlin"
    }
}
```

### Constructor defaults

Primary-constructor default values are honored by the builder, including defaults referring to preceding properties:

```kotlin
@DataApi
class Server(
    val host: String,
    val port: Int = 8080,
    val protocol: String? = "https",
    val url: String = "$protocol://$host:$port",
    val comment: String? = null
)

Server { host = "xemantic.com" }.url  // "https://xemantic.com:8080"
Server { host = "xemantic.com"; port = 443 }.url  // "https://xemantic.com:443"
```

The builder distinguishes *"left unset"* from *"explicitly assigned `null`"*, so a default is applied only to a property that was never touched — assigning `null` to a nullable property keeps the `null`, and assigning `null` to a non-nullable one is reported as missing.

### Generic classes

A `@DataApi` class may be generic, and the type arguments flow through the whole generated DSL:

```kotlin
@DataApi
class Response<T, E>(
    val data: T,
    val error: E?,
    val status: Int = 200
)

val response = Response {              // inferred as Response<String, Int>
    data = "payload"
    error = 42
}

val empty = Response<String, Int> {    // or stated explicitly
    data = "payload"
}
```

The `Builder` carries its own copies of the class's type parameters, since a nested class cannot refer to the type parameters of the class it is nested in — so the direct form is `Response.Builder<String, Int>()`.

A property typed `T` counts as **required**, even though an unbounded `T` can be instantiated with a nullable type: it is the property the caller is expected to assign, and leaving it unset would hand a null to a parameter that, for `Response<String, …>`, is a non-null `String`.
Declare the property as `T?` for a payload that may legitimately be absent.

Type parameters have to be **invariant and unbounded**.
A covariant `out T` cannot occupy the `var data: T?` position a builder needs, and an upper bound would have to be mirrored onto the builder's own type parameters at a point in compilation where the bound has no resolved type yet.
Both are rejected with a diagnostic rather than silently mis-generated.

### `copy`

`copy` takes a builder block instead of named arguments, and routes through the same validation:

```kotlin
val older = ada.copy { age = 37 }
val ageless = ada.copy { age = null }
ada.copy { name = null }  // IllegalArgumentException: … missing required properties [name]
```

Properties not mentioned in the block — including `private` ones the caller cannot even see — are carried over from the original instance as built, not re-defaulted.

### Visibility

The generated `Builder` re-exposes each property at its *declared* visibility, so a `@DataApi` class does not accidentally publish what its author hid:

```kotlin
@DataApi
class Credentials(
    val user: String,
    internal val token: String,
    private val salt: String? = "pepper"
)
```

`salt` is settable by nobody, readable only by the generated `build`, and carried over by `copy`.

### User-declared members

An `equals`, `hashCode` or `toString` you declare yourself is left in place and nothing clashing is generated — the same rule the Kotlin compiler applies to `data` classes.
A *typed* overload such as `fun equals(other: Money)` does not count, since it overloads rather than overrides `Any.equals`, so the real `equals(Any?)` is still generated.

### Sealed hierarchies

`@DataApi` does not apply to a sealed class itself — `build()` would have nothing to instantiate — but it applies to each concrete leaf, which is where a polymorphic payload carries its properties:

```kotlin
sealed class Shape {
    abstract val id: String
}

@DataApi
class Circle(
    override val id: String,
    val radius: Double
) : Shape()

val shape: Shape = Circle {
    id = "c"
    radius = 2.0
}
```

A property inherited from the sealed base is set through the builder like any other, `when` over the hierarchy stays exhaustive, and lowering the leaf's constructor to `private` does not interfere with it calling its base's constructor.
Leaves nested *inside* the base get their factory function in the base's companion object, so a polymorphic `@Serializable` hierarchy discriminated by `@SerialName` reads as `Payload.Base64 { … }` — see [kotlinx.serialization](#kotlinxserialization) below.

### kotlinx.serialization

A model that crosses an API boundary usually has to serialize, and `@DataApi` composes with `@Serializable` with no boilerplate at all:

```kotlin
@Serializable
@DataApi
class Point(
    val x: Int,
    val y: Int?
)

Json.encodeToString(Point { x = 1; y = 2 })  // {"x":1,"y":2}
Json.decodeFromString<Point>("""{"x":1,"y":2}""")
```

What makes this work is that the plugin generates no companion object.
A companion *generated* by a compiler plugin can be extended by no other plugin, and two plugins each generating one for the same class fails the compilation outright — so the only companion here is the one kotlinx.serialization generates for `serializer()`, and neither plugin needs anything declared by hand.

Deserialization drives the private primary constructor, which the generated serializer reaches as a nested declaration of the class it deserializes, so lowering the constructor costs nothing here.

One case still needs the line: a **nested** `@DataApi` class, whose factory goes into the enclosing class's companion object.
That companion has to be one the enclosing class declares — the plugin never generates it.
Generating it would silently add a public `Companion` to a class you never annotated, part of its binary API from then on, and would collide with any other plugin contributing a companion to the same class, kotlinx.serialization among them.

```kotlin
@Serializable
sealed class Payload {

    @Serializable
    @DataApi
    class Base64(val mediaType: String, val data: String) : Payload()

    companion object   // ← shared ground: `serializer()` and `Base64(block)` both land here

}
```

Forgetting it is a compile-time error naming the fix, not the internal compiler error it would otherwise be.
An enclosing `object` needs nothing: it hosts the factories of the classes nested in it directly, having no companion to delegate to.

## Applicable class shapes

`@DataApi` applies to a **final class** with a **primary constructor** whose every parameter declares a `val`/`var` property.
Anything the generated code could not express is rejected at compile time with a diagnostic explaining why.
In particular the class must not be:

* an interface, object, annotation class, enum or enum entry,
* an `inner`, `local`, `abstract`, `sealed` or `open` class — `abstract` and `sealed` because `build()` has nothing to instantiate (annotate the concrete leaves instead), `open` for the same reason a `data` class is final, that the generated `equals` tests `other is Person` and a subclass would pass it,
* a class declaring a nested `Builder` of its own (the plugin generates one),
* a class with a primary-constructor parameter that is not a property, or is a `vararg`,
* a generic class whose type parameters are variant or bounded,
* a `data` or `value` class — it generates the very members those generate,
* a class with a `private` primary-constructor property that has no default value, which nothing could ever assign,
* a class nested in a class that declares no `companion object` of its own.

## IDE support

Out of the box, the IntelliJ K2 analyzer does not run this plugin, so code using the synthesized DSL is reported as broken even though it compiles and runs:
`Person.Builder` and `copy { … }` come out as *"Unresolved reference"*, while `Person { … }` binds to the constructor instead of the generated factory and reports *"No value passed for parameter 'name'"*.

This is not specific to `@DataApi`.
IntelliJ loads only a fixed set of **bundled** K2 compiler plugins — kotlinx.serialization, all-open, no-arg, parcelize, Compose and a handful of others — and ignores every third-party one, however the build wires it.
Behind that restriction is a real incompatibility: the IDE analyzes with the kotlinc bundled in its own build, not with the Kotlin the project compiles with, and the FIR declaration-generation API this plugin is built against is not stable between the two.

### Kotlin External FIR Support

[Kotlin External FIR Support](https://plugins.jetbrains.com/plugin/26480-kotlin-external-fir-support) (KEFS) closes exactly that gap.
It recognises the compiler plugin jar the build already resolves and hands the IDE a build of the same plugin made against the IDE's own kotlinc — which this project publishes for that purpose.

1. Install **Kotlin External FIR Support** from the JetBrains Marketplace.
2. Open **Tools → Kotlin External FIR Support → Artifacts** and add a plugin with:
   * **Name**: `xemantic-kotlin-data-api`
   * **Coordinates**: `com.xemantic.kotlin:xemantic-kotlin-data-api-compiler-plugin`
   * **Version matching**: `Exact`
   * **Repositories**: `Maven Central`, which KEFS ships with
3. Reload the Gradle project.

The build is not touched at all, and the settings land in `.idea/kotlin-plugins.xml`, which can be checked in so that a whole team gets the same setup.
KEFS also watches for exceptions thrown by a compiler plugin and offers to disable the culprit, so a mismatch degrades into a banner instead of a broken editor.

An IDE build of the plugin accompanies every release, for these IDE compilers:

<!-- kotlinc-compat:start -->
| kotlinc           | IDE builds analyzing with it |
|-------------------|------------------------------|
| `2.4.20-ij262-52` | IntelliJ IDEA 2026.2.5.1, IntelliJ IDEA 2026.2.5, IntelliJ IDEA 2026.2.4, IntelliJ IDEA 2026.2.3, IntelliJ IDEA 2026.2.2, Android Studio on platform 262.10315.125, Android Studio on platform 262.10968.63 |
| `2.4.20-ij262-34` | IntelliJ IDEA 2026.2.1, Android Studio on platform 262.9437.185 |
| `2.4.20-dev-6724` | IntelliJ IDEA 2026.2.0.1, IntelliJ IDEA 2026.2 |
| `2.4.0-ij261-71`  | IntelliJ IDEA 2026.1.5.2, IntelliJ IDEA 2026.1.5.1, IntelliJ IDEA 2026.1.5, IntelliJ IDEA 2026.1.4, Android Studio on platform 261.26222.65 |
| `2.4.0-ij261-64`  | IntelliJ IDEA 2026.1.3, Android Studio on platform 261.25134.95 |
| `2.4.0-ij261-50`  | IntelliJ IDEA 2026.1.2, Android Studio on platform 261.24374.151 |
| `2.4.0-ij261-32`  | IntelliJ IDEA 2026.1.1, Android Studio on platform 261.23567.138 |
| `2.4.0-dev-2631`  | IntelliJ IDEA 2026.1, Android Studio on platform 261.22158.277 |
<!-- kotlinc-compat:end -->

The compiler an IDE analyzes with changes between patch releases, hence a row per patch rather than per version — the table is generated from [`gradle/kotlinc-compat.json`](gradle/kotlinc-compat.json), which a weekly job keeps in step with what JetBrains ships.
Find the one your IDE runs with **Find Action → KEFS: Copy Kotlin IDE Version**.
If it is not in that table, KEFS reports the plugin as *Not Found* in its diagnostics tool window — [open an issue](https://github.com/xemantic/xemantic-kotlin-data-api/issues) quoting the version, and use the registry switch below in the meantime.
The same applies to `@DataApi` 0.1.3 and earlier, released before these artifacts existed.

**Android Studio** runs the same compilers where it is built on the 261 platform, so it needs no separate artifacts and the table above covers it.
Older Android Studio builds (platforms 252 and 253) cannot be supported by anyone: JetBrains no longer publishes the compilers they analyze with, so there is nothing to build a compatible plugin against.
Android Studio also reports a placeholder compiler version of its own, which KEFS resolves through a table it maintains per release — so a very fresh Android Studio may need a KEFS update before it recognises anything.

### The registry switch

The IDE's restriction can also simply be turned off:

> **Help → Find Action → Registry…** and uncheck `kotlin.k2.only.bundled.compiler.plugins.enabled`

No restart is needed (the key declares `restartRequired="false"`); reload the Gradle project afterwards so the plugin jar is picked up.
Verified against IntelliJ IDEA 2026.2 with Kotlin 2.4.10, where it takes the test module from several hundred red references to none.

It is the shorter path, and the only one available when working on this project itself, where the test module gets the compiler plugin as a project dependency that KEFS cannot recognise.
Otherwise it is the worse of the two:

* **It is a per-developer IDE setting**, not a project one, so it cannot be checked into a repository — every contributor has to flip it themselves.
* **It is global, not per-plugin.** Unchecking it loads *every* non-bundled K2 compiler plugin, in every project that IDE opens, not just this one.
* **It hands the IDE the very jar the build resolved**, compiled against the project's Kotlin rather than the IDE's, so the incompatibility above is waved through rather than solved — and in the IDE it surfaces as an exception rather than a diagnostic.

For that last case the plugin can be turned down in the IDE without being removed from the build:

```kotlin
import com.xemantic.kotlin.data.api.gradle.DataApiFirIdeMode

dataApi {
    firIdeMode.set(DataApiFirIdeMode.CHECKERS_ONLY)
}
```

`ALL` (the default) generates and reports in the editor, `CHECKERS_ONLY` reports `@DataApi` misuse but generates nothing, and `NONE` disables the plugin in the editor entirely.
A CLI compilation always runs everything, whatever this is set to, so it can never change the artifact your build produces — only what the editor sees.

Either way, the build is the authority: verify against `./gradlew build`, not the editor.

## Supported platforms

The annotations are a Kotlin Multiplatform library, and the compiler plugin runs on every backend, covering: JVM, JS, WasmJs, WasmWasi and all the [Kotlin/Native targets](https://kotlinlang.org/docs/native-target-support.html) of tiers 1–3 (Apple, Linux, Windows, Android Native).

### Kotlin versions

A compiler plugin is bound to the compiler internals it was built against, and those are not stable API — this one is built against the Kotlin in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).
It keeps working on other Kotlin versions for as long as the parts of the FIR and IR API it uses have not moved, which is most of the time, and the Gradle plugin resolves a build matching your Kotlin whenever one has been published.
If a Kotlin release does break it, that is a bug worth [reporting](https://github.com/xemantic/xemantic-kotlin-data-api/issues) — the fix is a published build for that compiler, and it needs no change on your side.

## Related work

[Poko](https://github.com/drewhamilton/Poko) starts from the same diagnosis —
a `data class` makes a poor public API — and cuts it at the other joint:
it generates `equals`, `hashCode` and `toString` and keeps the public constructor as the way in,
where `@DataApi` replaces construction itself.
The two are compared in [docs/comparison-with-poko.md](docs/comparison-with-poko.md) —
including why Poko's original annotation was, of all things, `@DataApi`.

## Project structure

| module                                     | purpose                                                                                  |
|--------------------------------------------|------------------------------------------------------------------------------------------|
| `xemantic-kotlin-data-api-annotations`     | the multiplatform `@DataApi` / `@DataApiDsl` annotations — the only artifact on the consumer's compile classpath |
| `xemantic-kotlin-data-api-compiler-plugin` | the K2 compiler plugin: FIR declaration generation, status transformation and checkers, plus IR body generation |
| `xemantic-kotlin-data-api-gradle-plugin`   | wires the compiler plugin and the annotations into a consumer project                    |
| `xemantic-kotlin-data-api-test`            | end-to-end consumer module exercising the toolchain on every target; not published       |

## Building

```shell
./gradlew build
```

After changing public API of a published module, refresh the binary-compatibility dumps:

```shell
./gradlew apiDump
```

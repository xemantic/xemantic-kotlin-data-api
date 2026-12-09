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

The `@DataApi` annotation *is* that workaround — generated rather than hand-written.
In the `Person` above, `equals`, `hashCode`, `toString` and a `copy` are all still there, but none of them pins the property list down:

* **The constructor is not API.** It is lowered to `internal`, so no Kotlin code outside the module is linked against its signature and adding a property changes nothing a caller can see.
* **`copy` is not positional.** It takes a builder block — `copy(block: PersonBuilder.() -> Unit)` — a signature that does not mention the properties at all, and therefore does not change when they do.
* **Growing the model is purely additive.** A new property adds a new `var` to the generated `PersonBuilder`; every previously compiled call site keeps linking to exactly what it linked to before.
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

Apply the Gradle plugin next to [KSP](https://kotlinlang.org/docs/ksp-overview.html) and one of the Kotlin plugins (`multiplatform`, `jvm` or `android`), or to an Android project compiling Kotlin with the support built into the Android Gradle plugin since 9.0:

```kotlin
plugins {
    kotlin("multiplatform") version "2.5.0"
    id("com.google.devtools.ksp") version "2.3.15"
    id("com.xemantic.kotlin.data.api") version "0.5.0"
}
```

The plugin wires everything else: the `@DataApi` annotations dependency on the right source set, the symbol processor that writes the builder DSL, and the compiler plugin that completes it.
The three plugins can be listed in any order.
If KSP or a supported Kotlin plugin is missing, the build fails with an explanation instead of leaving you with unresolved references.

Then annotate a class:

```kotlin
import com.xemantic.kotlin.data.api.DataApi

/**
 * A person.
 *
 * @property name the person's full name.
 */
@DataApi
class Person(
    val name: String,
    val age: Int?
)
```

## What is generated

The toolchain has two halves, split by one rule: **every name you can write comes from generated source**, and only what source cannot express is done inside the compiler.

A symbol processor writes `PersonBuilder.kt` into the package of the class — ordinary Kotlin, which your IDE resolves and Dokka documents like any other file:

```kotlin
@DataApiBuilder
@DataApiDsl
class PersonBuilder internal constructor() {

    /**
     * the person's full name.
     */
    var name: String? = null

    var age: Int? = null

    internal fun build(): Person = generatedByCompilerPlugin()

}

fun Person(block: PersonBuilder.() -> Unit): Person =
    PersonBuilder().apply(block).build()

fun Person.copy(block: PersonBuilder.() -> Unit): Person =
    generatedByCompilerPlugin()
```

* **a builder**, holding a `var` per primary-constructor property — carrying the KDoc you wrote for it, whether directly on the property or as a class-level `@property` / `@param` tag,
* **a factory function named after the class**, which is what enables the `Person { … }` form — the same idiom as kotlinx's own `Json { … }`,
* **a `copy` extension** taking a builder block,
* **`@DataApiDsl`** on the builder — a `@DslMarker` — so a nested DSL block cannot silently assign a property of the enclosing builder.

The compiler plugin then:

* **lowers every constructor to `internal`** — primary *and* secondary — so that outside the module the builder is the only way in,
* **generates `equals`, `hashCode` and `toString`** exactly the way the compiler generates them for a `data` class,
* **writes the bodies marked `generatedByCompilerPlugin()`** — the validation, the constructor call, and the assignment tracking behind the builder's plain properties,
* **adds an `internal` constructor to a class declaring default values**, which is what `build()` calls: it takes every property together with whether it was assigned, and evaluates the defaults of the ones left alone.

The defaults are evaluated by the class rather than by its builder so that they stay in the file declaring them.
A default may therefore refer to anything that file can, a `private` declaration included, and editing one takes effect in an incremental build, which recompiles the class and leaves its builder alone.

`internal` rather than `private`, because the builder is a file of its own and has to reach the constructor.
It is a Kotlin boundary, not a JVM one: a constructor cannot be name-mangled the way an internal function is, so Java code can still call it positionally.

The builder's constructor and `build()` are `internal` too: the factory function is the way in, and a builder exists only as the receiver of its block.
A property assigned conditionally is an `if` inside the block.

Kotlin imports by name, so `import your.pkg.Person` brings in the class and the factory function named after it.
`copy` is an extension and needs `import your.pkg.copy` of its own at a call site in another package.

### Nested classes

The factory of a **nested** class is an extension of the enclosing class's companion object — or of the enclosing `object` — so `Payload.Base64 { … }` still reads as the constructor it replaces:

```kotlin
sealed class Payload {

    @DataApi
    class Base64(val mediaType: String, val data: String) : Payload()

    companion object

}

val payload = Payload.Base64 {
    mediaType = "image/png"
    data = "iVBORw0KGgo="
}
```

The enclosing class has to **declare** the `companion object`: an extension needs a receiver, and nothing here can add a companion to a class you did not annotate.
Forgetting it is a build error naming the fix.
An enclosing `object` needs nothing, and classes can be nested several levels deep, each level declaring its own companion.
An `internal companion object` makes the factory `internal` too, an extension being no more visible than what it extends: the class can then be built inside its module only.

The builder of a nested class is named after the whole path — `PayloadBase64Builder` — and, like `copy`, its factory needs an import of its own at a call site in another package: `import your.pkg.Base64`.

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

A class with **no required property** can be built with no block at all, the block of its factory then having a default value: `Retry()` is `Retry { }`.
With a required property there is no such default, a call with no block being one that could only throw, so `Person()` does not compile.
A property losing its default is therefore a compile error at every `Retry()`, and at no `Retry { … }`.
It is a binary incompatible change as well: a caller of `Retry()` compiled against the earlier version fails with a `NoSuchMethodError` until it is recompiled, where a caller of `Retry { … }` goes on working, and is told by `build()` which property is missing.

The default is also left out wherever `Retry()` already means something else, which the factory would otherwise be ambiguous with, or would quietly be called instead of:

- a top-level class whose single property has a default value — inside its own module `Timeout()` is a call of the constructor, which builds the same value, and in another module it is written `Timeout { }`;
- a class with a secondary constructor that can be called with no arguments;
- a class whose package declares a function of the same name that can be called with no arguments, such as a convenience overload of your own, `fun Retry(attempts: Int = 5, delayMillis: Long = 100)`.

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

A property typed `T` counts as **required**, even though an unbounded `T` can be instantiated with a nullable type: it is the property the caller is expected to assign, and leaving it unset would hand a null to a parameter that, for `Response<String, …>`, is a non-null `String`.
Declare the property as `T?` for a payload that may legitimately be absent.

Type parameters have to be **invariant**: a covariant `out T` cannot occupy the `var data: T?` position a builder needs, and is rejected with a diagnostic rather than silently mis-generated.
Upper bounds are fine — `class Range<T : Comparable<T>>` — and are mirrored onto the builder.
A property typed by a parameter with a non-null bound can never hold `null`, so assigning it one is reported as missing, as it is for any other non-nullable property.

### `copy`

`copy` takes a builder block instead of named arguments, and routes through the same validation:

```kotlin
val older = ada.copy { age = 37 }
val ageless = ada.copy { age = null }
ada.copy { name = null }  // IllegalArgumentException: … missing required properties [name]
```

Properties not mentioned in the block are carried over from the original instance as built, not re-defaulted — a default derived from another property keeps the value it was computed with, even when the block changes the property it derived from.

The exception is a non-public property, which `copy` cannot read from a file of its own: the copy takes that property's declared default instead.
That is the same value unless the default is non-deterministic, since nothing can assign such a property anything else.

### Visibility

The generated builder re-exposes each property at its *declared* visibility, so a `@DataApi` class does not accidentally publish what its author hid:

```kotlin
@DataApi
class Credentials(
    val user: String,
    internal val token: String,
    private val salt: String? = "pepper"
)
```

`salt` is settable by nobody and always holds its declared default, which is why a non-public property is required to have one.
The generated declarations follow the class's own visibility as well: an `internal` class gets an `internal` builder, factory and `copy`.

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

A property inherited from the sealed base is set through the builder like any other, `when` over the hierarchy stays exhaustive, and lowering the leaf's constructor does not interfere with it calling its base's constructor.
Leaves nested *inside* the base get their factory function as an extension of the base's companion object, so a polymorphic `@Serializable` hierarchy discriminated by `@SerialName` reads as `Payload.Base64 { … }` — see [Nested classes](#nested-classes) above.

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

Nothing is generated into the class but `equals`, `hashCode` and `toString`, so the only companion here is the one kotlinx.serialization generates for `serializer()`, and neither plugin needs anything declared by hand.
Deserialization drives the lowered primary constructor, which the generated serializer reaches from inside the module.

A nested `@DataApi` class in a `@Serializable` hierarchy needs the same `companion object` line as any other nested one, and kotlinx.serialization contributes its `serializer()` to that very object:

```kotlin
@Serializable
sealed class Payload {

    @Serializable
    @DataApi
    class Base64(val mediaType: String, val data: String) : Payload()

    companion object

}
```

### Additional properties

An API grows, and a client compiled against last month's schema still has to read this month's responses — and, when it relays them, write them back without dropping what it did not understand.
The optional `xemantic-kotlin-data-api-json` module gives a class a bag for that: every property of a JSON object the class does not declare is collected into a map, and the entries of the map are written back as properties of the object itself.

It is a dependency of its own, and brings [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization)'s JSON along:

```kotlin
dependencies {
    implementation("com.xemantic.kotlin:xemantic-kotlin-data-api-json:0.5.0")
}
```

Declare the bag as a property with a default, and wrap the serializer the compiler generates in an `AdditionalPropertiesSerializer`:

```kotlin
@file:OptIn(ExperimentalSerializationApi::class) // for @KeepGeneratedSerializer

@Serializable(with = MessageSerializer::class)
@KeepGeneratedSerializer
@DataApi
class Message(
    val id: String,
    val text: String,
    val additionalProperties: Map<String, JsonElement?>? = null
)

object MessageSerializer : AdditionalPropertiesSerializer<Message>(Message.generatedSerializer())
```

`@KeepGeneratedSerializer` is what keeps `generatedSerializer()` available on a class that names a serializer of its own, and the `object` is the one line of boilerplate per class.
Nothing else changes, and no `ignoreUnknownKeys` is needed:

```kotlin
val message = Json.decodeFromString<Message>(
    """{"id":"msg_1","text":"Hello","priority":"high"}"""
)
message.additionalProperties            // {priority="high"}
Json.encodeToString(message)            // {"id":"msg_1","text":"Hello","priority":"high"}

val urgent = Message {
    id = "msg_2"
    text = "Hi"
    additionalProperties = mapOf("priority" to JsonPrimitive("high"))
}
Json.encodeToString(urgent)             // {"id":"msg_2","text":"Hi","priority":"high"}
```

To `@DataApi` the bag is a property like any other: it takes part in `equals`, `hashCode` and `toString`, and `copy` carries it over.
It is `null` when the object held nothing but declared properties, and a `null` *inside* it is a property the object held as `null`.

The bag does not have to be called `additionalProperties`; pass the serial name of the property that holds it:

```kotlin
object EnvelopeSerializer : AdditionalPropertiesSerializer<Envelope>(
    serializer = Envelope.generatedSerializer(),
    property = "extras"
)
```

What counts as declared is decided the way the format decides it: by `@SerialName`, by the alternatives of `@JsonNames`, and through the `namingStrategy` of the `Json` instance.
Encoding fails with a `SerializationException` when an entry of the bag is named like a declared property, instead of writing the same key twice.

#### In a sealed hierarchy

A leaf of a polymorphic hierarchy takes the same two annotations and the same `object`; the sealed base needs nothing, and a leaf without a bag can sit next to one with it:

```kotlin
@Serializable
sealed class Content

@Serializable(with = TextContentSerializer::class)
@KeepGeneratedSerializer
@SerialName("text")
@DataApi
class TextContent(
    val text: String,
    val additionalProperties: Map<String, JsonElement?>? = null
) : Content()

object TextContentSerializer : AdditionalPropertiesSerializer<TextContent>(
    TextContent.generatedSerializer()
)

val content = Json.decodeFromString<Content>(
    """{"type":"text","text":"Hello","citations":[]}"""
)
(content as TextContent).additionalProperties  // {citations=[]} — and no "type"
```

The class discriminator is not an additional property.
A property named like the discriminator — `type`, or whatever `@JsonClassDiscriminator` on the base or `classDiscriminator` of the `Json` instance says — is left out of the bag when it holds the serial name of the class.
That applies to a leaf decoded on its own too, as `Json.decodeFromString<TextContent>(…)`, where there is nothing polymorphic to consume the discriminator: such a leaf is the one case in which a decoded object is not written back whole, the discriminator being written only when the leaf is encoded as its base.
Encoding follows the same rule: an entry of the bag named like the discriminator and holding the serial name of the class is not written, the encoder of the base writing the discriminator itself.
An entry named like the discriminator and holding anything else — `"type": "other"` in the bag of a `TextContent` — is written as any other additional property, which is what a class encoded on its own needs, and puts the key into the object twice when the class is encoded as its base: keep such an entry out of the bag of a polymorphic leaf.

The serializer works with JSON only, and says so when handed another format.

## Applicable class shapes

`@DataApi` applies to a **final class** with a **primary constructor** whose every parameter declares a `val`/`var` property.
Anything the generated code could not express is rejected at build time with a diagnostic explaining why.
In particular the class must not be:

* an interface, object, annotation class, enum or enum entry,
* an `inner`, `local`, `abstract`, `sealed` or `open` class — `abstract` and `sealed` because `build()` has nothing to instantiate (annotate the concrete leaves instead), `open` for the same reason a `data` class is final, that the generated `equals` tests `other is Person` and a subclass would pass it,
* a `private` or `protected` class, or one nested in such a class — the builder is a file of its own and could not refer to it,
* a class whose package already declares a class named like its builder (`PersonBuilder`),
* a class with a primary-constructor parameter that is not a property, or is a `vararg`,
* a generic class with a variant type parameter,
* a `data` or `value` class — it generates the very members those generate,
* a class with a non-public primary-constructor property that has no default value, which nothing could ever assign,
* a class nested in a class that declares no `companion object` of its own,
* a class with a `private` primary constructor, which the builder — a file of its own — could not call,
* a class whose primary constructor a single lambda can call — its last property is a function and no other is required — since inside the module `Handler { … }` would then be as much a call of that constructor as of the generated factory; declare the function ahead of another property,
* a class with a secondary constructor a single lambda can call, for the same reason, unless that constructor is `private` or `protected`,
* one of two classes whose builders would share a name, the nesting path being run together: `Payload.Text` and a top-level `PayloadText` both ask for `PayloadTextBuilder`,
* a class overriding an `equals` that is not the one of `Any` — an interface's `equals(other: Money)` — without overriding `equals(other: Any?)` as well, which would leave it with identity equality next to a generated `hashCode`,
* a class annotated with a `private` or `protected` opt-in marker — itself, a class it is nested in, its primary constructor or one of its properties — which the builder could not name,
* a class deprecated with `DeprecationLevel.HIDDEN`, or nested in one, which the builder could not name either,
* a class inheriting an `equals`, `hashCode` or `toString` that a superclass declares `final`.

In a multiplatform project a `@DataApi` class has to live in `commonMain`: the builders are generated in a single pass over the common code, and a class declared in another source set is reported as having none.
In a JVM or Android project every source set can declare `@DataApi` classes of its own — the tests, test fixtures, another test suite.
A multiplatform project whose only target is Android is not supported, KSP having no single pass over its common code to generate the builders in: declare another target next to it.

In a multiplatform project with several targets the generated builders are part of `commonMain`, and every task reading that source set has to run after the one generating them.
The plugin arranges that for the compilations, the sources jars and Dokka; a task of another plugin reading the sources — a linter, typically — fails with "uses this output of task ':kspCommonMainKotlinMetadata' without declaring an explicit or implicit dependency", and has to be told:

```kotlin
tasks.matching { it.name.startsWith("runKtlint") }.configureEach {
    dependsOn("kspCommonMainKotlinMetadata")
}
```

An `@OptIn` on the class, on a class it is nested in, on its file, or on its primary constructor or one of the parameters, is repeated on everything generated for it, so a property type that needs an opt-in does not break a generated file.
An `@OptIn` of a marker the generated file could not name, a `private` one, is left out.
An opt-in marker the class, an enclosing class or the primary constructor is annotated with is repeated as well, wherever its `@Target` allows it; a generated declaration it cannot annotate, or a marker taking arguments, gets an `@OptIn` of the marker instead.
A marker on a single property is repeated on the builder property mirroring it, so assigning the property takes the opt-in that reading it does.

A `@Deprecated` class has its deprecation repeated on the factory function, on `copy` and on the builder, which are what a call site names: `Person { … }` is then reported like any other use of `Person`.
The `replaceWith` is left behind, naming what to write instead of the class rather than instead of a call of its factory.
A `@Deprecated` property has its deprecation repeated on the builder property, `replaceWith` included, the builder having a property of every name the class has.
A generated file referring to anything deprecated — the class, a property, the type of one — suppresses the warnings about it, which are yours to read where the class is declared and would otherwise fail a build with `allWarningsAsErrors` in a file you cannot edit.

## Documentation

The KDoc you write on a `@DataApi` class reaches the builder, which is where a caller's cursor actually is while assigning a property.
[Dokka](https://kotlinlang.org/docs/dokka-introduction.html) leaves generated files out unless told otherwise, so to publish that documentation:

```kotlin
dokka {
    dokkaSourceSets.configureEach {
        suppressGeneratedFiles.set(false)
    }
}
```

In a module in [explicit API mode](https://kotlinlang.org/docs/api-guidelines-simplicity.html#use-explicit-api-mode) the generated declarations spell out `public`.
That is read from `kotlin { explicitApi() }`; a bare `-Xexplicit-api=strict` compiler argument is not seen, and such a build has to pass the KSP option `com.xemantic.kotlin.data.api.explicitApi=true` itself.

## IDE support

The builder DSL is generated source, so once the project has been built an IDE resolves `Person { … }` and `copy { … }`, completes the builder's properties and shows their documentation — with no IDE plugin and no settings to change.
After adding a `@DataApi` class or changing its properties, build the project to regenerate the builder.

## Supported platforms

The annotations are a Kotlin Multiplatform library, and the compiler plugin runs on every backend, covering: JVM, JS, WasmJs, WasmWasi and all the [Kotlin/Native targets](https://kotlinlang.org/docs/native-target-support.html) of tiers 1–3 (Apple, Linux, Windows).

### Kotlin versions

A compiler plugin is bound to the compiler internals it was built against, and those are not stable API — this one is built against the Kotlin in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).
It keeps working on other Kotlin versions for as long as the parts of the FIR and IR API it uses have not moved, which is most of the time.
If a Kotlin release does break it, that is a bug worth [reporting](https://github.com/xemantic/xemantic-kotlin-data-api/issues).
The symbol processor has no such coupling: KSP's versioning has been independent of Kotlin's since KSP 2.3.0.

## Related work

[Poko](https://github.com/drewhamilton/Poko) starts from the same diagnosis — a `data class` makes a poor public API — and cuts it at the other joint: it generates `equals`, `hashCode` and `toString` and keeps the public constructor as the way in, where `@DataApi` replaces construction itself.
The two are compared in [docs/comparison-with-poko.md](docs/comparison-with-poko.md) — including why Poko's original annotation was, of all things, `@DataApi`.

## Project structure

| module                                     | purpose                                                                                  |
|--------------------------------------------|------------------------------------------------------------------------------------------|
| `xemantic-kotlin-data-api-annotations`     | the multiplatform `@DataApi` / `@DataApiDsl` / `@DataApiBuilder` annotations — the only artifact on the consumer's compile classpath |
| `xemantic-kotlin-data-api-json`            | the optional, multiplatform `AdditionalPropertiesSerializer`, keeping the properties of a JSON object its class does not declare |
| `xemantic-kotlin-data-api-ksp`             | the symbol processor writing the builder DSL as documented source                        |
| `xemantic-kotlin-data-api-compiler-plugin` | the K2 compiler plugin: lowers constructors and declares the data members in FIR, writes their bodies and completes the builders in IR |
| `xemantic-kotlin-data-api-gradle-plugin`   | wires the annotations, the symbol processor and the compiler plugin into a consumer project |
| `xemantic-kotlin-data-api-test`            | end-to-end consumer module exercising the toolchain on every target; not published       |

## Building

```shell
./gradlew build
```

After changing public API of a published module, refresh the binary-compatibility dumps:

```shell
./gradlew updateKotlinAbi
```

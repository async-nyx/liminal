# Rust in Liminal: study (Phase 3.5)

**Recommendation: don't add it now.** No measurement shows a place where it would pay.

## Where the work is

| Part | Language now | What Rust would change |
|---|---|---|
| YouTube extractor (`engine.js`) | JavaScript in JavaScriptCore, no JIT | Only a rewrite of the whole extractor would help, to be kept in step with YouTube by us. The signature code is YouTube's own JavaScript, so a JavaScript engine stays either way. |
| SABR session and proof of origin | JavaScript in a web view | Same: it follows YouTube's web player. |
| Decoding video and audio | Apple's hardware and frameworks | Nothing. |
| Drawing | Compose on Metal | Nothing. |
| Parsing the engine's answers, HLS lists | Kotlin/Native | Possible, but small next to the JavaScript. Data crossing into Kotlin objects is still allocated and collected. |
| Hashing, PIN, update checks | Kotlin and Apple's crypto | Nothing worth it. |

## What it would cost

- A Rust toolchain and the `aarch64-apple-ios` target in CI, and a longer build.
- A C interface between Rust and Kotlin/Native (`cinterop`), with memory owned across it.
- Crates to pin, audit and list in the SBOM; the security checks would have to cover them.
- Two languages to maintain.

## When to look again

The recorder's per-thread processor use and spans show pure computation of our own (not the engine, not Apple's
frameworks) taking a large share of the processor or blocking frames: for example parsing, remuxing for offline
downloads, or compression. Then: a prototype of that one function, measured on the iPhone against the Kotlin one.

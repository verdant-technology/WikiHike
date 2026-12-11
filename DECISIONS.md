# Decisions

Settled choices not fixed by `SPEC.md`, newest last. Each says what and why.

## Build and platform

- **compileSdk 37.1, targetSdk 37.** Current Compose/Material 3 require compileSdk 37.1. The spec asks for the latest stable target. On the Android 16 phone, API 37 behavior changes do not apply.
- **Signing key in the repo** (`signing/margin-sideload.keystore`, password in `app/build.gradle.kts`). Any build, from any machine or session, installs over the previous one without uninstalling. The tradeoff is that anyone with repo access can sign an update; acceptable for a private, sideloaded app.
- **Two modules.** `core` is plain Kotlin so projection, file IO and (later) Longform logic test on the JVM in seconds.

## Files and saving

- **Strict UTF-8.** A file that is not valid UTF-8 is refused with a message instead of opened, because a lossy decode could not be saved back byte-identically.
- **Save writes nothing if the buffer equals the disk.** Opening and leaving a note never touches it, so sync clients are not woken and mtimes do not change.
- **Atomic writes.** Write to `.<name>.margin-tmp` in the same folder, fsync, rename over the target. Dot-prefixed, so Obsidian and its sync ignore it.
- **Conflicts.** When the disk copy changed under unsaved edits, the dialog offers: keep both (mine saved as `<name> (Margin conflict).md`), keep mine, or use the disk version. A disk change with no local edits reloads silently, keeping the cursor.
- **Trash name collisions** get `" 1"`, `" 2"` suffixes in `.trash/`.
- **Autosave** 1.5 s after the last keystroke and when the app is paused.
- **Missing wikilink targets** prompt to create the note at the vault root, Obsidian's default location.

## Word count

- Ported Longform's `countWords` regex and preprocessing literally, including quirks (for example `[[Note|alias]]` counts as one word because Longform deletes the `|`). Counts match what Longform shows in Obsidian.

## Speech projection

- Dropped: frontmatter, `%%` and HTML comments (unclosed ones run to end of file, as Obsidian renders them), fenced code, embeds `![[...]]`, images, footnote refs `[^1]`, block ids `^id`, HTML tags, callout markers `[!type]`.
- Spoken: inline code (without backticks), `#tag` as the word, `[[Note#Heading]]` as "Note Heading".
- `_` inside a word (`snake_case`) is kept; elsewhere it is markup.
- A line holding only a comment does not break the paragraph; blank lines, headings, list items, rules and code fences do.
- Block pauses: heading 550 ms, paragraph and quote 350 ms, list item 200 ms. Added as silence padded onto the WAV so each sentence stays one playlist item.
- Sentences over 300 characters are split at clause punctuation, else at a space, to keep first-audio latency low.
- ICU sentence breaking with `ss=standard` so "Mr. Smith" is not split.

## Read-aloud

- Render-ahead window: current sentence plus two.
- Audio cache: `cacheDir/tts`, keyed by engine, voice, rate, pause and text; trimmed to 300 MB and 7 days.
- Estimated timing uses measured leading and trailing silence, not just raw duration.

## Testing

- **Fake tone engine** (`testengine/`, package `app.margin.testengine`). A test-only TTS engine that renders one tone per word, quickly enough for a software-emulated device. Voice `tone-exact` fires `onRangeStart`; `tone-estimated` does not, so both timing modes are exercised. The instrumented test `ReadAloudPipelineTest` needs it installed. It never ships inside Margin.
- **Emulator verification uses the release build.** This container has no KVM; the debug build of Compose is too slow under software emulation and trips ANRs that do not reflect the phone.

## Word timing drift

- **Estimated timing stays simple** (user decision). No silence-snapping or audio alignment. Drift within a sentence is accepted; it resets at each sentence boundary.

## Playback position is moved with buttons, not taps (user decision)

Tapping text while reading used to jump playback to the tapped sentence. That fought with editing, so taps now only place the cursor (and open wikilinks). The player bar has two buttons instead: **Play from cursor** jumps playback to the cursor's sentence and plays, and **Move cursor to playhead** puts the cursor on the word being read. The **Follow** chip still scrolls the view back to the playhead without moving the cursor.

## The file drawer does not open by swipe (user decision)

Material's swipe-to-open listens across the whole screen, so vertical scrolls that drifted sideways were captured by the drawer and the editor lost its fling. The drawer opens only from the menu button. While it is open, swipe or a tap outside closes it: Material gates tap-outside on the same flag as swipes, and with the drawer open no gesture reaches the editor.

## Editor fling

TextView scrolls on drag but has no momentum. MarginEditText tracks finger velocity and flings with a Scroller that TextView's own computeScroll drives. A gesture counts as a scroll by finger travel past touch slop, not by whether the text moved. A touch during a fling only stops it.

## Render cache follows the engine's actual voice

Some engines pick their voice in their own app. ElevenReader reports exactly one voice to Android, the one selected inside ElevenReader. With "Engine default" Margin's setting never changes, so the cache was keyed by a voice the engine may no longer use. Margin now rebinds the engine at every play start and keys cached audio by the voice the engine reports.

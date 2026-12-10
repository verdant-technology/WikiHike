# Margin

A read-aloud markdown editor for Android. It opens an Obsidian vault folder, edits notes in source mode, reads them aloud through the phone's system TTS engine with the spoken word highlighted, and (from milestone 4) works with Longform projects.

Sideloaded, personal use. See `SPEC.md` for the brief and `DECISIONS.md` for choices made along the way.

## Build

Needs JDK 21 and the Android SDK (platform 37.1, build tools 37).

```
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew :core:test            # pure-Kotlin logic tests, seconds
./gradlew :app:assembleRelease  # app/build/outputs/apk/release/app-release.apk
```

Both debug and release builds are signed with `signing/margin-sideload.keystore` so any build installs over any other.

## Layout

- `core/`: plain Kotlin, no Android. Vault file IO (strict UTF-8, atomic writes, conflict detection), speech projection, sentence splitting, word timing, WAV reading, word count, markdown styling ranges, wikilink resolution. All unit-tested on the JVM.
- `app/`: Android. Compose chrome, the `EditText` editor, `TextToSpeech` wrapper, the ExoPlayer read-aloud pipeline, screens.
- `testdata/vault/`: fixture vault. Placeholder text only. Tests copy it to a temp folder; nothing writes to it in place.

## How read-aloud works

1. **Projection.** `SpeechProjection` scans the markdown once and emits only what should be spoken, recording for every spoken character the source offset it came from. Frontmatter, comments, code fences and markup are dropped; links speak their text; headings, paragraphs and list items become blocks.
2. **Sentences.** Each block is split with ICU's sentence iterator (abbreviation-aware). Very long sentences are cut at clause punctuation so the first audio arrives quickly.
3. **Rendering.** The current sentence and the next two are rendered with `synthesizeToFile` into the app cache. Files are keyed by engine, voice, speed and text, so jumping back or re-reading reuses audio. Paragraph and heading pauses are added by padding silence onto the WAV.
4. **Playback.** Rendered WAVs are appended to an ExoPlayer playlist in order.
5. **Highlight.** A 30 Hz ticker maps player position to a word. If the engine reported `onRangeStart` during synthesis, timings are exact. Otherwise they are estimated: the clip's audible span (leading and trailing silence measured from the PCM) is spread across words by length, with extra weight after punctuation.

## Dependencies

Kept short on purpose.

| Dependency | Why |
|---|---|
| Jetpack Compose (BOM), Material 3, material-icons-extended | App chrome. Icons-extended is large but R8 strips unused icons in release. |
| androidx.activity-compose, lifecycle-viewmodel/runtime-compose | Activity host and view-model state. |
| androidx.lifecycle-process | App-level lifecycle for saving when the app is backgrounded. |
| Media3 ExoPlayer | Gapless playlist of rendered sentences with exact position, which drives highlighting. |
| Media3 Session | `MediaSessionService` for background playback and lock-screen controls (milestone 3). |
| kotlinx-coroutines | Async TTS and file work. |
| snakeyaml-engine | Parsing Longform index frontmatter (milestone 4). Writes are textual splices, not YAML dumps. |
| JUnit, Robolectric, androidx.test | Tests only. |

No network permission is requested.

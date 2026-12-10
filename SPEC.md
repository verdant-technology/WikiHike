# Build spec: Margin, a read-aloud markdown editor for Android

You are building a native Android app from an empty repository. This file is the full brief. Read all of it before writing code. Put this file at the repo root and keep it updated if decisions change.

## 1. Who this is for and why

The user is a writer. They draft in an Obsidian vault and use the Longform plugin to organize long work into projects and scenes. Their editing habit is to listen to their own prose read aloud and fix things the moment they hear something off. Obsidian on Android cannot do this well: its WebView has no working speech synthesis, so read-aloud plugins fail or fall back to cloud voices.

Margin is a focused replacement for that workflow. It opens the same vault folder Obsidian uses, gives a file tree and a markdown editor, reimplements Longform's project features so the user can work on manuscripts without Obsidian, and reads text aloud using the phone's system TTS engine with the spoken word highlighted in the editor.

The user's system TTS engine is a sideloaded sherpa-onnx build running Kokoro. Treat it as the primary target engine. Google Speech Services is the secondary test engine.

Target device: OnePlus 15, Snapdragon 8 Elite Gen 5, 16 GB RAM, OxygenOS 16 (Android 16), arm64-v8a. The app is sideloaded for personal use and will never ship on the Play Store.

## 2. Goals

1. File tree and markdown editor over an existing Obsidian vault folder, safe to use alongside Obsidian and Obsidian Sync.
2. Read-aloud from any point in a note: the user taps a spot in the text, and playback starts from the sentence containing it.
3. The word currently being spoken is highlighted in the editor and kept scrolled into view.
4. Full Longform feature parity (section 7), reading and writing Longform's on-disk formats so Obsidian and Margin can be used interchangeably on the same vault.
5. Read-aloud works across a Longform project: it plays scenes in manuscript order, opening each scene in the editor as it plays.

## 3. Non-goals

- Obsidian plugin compatibility, graph view, canvas, community themes.
- Sync. Obsidian Sync, Syncthing or similar keep handling that. Margin only has to behave well when files change underneath it.
- Live-preview WYSIWYG rendering. Source-mode editing with light syntax styling is enough.
- Cloud TTS of any kind. No network permission is needed for the core app.
- Longform user-script compile steps (JavaScript). See 7.6.

## 4. Hard rules

- **Never alter the user's writing.** The app must not reformat, normalize line endings, trim whitespace, rewrite frontmatter outside the `longform` key, or "fix" anything in a note on save. Save writes exactly the editor buffer. The only files the app rewrites structurally are Longform index files, and only their `longform` frontmatter block.
- **Never touch the real vault during development or testing.** Build a fixture vault in the repo (`testdata/vault/`) and test against copies of it. Fixture prose should be placeholder text (lorem ipsum or public-domain excerpts). Do not write creative prose of your own.
- **No silent data loss.** If a file changed on disk while the editor holds unsaved edits, stop and ask the user which version to keep. Never overwrite blindly.
- Byte-for-byte round-trip: opening and saving an unedited file must produce an identical file. Write a test for this.

## 5. Architecture decisions (already made, do not relitigate without asking)

| Area | Decision | Reason |
|---|---|---|
| Language/UI | Kotlin, Jetpack Compose for app chrome | Standard modern Android. |
| Editor widget | A classic `EditText` subclass hosted in Compose via `AndroidView` | Compose text fields are weak for long documents and per-range styling. `EditText` handles long text and `Spannable` highlight spans map 1:1 to character offsets. |
| Vault access | `MANAGE_EXTERNAL_STORAGE` (All files access) and `java.io.File` | Fast directory listing and plain paths. The Storage Access Framework is slow on large trees. Play policy is irrelevant for a sideloaded app. Obsidian uses the same permission. |
| External changes | `FileObserver` on open files and visible folders, plus mtime check on resume and before save | Obsidian Sync can rewrite files at any time. |
| TTS | `android.speech.tts.TextToSpeech` with `synthesizeToFile`, played through Media3 ExoPlayer | Rationale in section 6.2. |
| Background playback | Media3 `MediaSessionService` (foreground service, type `mediaPlayback`) | Lock-screen controls, survives screen off. |
| YAML | `snakeyaml-engine` for parsing. Writes to index files are a textual splice of the `longform:` block only | Keeps everything else in the file byte-identical. |
| minSdk / target | minSdk 26 (needed for `onRangeStart`), targetSdk latest stable | |
| Dependencies | Keep the list short and justify each one in the README | |

## 6. Read-aloud engine (the core of the app)

### 6.1 Speech projection

Markdown source is not what should be spoken. Build a pure Kotlin function that turns a note's source text into speakable text plus an offset map back to the source:

- Drop YAML frontmatter, `%%comments%%`, `<!-- html comments -->`, code fences, and markup characters (`#`, `*`, `_`, `~~`, `>`, list bullets).
- Links: `[text](url)` speaks "text". `[[target|alias]]` speaks "alias". `[[target]]` speaks "target".
- Headings and paragraph breaks become sentence boundaries with a short pause.
- Output: `spokenText: String` and `toSource: IntArray` where `toSource[i]` is the source offset of spoken character `i`.

This function must be thoroughly unit-tested, including edge cases like nested emphasis, links inside emphasis, and unicode (curly quotes, em dashes, accented letters, emoji).

### 6.2 Playback pipeline

Split spoken text into sentences, using `BreakIterator.getSentenceInstance` plus the heading/paragraph boundaries above. Each sentence is one utterance with a stable id that maps to its source range.

Render ahead: call `synthesizeToFile` for sentence N+1 (and N+2) while sentence N plays, into the app cache directory, and queue the WAV files in ExoPlayer for gapless playback. This design is chosen over plain `speak()` for three reasons:

1. ExoPlayer gives an exact playback position, which drives word highlighting.
2. If the engine reports `onRangeStart(utteranceId, start, end, frame)` during synthesis, the `frame` values give exact word timings within each WAV file.
3. Seeking, pause and resume become reliable.

**Word timing has two modes, chosen automatically per engine:**

- **Exact:** the engine fired `onRangeStart` during synthesis. Store `(start, end, frame)` per word and highlight by playback position.
- **Estimated:** no range callbacks. This is likely for the sherpa-onnx engine, but has not been verified. Spread the WAV duration across words weighted by character count, with extra weight for punctuation pauses. Highlight by playback position against these estimates.

Build a hidden diagnostics screen (long-press the app version in Settings) that synthesizes a test sentence with the current engine and reports whether range callbacks fired, the sample rate, and synthesis time against audio duration. The user will run this to check their engine.

### 6.3 Editor sync

- Highlight the current word with a `BackgroundColorSpan`, and the current sentence with a fainter span. Map spoken offsets to source offsets through `toSource`.
- Keep the highlighted line in view. If the user scrolls away manually, stop auto-scrolling until they tap a "follow" chip.
- **Tap to read from there:** a play button in the toolbar starts at the sentence containing the cursor. While playing, a single tap in the text jumps playback to the tapped sentence. Long-press keeps its normal text-selection behavior.
- **Edits during playback:** the user can type at any time, and playback keeps going. A `TextWatcher` shifts the stored source ranges of all queued sentences after the edit point. If an edit lands inside a sentence that is already rendered but not yet played, discard its WAV and re-render it. If it lands in the sentence currently playing, let that sentence finish as is, then continue from the updated text. Re-project the document after edits with a debounce of about 300 ms. Do not re-project on every keystroke.
- Controls: play/pause, previous/next sentence, speed (passed to `setSpeechRate`, which triggers a re-render of queued sentences), and a voice and engine picker that lists `TextToSpeech.getEngines()` and `getVoices()`.

### 6.4 Project playback

In a Longform multi-scene project, "Play project" plays scenes in manuscript order. The editor opens each scene as its first sentence starts. Resume position is stored per project and per note.

## 7. Longform parity

Treat the Longform plugin source (github.com/kevboh/longform) as the reference specification. Clone it and read `src/` and `docs/` before implementing this section. Where this spec and Longform's behavior disagree, match Longform and note the difference in `DECISIONS.md`.

### 7.1 Project discovery

A project is any `.md` note whose frontmatter has a `longform` key. These are index files. Scan the vault on open and keep the index current through file observation. Provide a "Reload projects" action.

### 7.2 Index file format (`longform:` keys)

- `format`: `"single"` or `"scenes"`. Required.
- `workflow`: string. Required, and used to track compile state. Preserve it.
- `title`: string, optional. Defaults to the index file name. Index files that share a title are drafts of one project.
- `draftNumber`: number, optional. Orders drafts that share a title.
- `sceneFolder`: string. Required for multi-scene projects. Path relative to the index file.
- `scenes`: scene names without `.md`. Nested YAML arrays represent indentation: a nested list holds the children of the item before it.
- `sceneTemplate`: path to a template note for new scenes. Optional.
- `ignoredFiles`: scene names without `.md`, wildcards allowed (for example `"*-scratch"`). Optional.

Preserve all other frontmatter keys and the note body exactly. Also confirm against the source whether `draftTitle` exists as a key. Its docs mention it in one place and `draftNumber` in another.

### 7.3 Scenes (multi-scene projects)

- Ordered, nested scene list for the current draft. Reordering writes back to `scenes`.
- Drag to reorder. Drag left or right, or use Indent and Unindent actions, to change nesting.
- Undo and redo for reorderings, at least 20 steps.
- New scene: prompt for a name, create the note in `sceneFolder` (from `sceneTemplate` if set), append it to `scenes`, and open it.
- Unknown `.md` files in the scene folder: offer **Add** (append to `scenes`) or **Ignore** (add the name to `ignoredFiles`).
- Rename and delete a scene, keeping `scenes` consistent. Deletion asks for confirmation.

### 7.4 Projects and drafts

- Create a project from a folder (Multi or Single, with title), and the two "Insert Multi-Scene / Single-Scene Frontmatter" actions.
- Drafts list per project. Create a new draft (check Longform's source for exactly what it copies), rename a draft, reorder by `draftNumber`.
- Single-scene projects: the index note is the whole work and has no Scenes tab.

### 7.5 Word counts and sessions

- Word counts per scene, draft and project, updated on a short delay. Show the current scene and draft count in the editor's status area.
- Daily writing session goals with a notification when reached. Copy the exact options and counting rules from Longform's settings and source. Store session data in app storage, not the vault.

### 7.6 Compile

- Workflows made of steps, in this order: any number of Scene steps, exactly one Join step, then any number of Manuscript steps. A step that supports more than one kind takes its kind from its position.
- Built-in steps, with Longform's option names and defaults:
  - **Prepend Title** (Scene): title format (default `$1`, where `$1` is the title, `$2` the scene number, and `$3{...}` repeats text by indentation level plus one), separator (default `\n\n`).
  - **Remove Comments** (Scene or Manuscript): Markdown `%%` comments and HTML comments, each togglable, both on by default.
  - **Remove Links** (Scene or Manuscript): wikilinks and external links, each togglable, both on by default.
  - **Remove Strikethroughs** (Scene or Manuscript).
  - **Strip Frontmatter** (Scene or Manuscript).
  - **Concatenate Text** (Join): separator, default `\n\n`.
  - **Write to Note** (Manuscript): output path (default `manuscript.md`, with `$1` replaced by the project title), and an option to open the result.
- Workflows are vault-wide. A project remembers its last-used workflow.
- **Interop decision:** Longform stores workflows in `.obsidian/plugins/longform/data.json`. On first run, import workflows from there read-only. Store Margin's workflows in its own file at `.margin/workflows.json` in the vault. Never write to Longform's `data.json`, because Obsidian may overwrite it.
- **User-script steps are out of scope.** If an imported workflow contains one, show it as unsupported and disable compile for that workflow, with a clear message. Leave room in the step interface for a future QuickJS-based runtime.

## 8. Editor and file tree

- File tree: folders and `.md` files. Hide dot-folders (`.obsidian`, `.trash`, `.margin`). Create, rename, move and delete. Deletion moves the file to the vault's `.trash/` folder, matching Obsidian's "move to Obsidian trash" option.
- Editor: monospace or user-chosen font and size, light markdown styling (headings larger, emphasis styled, comments dimmed), undo and redo, autosave on pause and on leaving the app, word count.
- Tapping a `[[wikilink]]` while not playing opens the target note, resolving by file name the way Obsidian does.
- Quick switcher: fuzzy search by file name. Full-text search is optional and comes last.
- Light and dark theme that follow the system setting.

## 9. Milestones

Work in this order. Each milestone ends with its acceptance checks passing and a short summary to the user (see section 11).

1. **Skeleton:** project setup, permission flow, vault picker, file tree, open, edit and save, with the byte-exact round-trip test.
2. **TTS core:** speech projection with tests, the sentence pipeline, ExoPlayer playback, the diagnostics screen. *Check-in point: ask the user to run diagnostics with their Kokoro engine and report the result before continuing.*
3. **Editor sync:** word and sentence highlight, follow-scroll, tap to read from there, edits during playback, background playback with lock-screen controls.
4. **Longform read side:** discovery, index parsing, Scenes, Project and draft views, word counts.
5. **Longform write side:** reordering, nesting, new scenes, add and ignore files, drafts, undo.
6. **Compile and sessions:** the workflow editor, built-in steps, data.json import, session goals.
7. **Project playback** and polish.

## 10. Verification

- Unit tests: speech projection, sentence splitting, offset shifting after edits, index-file splice round-trips (unchanged bytes outside the `longform:` block), nested `scenes` parsing and serialization, every compile step against Longform's documented behavior.
- Instrumented tests where practical: TTS pipeline against the default engine on an emulator.
- Build a release APK for arm64-v8a, signed with a local debug or release key, and report its path.
- Before saying a milestone is done, run the tests and install on an emulator to look at the actual screens. Do not report work as done based on compiling alone.

## 11. Working with the user

- The user is an experienced technologist who cares about design and tradeoffs. When a real decision comes up that this spec does not settle, present the options with tradeoffs and a recommendation, and ask. Record settled decisions in `DECISIONS.md`.
- When choosing an approach, explain it briefly in plain language. For example: "Estimating word timing by spreading each sentence's audio length across its words, weighted by word length."
- The user does not want to review code or PRs by default. Plan approval is the review. Only come back if the approach has to change significantly.
- If anything needs the user to act on the phone (granting permissions, installing the APK, running diagnostics), list exact steps with on-screen labels, and repeat them at the end of your summary.
- Write tersely. Avoid em dashes and stock AI phrasing in docs and messages.

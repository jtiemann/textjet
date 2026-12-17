# TextJet

A simple, distraction-free Android text editor inspired by macOS TextEdit, built with Kotlin and Jetpack Compose (Material 3).

## Features

- **Rich Text & Plain Text Modes**: Switch between Rich Text (`.html`) and Plain Text (`.txt`) anytime, just like TextEdit's *Make Plain Text / Make Rich Text*.
- **Rich Text Formatting Bar**: Font family (Sans / Serif / Mono), font size stepper & presets, bold, italic, underline, strikethrough, text color swatches, and paragraph alignment (Left / Center / Right).
- **File Management**: Open, Save, and Save As via Android Storage Access Framework, automatic local draft persistence, unsaved-changes confirmation, and lightweight `.rtf` import.
- **Find & Replace**: Inline search bar with live match highlighting, case-sensitivity toggle, Replace, and Replace All.
- **Editor Essentials**: Coalesced Undo/Redo, word/character/line counter, Word Wrap toggle, System/Light/Dark appearance, Share sheet, and `ACTION_VIEW` / `ACTION_SEND` intent support.

## Building

Requires Android SDK and JDK 17+.

```bash
# Run unit tests and build debug APK
./gradlew testDebugUnitTest assembleDebug

# Build signed, R8-minified release APK (uses keystore.properties if present)
./gradlew assembleRelease
```

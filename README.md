# AI Music Generator Studio

Android-first music reference, remix and recreation workspace.

## Current foundation
- Native Android app (Kotlin + Jetpack Compose)
- Import and preview local MP3/WAV audio
- GitHub Actions build workflow
- AI generation adapters are intentionally marked as not configured until a compatible model/backend is added. No fake generation results.

## Build
Open this repository in Android Studio, or run `gradle :app:assembleDebug` with Gradle 8.9+ and JDK 17. The GitHub Actions workflow builds the debug APK and uploads it as an artifact.

## AI engine status
Actual audio-to-audio cover/remix and reference-conditioned music generation require a compatible model runtime/backend. This starter does not pretend those models are already installed. Add a licensed model/backend before enabling Generate.

## Rights
Only import audio you own or are authorized to process. Do not clone an artist's voice without permission.

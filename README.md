# ScienceShower — Android RSS reader (expanded build)

Native Android app built with Kotlin and Jetpack Compose. Package: `com.scienceshower.app`.

## Implemented in this revision
- Live RSS fetching from the bundled Turkish science, technology and news feeds.
- User-added and removable RSS sources.
- SQLite persistence for fetched articles, feeds and settings.
- Saved articles / bookmarks.
- Search over article title, description, content, source and category.
- Category filtering (Science, Technology, News).
- Article detail view and original-source link.
- On-device Android TextToSpeech reading (uses installed Turkish voice when available).
- Offline extractive summary: selects high-signal sentences locally from the downloaded RSS text.
- Local GGUF LLM (llama.cpp via `io.github.ljcamargo:llamacpp-kotlin`): download a model from Settings (Android DownloadManager, resumable, notification progress), then use **AI özet** in an article. Built-in: Qwen2.5 0.5B / 1.5B Instruct (Q4_K_M, public, Apache-2.0). Custom public `.gguf` URLs can be added (ChatML prompt format).
- Persistent light/dark preference.
- Pink + warm beige-white visual theme.
- GitHub Actions workflow for tests, lint, debug APK artifact and tagged release APK.

## Important limitations (not represented as completed)
- "Yerel özet" is still the extractive sentence-ranking fallback; "AI özet" uses the downloaded GGUF model.
- Small local models make mistakes, especially in Turkish; the 1.5B model needs ~6 GB RAM. Models are not bundled and are stored in the app's external files directory.
- arm64-v8a only. Emulators are not supported for the LLM.
- RSS full-text availability depends on each publisher. When a feed only provides a short description, the app shows that text and links to the publisher's page; it does not bypass paywalls.
- Feed list is a starter set. Individual publishers may change or disable their RSS endpoints; failures are shown in the refresh status.
- RSS fetching currently runs sequentially and is user-triggered from the refresh controls; background periodic sync is not yet configured.
- Article images and full Reader View extraction are not included.
- Release APK is signed with the auto-generated debug key so it can be installed directly (fine for personal/friend distribution). Use your own keystore (via CI secrets, never committed) for a store release.

## Build
Open this folder in Android Studio with JDK 17, sync Gradle and run `app`.
The Actions workflow uses Gradle 8.13 and JDK 17.

## GitHub Actions
Push to `main`/`master`, open a PR, or run the workflow manually. It runs unit tests, lint and builds a debug APK artifact. Push a `v*` tag to publish a GitHub Release with the release APK.

Never commit signing keys or passwords.

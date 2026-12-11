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
- Persistent light/dark preference.
- Pink + warm beige-white visual theme.
- GitHub Actions workflow for tests, lint, debug APK artifact and tagged release APK.

## Important limitations (not represented as completed)
- The offline summary is an extractive sentence-ranking algorithm, **not a generative AI model**.
- A GGUF model downloader and llama.cpp inference runtime are not integrated yet. A real local LLM needs a compatible native runtime, model compatibility checks, storage management, and device RAM/performance testing.
- RSS full-text availability depends on each publisher. When a feed only provides a short description, the app shows that text and links to the publisher's page; it does not bypass paywalls.
- Feed list is a starter set. Individual publishers may change or disable their RSS endpoints; failures are shown in the refresh status.
- RSS fetching currently runs sequentially and is user-triggered from the refresh controls; background periodic sync is not yet configured.
- Article images and full Reader View extraction are not included.
- No Android signing key is bundled. Release APK output is unsigned unless signing secrets are configured.

## Build
Open this folder in Android Studio with JDK 17, sync Gradle and run `app`.
The Actions workflow uses Gradle 8.9 and JDK 17.

## GitHub Actions
Push to `main`/`master`, open a PR, or run the workflow manually. It runs unit tests, lint and builds a debug APK artifact. Push a `v*` tag to publish a GitHub Release with the release APK.

Never commit signing keys or passwords.

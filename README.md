# ScienceShower — Android UI starter

ScienceShower is an early native Android UI prototype built with Kotlin and Jetpack Compose.

## Included
- Home / recommended articles screen
- Categories screen
- Search screen (currently filters sample data locally)
- Article detail screen with a clearly marked summary placeholder
- Settings screen with UI-only switches
- Pink accents and warm beige-white surfaces

## Not implemented yet
- RSS fetching and source failover
- Article extraction / Reader View
- Room database and full-text search
- Local GGUF model runtime and model download manager
- Real AI summarization
- Text-to-speech integration
- Persistent settings

The displayed article content is sample placeholder content, not live news.

## Build
Open this folder in Android Studio (JDK 17), allow Gradle sync, then run the `app` configuration on an Android device or emulator.

Package: `com.scienceshower.app`
Minimum Android: 8.0 (API 26)
Target SDK: 35

## GitHub Actions (automatic APK builds)

The workflow at `.github/workflows/android.yml` runs on pushes and pull requests to
`main`/`master`, and can also be started from the Actions tab with **Run workflow**.
It runs unit tests, Android Lint, and builds a debug APK. The APK is downloadable
from the run's **Artifacts** section (kept for 14 days).

To publish a GitHub Release, push a version tag such as `v0.1.0`:

```bash
git tag v0.1.0
git push origin v0.1.0
```

A tagged build also creates a release APK and publishes it as a GitHub Release asset.
The current project does not define release signing credentials, so the generated
release APK is unsigned. Configure secure Android signing before distributing it
as a production app. Never commit keystores or passwords to the repository.

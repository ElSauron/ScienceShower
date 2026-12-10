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

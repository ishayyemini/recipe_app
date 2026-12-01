# CLAUDE.md

Guidance for Claude Code when working in this repository.

## What this is

**Shelf Life** (working title): a personal Android app with two jobs:
1. **Grocery inventory** with best-by dates, so food gets eaten before it expires. Items are added
   by hand or by photographing **Hebrew** Israeli supermarket receipts, which Gemini translates
   and parses. The UI is English only.
2. **Diet meal planner** (not built yet) that generates a weekly plan with Gemini, prefers items
   about to expire, and stays flexible (swap one meal, push the plan a day for an "eating out" day).

Single user, no backend: all data lives on the phone. Gemini is called directly over REST with
the user's own Google AI Studio API key, entered in Settings.

## Stack

- Kotlin 2.0, Jetpack Compose + Material 3, Navigation Compose (string routes)
- Room (KSP) for data, schemas exported to `app/schemas/`
- DataStore Preferences for settings (`SettingsRepository`)
- OkHttp + kotlinx.serialization for Gemini (`GeminiClient`)
- minSdk 26, compile/target SDK 35, JDK 17. Versions are in `gradle/libs.versions.toml`.
- No Gradle wrapper jar is committed. Android Studio doesn't need it; run `gradle wrapper` for CLI builds.

## Layout (`app/src/main/java/app/shelflife/`)

- `ShelfLifeApp.kt`: `AppContainer` holds the singletons (manual DI). ViewModel factories reach
  it through the `CreationExtras.container` extension in `ui/AppNavigation.kt`.
- `data/db/`: `InventoryItem` entity, `InventoryDao`, `AppDatabase` (LocalDate stored as epoch day).
- `data/settings/`: `AppSettings` (targets, diet rules, Gemini key/model, "use soon" days).
- `data/gemini/`: `GeminiClient.generateJson(prompt, schema, images)` always requests JSON that
  matches a schema built with the `Schema` helpers. `ReceiptParser` builds on it.
- `ui/`: one package per screen (`inventory`, `scan`, `settings`, `plan`), each with a Screen and a ViewModel.
- `util/ImageUtils.kt`: camera `FileProvider` URIs, plus downscaling/rotation before upload.

## Conventions

- **Never hardcode diet numbers or preferences.** Calorie and protein targets and diet rules are
  all user settings. The free-text diet rules (e.g. "five a day", "no egg whites") must be passed
  into every planning prompt.
- AI output is always shown for user review before it's saved, and estimates are marked as
  estimates (e.g. `bestByEstimated`, shown with `~`).
- **Room schema changes need a version bump and a migration.** Don't use destructive
  migration: the user keeps a real inventory in the app.
- Units are limited to `Units.ALL` (pcs, g, kg, ml, l, pack).

## User's meal structure (drives the roadmap)

- **Breakfast**: the same every day. A fixed template whose macros are counted daily and whose
  ingredients are deducted from the inventory.
- **Lunch**: a protein shake that varies slightly. Planned feature: a photo "weight estimator" for
  the fruit in the blender, plus an evening reminder when frozen fruit is running low.
- **Snacks**: fill the remaining protein and fruit/veg gaps with simple items (yogurt, fruit). No recipes.
- **Dinner**: the main meal Gemini plans.

## Roadmap

1. ~~Inventory + manual entry~~
2. ~~Receipt scanning~~
3. Meal templates (breakfast, shake + blender photo estimator, frozen-fruit reminder via WorkManager)
4. Weekly planner (prefers expiring items, single-meal swaps)
5. "Eating out today" shift with expiry check; shopping list = plan minus inventory

## Status note

The initial code was written without a compiler (no Android SDK on that machine), so the first
Android Studio build may surface small compile errors to fix.

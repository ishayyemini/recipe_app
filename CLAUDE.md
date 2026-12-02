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

- Kotlin 2.2, Jetpack Compose + Material 3, Navigation Compose (string routes)
- Room (KSP) for data, schemas exported to `app/schemas/`
- DataStore Preferences for settings (`SettingsRepository`)
- OkHttp + kotlinx.serialization for Gemini (`GeminiClient`)
- AGP 9 (built-in Kotlin, so no `kotlin-android` plugin), Gradle 9.6, WorkManager for reminders, Coil 3 for images
  (Coil is pinned to 3.3.0: newer releases need Kotlin 2.3+)
- minSdk 26, compileSdk 37, targetSdk 35. Versions are in `gradle/libs.versions.toml`.
- CLI build: `./gradlew assembleDebug testDebugUnitTest` with `JAVA_HOME` set to Android Studio's
  bundled JDK (`~/Applications/Android Studio.app/Contents/jbr/Contents/Home`). The system Java is 8.

## Layout (`app/src/main/java/app/shelflife/`)

- `ShelfLifeApp.kt`: `AppContainer` holds the singletons (manual DI). ViewModel factories reach
  it through the `CreationExtras.container` extension in `ui/AppNavigation.kt`.
- `data/db/`: `InventoryItem` entity, `InventoryDao`, `AppDatabase` (LocalDate stored as epoch day).
  `Meals.kt`: `MealType`, `TemplateIngredient` (fixed breakfast / shake base), `MealLogEntry`, `MealDao`.
- `data/meals/`: `InventoryMatcher` (ingredient name → inventory item, unit conversion via
  `Units.convert`), `Batches` (same-name rows are batches; `take` spills over oldest-first),
  `FrozenFruit` (freezer fruit stock), `MealRepository.logMeal` (log + deduct in one transaction).
- `data/food/`: the food catalog. **Every ingredient links to a catalog food** (`foodRef`: "usda:123" or
  "my:4") and its calories/protein/5 A Day are *calculated* from it (`calculateNutrition`), never typed per line.
  - `UsdaFoods`: USDA SR Legacy + FNDDS (public domain), trimmed to `app/src/main/assets/usda_foods.tsv`
    by `tools/build_usda_foods.py` (which also assigns each food's 5 A Day kind), indexed in memory.
  - `MyFood` (`my_foods` table): custom foods (incl. "tweaked" copies) and Open Food Facts products saved when picked.
  - `OpenFoodFacts`: online search of packaged products (Israeli ones too, Hebrew works).
  - `FoodMatcher`: name -> food. Gemini only picks among offline search results; the choice is cached in
    `food_matches`, and a user's own pick (`remember`) always wins. `FoodLinker` links older data at startup.
  - Gemini estimates are only a fallback for items that match nothing, and are shown with `~`.
  - UI: `ui/food/` (`FoodMatchRow` in every ingredient editor, `FoodPickerSheet`, `CustomFoodDialog`).
- `data/images/`: `FoodImageRepository` finds real food photos (TheMealDB ingredient images, then a
  title-checked Wikipedia thumbnail), cached per name in the `food_images` table. The user can pick
  another (`options`: TheMealDB + Wikipedia + Wikimedia Commons) via `ui/common/PhotoPickerSheet`;
  picks are stored with source "Chosen" and never overwritten. Shown via `ui/common/FoodThumb`
  (Coil; the singleton `ImageLoader` in `ShelfLifeApp` shares the OkHttp client that sets a User-Agent).
  No AI-generated images.
- `data/plan/`: `MealPlan` / `PlanDay` (dinner + snacks stored as JSON) / `ShoppingCheck` + `PlanDao`;
  `ShoppingList.build` derives the list from the plan (so swaps update it); `PlanRepository` builds the
  planner context (targets minus breakfast and recent shakes, rules, inventory) and saves/swaps plans.
  One plan at a time: a new plan replaces the old one.
- `data/settings/`: `AppSettings` (targets, diet rules, Gemini key/model, "use soon" days, planner
  defaults: days per plan, cooking weekdays, no-cook dinner, grocery weekday).
- `data/gemini/`: `GeminiClient.generateJson(prompt, schema, images)` always requests JSON that
  matches a schema built with the `Schema` helpers. `ReceiptParser`, `MealEstimator` (macros, blender-photo fruit) and `MealPlanner` build on it.
  `MealPlanner` output goes through `PlanNormalizer` (leftovers must follow a cooking day, portions match
  the evenings that eat them, nothing comes from a grocery trip before it happens). Write prompts with
  `trimMargin()`: `trimIndent()` silently stops trimming once a multi-line value is interpolated.
- `ui/`: one package per feature (`inventory`, `scan`, `settings`, `plan`, `meals`), each with Screens and ViewModels.
  `plan/PlanScreen` is the Meals tab (Today | Plan | Shopping); `NewPlanScreen` sets up, drafts and
  saves a plan; `PlanDayScreen` shows a recipe. `meals/` has the template editor and the log-meal screen,
  which can also start from a planned dinner/snack (`log/{meal}?planDay=&snack=`).
- `reminders/FrozenFruitReminder.kt`: daily WorkManager check, scheduled from `ShelfLifeApp` whenever its settings change.
- Unit tests for the pure logic live in `app/src/test/`.
- `util/ImageUtils.kt`: camera `FileProvider` URIs, plus downscaling/rotation before upload.

## Conventions

- **Never hardcode diet numbers or preferences.** Calorie and protein targets and diet rules are
  all user settings. The free-text diet rules (e.g. "five a day", "no egg whites") must be passed
  into every planning prompt.
- AI output is always shown for user review before it's saved, and estimates are marked as
  estimates (e.g. `bestByEstimated`, shown with `~`).
- **Batches**: never merge inventory rows. Each purchase keeps its own row and date; the UI groups rows
  by name + location (`FoodGroup`) and always uses the oldest batch first.
- **Room schema changes need a version bump and a migration.** Don't use destructive
  migration: the user keeps a real inventory in the app.
- Units are limited to `Units.ALL` (pcs, g, kg, ml, l, pack).

## User's meal structure (drives the roadmap)

- **Breakfast**: the same every day. A fixed template whose macros are counted daily and whose
  ingredients are deducted from the inventory.
- **Lunch**: a protein shake that varies slightly. Planned feature: a photo "weight estimator" for
  the fruit in the blender, plus an evening reminder when frozen fruit is running low.
- **Snacks**: small sides eaten with the lunch shake (e.g. a yogurt, a fruit, 1-2 veg; the user's own
  description is the `snackStyle` setting). At most `PlanNormalizer.MAX_SNACKS` items, mainly for fruit/veg.
  Never use snacks to make up protein or calories.
- **Dinner**: the main meal Gemini plans, and where the protein comes from. When a day misses its targets,
  `MealPlanner.topUp` (and the Rebalance button) fixes the dinner's amounts, not the snacks.

## Roadmap

1. ~~Inventory + manual entry~~
2. ~~Receipt scanning~~
3. ~~Meal templates (breakfast, shake + blender photo estimator, frozen-fruit reminder via WorkManager)~~
4. ~~Meal planner (custom days, cooking days + leftovers, grocery trip, shopping list, single-dinner swaps)~~
5. "Eating out today" shift with expiry check

## Status note

The project builds and the unit tests pass from the CLI. No emulator/device has been available to
Claude, so UI flows are compile-checked only. Room schema is at version 7 (v1→…→v7 are `AutoMigration`s; v7 drops `food_links`).

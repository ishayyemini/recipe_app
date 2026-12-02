# Shelf Life (working title)

An Android app that keeps track of the food you have, reminds you what to eat before it goes
off, and (soon) plans your diet meals around it with Gemini.

## Getting started

1. Open this folder in Android Studio (**File → Open**) and let Gradle sync. If Studio offers to
   upgrade the Android Gradle Plugin, that's fine to accept.
   - From the command line: `./gradlew assembleDebug` (needs JDK 17+; Android Studio's bundled
     JDK works: `export JAVA_HOME="$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"`).
2. Plug in your phone (with USB debugging on) and press **Run**.
3. In the app, open **Settings** and paste a Gemini API key from
   [Google AI Studio](https://aistudio.google.com/apikey) (the free tier is enough). Set your
   calorie/protein targets and diet rules while you're there.

> Free-tier Gemini requests may be used by Google to improve its models. Your receipts and
> settings are otherwise stored only on the phone.

## What works now

- **Inventory**: items with quantity, unit, storage location and best-by date. A "Use soon"
  section at the top shows anything expired or close to it. Tap ✓ when something's used up (with undo).
  - **Batches**: bought more of something you still have? Each purchase keeps its own date. They show
    as one row (total amount, earliest date); tap to see the batches or add another. ✓ and meals
    always use the oldest batch first.
  - **Photos**: each food gets a small real photo from TheMealDB or Wikipedia (no AI images), or a
    letter tile when there's no good match. Don't like it? Open the item and tap the photo to pick
    another from TheMealDB, Wikipedia or Wikimedia Commons.
- **Receipt scanning**: take one or more photos of a Hebrew supermarket receipt. Gemini
  translates the items to English, guesses quantity, storage location and a typical shelf
  life. You review and fix everything before it's saved. Guessed dates are marked with `~`.
- **Meals tab (Today)**: calorie and protein progress against your targets, and everything eaten today.
  - **Breakfast template**: enter your fixed breakfast once. Logging it counts its macros and takes
    the ingredients out of the inventory (oldest matching item first; you can pick another item or skip).
  - **Shake template**: the fixed base of the shake. When logging, snap the blender and Gemini
    estimates the fruit (weight, calories, protein), marked `~` for you to correct.
  - Dinner and snacks can be logged by hand until the planner exists. Gemini can fill in missing macros.
- **Meal planner** (Meals → Plan): choose how many days, which days you'll have time to cook, and
  (optionally) when you go grocery shopping. Gemini plans dinners and snacks around your targets, diet
  rules and what's about to expire: cooking days can make extra portions for the no-time days, which
  otherwise get your no-cook dinner. Review and swap dinners before saving. The Shopping tab lists what
  to buy on the trip and any minimarket top-ups. "Log dinner" on a planned day takes the whole pot out
  of the inventory and counts one portion.
- **Food catalog**: every ingredient is a real food from USDA FoodData Central (bundled, offline),
  Open Food Facts (packaged products, incl. Israeli ones; online) or your own custom foods. Calories,
  protein and 5-a-day are calculated from it. Names are matched automatically; tap "Change" to search
  all sources yourself, "Tweak macros" to make your own corrected copy, or create a custom food when
  nothing fits. Your choices are remembered for that name everywhere.
- **Frozen fruit reminder** (off by default): an evening notification when the fruit in the freezer
  drops below a weight you choose.
- **Settings**: calorie and protein targets, free-text diet rules, the "use soon" window,
  the frozen fruit reminder, Gemini key and model.

## Roadmap

1. ~~Inventory + manual entry~~
2. ~~Receipt scanning~~
3. ~~Meal templates: fixed breakfast, shake with blender-photo fruit estimator, frozen-fruit reminder~~
4. ~~Meal planner with cooking days, leftovers, grocery trip and shopping list~~
5. **Flexibility**: "Eating out today" pushes the plan a day, with a warning if that would let
   something expire.

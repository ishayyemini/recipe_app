# Shelf Life (working title)

An Android app that keeps track of the food you have, reminds you what to eat before it goes
off, and (soon) plans your diet meals around it with Gemini.

## Getting started

1. Open this folder in Android Studio (**File → Open**) and let Gradle sync. If Studio offers to
   upgrade the Android Gradle Plugin, that's fine to accept.
   - There is no `gradlew` script yet. Studio doesn't need one. To build from the command line,
     run `gradle wrapper` once (or use **Tools → Gradle → Create Gradle Wrapper**).
2. Plug in your phone (with USB debugging on) and press **Run**.
3. In the app, open **Settings** and paste a Gemini API key from
   [Google AI Studio](https://aistudio.google.com/apikey) (the free tier is enough). Set your
   calorie/protein targets and diet rules while you're there.

> Free-tier Gemini requests may be used by Google to improve its models. Your receipts and
> settings are otherwise stored only on the phone.

## What works now

- **Inventory**: items with quantity, unit, storage location and best-by date. A "Use soon"
  section at the top shows anything expired or close to it. Tap ✓ when something's used up (with undo).
- **Receipt scanning**: take one or more photos of a Hebrew supermarket receipt. Gemini
  translates the items to English, guesses quantity, storage location and a typical shelf
  life. You review and fix everything before it's saved. Guessed dates are marked with `~`.
- **Settings**: calorie and protein targets, free-text diet rules, the "use soon" window,
  Gemini key and model.

## Roadmap

1. ~~Inventory + manual entry~~
2. ~~Receipt scanning~~
3. **Meal templates**: a fixed breakfast (entered once, counted daily, ingredients deducted);
   a lunch shake with a photo "weight estimator" for the fruit in the blender; an evening
   reminder if frozen fruit is running low.
4. **Weekly planner**: dinners and snacks fill whatever the fixed meals leave of your targets,
   prefer items about to expire, respect your diet rules (e.g. five a day). Swap a single meal
   without redoing the week.
5. **Flexibility**: "Eating out today" pushes the plan a day, with a warning if that would let
   something expire. Shopping list = plan minus inventory.

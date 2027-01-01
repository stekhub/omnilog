# Omnilog

One Android app for food, calories, training, steps and bodyweight. Everything is stored on the phone. There is no account and there are no ads.

**[Download the latest APK](https://github.com/stekhub/omnilog/releases/latest/download/omnilog.apk)** (Android 10 or newer)

| Day | Calendar | Analytics | Dark theme |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/day.png" width="200" alt="Day view with calories, macros, steps, bodyweight and meals"> | <img src="docs/screenshots/calendar.png" width="200" alt="Month calendar with calories, steps and gym days"> | <img src="docs/screenshots/analytics.png" width="200" alt="Charts of calories and bodyweight over 30 days"> | <img src="docs/screenshots/day-dark.png" width="200" alt="Day view in the dark theme"> |
| **Add food** | **Describe a meal** | **Check the estimate** | **Training** |
| <img src="docs/screenshots/add-food.png" width="200" alt="Adding screen with search, barcode scan, AI and manual entry"> | <img src="docs/screenshots/ai-text.png" width="200" alt="Text field describing a breakfast"> | <img src="docs/screenshots/ai-result.png" width="200" alt="Estimated items with editable amounts, calories and macros"> | <img src="docs/screenshots/training.png" width="200" alt="Training with sets, repetitions and weights"> |

<sub>The screenshots show sample data.</sub>

## What it does

**Food**
- Search about 7,100 basic foods and dishes in German or English, offline. They come from the German nutrient database (BLS).
- Search packaged products (Open Food Facts) and more generic foods (USDA FoodData Central) online, or scan a barcode.
- Reuse recent foods, AI estimates and favorites, or enter food by hand and save it for next time.
- Let AI estimate a meal from a photo of the plate, a photo or screenshot of a nutrition label, or a description in your own words. You check and edit the result before it is saved.

**Goals**
- Suggests calories and macros from your height, weight, age, activity and aim. You can change every number.
- Has separate calorie goals for rest days and training days. A day counts as a training day once a training is logged on it.

**Training**
- Create training plans with your own exercises, then log sets, repetitions, weights and notes.
- Start from a plan, or copy an earlier training that you pick in a calendar.
- Let AI estimate the calories a training burned from its sets and notes. They are added to the rest day goal and replace the training day goal for that day, until you remove the estimate.

**Steps and bodyweight**
- Counts steps in the background with the phone's own step sensor.
- Logs your bodyweight per day.

**Looking back**
- The calendar shows calories, steps and gym days for each day. A day is green within the calorie goal and red when it is more than 5 % over.
- Charts show calories, bodyweight, steps and training volume over 30 days, 90 days, a year or all time.

**Your data**
- Export everything except the API keys to a file, and import it again on another phone.

## Install

1. Open the [download link](https://github.com/stekhub/omnilog/releases/latest/download/omnilog.apk) on your phone.
2. Open the file and allow your browser to install apps when Android asks.

To update, install the newer APK over the old one. Your data stays.

## API keys

Both keys are optional and are entered under **Options**. They are stored encrypted on the phone.

| Key | Needed for | Where to get it |
|---|---|---|
| Claude API key | AI estimates of meals and trainings | [platform.claude.com](https://platform.claude.com). Usage is billed to your own account. |
| USDA API key | More generic food searches. Without it, the app uses a shared demo key with a low hourly limit. | [fdc.nal.usda.gov](https://fdc.nal.usda.gov/api-key-signup), free |

## Privacy

The app has no server of its own. It goes online for the following:

- **Online food search and barcodes:** search text goes to USDA and Open Food Facts, barcodes to Open Food Facts. Product pictures come from there too.
- **AI estimates:** the photo or text goes to the Claude API, only when you ask for an estimate. For a training these are its sets and notes and your sex, age, height and weight. Omnilog does not keep the photo.
- **Barcode scanner:** codes are read on the phone. The scanner is Google's ML Kit, which [may send usage and performance statistics to Google](https://developers.google.com/ml-kit/terms).

AI estimates and database values can be wrong. Omnilog is not medical advice.

## Build it yourself

You need JDK 25 and the Android SDK.

```sh
./gradlew assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest   # unit tests
./gradlew connectedDebugAndroidTest   # database tests, need a device or emulator
```

On macOS and Linux, first remove the `trustStoreType=Windows-ROOT` line from `gradle.properties`. It is only for Windows.

### Releases

Every push to `main` runs the [build workflow](.github/workflows/build.yml): unit tests, lint, a signed APK and a new GitHub release. In a fork, add the secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` with your own signing key, using the key alias `omnilog`. To push without a release, put `[skip ci]` in the commit message.

## Food data

- **Basic foods:** Max Rubner-Institut (2025): [Bundeslebensmittelschlüssel (BLS)](https://blsdb.de), Version 4.0, licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Reduced to names, calories, protein, carbohydrates and fat with [tools/bls_foods.py](tools/bls_foods.py).
- **Packaged products:** © [Open Food Facts](https://world.openfoodfacts.org) contributors, [Open Database License](https://opendatacommons.org/licenses/odbl/1-0/).
- **Generic foods:** U.S. Department of Agriculture, [FoodData Central](https://fdc.nal.usda.gov).

## Under the hood

Kotlin, Jetpack Compose with Material 3, Room on SQLite, Hilt, Ktor, CameraX, ML Kit and the Anthropic Java SDK.

```
app/src/main/
  assets/db/migration/   SQL migrations
  assets/foods/          basic foods from the BLS
  java/com/omnilog/app/
    data/     database, food and AI services, step counter, settings, backup
    domain/   models and calorie calculation
    ui/       one package per screen
```

The database is versioned with plain SQL files, in the style of Flyway. To change it:

1. Add `V<n>__what_changes.sql` to `assets/db/migration`.
2. Raise `OmnilogDatabase.VERSION` to the same number.
3. Update the matching entities.

Never edit a script that was already released. The app checks each one and refuses to start if it has changed.

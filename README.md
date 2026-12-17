# Voice Based Food Ordering Assistant (HCI project prototype)

Android prototype for ordering food by voice in English or mixed English/Urdu
("Do zinger burgers add kar do, aur fries hata do"), with touch controls everywhere.
Academic project for NUST SEECS (HCI and Computer Graphics). Not affiliated with Foodpanda.

```
backend/   Node.js + Express API: interprets transcripts, validates them against the mock menu,
           calculates totals, stores simulated orders and usability-study logs (MongoDB)
android/   Kotlin + Jetpack Compose app: speech input, spoken replies, cart, review/confirm,
           Canvas graphics (voice waveform, mic rings, fly-to-cart animation), study mode
docs/      Usability study protocol, tasks and data sheet
```

## The main voice flow

Everything below can be done by voice alone, on the home screen:

| You say | The app does |
|---|---|
| "Tell me the good burgers in my area" | Searches mock vendors within 10 km of your location, keeps those rated 4+ and reads out the top 3 with rating, delivery time and price |
| "Select the cheap one with large size and fast delivery" | Picks the large item that best balances lowest price and fastest delivery, opens that vendor, highlights the item |
| "What is the name of the vendor? What is the rating?" | "The vendor is Burger Point, in G-13 Markaz. It is rated 4.3 out of 5 from 1240 reviews." |
| "Is there any discount?" | "Yes: 20% off orders above 1000 rupees, up to 300 rupees off." |
| "Add to cart and tell me the full money of the order" | Adds the selected item and reads subtotal, discount, delivery and full total |
| "Take my home location and place it" | Opens the review screen with your saved Home address and reads the summary. Say "confirm" (or tap Confirm order) to place it |

The vendors, ratings, discounts and locations are mock data around NUST H-12, Islamabad
(`backend/src/data/menu.js`), because there is no public Foodpanda API.

## How it works

1. The user presses the mic. Android `SpeechRecognizer` turns speech into text (no audio is stored).
2. The app sends the text, the restaurant id, the current cart and the last changed item to
   `POST /api/voice/interpret`.
3. The backend asks the language model (Gemini by default) for structured intents only:
   `search`, `select`, `ask_info`, cart actions (`add`, `remove`, `set_quantity`), or `checkout`, `confirm_order`, `undo`.
   Searching, ranking, distances, delivery times and discounts are computed by the backend, not the model.
4. The backend checks every action against the menu in MongoDB: unknown items, unavailable items,
   bad quantities, and ambiguous names ("burger" -> "Which one: Zinger, Beef or Chicken Burger?").
   Prices and totals always come from the database, never from the model.
5. The app updates the cart, animates the change, and speaks the reply ("2 Zinger Burgers added and Fries removed.").
6. An order is placed only from the review screen after the user taps **Confirm order** or says "confirm" there.
   The server also rejects any order without `confirmed: true`.

If the language model can't be reached, the backend falls back to a built-in keyword parser for
English and Roman Urdu, so the demo keeps working (set `LLM_PROVIDER=rules` to use it on purpose).

## What you need to install

| Tool | Why | Notes |
|---|---|---|
| Android Studio (latest) | Build and run the app | Includes the JDK. The SDK and emulator need about 10–15 GB. |
| Node.js 18 or newer (LTS) | Run the backend | https://nodejs.org |
| MongoDB Atlas free account | Database | Optional while testing: with no `MONGODB_URI` the backend uses an in-memory store. |
| Gemini API key | Language model | Free at https://aistudio.google.com/apikey |

**Low space on C:?** You can keep the big folders on E:
- During Android Studio setup, choose an SDK location such as `E:\Android\Sdk`.
- Set these Windows environment variables before opening Android Studio:
  `GRADLE_USER_HOME=E:\gradle-home` and `ANDROID_AVD_HOME=E:\Android\avd`.

## 1. Run the backend

```bash
cd backend
npm install
copy .env.example .env        # on macOS/Linux: cp .env.example .env
```

Edit `.env`:
- `GEMINI_API_KEY=` your key (or set `LLM_PROVIDER=rules` to run with no key).
- `MONGODB_URI=` your Atlas connection string (Atlas > Connect > Drivers). Leave empty for in-memory.
  In Atlas, also add your IP under Network Access.

```bash
npm run seed     # only when using MongoDB: loads the 3 mock restaurants
npm start        # http://localhost:3000/api/health should show {"ok":true,...}
npm test         # 18 automated tests (including the full voice flow above), no key or database needed
```

Try it without the app:

```bash
curl -X POST http://localhost:3000/api/voice/interpret -H "content-type: application/json" ^
  -d "{\"restaurantId\":\"burger-point\",\"transcript\":\"do zinger burger add kar do\",\"cart\":[]}"
```

## 2. Run the Android app

1. Android Studio > **Open** > select the `android` folder. Let Gradle sync. If Studio offers to
   upgrade the Android Gradle Plugin, you can accept.
2. **Emulator:** create a device (Pixel, API 34 or newer, with Google Play so speech recognition works).
   The app reaches the backend at `http://10.0.2.2:3000/` automatically.
   For the mic: emulator **Extended controls (...) > Microphone > Virtual microphone uses host audio input**.
   For location: **Extended controls > Location**, search "NUST H-12 Islamabad" and press **Set location**.
3. **Real phone (best for the study):** connect phone and PC to the same Wi-Fi, find your PC's IP
   (`ipconfig`), and add this line to `android/local.properties`:
   `backend.url=http://192.168.1.23:3000/` (your IP). Allow Node.js through Windows Firewall when asked.
4. Press Run. Allow location, then in **Settings > Home delivery address** tap
   **Use my current location as home** (optionally type your house number first).
5. On the home screen press the mic, agree to the voice notice, and say "tell me the good burgers in my area".

The **Type** button next to the mic sends typed commands through exactly the same path, which is handy
in a noisy room or an emulator without a mic.

### More things to say (inside a restaurant)

| Say | Result |
|---|---|
| "Do zinger burgers add kar do, aur fries hata do" | +2 Zinger Burger, removes Fries |
| "ek burger chahiye" | Asks "Which one: Zinger, Beef or Chicken Burger?" (tap a chip or say "zinger wala" / "the second one") |
| "make it three" | Changes the last item to 3 |
| "change fries to one" / "fries ek kar do" | Sets Fries to 1 |
| "undo" / "wapis kar do" | Undoes the last change |
| "what's in my cart" / "total kya hai" | Reads the cart aloud |
| "checkout" / "bas itna hi" | Opens review and reads the summary |
| "confirm" (on the review screen) | Places the simulated order |

## Where things are in the code

| Proposal item | Code |
|---|---|
| Speech recognition, visible "Listening/Processing/Ready" | `android/.../speech/SpeechController.kt`, `ui/AssistantPanel.kt` |
| Spoken feedback, repeat | `speech/Speaker.kt` |
| LLM interprets only, provider swappable | `backend/src/llm/` (`prompt.js`, `providers.js`, `rules.js`) |
| Validation, ambiguity, totals from DB | `backend/src/services/cartEngine.js`, `matcher.js` |
| Explicit confirmation | `ui/Screens.kt` ReviewScreen, `POST /api/orders` |
| Undo, edit by touch or voice, cancel | `ui/AppViewModel.kt` |
| Canvas graphics: waveform, processing animation, fly-to-cart with Bezier path, scale, fade, easing | `android/.../graphics/` |
| Reduce motion, larger text, 48 dp targets, TalkBack labels, icon + text status | Settings screen, `ui/Common.kt`, `ui/Theme.kt` |
| Privacy: mic only on press, consent notice, keys on backend, delete history | `ui/App.kt` (consent), `DELETE /api/orders` |
| Search near me, select by price/size/delivery, vendor questions, discounts | `backend/src/services/discovery.js`, home screen in `ui/Screens.kt` |
| Location and Home address | `android/.../location/LocationHelper.kt`, Settings screen |
| Usability study logging and CSV export | Study mode in Settings, `/api/study/*`, `docs/usability-study.md` |

## API summary

| Method | Path | Purpose |
|---|---|---|
| GET | `/api/health` | Status, store type, LLM provider |
| GET | `/api/restaurants?lat=&lng=`, `/api/restaurants/:id` | Mock vendors with rating, distance, delivery time, discounts; menus |
| POST | `/api/voice/interpret` | Transcript (+ location, last results, selection, cart) -> search results, selection, answer, or validated cart update, with a spoken reply |
| POST | `/api/cart/apply` | Touch edits and clarification taps (same validation) |
| POST | `/api/orders` | Place simulated order to a delivery address (requires `confirmed: true`) |
| GET/DELETE | `/api/orders?deviceId=` | Order history / delete it |
| POST/GET/DELETE | `/api/study/events`, GET `/api/study/export.csv` | Study logs |

## Switching language model

In `backend/.env` set `LLM_PROVIDER` to `gemini`, `claude`, `openai` or `rules`, and fill in that
provider's key. Model names are in `.env` too (`GEMINI_MODEL=gemini-flash-latest` always points at
Google's current Flash model).

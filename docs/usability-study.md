# Usability study: voice vs touch ordering

Design question: *How might we reduce the interaction effort of food ordering through speech
while keeping users informed and in control of their orders?*

## Setup

- 8–10 consenting participants, same phone, same mock restaurant (**Burger Point**), quiet room.
- Backend running with the chosen language model; MongoDB connected so logs are saved.
- In the app: **Settings > Usability study**, enter the participant code (P01, P02, …) and pick the
  condition (voice or touch) before each block. Task buttons (Start T1/T2/T3) then appear on the menu screen.
- Start every task from an **empty cart** on the Burger Point menu.
- Use a separate practice item (e.g. "add one mineral water") for a 2-minute warm-up in each condition.

## Tasks (same goal in both conditions)

| Task | Goal | Voice: participant may say anything, e.g. |
|---|---|---|
| T1 Add items | Cart has 2 Zinger Burgers and 1 Fries | "Do zinger burgers aur ek fries add kar do" |
| T2 Change a quantity | Starting from T1's cart, change Fries to 3 and remove one Zinger Burger | "Fries teen kar do", "ek zinger hata do" |
| T3 Correct a mistake | Add "a burger" (ambiguous), pick Chicken Burger, then realise it should be Beef Burger and fix it, then checkout and confirm | "ek burger chahiye" … "chicken wala" … "chicken burger hata do, beef burger add karo" … "checkout" … "confirm" |

| T4 Find and order | Order the cheapest large burger with fast delivery from a vendor rated 4 or more, check the vendor's rating and discount, hear the full total, and place it to Home | "Tell me the good burgers in my area" … "select the cheap one with large size and fast delivery" … "what is the rating" … "is there any discount" … "add to cart and tell me the full money" … "take my home location and place it" … "confirm" |

In the touch condition, participants use only the + / − / delete buttons and Checkout / Confirm.
In the voice condition, they use the mic first but may fall back to touch (note when they do).

Ask each participant to do at least one voice task in **English only** and at least one in **mixed
English–Urdu**, and note which on the data sheet.

## Counterbalancing (alternate which method comes first)

| Participant | First block | Second block |
|---|---|---|
| P01, P03, P05, P07, P09 | Voice (T1–T4) | Touch (T1–T4) |
| P02, P04, P06, P08, P10 | Touch (T1–T4) | Voice (T1–T4) |

## Procedure (about 25 minutes per person)

1. Read the consent script below; get verbal or written consent.
2. Enter participant code and first condition in Settings. Warm-up.
3. For each task: read the task card aloud, press **Start Tn**, participant does the task,
   press **Completed** (or **Gave up** after 3 minutes), participant gives the 1–5 ease rating in the dialog.
4. Switch condition in Settings, warm-up, repeat T1–T4.
5. Short interview: Which did you prefer and why? Did the animations help or distract? Did you
   feel in control of the order? Any phrases the app didn't understand?

## Measures

| Measure | How it is collected |
|---|---|
| Task completion | Completed / Gave up button (`task_end.completed`) |
| Time | `task_end.durationMs` (Start to Completed) |
| Taps | `task_end.taps`: every finger press on the screen during the task |
| Corrections | `task_end.corrections`: undo, or any decrease/removal of an item during the task. Also note manual corrections on the sheet. |
| Recognition failures | `task_end.recognitionFailures` and `recognition_failure` events (speech service heard nothing / wrong) |
| Interpretation failures | `task_end.interpretationFailures` (text understood but no valid action). For each failure, compare the logged `transcript` with what the participant said: if the transcript is wrong, it is a **recognition** failure; if the transcript is right but the result is wrong, it is an **interpretation** failure. |
| Ease of use (1–5) and comments | Rating dialog after each task (`rating` events) |
| Language style | `voice_command.language` (english / mixed) plus your sheet |

Export everything as a spreadsheet: open `http://<backend>:3000/api/study/export.csv` in a browser.
Delete test data before the real study with `DELETE /api/study/events`.

## Observer data sheet (one row per task)

| Participant | Condition | Task | Language used | Completed (Y/N) | Time (s) | Taps | Corrections | Recognition failures | Interpretation failures | Fell back to touch? | Ease 1–5 | Notes / exact phrases that failed |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| P01 | voice | T1 | mixed | | | | | | | | | |

## Consent script

"We are testing a prototype food ordering app for our HCI course. You will order food from a
pretend menu using your voice and using the touch screen. No real order is placed and no money
is involved. We are testing the app, not you. The app turns your speech into text using Android's
speech service and sends that text to a language model service; it does not store audio. We will
record times, taps and what the app heard, linked only to a code like P01, not your name. You can
stop at any time. Do you agree to take part?"

## Analysis suggestions

- Per task, compare voice vs touch: completion rate, median time, median taps, corrections, mean ease.
  With 8–10 people, report descriptive statistics and a paired comparison (e.g. Wilcoxon signed-rank).
- List every failed voice command with its transcript and classify it (recognition vs interpretation,
  English vs mixed). This answers "where mixed-language requests fail".
- Note accuracy differences between participants' accents or language mixes (ethics section).

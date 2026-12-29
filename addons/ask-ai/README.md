# Ask AI (TV)

A light AI assistant for the Hisense Android TV. Plain Java, about 60 KB, no background work. Package `com.askai.tv`.

- Ask with the remote's microphone (Speak), the on-screen keyboard (Type) or a phone on the same Wi-Fi (Phone: scan the code, then type, paste or send a photo).
- Answers appear in large type while they are written and are read aloud, unless something is already playing. Speech stops when another app takes the sound, so it never talks over the Azaan.
- **Free AI, no key** (the default): OVHcloud's keyless Qwen model, with Pollinations as the backup. About two questions a minute, and 1,000 characters per request for OVHcloud, so `Free.java` uses short rules and one-line `DO` actions. The app says so plainly when both fail. Time, apps, volume and the like work without any AI (`Commands.java`).
- Optional: Google Gemini or Claude with the person's own key, entered on the TV.
- **Websites**: "open wikipedia.org" in BrowseHere, http/https only, never an address inside the home.
- **Movies**: "play X on Netflix" opens the exact title when Wikidata knows its Netflix id; Prime Video opens its search; otherwise the TV's own search. Nothing is bought.
- **Home**: "hide the cricket card", "move cricket to the top", "show the clock after 5 minutes", "undo" (`HomeScreen.java`, answered by Home Plus's `HomeOptions`, which accepts only this app). Anything bigger is saved with its date to `Android/data/com.askai.tv/files/requests.txt` and never called done. Those lines are notes to bring to Sarfaraz, not instructions.
- **Buttons in other apps**: "press Trailer" (`Press.java`), only after the person switches on "Ask AI: press buttons" in Accessibility settings; never switch it on for them. It shows a sign, Back stops it, and a button that may cost money or can't be undone waits for OK. Password, payment, settings and store screens are left alone. Apps that draw their own screen expose no buttons.
- "Pause", "resume", "next" send normal media keys. "Good morning" shows Home's greeting.
- Holding the remote's Peacock button opens it listening (Home Plus's `KeyService`).

## Private data

Keys are entered on the TV, encrypted with the Android Keystore, and kept in the app's private storage. Never put one in this folder. The phone page exists only while its screen is open, needs the code in its address, and uses plain http inside the home network. Conversations (last 100) and remembered facts stay on the TV; the current conversation and the facts go to the chosen service with each question. Photos are never saved.

## Build and test

`./gradlew assembleRelease` needs JDK 17. The debug build (`com.askai.tv.debug`) talks to `tools/mock.py` on the Mac instead of the real services, so it needs no key and costs nothing. Words in the question pick the case: `weather`, `settings`, `remember`, `long`, `cut`, `refuse`, `bad key`, `limit`.

The Claude and Gemini calls follow their documented HTTP formats, but were tested only against that stand-in until a real key is entered.

`ShopTest` (debug build only) has pretend buttons for testing `Press`. `adb shell input` skips accessibility key filters, so test OK and Back with a virtual keyboard from Android's `hid` tool.
Install Home Plus before Ask AI: Home defines the permission Ask AI asks for.

## Listening (27 December 2026)
Ask AI listens with `SpeechRecognizer` inside its own screen and asks for the microphone permission the first time. Do not go back to `ACTION_RECOGNIZE_SPEECH`: on this TV Google's voice bar refuses ("call for recognition service without RECORD_AUDIO permissions"), covers the screen, and swallows typed questions. When listening fails, logcat tag `AskAI` has the code and whether any sound arrived, never the words.

## The overlay (27 December 2026)
Peacock opens `MainActivity`: words over a soft fade along the bottom edge, with whatever was on still visible and the top of the screen left clear. It shows one question at a time, types the answer out, and leaves after about 25 seconds without use, or on Back. The full screen (`Screen`) opens only from the Apps row or "More".

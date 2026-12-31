# Changelog

Release notes are read by .github/workflows/release.yml: add a `## vX.Y.Z` section before tagging.

## v0.1.0

- The big settings pages (chat, appearance, sync, cloud AI, battery saver, storage, assistant) are cut into sub-tabs. On a computer, the pages that open keep the side menu visible.
- Faster local AI: a conversation goes on from what the model already read instead of reading everything again, the engine uses the instructions of your exact processor and its fast cores only, and the graphics card when there is one (Vulkan on Windows and Linux, Metal on Apple silicon). What does not fit in its memory stays on the processor.
- Less memory and battery: the conversation takes half the memory when it matters, the model leaves the memory after 10 minutes without a question or when the phone runs short, and nothing is redrawn for no reason.
- Smaller apps, and files that nothing uses any more are deleted at startup.
- The AI creates real Word, Excel, PowerPoint, PDF, OpenDocument, RTF and EPUB files, with tables and highlighted text. Viewers in the app open them (and PDF, code, archives and pictures), and the AI can change a document you gave it, keeping its layout in Office files.
- Everything the chat could do in the Flutter version is back: cloud AI with your own key (Claude, Gemini, ChatGPT, Mistral, DeepSeek, Grok, or a compatible server such as Ollama), web search with sources, calculator, weather, score and map cards, attached files and images, files written by the AI (Word, Excel, PDF...), generated pictures, reasoning and Ultra mode.
- More in the chat: edit a question, versions of an answer (shorter, more detailed, simpler, checked on the web), continue an answer that was cut, start a new chat from any message, delete a message, instructions for one chat, pinned chats, export or share a chat as text, ready-made prompts with "/" and your own, suggested questions (optional).
- Better instructions for the AI, tuned with real small models: it answers in your language, refuses less, knows the day, translates to the right language and writes real files. An answer that repeats itself is stopped.
- The AI follows the conversation: "check", "no, for Fortnite" or "shorter" are about what was said before, for the answer and for the web search. An answer that only announces a text or copies the last one is written again by itself.
- Tools start by themselves with local AIs: web search for facts, lists and tables of real things, photos when you ask to see something. A table stays in the chat unless you ask for a file.
- Small AIs answer much better: they get short instructions in your language, no web search for what needs none ("I am tired today", "three dinner ideas"), and one for the facts they get wrong. A calculation no longer disturbs the next question.
- Tools no longer start for an ordinary sentence: "my school results" shows no hockey score, "how to feel better" no map, "24/7" no calculation. Scores, weather, routes, phone data, files and the web search start for a real request only. "And in English, what grade did I get?" is no longer taken for a translation.
- The AI invents less: a name alone ("GTA 6 ?") is looked up on the web, "look on internet" is understood even mistyped, and "not at all" or "you are making it up" makes it check instead of inventing another answer. Without the web, it says that it is not sure.
- The smallest AIs make Word, PDF and Excel files: they write the text, the app makes the file.
- The AI can highlight the important words of an answer: ask "highlight the important words".
- Better small models are suggested: Luth LFM2 700M (made for French) instead of Qwen3 0.6B, LFM2.5 1.2B, and Qwen3.5 2B instead of Qwen3 1.7B.
- Answers show nested lists, task lists and simple formulas.
- On wide screens, the list of chats and the side menu can be reduced or hidden (Ctrl or Cmd with B, with Shift for the menu), you choose what they become, and the list can be dragged wider.
- An Updates page, like LastStats: the new version and what it brings, installed from the app (Android, Windows, macOS, Linux packages), automatic check, beta versions, version history. A new version is proposed as soon as it is found, and can install itself.
- Sync between your devices on the local network, encrypted, without a server. It also works with the Flutter version.
- Sync access can be closed: no new device can join and nothing is searched for, your devices keep syncing. Devices can be removed, and you choose their icon, which way the data goes and which chats are shared.
- Native notifications like LastStats on every system: live download progress on Android (status bar chip on Android 16) with pause and cancel buttons, taskbar or Dock progress on Windows and macOS, "model ready", "download failed" and "answer ready" everywhere, buttons and taps that act in the app. Share button for answers and files on phones.
- PicoChat works on in the background. On computers, a window closed during an answer or a download finishes the work, tells you, then quits, and the computer does not go to sleep meanwhile. On Android, answers and downloads go on with the screen off, with a stop button in the notification. On iPhone, a local answer waits and goes on when you come back.
- Downloads try again by themselves after a lost connection, and those that were running go on at the next start.
- Computers: opening PicoChat again shows the window that is already there instead of starting it twice.
- Voice: answers read aloud by natural offline voices (Piper) or the system voice, dictation with offline Whisper or the recognizer of the phone.
- iPhone: the local AI engine (llama.cpp) now runs on the device, with images. iOS 16.4 or later.
- Android assistant: opens over any app and on the lock screen, can look at the screen. Launcher shortcuts, "Share" and text selection menus.
- Send photos and documents to PicoChat from other apps ("Share", "Open with"), on phones and computers. picochat:// links (new chat, dictation, web search, a question to check and send).
- Android: quick settings tiles and a home screen widget. iPhone: quick actions on the icon, Siri and the Shortcuts app.
- Computers: open with the session (out of sight), new chat and dictation in the menu near the clock and in the Dock, Ctrl+Alt+Space from any program on Windows.
- Location: every system now gives the real position of the device (Android, iPhone, Windows, macOS, Linux). Only when it cannot, the city of the internet connection is used, and the app says it is approximate.
- Optional access to contacts, messages, calendar and notifications (Android), position, downloads and answers that go on in the background, icon near the clock on computers.
- Backup and restore by category, import of a .gguf file from the device, vision projector download, paused downloads kept after a restart.
- Full Material 3 Expressive / Material You redesign: `MaterialExpressiveTheme` with expressive motion, wallpaper colours on Android 12+, MaterialKolor palettes elsewhere (7 colour styles), pure black option, 5 fonts (Google Sans Flex by default), navigation bar / rail / list + detail layout, Reply-style chat list.
- The whole look of LastStats: its themes, colour styles, fonts, shapes, text size, navigation bars, page transitions, press and morph effects, vibrations, battery saver, and every setting that goes with them.
- Vibrations say what happened, like LastStats: switched on, switched off, done, failed. The buttons of a dialog are joined in one group, and pages open more smoothly.
- Model store with LastStats' carousels: featured, trending, models that see pictures and models for coding. Downloads and waits show its wavy progress.
- The app opens on a new chat. The bar at the bottom has two more tabs, Home and Memory; on wide windows the chats are listed in a panel of their own, apart from the open chat.
- Back works the same everywhere: the button or gesture on Android, a swipe from the edge on iPhone, Escape, Alt+Left or the side button of the mouse on computers. It closes the page, then the open chat, then returns to the main page. A message not sent yet is kept when you leave its chat.
- Keyboard shortcuts on computers: Ctrl+N new chat, Ctrl+1 to 5 the tabs, Ctrl+M models, Ctrl+comma settings.
- PicoChat is now under the GNU GPL v3 (it was MIT), like LastStats.
- Stack: Kotlin 2.4.21, Compose Multiplatform 1.13.0, AGP 9.5.3.
- Material 3 Expressive look: Material You colours (Android 12+), rounder shapes, spring motion, morphing buttons, collapsing large titles, animated screen changes.
- First-run intro, memory (the AI remembers facts you share), settings in sub pages (appearance, language, chat, memory, Hugging Face, storage, privacy, about), rename chats, tokens per second, code copy button.
- Chat works end to end: local llama.cpp engine (Android, desktop), demo engine elsewhere, Hugging Face search and resumable downloads, conversations saved on disk, settings, 4 languages.
- First Kotlin Multiplatform version (Compose Multiplatform): project skeleton, CI and release workflows for Android, iOS, Windows, Linux and macOS.

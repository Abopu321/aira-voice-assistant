# Aira ✨ — Afran er nijer Siri-style voice assistant

"Hey Aira" bolo, phone kaj korbe. Bangla / Banglish / English command bujhe.

## Install
`Aira.apk` phone e download kore install koro. (Ager Voice Control er upor install korlei update hobe, nam hoye jabe Aira.)
"Unknown app" warning ashle Allow diye install koro (eta nijer banano app, Play Store er na).

## Prothombar setup (app er bhitorei button ache)
1. **Mic permission** dao
2. **Accessibility ON** koro — Settings > Accessibility > Installed apps > Voice Control.
   Eta chara Home/Back/scroll/screenshot/lock kaj korbe na.
3. **Floating mic button** ON koro — onno app use korar somoy o screen er upor
   choto mic button thakbe, tap korei command bola jabe. Drag kore sorano jay.
4. **Contacts permission** dao — WhatsApp message er jonno name diye number khujte lage.
5. **"Hey Aira" mode** ON koro — button na chepe shudhu bolo "Aira, YouTube kholo",
   ba shudhu "Hey Aira" bolle app khule command shunbe.
   Note: ei mode e mic loop e shunte thake, tai battery ektu beshi khabe
   ar internet lagbe. Lagle OFF kore rakha jay.

6. **Call + SMS permission** dao — direct call ar SMS pathanor jonno.
7. **AI Brain (optional)**: aistudio.google.com/apikey theke free Gemini API key
   niye app e paste kore Save koro. Tahole Aira na-bujha kothao bujhbe,
   proshner uttor o dibe. Key shudhu tomar phone ei thake.

8. **Conversation mode** ON koro — Aira reply dewar por nijei abar shunbe,
   kotha choltei thakbe. Thamate mic e tap koro, ba bolo "bye".
   Aira bolte thaka obosthay mic e tap korle majhkhane theme tomar kotha shunbe
   (interruption).
9. **Confirmation system** — call/SMS/WhatsApp/email/lock er age Aira jiggash
   korbe "Ha bolo?", ha bolle korbe, na bolle korbe na. Setup 8 theke OFF o kora jay.
10. **Memory** — "Mone rakho amar basha Dhaka" bolle Aira mone rekhe dibe,
    app bondho kore khulleo mone thakbe. "Ki ki mone ache" bolle list bolbe,
    "sob bhule jao" bolle muche dibe. AI Brain thakle memory diye uttor o dibe.
11. **Permission check** — Setup 10 ba bolo "permission check koro",
    konta ache konta nai bole dibe.

## Command list
- "YouTube kholo" / "WhatsApp kholo" — jekono installed app
- "WhatsApp e Rahim ke bolo ami ashtesi" — contact khuje chat khule
  Accessibility diye Send button auto chap diye message pathiye dibe.
  Ek name e ekadhik contact thakle puro name chaibe, vul manush ke pathabe na.
  Number diyeo hobe: "WhatsApp e 01712345678 ke bolo hello"
- "Torch on" / "Torch off"
- "Volume baraw" / "Volume komaw" / "Mute"
- "Brightness baraw" / "Brightness komaw" (prothombar permission chaibe)
- "Home jao" / "Back jao" / "Recent apps" / "Notification kholo"
- "Scroll down" / "Scroll up" / "Next page" / "Previous page" / "Tap"
- "Screenshot nao" / "Phone lock koro"
- "Camera kholo" / "WiFi" / "Bluetooth" / "Settings kholo"
- "Search koro brishti" — Google search
- "Niloy re call de" — contact "niloy92" / "niloy fnd" / "Niloy Bhai" jemon-i
  save thakuk, khuje nibe. Ekadhik Niloy thakle list diye jiggash korbe
  "konta?", tokhon bolo "1" ba "prothom ta" ba saved name ta.
- "Niloy ke SMS pathao ami ashtesi" — direct SMS (permission lagbe)
- "Niloy ke email pathao kalke meeting ache" — Gmail khule auto send
- "Likho hello bondhu" — jekhane cursor ache sekhane likhe dibe (keyboard access),
  "muche dao" bolle lekha muche dibe
- "Gan chalao" / "Porer gan" / "Gan bondho"
- "Sokal 7 tay alarm dao" / "5 minute timer dao"
- "Call koro 01712345678"
- "Koyta baje" / "Ajke ki bar"

App reply voice eo bolbe (Text-to-Speech).

## Note
- Voice recognition Google er service use kore, tai internet lagbe,
  ar phone e Google app thakte hobe.
- "Hey Aira" mode Google voice recognition loop e chole, tai majhe majhe
  shunte miss korte pare. Mic button / floating button sobsomoy backup ache.

## Source / rebuild
Java, kono library dependency nai. Android Studio te khulle Gradle diye build hobe,
ba `./build-apk.sh` chalale manual build hobe (toolchain/ folder lagbe).

## Screen AI (v3.7, Joyride mode — Pro lagbe na)
- "Screen dekhe YouTube khule lofi gan search koro" / "Screen dekhe bolo ki ache"
  bolle Aira screen er screenshot + element list tomar nijer free Gemini key
  diye AI ke pathiye step-by-step tap/swipe/type kore kaj ta kore (max 12 step).
- Settings > Screen AI theke on/off. Thamate Aira khule "thamo" bolo.
- Safety: password field ar banking/wallet app e nijei theme jay; taka
  pathano/delete type kaj e age jiggesh kore. Screenshot shudhu command
  dilei jay, tomar key diye.

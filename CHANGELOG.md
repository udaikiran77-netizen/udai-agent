# Phone Agent — Changelog

Har version mein kya badla, yahan milta hai. App ka update dialog yahi notes dikhata hai.

## v3.0.0

- UI fix: duplicate mic button hata diya — ab mic sirf ek hai (neela round button); ek tap se sunna shuru, dusre tap se band
- App language setting ab sach mein kaam karti hai: Settings mein English ya Hindi chuno — poora interface, awaaz aur agent ke jawab usi bhasha mein ho jayenge
- Realistic awaaz: app phone ki sabse achhi quality wali voice khud chunta hai; Settings mein apni pasand ki voice bhi chun sakte ho; lambe jawabon mein natural pauses
- Pause fix: bolte waqt beech mein rukne par voice input turant band nahi hota — ab ~3 second tak sunta hai
- Auto model pick: apni API key daalo, app key ke saare models check karke sabse tez best model khud chun lega aur test bhi karega — model chunne ki tension khatam
- Floating bar mein mic: doosri app chalate hue bhi bubble ke mic se bolkar command do
- Naya local command: "phone ki jaankari batao" — model, Android version, battery, storage, brightness, volume, Wi-Fi aur abhi khuli app, bina AI ke turant
- UI polish: saaf composer, behtar spacing aur labels

## v2.0.0

- Naya naam aur naya logo: Udai Agent ab Phone Agent hai, blue-violet icon ke saath
- FoneClaw-style naya UI: chat-first home, Thinking block aur har step ke tool cards
- Approval cards: bada kaam (comment post, message bhejna jaisa) karne se pehle app tumse Confirm/Cancel poochhega
- Number labels: "numbers dikhao" bolo — screen ke har button par number chip; "tap 5" bolkar dabao
- Screen-aware agent: Gemini ko sirf wahi actions milte hain jo screen par sach mein maujood hain
- Local commands bina AI/internet ke: back, home, recents, scroll, torch, volume, app kholo, label tap
- Workflow replay: successful multi-step kaam save karo, agli baar bina AI call ke dobara chalega
- Floating bubble panel: dusri app ke upar se status dekho aur approval do
- Update mein kya badla, ab download se PEHLE dikhega — What's new screen ke saath

## v1.3.0

- Multi-step agent engine: plan banakar step-by-step kaam
- YouTube par search karke pehle video par comment wala scripted flow
- Floating bubble, live log aur in-app browser

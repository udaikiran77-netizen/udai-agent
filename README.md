# Udai Agent

Udai ka personal AI agent app (Android). Voice ya text mein Hindi/English command do — agent kaam karke dega.

## Kya kar sakta hai (v1)
- Koi bhi installed app kholna ("YouTube kholo", "WhatsApp kholo")
- YouTube par search karke pehla video chalana (Accessibility permission ke saath)
- Google par search karna, website kholna
- Contact ko call lagana (dialer khulta hai, naam bolo)
- Alarm / timer set karna
- Torch on/off, volume up/down
- Time / date batana, jawab bolkar sunana (Hindi TTS)
- Free-form commands ke liye Gemini brain — Settings mein apna free Google AI Studio API key daalo

## Hamesha uplabdh
Foreground service ki persistent notification se agent hamesha ek tap door rehta hai.

## Build
GitHub Actions: push par `udai-agent.apk` artifact banta hai (debug key se signed, direct install ke liye).

# Phone Agent (formerly Udai Agent)

Udai ka personal AI agent app (Android). Voice ya text mein Hindi/English command do — agent kaam karke dega.

## v2.0.0 — Phone Agent
- **Naya naam + naya logo**: Udai Agent ab **Phone Agent** hai (package/signing wahi purana — update ki tarah install hoga, API key/settings safe rahenge).
- **FoneClaw-style UI**: chat-first home, structured agent replies — collapsible "Thinking", "Execution process" tool cards with status chips, Approval cards, pill composer with hold-to-talk, floating bubble jo panel mein khulta hai (approval wahin Confirm/Cancel), navigation drawer, grouped settings, sectioned model picker.
- **Approval policy (FoneClaw mechanic)**: har action ka risk level (auto / read / device-control / external-effect / destructive). Agent-initiated bade kaam se pehle approval card — chat mein bhi, bubble panel mein bhi. Mode Preferences se: Policy / Strict / Auto / Deny.
- **Screen action list (Voice Access mechanic)**: Gemini ko current screen ki typed action list milti hai — woh sirf wahi action chun sakta hai jo screen par sach mein hai; galat number validate hokar ruk jata hai.
- **Number labels (Voice Access signature)**: "numbers dikhao" — har tappable item par number chip; "5 dabao" — wahi item tap. Numbers screen ke printed numbers ko reserve karte hain aur screen na badle to stable rehte hain.
- **Deterministic local commands**: back/home/recents/notifications/quick-settings, scroll, "X dabao" (label tap), "likho X" (type), "tap 5" — bina LLM, turant.
- **Workflow replay (FoneClaw mechanic)**: successful multi-step kaam save karke agli baar bina AI ke replay — Workflows screen se chalao/delete karo.

## Build
GitHub Actions: push par `phone-agent.apk` artifact + GitHub Release (v1.3.0 ke in-app updater ke liye release mein `udai-agent.apk` naam ki copy bhi rehti hai). Launcher icons `icon-src/res-icons.b64` se CI mein install hote hain (binary files repo snapshot mein nahi ja sakte).

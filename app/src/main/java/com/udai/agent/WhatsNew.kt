package com.udai.agent

/**
 * Bundled changelog — update dialog aur Settings > What's new ke liye.
 * Pehla source hamesha GitHub release body hai (UpdateManager ReleaseInfo.notes);
 * jab woh khaali/mile na, tab ye bundled list fallback ka kaam karti hai.
 */
object WhatsNew {

    const val CURRENT_VERSION = "2.0.0"

    val currentBullets: List<String> = listOf(
        "Naya naam aur naya logo: Udai Agent ab Phone Agent hai, blue-violet icon ke saath",
        "FoneClaw-style naya UI: chat-first home, Thinking block aur har step ke tool cards",
        "Approval cards: bada kaam (comment post, message bhejna jaisa) karne se pehle app tumse Confirm/Cancel poochhega",
        "Number labels: \"numbers dikhao\" bolo — screen ke har button par number chip; \"tap 5\" bolkar dabao",
        "Screen-aware agent: Gemini ko sirf wahi actions milte hain jo screen par sach mein maujood hain",
        "Local commands bina AI/internet ke: back, home, recents, scroll, torch, volume, app kholo, label tap",
        "Workflow replay: successful multi-step kaam save karo, agli baar bina AI call ke dobara chalega",
        "Floating bubble panel: dusri app ke upar se status dekho aur approval do",
        "Update mein kya badla, ab download se PEHLE dikhega — yahi What's new screen"
    )

    /** Version history, naye se purana. */
    val history: List<Pair<String, List<String>>> = listOf(
        "2.0.0" to currentBullets,
        "1.3.0" to listOf(
            "Multi-step agent engine: plan banakar step-by-step kaam",
            "YouTube par search karke pehle video par comment wala scripted flow",
            "Floating bubble, live log aur in-app browser"
        )
    )

    /**
     * GitHub release body (markdown) ko saaf bullet lines mein badalta hai.
     * Headings, khaali lines, separators aur workflow ki placeholder line
     * ("Udai Agent v2.0.0" jaisi) hata kar sirf asli points rakhta hai.
     */
    fun bulletsFromNotes(notes: String): List<String> {
        if (notes.isBlank()) return emptyList()
        val placeholder = Regex("(?i)^(udai agent|phone agent)\\s+v?[0-9][0-9.]*$")
        val bareVersion = Regex("^v?[0-9]+\\.[0-9]+(\\.[0-9]+)?$")
        val out = ArrayList<String>()
        for (raw in notes.lines()) {
            var line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) continue
            if (line == "---" || line == "***" || line == "___") continue
            if (placeholder.matches(line) || bareVersion.matches(line)) continue
            line = line.removePrefix("- ").removePrefix("* ").removePrefix("• ")
            if (line.length > 2 && line[0].isDigit() && (line[1] == '.' || line[1] == ')')) {
                line = line.substring(2).trim()
            }
            line = line.replace("**", "").replace("`", "").trim()
            if (line.isNotEmpty()) out += line
            if (out.size >= 12) break
        }
        return out
    }

    /** Repo ke CHANGELOG.md se kisi version ka section nikaalta hai (## vX.Y.Z ... agla ## tak). */
    fun sectionFor(changelog: String, version: String): String {
        val lines = changelog.lines()
        val start = lines.indexOfFirst {
            it.startsWith("## ") && it.contains(version)
        }
        if (start < 0) return ""
        val sb = StringBuilder()
        for (i in start + 1 until lines.size) {
            if (lines[i].startsWith("## ")) break
            sb.appendLine(lines[i])
        }
        return sb.toString().trim()
    }
}

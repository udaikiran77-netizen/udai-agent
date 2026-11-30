package com.udai.agent

/**
 * Bundled changelog — update dialog aur Settings > What's new ke liye.
 * Pehla source hamesha GitHub release body hai (UpdateManager ReleaseInfo.notes);
 * jab woh khaali/mile na, tab ye bundled list fallback ka kaam karti hai.
 */
object WhatsNew {

    const val CURRENT_VERSION = "3.0.0"

    val currentBullets: List<String> = listOf(
        "UI fix: duplicate mic button hata diya — ab mic sirf ek hai (neela round button)",
        "App language setting ab sach mein kaam karti hai: English ya Hindi — poora interface, awaaz aur jawab badal jata hai",
        "Realistic awaaz: phone ki sabse achhi voice auto-pick; Settings mein voice chun bhi sakte ho",
        "Pause fix: bolte waqt rukne par mic turant band nahi hota — ~3 second tak sunta hai",
        "Auto model pick: key ke saare models check karke best model khud chunta hai aur test karta hai",
        "Floating bar mein mic button — doosri app chalate hue bhi bolkar command do",
        "Naya command: 'phone ki jaankari batao' — battery, storage, brightness, volume, Wi-Fi sab turant",
        "UI polish: saaf composer aur behtar labels"
    )

    /** Version history, naye se purana. */
    val history: List<Pair<String, List<String>>> = listOf(
        "3.0.0" to currentBullets,
        "2.0.0" to listOf(
            "Naya naam aur naya logo: Udai Agent ab Phone Agent hai, blue-violet icon ke saath",
            "FoneClaw-style naya UI: chat-first home, Thinking block aur har step ke tool cards",
            "Approval cards: bada kaam karne se pehle Confirm/Cancel",
            "Number labels aur screen-aware agent",
            "Workflow replay aur floating bubble panel"
        ),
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

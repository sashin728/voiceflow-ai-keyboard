package com.voiceflow.keyboard.ime

data class AutoCorrectionResult(
    val originalWord: String,
    val correctedWord: String,
    val trailingDelimiter: String
)

/**
 * Lightweight offline auto-correct and sentence auto-capitalization engine.
 * Active ONLY when the user toggles "Auto: ON".
 * Dictionary intentionally contains only unambiguous common English typos and contractions
 * so Hinglish/Marathi words are never accidentally mangled.
 */
object AutoCorrectEngine {

    /**
     * Returns true if the cursor is at the start of a new sentence (empty field, newline,
     * or immediately after sentence-ending punctuation `.`, `?`, `!` plus whitespace).
     */
    fun shouldAutoCapitalize(textBeforeCursor: CharSequence?): Boolean {
        if (textBeforeCursor.isNullOrEmpty()) return true
        val str = textBeforeCursor.toString()
        if (str.isBlank()) return true

        val lastChar = str.last()
        if (lastChar == '\n' || lastChar == '\r') return true

        // Walk back past spaces/tabs to inspect the preceding non-space character.
        var idx = str.length - 1
        while (idx >= 0 && (str[idx] == ' ' || str[idx] == '\t')) {
            idx--
        }
        if (idx < 0) return true
        // Require at least one space after sentence-ending punctuation so "a.b" doesn't capitalize "b".
        if (idx == str.length - 1) return false
        val prev = str[idx]
        return prev == '.' || prev == '?' || prev == '!'
    }

    /**
     * Checks the word immediately before the cursor when Space (or a delimiter) is pressed.
     * Returns an [AutoCorrectionResult] only if an exact unambiguous typo match is found.
     */
    fun findCorrection(
        textBeforeCursor: CharSequence?,
        trailingDelimiter: String = " "
    ): AutoCorrectionResult? {
        if (textBeforeCursor.isNullOrEmpty()) return null
        val str = textBeforeCursor.toString()

        // Extract trailing alphabetic/apostrophe token immediately preceding cursor.
        var start = str.length
        while (start > 0) {
            val ch = str[start - 1]
            if (ch.isLetter() || ch == '\'') {
                start--
            } else {
                break
            }
        }
        if (start == str.length) return null

        val original = str.substring(start)
        // Skip words attached to URLs, emails, or digits.
        if (start > 0 && (str[start - 1] == '@' || str[start - 1] == '/' || str[start - 1].isDigit())) {
            return null
        }

        val replacementLower = TYPO_DICTIONARY[original.lowercase()] ?: return null
        val cased = applyCasePattern(original, replacementLower)
        if (cased == original) return null

        return AutoCorrectionResult(
            originalWord = original,
            correctedWord = cased,
            trailingDelimiter = trailingDelimiter
        )
    }

    private fun applyCasePattern(original: String, replacement: String): String {
        return when {
            original.length > 1 && original.all { !it.isLetter() || it.isUpperCase() } ->
                replacement.uppercase()
            original.isNotEmpty() && original[0].isUpperCase() ->
                replacement.replaceFirstChar { it.uppercaseChar() }
            else -> replacement
        }
    }

    // Carefully curated unambiguous English typos & missing-apostrophe contractions.
    // Avoids valid English, Hinglish, or Marathi words (e.g., "main", "hum", "ill", "id", "to", "par").
    internal val TYPO_DICTIONARY: Map<String, String> = mapOf(
        "teh" to "the",
        "hte" to "the",
        "th" to "the",
        "adn" to "and",
        "nad" to "and",
        "taht" to "that",
        "thta" to "that",
        "wiht" to "with",
        "wtih" to "with",
        "wich" to "which",
        "whcih" to "which",
        "thier" to "their",
        "theri" to "their",
        "recieve" to "receive",
        "receieve" to "receive",
        "recieved" to "received",
        "beleive" to "believe",
        "belive" to "believe",
        "acheive" to "achieve",
        "freind" to "friend",
        "freinds" to "friends",
        "peopel" to "people",
        "poeple" to "people",
        "becuase" to "because",
        "beacuse" to "because",
        "becasue" to "because",
        "definately" to "definitely",
        "definatly" to "definitely",
        "definetly" to "definitely",
        "seperate" to "separate",
        "seperately" to "separately",
        "occured" to "occurred",
        "occurence" to "occurrence",
        "untill" to "until",
        "tommorow" to "tomorrow",
        "tomorow" to "tomorrow",
        "tomorrw" to "tomorrow",
        "mornign" to "morning",
        "mornig" to "morning",
        "evning" to "evening",
        "tonite" to "tonight",
        "yesteray" to "yesterday",
        "availble" to "available",
        "avaliable" to "available",
        "adress" to "address",
        "addres" to "address",
        "accomodate" to "accommodate",
        "calender" to "calendar",
        "buisness" to "business",
        "busines" to "business",
        "diffrent" to "different",
        "diferent" to "different",
        "goverment" to "government",
        "enviroment" to "environment",
        "expereince" to "experience",
        "experiance" to "experience",
        "excellant" to "excellent",
        "futher" to "further",
        "garuntee" to "guarantee",
        "guarentee" to "guarantee",
        "immediatly" to "immediately",
        "importnat" to "important",
        "improtant" to "important",
        "independant" to "independent",
        "knowlege" to "knowledge",
        "langauge" to "language",
        "languge" to "language",
        "libary" to "library",
        "maintainance" to "maintenance",
        "managment" to "management",
        "mesage" to "message",
        "messge" to "message",
        "meeing" to "meeting",
        "metting" to "meeting",
        "neccessary" to "necessary",
        "necesary" to "necessary",
        "notifiaction" to "notification",
        "oppertunity" to "opportunity",
        "oppurtunity" to "opportunity",
        "persnal" to "personal",
        "pleae" to "please",
        "pls" to "please",
        "plz" to "please",
        "possibel" to "possible",
        "prefered" to "preferred",
        "probaly" to "probably",
        "probabaly" to "probably",
        "proccess" to "process",
        "progess" to "progress",
        "promis" to "promise",
        "queston" to "question",
        "quetion" to "question",
        "quikly" to "quickly",
        "realy" to "really",
        "relly" to "really",
        "rember" to "remember",
        "rememeber" to "remember",
        "repsonse" to "response",
        "responce" to "response",
        "resturant" to "restaurant",
        "rythm" to "rhythm",
        "scedule" to "schedule",
        "shedule" to "schedule",
        "secnd" to "second",
        "sence" to "sense",
        "similiar" to "similar",
        "succesful" to "successful",
        "successfull" to "successful",
        "suprise" to "surprise",
        "thnaks" to "thanks",
        "thansk" to "thanks",
        "thanx" to "thanks",
        "todya" to "today",
        "togehter" to "together",
        "togather" to "together",
        "truely" to "truly",
        "unfortunatly" to "unfortunately",
        "usally" to "usually",
        "vidoe" to "video",
        "wating" to "waiting",
        "waht" to "what",
        "wether" to "whether",
        "wnat" to "want",
        "workign" to "working",
        "writting" to "writing",
        "yuo" to "you",
        "yuor" to "your",
        "yuore" to "you're",
        "dont" to "don't",
        "cant" to "can't",
        "didnt" to "didn't",
        "doesnt" to "doesn't",
        "isnt" to "isn't",
        "arent" to "aren't",
        "wasnt" to "wasn't",
        "werent" to "weren't",
        "wouldnt" to "wouldn't",
        "couldnt" to "couldn't",
        "shouldnt" to "shouldn't",
        "havent" to "haven't",
        "hasnt" to "hasn't",
        "hadnt" to "hadn't",
        "wont" to "won't",
        "ive" to "I've",
        "youre" to "you're",
        "theyre" to "they're",
        "thats" to "that's",
        "whats" to "what's",
        "heres" to "here's",
        "theres" to "there's"
    )
}

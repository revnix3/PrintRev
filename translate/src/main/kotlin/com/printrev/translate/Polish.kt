package com.printrev.translate

/** Finds program code and its comments, so listings in a lab report or a manual stay as they were typed. */
object Code {
    private val alone = Regex(
        "^(end(if|for|while|function)?|else|clc|clear( all| \\w+)?|close all|hold (on|off)|grid (on|off|minor)|figure|axis (equal|tight|off|on)|" +
            "break|continue|return|pass|try:?|catch|finally:?|do|begin|then|fi|done|esac|[{}()\\[\\];,]+)[;,]?$")
    private val opener = Regex(
        "^(for|while|if|elseif|elif|switch|case|function|def|class|import|from|public|private|protected|static|void|int|char|float|double|long|bool|" +
            "string|const|let|var|val|fun|return|print|echo|using|namespace|package|include|module|always|assign|SELECT|INSERT|UPDATE|CREATE|DELETE)\\b")
    private val symbols = Regex("[=;{}\\[\\]<>~&|\\\\@$]|\\w\\(|==|\\+\\+|->|::|\\./|\\.\\*")
    private val call = Regex("^[\\w.\\[\\], =~]*\\b[\\w.]+\\s*\\(.*\\)\\s*[;:{]?$")
    private val assign = Regex("^\\[?[A-Za-z_][\\w.]*(\\s*,\\s*\\w+)*\\]?(\\([^)]*\\)|\\[[^\\]]*\\])?\\s*(=|\\+=|-=|\\*=|:=|<-)\\s*\\S")
    private val word = Regex("\\p{L}{2,}")
    private val prompt = Regex("^(>>>?|\\$|C:\\\\)\\s*\\S")

    /** True for a line of a program or a command. [mono] is true when the file sets it in a typewriter font. */
    fun isCode(line: String, mono: Boolean = false): Boolean {
        val t = line.trim()
        if (t.isEmpty() || t.any { it.code in 0x600..0x6FF } && !t.contains(';')) return false
        if (alone.matches(t) || prompt.containsMatchIn(t) || t.startsWith("#include") || t.startsWith("</") || t.matches(Regex("^<\\w[^>]*>.*"))) return true
        val words = word.findAll(t).count()
        val marks = symbols.findAll(t).count()
        if (t.endsWith(";") || t.endsWith("{") || t.endsWith("}")) return words <= 6 || marks >= 2
        if (call.matches(t) && !t.contains(". ") && (words <= 4 || marks >= 2) && t.substringBefore('(').trim().let { !it.contains(' ') || it.contains('=') }) return true
        if (assign.containsMatchIn(t) && (words <= 5 || marks >= 3)) return true
        if (opener.containsMatchIn(t) && marks >= 1 && words <= 8 && !t.endsWith(".")) return true
        // In a typewriter font anything short or full of signs is code; whole sentences are not.
        return mono && (words <= 4 || marks >= 2)
    }

    /** Where the words of a comment start in a line of code ("x = 2; % the gain" gives 9), or -1. */
    fun commentAt(line: String): Int {
        val lead = line.length - line.trimStart().length
        val m = Regex("(%+|//+|/\\*+|#+(?!include|define|if|endif)|--)\\s*(?=\\p{L})").findAll(line).firstOrNull { m ->
            val before = line.substring(0, m.range.first)
            val first = m.range.first == lead
            // Not inside quotes (printf("%d")), and not a web address or a percentage.
            before.count { it == '"' } % 2 == 0 && before.count { it == '\'' } % 2 == 0 && !before.endsWith(":") &&
                (first && !m.value.startsWith("--") || before.trimEnd().lastOrNull()?.let { it in ";{})" } == true)
        } ?: return -1
        val body = line.substring(m.range.last + 1)
        return if (word.containsMatchIn(body) && !isCode(body)) m.range.last + 1 else -1
    }
}

/**
 * What goes to the model and what comes back. Formulas, addresses, file names and command names travel as
 * numbered marks such as {1}, so the model cannot change them; afterwards they are put back in place.
 */
object Masks {
    private val commands = "stem|plot|subplot|linspace|xlabel|ylabel|zeros|ones|conv|fft|ifft|fftshift|freqz|filter|ezplot|fplot|surf|mesh|printf|scanf|fprintf|disp|cout|cin|println|sudo|grep"
    private val spans = listOf(
        "https?://\\S*[\\w/]", "www\\.\\S*[\\w/]", "[\\w.+-]+@[\\w-]+\\.[\\w.]*\\w",
        "\\b[\\w-]+\\.(?:pdf|docx?|xlsx?|pptx?|txt|csv|png|jpe?g|m|py|c|cpp|h|java|kt|js|html|zip|exe)\\b",
        // y[n] = u[n + 3] − u[n − 3]: a name with an index or an argument, and the sums and equations around it.
        "(?:[\\p{L}]\\w{0,2}\\s*[=≈≤≥<>]\\s*)?[-−+]?\\p{L}\\w{0,2}[\\[(][^\\])\\p{IsArabic}]{1,16}[\\])](?:\\s*[-−+*/=≈≤≥<>×·]\\s*(?:\\d[\\d.]*|\\p{L}\\w{0,2}(?:[\\[(][^\\])]{1,16}[\\])])?)(?![\\p{L}]))*",
        // V = 12.5, n = −10:10, x + 1 = 3
        "\\b\\p{L}\\w{0,2}\\s*(?:[-−+*/×·^]\\s*\\w{1,3}\\s*)*[=≈≤≥<>]\\s*[-−+]?[\\w.]{1,8}(?:\\s*[-−+*/:×·^]\\s*[-−+]?\\w[\\w.]{0,6}(?!\\p{L}))*",
        "\\b\\w+\\(\\)", "\\b[a-z]+_[a-z_\\d]+\\b", "\\b[a-z]+[A-Z]\\w+\\b",
        "\\b(?:$commands)\\b(?=\\s+(?:function|command|statement)s?\\b)", "(?<=\\b(?:with|using|call|the command|the function) )(?:$commands)\\b(?!\\s+(?:of|signal|bank|design))",
    ).joinToString("|") { "(?:$it)" }.toRegex()

    class Masked(val text: String, val parts: List<String>)

    fun hide(s: String): Masked {
        val parts = ArrayList<String>()
        val text = spans.replace(s) { m ->
            val v = m.value.trimEnd()
            parts += v
            "{" + parts.size + "}" + m.value.substring(v.length)
        }
        return Masked(text, parts)
    }

    /** Null when the model lost or doubled a mark: the caller then translates the plain sentence instead. */
    fun show(out: String, m: Masked): String? {
        var s = out
        for ((i, p) in m.parts.withIndex()) {
            val mark = Regex("\\{\\s*${i + 1}\\s*\\}")
            if (mark.findAll(s).count() != 1) return null
            s = mark.replace(s) { "\u2066" + p + "\u2069" }   // kept left to right inside an Arabic line
        }
        return s
    }
}

/** Fixes the terms and the spacing of an Arabic translation. */
object ArabicPolish {
    /** Titles that stand alone in reports and books; the usual Arabic heading is better than a guess. */
    private val titles = mapOf(
        "objective" to "الهدف", "objectives" to "الأهداف", "aim" to "الهدف", "aims" to "الأهداف", "introduction" to "المقدمة", "theory" to "الجزء النظري",
        "background" to "الخلفية النظرية", "theoretical background" to "الخلفية النظرية", "procedure" to "خطوات العمل", "procedures" to "خطوات العمل",
        "equipment" to "الأجهزة المستخدمة", "apparatus" to "الأجهزة المستخدمة", "materials" to "المواد", "materials and methods" to "المواد وطرائق العمل",
        "methodology" to "منهجية العمل", "method" to "الطريقة", "methods" to "الطرائق", "results" to "النتائج", "discussion" to "المناقشة",
        "results and discussion" to "النتائج والمناقشة", "discussion and results" to "المناقشة والنتائج", "conclusion" to "الاستنتاج", "conclusions" to "الاستنتاجات",
        "abstract" to "الخلاصة", "summary" to "الملخص", "references" to "المراجع", "bibliography" to "المراجع", "appendix" to "الملحق", "contents" to "المحتويات",
        "table of contents" to "جدول المحتويات", "acknowledgements" to "شكر وتقدير", "acknowledgments" to "شكر وتقدير", "code" to "البرنامج", "matlab code" to "برنامج MATLAB",
        "output" to "المخرجات", "example" to "مثال", "examples" to "أمثلة", "exercise" to "تمرين", "exercises" to "تمارين", "homework" to "الواجب", "solution" to "الحل",
        "question" to "سؤال", "questions" to "أسئلة", "answer" to "الجواب", "answers" to "الأجوبة", "note" to "ملاحظة", "notes" to "ملاحظات", "definition" to "تعريف",
        "step" to "الخطوة", "action" to "الإجراء", "steps" to "الخطوات", "name" to "الاسم", "date" to "التاريخ", "course" to "المادة", "supervisor" to "المشرف",
        "stage" to "المرحلة", "group" to "المجموعة", "submitted by" to "إعداد", "prepared by" to "إعداد", "submitted to" to "مقدم إلى", "supervised by" to "بإشراف",
        "result" to "النتيجة", "input" to "المدخلات", "unit step" to "خطوة الوحدة", "unit impulse" to "نبضة الوحدة", "unit step signal" to "إشارة خطوة الوحدة",
        "unit impulse signal" to "إشارة نبضة الوحدة", "unit step function" to "دالة خطوة الوحدة", "unit impulse function" to "دالة نبضة الوحدة", "time" to "الزمن", "amplitude" to "السعة",
        "frequency" to "التردد", "page" to "الصفحة", "total" to "المجموع", "price" to "السعر", "quantity" to "الكمية", "no." to "ت", "title" to "العنوان", "author" to "المؤلف",
        "university" to "الجامعة", "college" to "الكلية", "department" to "القسم", "student name" to "اسم الطالب", "first stage" to "المرحلة الأولى", "second stage" to "المرحلة الثانية",
        "third stage" to "المرحلة الثالثة", "fourth stage" to "المرحلة الرابعة", "overview" to "نظرة عامة", "features" to "الميزات", "requirements" to "المتطلبات", "installation" to "التثبيت",
        "chapter" to "الفصل", "section" to "القسم", "figure" to "الشكل", "table" to "الجدول", "description" to "الوصف", "value" to "القيمة", "values" to "القيم",
        "lab report" to "تقرير المختبر", "laboratory report" to "تقرير المختبر", "warning" to "تحذير", "caution" to "تنبيه", "important" to "مهم",
    )

    private class Rule(src: String, bad: String, val good: String) {
        val source = Regex(src, RegexOption.IGNORE_CASE); val wrong = Regex(bad)
    }

    // Each rule only runs when its English term is in the sentence. Order matters: later rules see earlier results.
    private val rules = listOf(
        Rule("\\b(step|impulse|transfer|exponential|sine|sinc|ramp|delta|density|window|loss|cost|matlab|python|mathematical|periodic|linear|continuous|\\{\\d+\\}|signum|gaussian|probability)\\b[^.]{0,30}\\bfunctions?\\b|\\bfunctions?\\b[^.]{0,30}\\b(matlab|python|library|returns?|arguments?|variables?)\\b", "وظيفة", "دالة"),
        Rule("\\b(step|impulse|transfer|exponential|sine|ramp|density|matlab|python|mathematical|periodic|linear|basic)\\b[^.]{0,30}\\bfunctions\\b", "وظائف", "دوال"),
        Rule("\\bunit step\\b", "وحدة الخطوة", "خطوة الوحدة"),
        Rule("\\bunit steps?\\b", "خطوة وحدة", "خطوة الوحدة"),
        Rule("\\bunit impulse\\b", "(وحدة (الدفع|الدافع|الاندفاع|النبضة|النبض)|نبض الوحدة|نبضات الوحدة|دافع الوحدة|اندفاع الوحدة|دفعة الوحدة)", "نبضة الوحدة"),
        Rule("\\bimpulse response\\b", "استجابة (الاندفاع|الدفع|الدافع|النبض|الدفعة|النبضات)|الاستجابة (الاندفاعية|الدافعة|النبضية)", "استجابة النبضة"),
        Rule("\\bimpulse signals?\\b|\\bstep and impulse\\b", "(إشارات )?(الاندفاع|الدافع|الدفع)( الإشارات)?(?!\\p{L})", "إشارات النبضة"),
        Rule("\\bimpulses?\\b", "الاندفاع(?!\\p{L})", "النبضة"),
        Rule("\\baliasing\\b", "(الاسم المستعار|الأسماء المستعارة|التعرية|التعرج|الاستعارة|التسمية المستعارة)", "تداخل الطيف (aliasing)"),
        Rule("\\bconvolution\\b", "الالتواء", "الالتفاف"), Rule("\\bconvolution\\b", "(?<!\\p{L})التواء", "التفاف"),
        Rule("\\bfiltering\\b", "(التصفية|الفرز)(?!\\p{L})", "الترشيح"),
        Rule("\\bdiscrete[- ](time|signals?|sequences?|systems?|values?)|\\bdiscrete signals?\\b", "منفصل", "متقطع"),
        Rule("\\bdiscrete[- ]time\\b", "الوقت المتقطع", "الزمن المتقطع"), Rule("\\bdiscrete[- ]time\\b", "وقت متقطع", "زمن متقطع"),
        Rule("\\bcontinuous[- ]time\\b", "الوقت المستمر", "الزمن المستمر"),
        Rule("\\bsignals?\\b", "(?<!\\p{L})(ال)?(علامات|لافتات)(?!\\p{L})", "$1إشارات"),
        Rule("\\bcomposite signal\\b", "(?<!\\p{L})إشارة (ال)?مركب(ة)?(?!\\p{L})", "الإشارة المركبة"),
        Rule("\\btime[- ]shift(ing|s)?\\b", "(الوقت التحول|تحول الوقت|تحويل الوقت|التحول في الوقت|تغيير الوقت|تغيير التوقيت|التحول الزمني|تحول زمني|تحويل زمني) (من|في|لل?|ل) ?", "الإزاحة الزمنية ل"),
        Rule("\\btime[- ]shift(ing|s)?\\b", "(الوقت التحول|تحول الوقت|تحويل الوقت|تغيير الوقت|تغيير التوقيت|التحول الزمني)", "الإزاحة الزمنية"),
        Rule("\\bshifted\\b", "(محوّلة|محولة|منقولة|منتقلة|تحولت)( منها)?(?!\\p{L})", "مزاحة$2"),
        Rule("\\bshifted\\b", "(النسخ|نسخ) (المحوّلة|المحولة|المنقولة|المنتقلة)", "النسخ المزاحة"),
        Rule("\\bplot(s|ted|ting)?\\b", "(?<!\\p{L})([وبلف]?)(ال)?(تخطيط|مؤامرة)(?!\\p{L})", "$1$2رسم"),
        Rule("\\bplots?\\b", "(?<!\\p{L})(ال)?مؤامرات(?!\\p{L})", "$1رسوم"), Rule("\\bplots?\\b", "قطعة (ال)?أرض|قطعة الأرض|المؤامرات", "الرسم"),
        Rule("\\btime window\\b", "نافذة الوقت|الإطار الزمني", "النافذة الزمنية"),
        Rule("\\b(low|high|band)[- ]pass filter", "مرشح (تمرير|مرور)", "مرشح إمرار"),
        Rule("\\b(finite element|deflection|bending|loads?|loading|shear)\\b", "الحزمة(?!\\p{L})", "العتبة"),
        Rule("\\bduty cycle\\b", "دورة (الواجب|العمل)", "دورة التشغيل (duty cycle)"),
        Rule("\\bnoise\\b", "الضجيج", "الضوضاء"),
        Rule("\\bbandwidth\\b", "عرض النطاق الترددي", "عرض النطاق"),
        Rule("\\bgain\\b[^.]{0,40}\\b(amplifier|filter|signal|loop|controller|antenna)\\b|\\b(amplifier|filter|loop|controller|antenna)\\b[^.]{0,40}\\bgain\\b", "(?<!\\p{L})(ال)?مكسب(?!\\p{L})", "$1كسب"),
        Rule("\\bdriver\\b[^.]{0,40}\\b(printer|install|device|software|usb)\\b|\\b(printer|device|usb)\\b[^.]{0,20}\\bdrivers?\\b", "(?<!\\p{L})(ال)?سائق(?!\\p{L})", "$1تعريف"),
        Rule("\\bout of paper\\b", "الطابعة (من الورق|خارج الورق|نفدت من الورق|خارجة عن الورق)", "نفد الورق من الطابعة"),
        Rule("\\bpaper jam\\b", "(مربى|ازدحام) (ال)?ورق", "انحشار الورق"),
        Rule("\\btoner\\b", "(?<!\\p{L})(ال)?تونر(?!\\p{L})", "$1حبر"),
        Rule("\\b(threads?|threading)\\b[^.]{0,40}\\b(cpu|process|program|software|java|python)\\b", "(?<!\\p{L})(ال)?خيوط(?!\\p{L})", "$1مسارات"),
    )

    /** The fixed Arabic title for a heading such as "Results and Discussion:", or null. */
    fun title(source: String): String? {
        val t = source.trim()
        val end = if (t.endsWith(":")) ":" else ""
        return titles[t.trimEnd(':', '.', ' ').lowercase()]?.plus(end)
    }

    fun fix(source: String, out: String): String {
        var s = out
        for (r in rules) if (r.source.containsMatchIn(source)) s = r.wrong.replace(s, r.good)
        return tidy(s)
    }

    /** Arabic spacing: no space before a comma, "و" joined to its word, one kind of comma and question mark. */
    fun tidy(text: String): String {
        var s = text.replace(Regex("\\s+([،؛؟:.!,])(?=\\s|$)"), "$1")
        s = s.replace(Regex("(?<=[\\p{IsArabic}\\u2069])\\s*,(?=\\s)"), "،").replace(Regex("(?<=\\p{IsArabic})\\?"), "؟").replace(Regex("(?<=\\p{IsArabic});(?=\\s)"), "؛")
        s = s.replace(Regex("(?<=^|\\s)و\\s+(?=[\\p{IsArabic}\\u2066])"), "و")
        // The models stutter on very short texts: "نتيجة نتيجة".
        s = s.replace(Regex("(?<!\\p{L})(\\p{IsArabic}{3,})( \\1)+(?!\\p{L})"), "$1")
        return s.replace(Regex(" {2,}"), " ").trim()
    }
}

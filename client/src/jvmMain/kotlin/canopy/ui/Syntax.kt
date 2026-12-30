// Syntax.kt —— 文档与代码的语法着色：零依赖词法器 + 文件格式分派（渲染在 CodeBlock.kt / Markdown.kt）。
//
// 【为什么自己写】客户端只渲染引擎披露的文档与 AI 回答，不带编辑器；要的只是「按语言把词分角色」——
// 关键字 / 类型 / 函数 / 字符串 / 数值 / 键名 / 标签 / 属性 / 注释 / 增删行，够读就行，不求编译器级精确。
// 不引第三方高亮库（多一份依赖和语言资源包，离线打包也要跟着走）：输入是给人读的文档片段，量级几百行，
// 查表 + 线性扫一遍足够。
//
// 【契约】tokens 逐字还原原文（**无损**）：任何语言的任何输入——没闭合的字符串、注释、半截围栏、空串、
// CRLF——都必须扫到结尾、不丢不重不乱序。渲染出来少一个字符等于谎报文件内容，判据在 SyntaxTest。
// 认不出的语言返回整段 Plain，不猜。

package canopy.ui

/** 词法角色：渲染侧只认角色（RichInks.code 换成墨色），不认具体语言。 */
enum class CodeInk {
    /** 普通正文。 */
    Plain,
    /** 括号、运算符、标点。 */
    Punctuation,
    /** 注释。 */
    Comment,
    /** 关键字。 */
    Keyword,
    /** 类型名、TOML 的表头、INI 的节名。 */
    Type,
    /** 函数、shell 的外部命令。 */
    Function,
    /** 字符串、YAML 块标量内容。 */
    String,
    /** 数值、布尔、null、日期。 */
    Literal,
    /** 数据格式的键名、shell 变量。 */
    Key,
    /** 标记语言的标签名、XML 声明、diff 的块头、YAML 块标量指示符。 */
    Tag,
    /** 标记语言的属性名、注解、shell 选项、YAML 的锚点与标签。 */
    Attribute,
    /** diff 新增行。 */
    Added,
    /** diff 删除行。 */
    Removed,
}

class CodeToken(val text: String, val ink: CodeInk) {
    override fun toString(): String = "$ink($text)"
}

/** 支持着色的语言；[PLAIN] 不着色（认不出的围栏 / 扩展名都落到它）。 */
enum class CodeLanguage(val label: String) {
    PLAIN("TEXT"),
    JSON("JSON"),
    YAML("YAML"),
    TOML("TOML"),
    INI("INI"),
    SHELL("SHELL"),
    DOCKERFILE("DOCKERFILE"),
    PYTHON("PYTHON"),
    KOTLIN("KOTLIN"),
    JAVA("JAVA"),
    C("C"),
    CPP("C++"),
    CSHARP("C#"),
    GO("GO"),
    RUST("RUST"),
    SWIFT("SWIFT"),
    JS("JS"),
    TS("TS"),
    CANGJIE("CANGJIE"),
    DART("DART"),
    SCALA("SCALA"),
    RUBY("RUBY"),
    PHP("PHP"),
    LUA("LUA"),
    MARKUP("HTML/XML"),
    CSS("CSS"),
    SQL("SQL"),
    DIFF("DIFF"),
    MAKE("MAKE"),
}

// ── 类 C 语言的词表（空白分隔；字面量单列，落到 Literal 墨）──

private fun words(s: String): Set<String> = s.trim().split(Regex("\\s+")).toHashSet()

private val LIT_JVM = words("true false null")
private val KW_KOTLIN = words(
    "as break by catch class const constructor crossinline do else enum external finally for fun get if import in infix init " +
        "inline interface internal is lateinit object open operator out override package private protected public return sealed set " +
        "super suspend this throw try typealias typeof val var vararg when where while",
)
private val KW_JAVA = words(
    "abstract assert boolean break byte case catch char class const continue default do double else enum extends final finally " +
        "float for goto if implements import instanceof int interface long native new package private protected public return short " +
        "static strictfp super switch synchronized this throw throws transient try void volatile while var record sealed permits yield",
)
private val TYPES_JAVA = words(
    "int long short byte char boolean float double void String Object Integer Long Double Float Boolean Character List Map Set " +
        "ArrayList HashMap HashSet Optional Stream Pair",
)
private val KW_C = words(
    "auto break case const continue default do else enum extern for goto if inline register restrict return sizeof static struct " +
        "switch typedef union volatile while",
)
private val KW_CPP = KW_C + words(
    "alignas alignof and class constexpr delete explicit export friend mutable namespace new noexcept nullptr operator private " +
        "protected public template this throw try typeid typename using virtual xor override final co_await co_return co_yield concept requires",
)
private val TYPES_C = words(
    "size_t ssize_t int8_t int16_t int32_t int64_t uint8_t uint16_t uint32_t uint64_t FILE bool char double float int long short " +
        "signed unsigned void time_t pid_t",
)
private val KW_CSHARP = words(
    "abstract as base bool break byte case catch char checked class const continue decimal default delegate do double else enum event " +
        "explicit extern finally fixed float for foreach goto if implicit in int interface internal is lock long namespace new object " +
        "operator out override params private protected public readonly ref return sbyte sealed short sizeof stackalloc static string " +
        "struct switch this throw try typeof uint ulong unchecked unsafe ushort using virtual void while var async await yield record init get set",
)
private val KW_GO = words(
    "break case chan const continue default defer else fallthrough for func go goto if import interface map package range return " +
        "select struct switch type var",
)
private val TYPES_GO = words("bool byte complex64 complex128 error float32 float64 int int8 int16 int32 int64 rune string uint uint8 uint16 uint32 uint64 uintptr")
private val BUILTINS_GO = words("append cap close copy delete imag len make new panic print println real recover")
private val LIT_GO = words("true false nil iota")
private val KW_RUST = words(
    "as async await break const continue crate dyn else enum extern fn for if impl in let loop match mod move mut pub ref return " +
        "self Self static struct super trait type union unsafe use where while",
)
private val TYPES_RUST = words(
    "bool char str usize u8 u16 u32 u64 u128 isize i8 i16 i32 i64 i128 f32 f64 String Vec Option Result Box Rc Arc HashMap HashSet",
)
private val KW_SWIFT = words(
    "associatedtype break case catch class continue default defer do else enum extension fallthrough fileprivate func guard if in init " +
        "inout internal is let open operator private protocol public repeat rethrows return self Self static struct subscript super " +
        "switch throw throws try typealias var where while any some",
)
private val KW_JS = words(
    "async await break case catch class const continue debugger default delete do else export extends finally for from function get if " +
        "implements import in instanceof interface let new of return set static super switch this throw try typeof undefined var void while with yield",
)
private val TYPES_JS = words("Array Boolean Date Error Function Math Number Object Promise RegExp String Symbol JSON")
private val KW_TS = KW_JS + words("type enum namespace declare abstract readonly keyof infer satisfies asserts")
private val TYPES_TS = words("string number boolean object symbol any unknown never void bigint")
private val KW_CANGJIE = words(
    "abstract as break case catch class const continue do else enum extend for func if import in init interface is let macro match mut " +
        "open final override package private protected public redef return sealed static super this throw trait try typealias unsafe var " +
        "where while async await spawn move synchronized locked shared mutated borrowed operator",
)
private val TYPES_CANGJIE = words(
    "Int8 Int16 Int32 Int64 UInt8 UInt16 UInt32 UInt64 Int UInt Float16 Float32 Float64 Float Bool Char Rune String Array ArrayList " +
        "HashMap HashSet Option Result Unit Void Byte Range",
)
private val KW_PYTHON = words(
    "and as assert async await break class continue def del elif else except finally for from global if import in is lambda nonlocal " +
        "not or pass raise return try while with yield match case self",
)
private val LIT_PYTHON = words("True False None")
private val KW_DART = words(
    "abstract as assert async await break case catch class const continue covariant default deferred do dynamic else enum export extends " +
        "extension external factory final finally for get hide if implements import in interface is late library mixin new on operator " +
        "part required rethrow return set show static super switch sync this throw try typedef var while with yield",
)
private val KW_SCALA = words(
    "abstract case catch class def do else extends final finally for if import lazy match new object override package private protected " +
        "return sealed super this throw trait try type val var while with yield",
)
private val KW_RUBY = words(
    "BEGIN END alias and begin break case class def defined? do else elsif end ensure for if in module next not or redo rescue retry " +
        "return self super then undef unless until when while yield",
)
private val LIT_RUBY = words("true false nil")
private val KW_PHP = words(
    "abstract and array as break callable case catch class clone const continue declare default do echo else elseif empty enddeclare " +
        "endfor endforeach endif endswitch endwhile enum extends final finally fn for foreach from global goto if implements include " +
        "include_once instanceof insteadof interface isset list match namespace new or print private protected public readonly require " +
        "require_once return static switch throw trait try unset use var while xor yield",
)
private val TYPES_PHP = words("int float bool string array mixed void object callable iterable")
private val KW_LUA = words("and break do else elseif end for goto if in local not or repeat return then until while")
private val TYPES_LUA = words("string table math io os coroutine")
private val BUILTINS_LUA = words("pairs ipairs print type tostring tonumber require select next rawget rawset setmetatable pcall error assert")
private val KW_SQL = words(
    "select from where insert into values update set delete create table view index drop alter add join left right inner outer full cross on " +
        "as group by order having limit offset union all distinct and or not primary foreign references default unique check constraint " +
        "between like is case when then end exists asc desc with recursive returning trigger returns language begin declare procedure call if " +
        "while loop cascade transaction commit rollback start grant revoke over partition auto_increment engine charset collate comment key " +
        "column after before rename modify convert using temporary ignore replace duplicate conflict do nothing intersect except window",
)
private val TYPES_SQL = words(
    "int integer bigint smallint tinyint mediumint serial text varchar char boolean bool date timestamp time numeric decimal real double " +
        "precision float json jsonb uuid bytea blob enum array xml money inet cidr",
)
private val BUILTINS_SQL = words(
    "count sum avg min max coalesce now current_timestamp current_date cast round length lower upper substring trim concat array_agg " +
        "ifnull nullif abs ceil floor extract date_trunc to_char to_date split_part string_agg version",
)
private val LIT_SQL = words("null true false")

/**
 * 类 C 语言的共性文法：注释、字符串、数字、标识符的切分规则一致，只换词表与几个开关。
 * 特殊格式（JSON / YAML / TOML / INI / shell / 标记 / CSS / diff / Make）各写各的扫描器。
 */
private class Grammar(
    val lineComment: String? = "//",
    val blockComment: Pair<String, String>? = "/*" to "*/",
    val quotes: String = "\"'",
    val rawString: String? = null,
    val hashComment: Boolean = false,
    val keywords: Set<String>,
    val types: Set<String> = emptySet(),
    val builtins: Set<String> = emptySet(),
    val literals: Set<String>,
    val caseInsensitive: Boolean = false,
    val pascalTypes: Boolean = true,
    val callIsFunction: Boolean = true,
    val declaresType: Set<String> = setOf("class", "struct", "enum", "interface", "protocol", "typealias", "type", "extends", "implements", "new", "trait", "record"),
    val declaresFunction: Set<String> = setOf("fun", "func", "fn", "def"),
    val annotation: Boolean = true,
    val lifetime: Boolean = false,
    val dollar: Boolean = false,
    val dollarVariables: Boolean = false,
) {
    fun key(w: String): String = if (caseInsensitive) w.lowercase() else w
}

private fun grammarOf(language: CodeLanguage): Grammar = when (language) {
    CodeLanguage.KOTLIN -> Grammar(rawString = "\"\"\"", keywords = KW_KOTLIN, literals = LIT_JVM, dollar = true)
    CodeLanguage.JAVA -> Grammar(keywords = KW_JAVA, types = TYPES_JAVA, literals = LIT_JVM)
    CodeLanguage.C -> Grammar(keywords = KW_C, types = TYPES_C, literals = words("NULL true false"), pascalTypes = false, annotation = false)
    CodeLanguage.CPP -> Grammar(keywords = KW_CPP, types = TYPES_C, literals = words("nullptr NULL true false"), pascalTypes = false, annotation = false)
    CodeLanguage.CSHARP -> Grammar(keywords = KW_CSHARP, types = words("string int var object"), literals = words("true false null"))
    CodeLanguage.GO -> Grammar(
        keywords = KW_GO, types = TYPES_GO, builtins = BUILTINS_GO, literals = LIT_GO, rawString = "`", quotes = "\"",
        annotation = false, declaresType = setOf("type", "struct"),
    )
    CodeLanguage.RUST -> Grammar(keywords = KW_RUST, types = TYPES_RUST, literals = words("true false"), quotes = "\"", annotation = false, lifetime = true)
    CodeLanguage.SWIFT -> Grammar(keywords = KW_SWIFT, literals = words("true false nil"), rawString = "\"\"\"", declaresFunction = setOf("func"))
    CodeLanguage.JS -> Grammar(keywords = KW_JS, types = TYPES_JS, literals = words("true false null undefined NaN Infinity"), dollar = true, declaresType = setOf("class", "extends", "enum"))
    CodeLanguage.TS -> Grammar(
        keywords = KW_TS, types = TYPES_TS, literals = words("true false null undefined NaN Infinity"), dollar = true,
        declaresType = setOf("class", "extends", "enum", "type", "interface"),
    )
    CodeLanguage.CANGJIE -> Grammar(keywords = KW_CANGJIE, types = TYPES_CANGJIE, literals = words("true false None"), rawString = "\"\"\"", declaresType = setOf("class", "struct", "enum", "interface", "typealias"))
    CodeLanguage.PYTHON -> Grammar(
        lineComment = null, blockComment = null, quotes = "\"'", rawString = "\"\"\"", hashComment = true, keywords = KW_PYTHON,
        literals = LIT_PYTHON, declaresType = setOf("class"), declaresFunction = setOf("def"),
    )
    CodeLanguage.DART -> Grammar(keywords = KW_DART, literals = words("true false null"), declaresType = setOf("class", "enum", "extends", "mixin", "extension", "typedef"))
    CodeLanguage.SCALA -> Grammar(keywords = KW_SCALA, literals = words("true false null"), declaresType = setOf("class", "object", "trait", "type", "extends"), declaresFunction = setOf("def"))
    CodeLanguage.RUBY -> Grammar(
        lineComment = null, blockComment = null, quotes = "\"'`", hashComment = true, keywords = KW_RUBY, literals = LIT_RUBY,
        callIsFunction = false, annotation = false, declaresType = setOf("class", "module"), declaresFunction = setOf("def"),
    )
    CodeLanguage.PHP -> Grammar(
        keywords = KW_PHP, types = TYPES_PHP, literals = words("true false null"), caseInsensitive = true, pascalTypes = false,
        annotation = false, hashComment = true, dollarVariables = true, declaresFunction = setOf("function", "fn"),
    )
    CodeLanguage.LUA -> Grammar(
        lineComment = "--", blockComment = "--[[" to "]]", keywords = KW_LUA, types = TYPES_LUA, builtins = BUILTINS_LUA,
        literals = words("nil"), pascalTypes = false, annotation = false, declaresFunction = setOf("function"),
    )
    CodeLanguage.SQL -> Grammar(
        keywords = KW_SQL, types = TYPES_SQL, builtins = BUILTINS_SQL, literals = LIT_SQL, caseInsensitive = true,
        pascalTypes = false, annotation = false, declaresType = emptySet(), declaresFunction = emptySet(), lineComment = "--",
    )
    else -> throw IllegalArgumentException("没有类 C 文法的语言：$language")
}

private val SHELL_KEYWORDS = words(
    "if then elif else fi for while until do done case esac in select time function return exit local export readonly declare " +
        "typeset unset set source alias eval exec cd pwd echo printf read test shift trap wait getopts pushd popd dirs let builtin " +
        "command hash type umask ulimit fc",
)
/** 这些关键字后面回到「命令位」：then npm test / if [ -f x ] / while read line。 */
private val SHELL_REPOSITION = words("if elif while until then do else time exec command builtin sudo env nohup xargs watch")
/** `[` `[[` 是 test 的别名：当关键字，不当外部命令。 */
private val SHELL_BRACKETS = setOf("[", "[[", "]", "]]")
private val DOCKER_DIRECTIVES = words("from run cmd label maintainer expose env add copy entrypoint volume user workdir arg onbuild stopsignal shell healthcheck")
/** 这些 Dockerfile 指令后面跟的是命令（RUN npm ci → npm 算命令）。 */
private val DOCKER_RUNS = words("run cmd entrypoint shell healthcheck")
private const val SHELL_BREAK = " \t\"'`$|&;(){}<>"

private val MAKE_KEYWORDS = words("include -include sinclude export unexport define endef ifeq ifneq ifdef ifndef else endif undefine vpath override")

private val DIFF_HEADERS = listOf(
    "diff ", "index ", "new file", "deleted file", "similarity ", "dissimilarity ", "rename ", "copy ", "old mode", "new mode",
    "Binary files", "\\ No newline", "---", "+++", "From ", "Subject: ",
)

private val VALUE_LITERALS = setOf("true", "false", "yes", "no", "on", "off", "null", "nil", "none", "~", "nan", "inf")
private val PLAIN_NUMBER = Regex("[-+]?(\\d+)(\\.\\d+)?([eE][-+]?\\d+)?")
private val PLAIN_DATE = Regex("(\\d{4}-\\d{2}-\\d{2}([Tt ]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?([Zz]|[-+]\\d{2}:?\\d{2})?)?|\\d{2}:\\d{2}(:\\d{2})?)")
private val JSON_LITERALS = setOf("true", "false", "null")

// ── 共用的小工具 ──

/** 发一个词；空范围不发（各扫描器里「空白段」常常是空的）。 */
private fun emit(out: ArrayList<CodeToken>, src: String, start: Int, end: Int, ink: CodeInk) {
    if (end > start) out += CodeToken(src.substring(start, end), ink)
}

private fun endOfLine(src: String, from: Int): Int {
    var i = from
    while (i < src.length && src[i] != '\n') i++
    return i
}

/** [from] 起找 [needle]，返回它**之后**的位置；找不到到结尾（没闭合的注释 / 声明也必须扫到尾）。 */
private fun indexOfAfter(src: String, needle: String, from: Int): Int {
    val k = src.indexOf(needle, from)
    return if (k < 0) src.length else k + needle.length
}

private fun nextNonSpace(src: String, from: Int): Int {
    var i = from
    while (i < src.length && src[i].isWhitespace()) i++
    return i
}

/** 空格与制表（不含换行）。 */
private fun skipSpaces(src: String, from: Int, end: Int): Int {
    var i = from
    while (i < end && (src[i] == ' ' || src[i] == '\t')) i++
    return i
}

/** 从 [i] 处的引号 [q] 扫到收尾引号之后；反斜杠转义；[multiline] = false 时到换行为止（没闭合的串不吞下一行）。 */
private fun scanQuoted(src: String, i: Int, q: Char, multiline: Boolean): Int {
    var j = i + 1
    while (j < src.length) {
        val c = src[j]
        if (c == '\\' && j + 1 < src.length) {
            j += 2
            continue
        }
        if (c == q) return j + 1
        if (!multiline && c == '\n') break
        j++
    }
    return j
}

/** 数字：进制前缀、下划线、小数、指数、类型后缀（L / f / u64 / dp）；`1.foo()` 的小数点留给调用。 */
private fun endOfNumber(src: String, from: Int): Int {
    val n = src.length
    var j = from
    if ((src[j] == '-' || src[j] == '+') && j + 1 < n && !src[j + 1].isDigit()) return j + 1
    if (src[j] == '-' || src[j] == '+') j++
    if (j >= n) return j
    if (src[j] == '0' && j + 1 < n && (src[j + 1] in "xXbBoO")) {
        j += 2
        while (j < n && (src[j].isLetterOrDigit() || src[j] == '_')) j++
        return j
    }
    while (j < n && (src[j].isDigit() || src[j] == '_')) j++
    if (j < n && src[j] == '.' && j + 1 < n && src[j + 1].isDigit()) {
        j++
        while (j < n && (src[j].isDigit() || src[j] == '_')) j++
    }
    if (j < n && (src[j] == 'e' || src[j] == 'E')) {
        var k = j + 1
        if (k < n && (src[k] == '+' || src[k] == '-')) k++
        if (k < n && src[k].isDigit()) {
            j = k
            while (j < n && src[j].isDigit()) j++
        }
    }
    if (j < n && (src[j].isLetter() || src[j] == '_')) {
        while (j < n && (src[j].isLetterOrDigit() || src[j] == '_')) j++
    }
    return j
}

private fun endOfIdent(src: String, from: Int, dollar: Boolean = false): Int {
    var j = from
    while (j < src.length && (src[j].isLetterOrDigit() || src[j] == '_' || (dollar && src[j] == '$'))) j++
    return j
}

/** 逐行回调 [s, e)（不含换行），并把每个换行符作为 Plain 词发出去——行式扫描器靠它保持无损。 */
private inline fun forEachLine(src: String, out: ArrayList<CodeToken>, block: (s: Int, e: Int) -> Unit) {
    var s = 0
    val n = src.length
    while (true) {
        val e = endOfLine(src, s)
        block(s, e)
        if (e >= n) break
        out += CodeToken("\n", CodeInk.Plain)
        s = e + 1
    }
}

/** 去掉行尾的 \r（CRLF 文件）：正文到 [bodyEnd)，\r 另发一个 Plain 词。 */
private fun bodyEndOf(src: String, s: Int, e: Int): Int = if (e > s && src[e - 1] == '\r') e - 1 else e

private fun isLiteralScalar(s: String): Boolean =
    s.lowercase() in VALUE_LITERALS || PLAIN_NUMBER.matches(s) || PLAIN_DATE.matches(s)

private fun isName(s: String): Boolean =
    s.isNotEmpty() && (s[0].isLetter() || s[0] == '_') && s.all { it.isLetterOrDigit() || it == '_' }

/** `$` 引用的结尾：`${…}` / `$(…`（只吃 `$(`，括号里的内容照常扫）/ `$name` / `$1 $? $@` 这类特殊变量。 */
private fun refEnd(src: String, i: Int, end: Int): Int {
    if (i + 1 >= end) return i + 1
    val c = src[i + 1]
    return when {
        c == '{' -> {
            val close = src.indexOf('}', i + 2)
            if (close < 0 || close >= end) end else close + 1
        }
        c == '(' -> i + 2
        c.isLetter() || c == '_' -> endOfIdent(src, i + 1)
        c.isDigit() || c in "?#@*$!-" -> i + 2
        else -> i + 1
    }
}

object SyntaxHighlighter {

    /** 整段代码的词序列：逐字还原 [code]（无损）。 */
    fun tokens(code: String, language: CodeLanguage): List<CodeToken> {
        val out = ArrayList<CodeToken>()
        scan(code, language, out)
        return out
    }

    /** 按行分组、去掉换行与 \r——渲染用。各行文字以 "\n" 接回去 == 原文（CRLF 折成 LF）。 */
    fun lines(code: String, language: CodeLanguage): List<List<CodeToken>> {
        val rows = ArrayList<List<CodeToken>>()
        var row = ArrayList<CodeToken>()
        for (t in tokens(code, language)) {
            var text = t.text
            if (text.indexOf('\n') < 0) {
                text = text.replace("\r", "")
                if (text.isNotEmpty()) row += CodeToken(text, t.ink)
                continue
            }
            while (true) {
                val nl = text.indexOf('\n')
                val part = (if (nl < 0) text else text.substring(0, nl)).replace("\r", "")
                if (part.isNotEmpty()) row += CodeToken(part, t.ink)
                if (nl < 0) break
                rows += row
                row = ArrayList()
                text = text.substring(nl + 1)
            }
        }
        rows += row
        return rows
    }

    /** 围栏信息串 / 扩展名 → 语言；认不出给 [CodeLanguage.PLAIN]。 */
    fun languageFor(name: String?): CodeLanguage {
        val raw = name?.trim()?.lowercase() ?: return CodeLanguage.PLAIN
        if (raw.isEmpty()) return CodeLanguage.PLAIN
        // 围栏信息串可以带附加段：```js{:highlight} / ```json title="x" / ```sh;bash —— 只取开头那个词
        val key = raw.takeWhile { it.isLetterOrDigit() || it in "+#._-" }.trim('.', '-', '_')
        return when (key) {
            "", "text", "txt", "plain", "plaintext", "log", "none", "no-highlight", "markdown", "md" -> CodeLanguage.PLAIN
            "json", "json5", "jsonc", "jsonl" -> CodeLanguage.JSON
            "yaml", "yml" -> CodeLanguage.YAML
            "toml" -> CodeLanguage.TOML
            "ini", "cfg", "conf", "properties", "editorconfig", "gitconfig", "env", "dotenv", "gitignore" -> CodeLanguage.INI
            "sh", "bash", "zsh", "shell", "console", "shell-session", "fish" -> CodeLanguage.SHELL
            "dockerfile", "docker" -> CodeLanguage.DOCKERFILE
            "python", "py", "python3", "py3" -> CodeLanguage.PYTHON
            "kotlin", "kt", "kts" -> CodeLanguage.KOTLIN
            "java", "gradle", "groovy" -> CodeLanguage.JAVA
            "c", "objc", "objective-c", "objectivec", "obj-c" -> CodeLanguage.C
            "cpp", "c++", "cxx" -> CodeLanguage.CPP
            "csharp", "c#", "cs" -> CodeLanguage.CSHARP
            "go", "golang" -> CodeLanguage.GO
            "rust", "rs" -> CodeLanguage.RUST
            "swift" -> CodeLanguage.SWIFT
            "javascript", "js", "jsx", "mjs", "cjs", "node", "vue" -> CodeLanguage.JS
            "typescript", "ts", "tsx", "mts", "cts" -> CodeLanguage.TS
            "cangjie", "cj" -> CodeLanguage.CANGJIE
            "dart" -> CodeLanguage.DART
            "scala" -> CodeLanguage.SCALA
            "ruby", "rb", "gemfile", "rake", "rakefile" -> CodeLanguage.RUBY
            "php" -> CodeLanguage.PHP
            "lua" -> CodeLanguage.LUA
            "xml", "html", "htm", "xhtml", "svg", "plist", "resx", "xsl", "xslt", "xsd", "wsdl" -> CodeLanguage.MARKUP
            "css", "scss", "sass", "less" -> CodeLanguage.CSS
            "sql", "mysql", "postgres", "postgresql", "plpgsql", "sqlite" -> CodeLanguage.SQL
            "diff", "patch", "udiff" -> CodeLanguage.DIFF
            "makefile", "make", "mf", "bsdmake" -> CodeLanguage.MAKE
            else -> CodeLanguage.PLAIN
        }
    }

    private fun scan(src: String, language: CodeLanguage, out: ArrayList<CodeToken>) {
        when (language) {
            CodeLanguage.PLAIN -> emit(out, src, 0, src.length, CodeInk.Plain)
            CodeLanguage.JSON -> scanJson(src, out)
            CodeLanguage.YAML -> scanYaml(src, out)
            CodeLanguage.TOML -> scanToml(src, out)
            CodeLanguage.INI -> scanIni(src, out)
            CodeLanguage.SHELL -> forEachLine(src, out) { s, e -> scanShellLine(src, s, e, docker = false, out = out) }
            CodeLanguage.DOCKERFILE -> forEachLine(src, out) { s, e -> scanShellLine(src, s, e, docker = true, out = out) }
            CodeLanguage.MARKUP -> scanMarkup(src, out)
            CodeLanguage.CSS -> scanCss(src, out)
            CodeLanguage.DIFF -> forEachLine(src, out) { s, e ->
                val line = src.substring(s, e)
                val ink = when {
                    line.startsWith("@@") -> CodeInk.Tag
                    DIFF_HEADERS.any { line.startsWith(it) } -> CodeInk.Comment
                    line.startsWith("+") -> CodeInk.Added
                    line.startsWith("-") -> CodeInk.Removed
                    else -> CodeInk.Plain
                }
                emit(out, src, s, e, ink)
            }
            CodeLanguage.MAKE -> forEachLine(src, out) { s, e -> scanMakeLine(src, s, e, out) }
            else -> scanGrammar(src, grammarOf(language), out)
        }
    }

    // ── 类 C 文法 ──

    private fun scanGrammar(src: String, g: Grammar, out: ArrayList<CodeToken>) {
        val n = src.length
        var i = 0
        // 0 无 / 1 紧跟着的那个标识符是类型 / 2 是函数名；中间隔了空白以外的东西就作废（Go 的 `type H func(` 不该把参数名染成函数）
        var pending = 0
        while (i < n) {
            val ch = src[i]
            val s = i
            when {
                ch.isWhitespace() -> {
                    while (i < n && src[i].isWhitespace()) i++
                    emit(out, src, s, i, CodeInk.Plain)
                    continue
                }
                g.hashComment && ch == '#' -> {
                    i = endOfLine(src, i)
                    emit(out, src, s, i, CodeInk.Comment)
                }
                g.lineComment != null && src.startsWith(g.lineComment, i) -> {
                    i = endOfLine(src, i)
                    emit(out, src, s, i, CodeInk.Comment)
                }
                g.blockComment != null && src.startsWith(g.blockComment.first, i) -> {
                    i = indexOfAfter(src, g.blockComment.second, i + g.blockComment.first.length)
                    emit(out, src, s, i, CodeInk.Comment)
                }
                g.rawString != null && src.startsWith(g.rawString, i) -> {
                    i = indexOfAfter(src, g.rawString, i + g.rawString.length)
                    emit(out, src, s, i, CodeInk.String)
                }
                g.quotes.indexOf(ch) >= 0 -> {
                    i = scanQuoted(src, i, ch, multiline = false)
                    emit(out, src, s, i, CodeInk.String)
                }
                ch.isDigit() || (ch == '.' && i + 1 < n && src[i + 1].isDigit()) -> {
                    i = endOfNumber(src, i)
                    emit(out, src, s, i, CodeInk.Literal)
                }
                ch.isLetter() || ch == '_' -> {
                    i = endOfIdent(src, i, g.dollar)
                    val w = src.substring(s, i)
                    val k = g.key(w)
                    val call = nextNonSpace(src, i).let { it < n && src[it] == '(' }
                    val ink = when {
                        pending == 1 && k !in g.keywords -> CodeInk.Type
                        pending == 2 && k !in g.keywords -> CodeInk.Function
                        k in g.literals -> CodeInk.Literal
                        // 类型先于关键字：Java / C 的 int、char 既是关键字也是类型名，当类型
                        k in g.types -> CodeInk.Type
                        k in g.keywords -> CodeInk.Keyword
                        k in g.builtins -> CodeInk.Function
                        call && g.callIsFunction -> CodeInk.Function
                        g.pascalTypes && w[0].isUpperCase() -> CodeInk.Type
                        else -> CodeInk.Plain
                    }
                    pending = when {
                        k in g.declaresType -> 1
                        k in g.declaresFunction -> 2
                        ink == CodeInk.Keyword -> pending
                        else -> 0
                    }
                    out += CodeToken(w, ink)
                }
                g.annotation && ch == '@' && i + 1 < n && (src[i + 1].isLetter() || src[i + 1] == '_') -> {
                    i += 2
                    while (i < n && (src[i].isLetterOrDigit() || src[i] == '_' || src[i] == '.')) i++
                    pending = 0
                    emit(out, src, s, i, CodeInk.Attribute)
                }
                g.dollarVariables && ch == '$' && i + 1 < n && (src[i + 1].isLetter() || src[i + 1] == '_') -> {
                    i = endOfIdent(src, i + 1)
                    emit(out, src, s, i, CodeInk.Key)
                }
                g.lifetime && ch == '\'' && i + 1 < n && src[i + 1].isLetter() -> {
                    i += 2
                    while (i < n && (src[i].isLetterOrDigit() || src[i] == '_')) i++
                    pending = 0
                    emit(out, src, s, i, CodeInk.Keyword)
                }
                else -> {
                    i++
                    while (i < n && !punctStops(src, i, g)) i++
                    pending = 0
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
            }
        }
    }

    /** 标点串在哪里断开：空白、标识符字符、引号、注释与原串的开头都交还给主循环重新判断。 */
    private fun punctStops(src: String, i: Int, g: Grammar): Boolean {
        val c = src[i]
        return c.isWhitespace() || c.isLetterOrDigit() || c == '_' || c == '/' || c == '#' || c == '@' || c == '\'' ||
            g.quotes.indexOf(c) >= 0 || (c == '.' && i + 1 < src.length && src[i + 1].isDigit())
    }

    // ── JSON（含 JSON5 / JSONC 的注释与单引号）──

    private fun scanJson(src: String, out: ArrayList<CodeToken>) {
        val n = src.length
        var i = 0
        while (i < n) {
            val ch = src[i]
            val s = i
            when {
                ch.isWhitespace() -> {
                    while (i < n && src[i].isWhitespace()) i++
                    emit(out, src, s, i, CodeInk.Plain)
                }
                src.startsWith("//", i) -> {
                    i = endOfLine(src, i)
                    emit(out, src, s, i, CodeInk.Comment)
                }
                src.startsWith("/*", i) -> {
                    i = indexOfAfter(src, "*/", i + 2)
                    emit(out, src, s, i, CodeInk.Comment)
                }
                ch == '"' || ch == '\'' -> {
                    i = scanQuoted(src, i, ch, multiline = false)
                    val k = nextNonSpace(src, i)
                    emit(out, src, s, i, if (k < n && src[k] == ':') CodeInk.Key else CodeInk.String)
                }
                ch == '-' || ch.isDigit() -> {
                    i = endOfNumber(src, i)
                    emit(out, src, s, i, CodeInk.Literal)
                }
                ch.isLetter() -> {
                    i = endOfIdent(src, i)
                    emit(out, src, s, i, if (src.substring(s, i) in JSON_LITERALS) CodeInk.Literal else CodeInk.Plain)
                }
                else -> {
                    i++
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
            }
        }
    }

    // ── YAML / TOML / INI 共用的「值」扫描 ──

    /**
     * 键后面的「值」：带引号的串、流式集合、锚点 / 标签、块标量指示符、注释，或一整段纯量（吃到行尾或「空白 + #」）。
     * 纯量整段一个词：`my-app`、`a: b` 这类值里的符号不该被当成括号染成标点色。
     */
    private fun scanValue(src: String, from: Int, end: Int, out: ArrayList<CodeToken>) {
        var i = from
        while (true) {
            val ws = i
            i = skipSpaces(src, i, end)
            emit(out, src, ws, i, CodeInk.Plain)
            if (i >= end) return
            val s = i
            when (src[i]) {
                '#' -> {
                    emit(out, src, s, end, CodeInk.Comment)
                    return
                }
                '[', '{' -> i = scanFlow(src, i, end, out)
                '"', '\'' -> {
                    i = minOf(scanQuoted(src, i, src[i], multiline = false), end)
                    emit(out, src, s, i, CodeInk.String)
                }
                '&', '*', '!' -> {
                    i++
                    while (i < end && !src[i].isWhitespace()) i++
                    emit(out, src, s, i, CodeInk.Attribute)
                }
                '|', '>' -> {
                    while (i < end && src[i] in "|>+-0123456789") i++
                    emit(out, src, s, i, CodeInk.Tag)
                }
                else -> {
                    var k = i
                    while (k < end && !(src[k] == '#' && k > s && src[k - 1].isWhitespace())) k++
                    var scalarEnd = k
                    while (scalarEnd > s && src[scalarEnd - 1].isWhitespace()) scalarEnd--
                    // 开头就不是空格的空白（\r、\u00A0）会被上面削成空纯量：当普通字符吃掉一个，保证前进
                    if (scalarEnd == s) scalarEnd = s + 1
                    emit(out, src, s, scalarEnd, if (isLiteralScalar(src.substring(s, scalarEnd))) CodeInk.Literal else CodeInk.Plain)
                    i = scalarEnd
                }
            }
        }
    }

    /** 流式集合 `[a, {b: 1}]`：括号 / 逗号 / 冒号是标点，冒号或等号前面的词是键，其余按纯量。返回收尾括号之后的位置。 */
    private fun scanFlow(src: String, from: Int, end: Int, out: ArrayList<CodeToken>): Int {
        var i = from
        var depth = 0
        while (i < end) {
            val s = i
            when (src[i]) {
                ' ', '\t' -> {
                    i = skipSpaces(src, i, end)
                    emit(out, src, s, i, CodeInk.Plain)
                }
                '#' -> {
                    emit(out, src, s, end, CodeInk.Comment)
                    return end
                }
                '[', '{' -> {
                    i++
                    depth++
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                ']', '}' -> {
                    i++
                    depth--
                    emit(out, src, s, i, CodeInk.Punctuation)
                    if (depth <= 0) return i
                }
                ',', ':' -> {
                    i++
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                '"', '\'' -> {
                    i = minOf(scanQuoted(src, i, src[i], multiline = false), end)
                    emit(out, src, s, i, CodeInk.String)
                }
                '&', '*', '!' -> {
                    i++
                    while (i < end && !src[i].isWhitespace() && src[i] !in ",]}") i++
                    emit(out, src, s, i, CodeInk.Attribute)
                }
                else -> {
                    while (i < end && !src[i].isWhitespace() && src[i] !in ",:[{}]") i++
                    if (i == s) i++ // 不是空格的空白：吃掉一个保证前进
                    val k = skipSpaces(src, i, end)
                    val ink = when {
                        k < end && (src[k] == ':' || src[k] == '=') -> CodeInk.Key
                        isLiteralScalar(src.substring(s, i)) -> CodeInk.Literal
                        else -> CodeInk.Plain
                    }
                    emit(out, src, s, i, ink)
                }
            }
        }
        return i
    }

    // ── YAML ──

    private fun scanYaml(src: String, out: ArrayList<CodeToken>) {
        // 块标量（| / >）所在键的缩进：比它深的后续行都是它的内容（按字符串色）
        var blockIndent = -1
        forEachLine(src, out) { s, e ->
            val body = bodyEndOf(src, s, e)
            var i = s
            while (i < body && src[i] == ' ') i++
            val indent = i - s
            if (blockIndent >= 0 && (indent > blockIndent || i >= body)) {
                emit(out, src, s, i, CodeInk.Plain)
                emit(out, src, i, body, CodeInk.String)
                emit(out, src, body, e, CodeInk.Plain)
                return@forEachLine
            }
            blockIndent = -1
            emit(out, src, s, i, CodeInk.Plain)
            if (i >= body) {
                emit(out, src, body, e, CodeInk.Plain)
                return@forEachLine
            }
            when {
                src[i] == '#' -> emit(out, src, i, e, CodeInk.Comment)
                isDocMarker(src, i, body) -> {
                    emit(out, src, i, i + 3, CodeInk.Attribute)
                    scanValue(src, i + 3, e, out)
                }
                src[i] == '-' && (i + 1 >= body || src[i + 1] == ' ' || src[i + 1] == '\t') -> {
                    emit(out, src, i, i + 1, CodeInk.Punctuation)
                    blockIndent = if (yamlRest(src, i + 1, e, out)) indent else -1
                }
                else -> blockIndent = if (yamlRest(src, i, e, out)) indent else -1
            }
        }
    }

    private fun isDocMarker(src: String, i: Int, end: Int): Boolean =
        (src.startsWith("---", i) || src.startsWith("...", i)) && (i + 3 >= end || src[i + 3] == ' ' || src[i + 3] == '\t')

    /** 列表项 / 缩进之后到行尾：有「键:」就分开染，值走 [scanValue]。返回这行是否开了块标量。 */
    private fun yamlRest(src: String, from: Int, end: Int, out: ArrayList<CodeToken>): Boolean {
        val ws = from
        var i = skipSpaces(src, from, end)
        emit(out, src, ws, i, CodeInk.Plain)
        if (i >= end) return false
        val colon = yamlKeyEnd(src, i, end)
        if (colon < 0) {
            scanValue(src, i, end, out)
            return false
        }
        var keyEnd = colon
        while (keyEnd > i && (src[keyEnd - 1] == ' ' || src[keyEnd - 1] == '\t')) keyEnd--
        emit(out, src, i, keyEnd, CodeInk.Key)
        emit(out, src, keyEnd, colon, CodeInk.Plain)
        emit(out, src, colon, colon + 1, CodeInk.Punctuation)
        val vs = colon + 1
        i = skipSpaces(src, vs, end)
        emit(out, src, vs, i, CodeInk.Plain)
        if (i >= end) return false
        if (src[i] == '|' || src[i] == '>') {
            val s = i
            while (i < end && src[i] in "|>+-0123456789") i++
            emit(out, src, s, i, CodeInk.Tag)
            scanValue(src, i, end, out)
            return true
        }
        scanValue(src, i, end, out)
        return false
    }

    /** 纯量键 / 带引号的键后面跟「冒号 + 空白或行尾」才算键；返回冒号的位置。 */
    private fun yamlKeyEnd(src: String, from: Int, end: Int): Int {
        var i = from
        val c = src[i]
        if (c == '"' || c == '\'') {
            val close = scanQuoted(src, i, c, multiline = false)
            if (close > end) return -1
            i = skipSpaces(src, close, end)
            return if (i < end && src[i] == ':' && (i + 1 >= end || src[i + 1] == ' ' || src[i + 1] == '\t')) i else -1
        }
        if (c in "[{|>&*!#") return -1
        while (i < end) {
            val d = src[i]
            if (d == ':' && (i + 1 >= end || src[i + 1] == ' ' || src[i + 1] == '\t')) return i
            if (d == '#' && i > from && src[i - 1].isWhitespace()) return -1
            i++
        }
        return -1
    }

    // ── TOML ──

    private fun scanToml(src: String, out: ArrayList<CodeToken>) {
        forEachLine(src, out) { s, e ->
            val ws = s
            var i = skipSpaces(src, s, e)
            emit(out, src, ws, i, CodeInk.Plain)
            if (i >= e) return@forEachLine
            when {
                src[i] == '#' -> emit(out, src, i, e, CodeInk.Comment)
                src[i] == '[' -> {
                    val bracket = if (src.startsWith("[[", i)) "]]" else "]"
                    emit(out, src, i, i + bracket.length, CodeInk.Punctuation)
                    i += bracket.length
                    val close = src.indexOf(bracket, i).let { if (it < 0 || it >= e) e else it }
                    emit(out, src, i, close, CodeInk.Type)
                    if (close < e) {
                        emit(out, src, close, close + bracket.length, CodeInk.Punctuation)
                        scanValue(src, close + bracket.length, e, out)
                    }
                }
                else -> {
                    val eq = tomlKeyEnd(src, i, e)
                    if (eq < 0) {
                        scanValue(src, i, e, out)
                    } else {
                        var keyEnd = eq
                        while (keyEnd > i && (src[keyEnd - 1] == ' ' || src[keyEnd - 1] == '\t')) keyEnd--
                        emit(out, src, i, keyEnd, CodeInk.Key)
                        emit(out, src, keyEnd, eq, CodeInk.Plain)
                        emit(out, src, eq, eq + 1, CodeInk.Punctuation)
                        scanValue(src, eq + 1, e, out)
                    }
                }
            }
        }
    }

    /** `a.b.c = ` / `"quoted key" = `：返回等号的位置；不是键就 -1。 */
    private fun tomlKeyEnd(src: String, from: Int, end: Int): Int {
        var i = from
        while (true) {
            if (i >= end) return -1
            val c = src[i]
            if (c == '"' || c == '\'') {
                i = scanQuoted(src, i, c, multiline = false)
                if (i > end) return -1
            } else {
                val s = i
                while (i < end && (src[i].isLetterOrDigit() || src[i] == '_' || src[i] == '-')) i++
                if (i == s) return -1
            }
            i = skipSpaces(src, i, end)
            if (i >= end) return -1
            when (src[i]) {
                '.' -> i = skipSpaces(src, i + 1, end)
                '=' -> return i
                else -> return -1
            }
        }
    }

    // ── INI / properties / .env / .gitignore ──

    private fun scanIni(src: String, out: ArrayList<CodeToken>) {
        forEachLine(src, out) { s, e ->
            val ws = s
            var i = skipSpaces(src, s, e)
            emit(out, src, ws, i, CodeInk.Plain)
            if (i >= e) return@forEachLine
            when (src[i]) {
                '#', ';' -> emit(out, src, i, e, CodeInk.Comment)
                '[' -> {
                    val close = src.indexOf(']', i).let { if (it < 0 || it >= e) e else it }
                    emit(out, src, i, i + 1, CodeInk.Punctuation)
                    emit(out, src, i + 1, close, CodeInk.Type)
                    if (close < e) {
                        emit(out, src, close, close + 1, CodeInk.Punctuation)
                        scanIniRest(src, close + 1, e, out)
                    }
                }
                else -> {
                    var j = i
                    if (src.startsWith("export ", i, ignoreCase = true)) {
                        emit(out, src, i, i + 6, CodeInk.Keyword)
                        j = skipSpaces(src, i + 6, e)
                        emit(out, src, i + 6, j, CodeInk.Plain)
                    }
                    val sep = iniSeparator(src, j, e)
                    if (sep <= j) {
                        scanIniRest(src, i, e, out)
                    } else {
                        var keyEnd = sep
                        while (keyEnd > j && (src[keyEnd - 1] == ' ' || src[keyEnd - 1] == '\t')) keyEnd--
                        emit(out, src, j, keyEnd, CodeInk.Key)
                        emit(out, src, keyEnd, sep, CodeInk.Plain)
                        emit(out, src, sep, sep + 1, CodeInk.Punctuation)
                        scanIniRest(src, sep + 1, e, out)
                    }
                }
            }
        }
    }

    /** 键值分隔符：第一个 `=`；没有就取第一个 `:`（.properties）。 */
    private fun iniSeparator(src: String, from: Int, end: Int): Int {
        val eq = src.indexOf('=', from).let { if (it < 0 || it >= end) -1 else it }
        if (eq >= 0) return eq
        return src.indexOf(':', from).let { if (it < 0 || it >= end) -1 else it }
    }

    /** INI 的值：引号串、`$变量` 引用、`#` / `;` 注释，其余整段是纯量。 */
    private fun scanIniRest(src: String, from: Int, end: Int, out: ArrayList<CodeToken>) {
        var i = from
        while (true) {
            val ws = i
            i = skipSpaces(src, i, end)
            emit(out, src, ws, i, CodeInk.Plain)
            if (i >= end) return
            val s = i
            when (src[i]) {
                '#', ';' -> {
                    emit(out, src, s, end, CodeInk.Comment)
                    return
                }
                '"', '\'' -> {
                    i = minOf(scanQuoted(src, i, src[i], multiline = false), end)
                    emit(out, src, s, i, CodeInk.String)
                }
                '$' -> {
                    i = refEnd(src, i, end)
                    emit(out, src, s, i, CodeInk.Key)
                }
                else -> {
                    // 纯量吃到行尾或「空白 + #/;」为止；中途的 $变量、引号串各自成词
                    var k = i
                    while (k < end && src[k] != '$' && src[k] != '"' && src[k] != '\'' && !(src[k] in "#;" && k > s && src[k - 1].isWhitespace())) k++
                    var scalarEnd = k
                    while (scalarEnd > s && src[scalarEnd - 1].isWhitespace()) scalarEnd--
                    if (scalarEnd == s) scalarEnd = s + 1 // 不是空格的空白：吃掉一个保证前进
                    emit(out, src, s, scalarEnd, if (isLiteralScalar(src.substring(s, scalarEnd))) CodeInk.Literal else CodeInk.Plain)
                    i = scalarEnd
                }
            }
        }
    }

    // ── shell / Dockerfile ──

    private fun scanShellLine(src: String, s0: Int, end: Int, docker: Boolean, out: ArrayList<CodeToken>) {
        var i = s0
        // 下一个词在「命令位」（行首 / ; & | ( { 之后）才可能是关键字或命令名
        var command = true
        while (i < end) {
            val ch = src[i]
            val s = i
            when {
                ch == ' ' || ch == '\t' -> {
                    i = skipSpaces(src, i, end)
                    emit(out, src, s, i, CodeInk.Plain)
                }
                ch == '#' -> {
                    emit(out, src, s, end, CodeInk.Comment)
                    return
                }
                ch == '"' -> {
                    val close = minOf(scanQuoted(src, i, '"', multiline = false), end)
                    emitQuotedWithVars(src, s, close, out)
                    i = close
                }
                ch == '\'' || ch == '`' -> {
                    i = minOf(scanQuoted(src, i, ch, multiline = false), end)
                    emit(out, src, s, i, CodeInk.String)
                }
                ch == '$' -> {
                    i = refEnd(src, i, end)
                    // $(CC) -o x：$( 之后是变量名，不是命令
                    command = false
                    emit(out, src, s, i, CodeInk.Key)
                }
                ch in "|&;(){}<>" -> {
                    when (ch) {
                        '|', '&' -> {
                            while (i < end && src[i] == ch) i++
                            command = true
                        }
                        ';', '(', '{' -> {
                            i++
                            command = true
                        }
                        ')', '}' -> {
                            i++
                            command = false
                        }
                        else -> {
                            while (i < end && (src[i] == '<' || src[i] == '>')) i++
                            command = false
                        }
                    }
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                else -> {
                    while (i < end && src[i] !in SHELL_BREAK) i++
                    val w = src.substring(s, i)
                    val eq = w.indexOf('=')
                    if (eq > 0 && isName(w.substring(0, eq))) {
                        // KEY=value：名字是键，等号后面重新扫（值里可以有 $变量、引号）
                        emit(out, src, s, s + eq, CodeInk.Key)
                        emit(out, src, s + eq, s + eq + 1, CodeInk.Punctuation)
                        i = s + eq + 1
                        continue
                    }
                    val lw = w.lowercase()
                    val ink = when {
                        command -> {
                            command = false
                            when {
                                docker && lw in DOCKER_DIRECTIVES -> {
                                    if (lw in DOCKER_RUNS) command = true
                                    CodeInk.Keyword
                                }
                                w in SHELL_BRACKETS || lw in SHELL_KEYWORDS -> {
                                    if (lw in SHELL_REPOSITION) command = true
                                    CodeInk.Keyword
                                }
                                else -> CodeInk.Function
                            }
                        }
                        w in SHELL_BRACKETS || lw in SHELL_KEYWORDS -> CodeInk.Keyword
                        w.length > 1 && w[0] == '-' && (w[1] == '-' || w[1].isLetter()) -> CodeInk.Attribute
                        w.toDoubleOrNull() != null -> CodeInk.Literal
                        else -> CodeInk.Plain
                    }
                    out += CodeToken(w, ink)
                }
            }
        }
    }

    /** 双引号串：内部的 `$变量` 单独成 Key 词，其余（含首尾引号）是 String。 */
    private fun emitQuotedWithVars(src: String, from: Int, close: Int, out: ArrayList<CodeToken>) {
        var p = from
        var k = from + 1
        while (k < close) {
            if (src[k] == '\\' && k + 1 < close) {
                k += 2
                continue
            }
            if (src[k] == '$') {
                val vEnd = refEnd(src, k, close)
                if (vEnd > k + 1) {
                    emit(out, src, p, k, CodeInk.String)
                    emit(out, src, k, vEnd, CodeInk.Key)
                    p = vEnd
                    k = vEnd
                    continue
                }
            }
            k++
        }
        emit(out, src, p, close, CodeInk.String)
    }

    // ── Makefile ──

    private fun scanMakeLine(src: String, s: Int, e: Int, out: ArrayList<CodeToken>) {
        // 配方行（制表符开头）就是 shell
        if (s < e && src[s] == '\t') {
            emit(out, src, s, s + 1, CodeInk.Plain)
            scanShellLine(src, s + 1, e, docker = false, out = out)
            return
        }
        val body = bodyEndOf(src, s, e)
        val ws = s
        var i = skipSpaces(src, s, body)
        emit(out, src, ws, i, CodeInk.Plain)
        if (i >= body) {
            emit(out, src, body, e, CodeInk.Plain)
            return
        }
        if (src[i] == '#') {
            emit(out, src, i, e, CodeInk.Comment)
            return
        }
        val colon = src.indexOf(':', i).let { if (it < 0 || it >= body) -1 else it }
        val eq = src.indexOf('=', i).let { if (it < 0 || it >= body) -1 else it }
        when {
            colon >= 0 && (eq < 0 || colon < eq) -> {
                // 规则：目标 : 依赖
                var targetEnd = colon
                while (targetEnd > i && (src[targetEnd - 1] == ' ' || src[targetEnd - 1] == '\t')) targetEnd--
                emit(out, src, i, targetEnd, CodeInk.Key)
                emit(out, src, targetEnd, colon, CodeInk.Plain)
                emit(out, src, colon, colon + 1, CodeInk.Punctuation)
                scanMakeRest(src, colon + 1, e, out)
            }
            eq >= 0 -> {
                // 变量：NAME = / := / ?= / +=（运算符的 ? : + 在等号**前面**）
                var nameEnd = eq
                while (nameEnd > i && (src[nameEnd - 1] == ' ' || src[nameEnd - 1] == '\t' || src[nameEnd - 1] in "?+:!")) nameEnd--
                emit(out, src, i, nameEnd, CodeInk.Key)
                var opStart = nameEnd
                while (opStart < eq && (src[opStart] == ' ' || src[opStart] == '\t')) opStart++
                emit(out, src, nameEnd, opStart, CodeInk.Plain)
                emit(out, src, opStart, eq + 1, CodeInk.Punctuation)
                scanMakeRest(src, eq + 1, e, out)
            }
            else -> {
                // 指令行（include / export / 条件）：首词按关键字，其余照旧
                val wordEnd = endOfIdent(src, i)
                if (src.substring(i, wordEnd).lowercase() in MAKE_KEYWORDS) {
                    emit(out, src, i, wordEnd, CodeInk.Keyword)
                    scanMakeRest(src, wordEnd, e, out)
                } else {
                    scanMakeRest(src, i, e, out)
                }
            }
        }
    }

    /** 依赖表 / 变量值：`$(…)` `${…}` `$@` 是 Key，`#` 起是注释，其余整段原样。 */
    private fun scanMakeRest(src: String, from: Int, end: Int, out: ArrayList<CodeToken>) {
        var i = from
        while (i < end) {
            val s = i
            when (src[i]) {
                '$' -> {
                    i = refEnd(src, i, end)
                    emit(out, src, s, i, CodeInk.Key)
                }
                '#' -> {
                    emit(out, src, s, end, CodeInk.Comment)
                    return
                }
                else -> {
                    while (i < end && src[i] != '$' && src[i] != '#') i++
                    emit(out, src, s, i, CodeInk.Plain)
                }
            }
        }
    }

    // ── HTML / XML ──

    private fun scanMarkup(src: String, out: ArrayList<CodeToken>) {
        val n = src.length
        var i = 0
        var inTag = false
        while (i < n) {
            val s = i
            if (!inTag) {
                val lt = src.indexOf('<', i)
                if (lt < 0) {
                    emit(out, src, s, n, CodeInk.Plain)
                    return
                }
                emit(out, src, s, lt, CodeInk.Plain)
                val next = if (lt + 1 < n) src[lt + 1] else ' '
                when {
                    src.startsWith("<!--", lt) -> {
                        i = indexOfAfter(src, "-->", lt + 4)
                        emit(out, src, lt, i, CodeInk.Comment)
                    }
                    src.startsWith("<?", lt) -> {
                        i = indexOfAfter(src, "?>", lt + 2)
                        emit(out, src, lt, i, CodeInk.Tag)
                    }
                    src.startsWith("<!", lt) -> {
                        i = indexOfAfter(src, ">", lt + 2)
                        emit(out, src, lt, i, CodeInk.Keyword)
                    }
                    next == '/' || next.isLetter() || next == '_' -> {
                        i = lt + 1
                        if (src[i] == '/') i++
                        emit(out, src, lt, i, CodeInk.Punctuation)
                        val nameStart = i
                        while (i < n && (src[i].isLetterOrDigit() || src[i] in "_:-.")) i++
                        emit(out, src, nameStart, i, CodeInk.Tag)
                        inTag = true
                    }
                    else -> {
                        // 比较符 a < b：不是标签
                        i = lt + 1
                        emit(out, src, lt, i, CodeInk.Plain)
                    }
                }
            } else {
                when {
                    src.startsWith("/>", i) -> {
                        i += 2
                        emit(out, src, s, i, CodeInk.Punctuation)
                        inTag = false
                    }
                    src[i] == '>' -> {
                        i++
                        emit(out, src, s, i, CodeInk.Punctuation)
                        inTag = false
                    }
                    src[i].isWhitespace() -> {
                        while (i < n && src[i].isWhitespace()) i++
                        emit(out, src, s, i, CodeInk.Plain)
                    }
                    src[i] == '=' -> {
                        i++
                        emit(out, src, s, i, CodeInk.Punctuation)
                    }
                    src[i] == '"' || src[i] == '\'' -> {
                        i = scanQuoted(src, i, src[i], multiline = true)
                        emit(out, src, s, i, CodeInk.String)
                    }
                    src[i].isLetter() || src[i] == '_' || src[i] == '-' -> {
                        while (i < n && (src[i].isLetterOrDigit() || src[i] in "_:-.")) i++
                        emit(out, src, s, i, CodeInk.Attribute)
                    }
                    else -> {
                        i++
                        emit(out, src, s, i, CodeInk.Punctuation)
                    }
                }
            }
        }
    }

    // ── CSS / SCSS ──

    private fun scanCss(src: String, out: ArrayList<CodeToken>) {
        val n = src.length
        var i = 0
        var depth = 0
        while (i < n) {
            val s = i
            val ch = src[i]
            when {
                ch.isWhitespace() -> {
                    while (i < n && src[i].isWhitespace()) i++
                    emit(out, src, s, i, CodeInk.Plain)
                }
                src.startsWith("/*", i) -> {
                    i = indexOfAfter(src, "*/", i + 2)
                    emit(out, src, s, i, CodeInk.Comment)
                }
                ch == '@' && i + 1 < n && src[i + 1].isLetter() -> {
                    i += 2
                    while (i < n && (src[i].isLetterOrDigit() || src[i] == '-')) i++
                    emit(out, src, s, i, CodeInk.Keyword)
                }
                ch == '{' -> {
                    i++
                    depth++
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                ch == '}' -> {
                    i++
                    if (depth > 0) depth--
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                // 分号要在「花括号外 = 选择器」之前：选择器扫到分号就停，交回这里吃掉
                ch == ';' -> {
                    i++
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                depth == 0 -> i = scanSelector(src, i, out)
                else -> i = scanDeclaration(src, i, out)
            }
        }
    }

    /** 选择器（花括号之外、到 `{` `;` `}` 为止）：整段 Tag；属性选择器 `[type="text"]` 是 Attribute；引号里是 String。 */
    private fun scanSelector(src: String, from: Int, out: ArrayList<CodeToken>): Int {
        val n = src.length
        var i = from
        var plain = from
        while (i < n) {
            val ch = src[i]
            if (ch == '{' || ch == ';' || ch == '}') break
            when {
                ch == '"' || ch == '\'' || ch == '[' -> {
                    emit(out, src, plain, i, CodeInk.Tag)
                    val s = i
                    i = if (ch == '[') minOf(indexOfAfter(src, "]", i + 1), n) else scanQuoted(src, i, ch, multiline = true)
                    emit(out, src, s, i, if (ch == '[') CodeInk.Attribute else CodeInk.String)
                    plain = i
                }
                src.startsWith("/*", i) -> {
                    emit(out, src, plain, i, CodeInk.Tag)
                    val s = i
                    i = indexOfAfter(src, "*/", i + 2)
                    emit(out, src, s, i, CodeInk.Comment)
                    plain = i
                }
                else -> i++
            }
        }
        emit(out, src, plain, i, CodeInk.Tag)
        return i
    }

    /**
     * 花括号里的一段：先看下一个有意义的符号是 `:`（声明）/ `{`（嵌套选择器）/ `;` `}`（空段）。
     * 声明的值：属性名 Key，`rgb(` `var(` 这类函数名 Function，`#hex` / 带单位的数 Literal，`!important` Keyword，`--custom` Attribute。
     */
    private fun scanDeclaration(src: String, from: Int, out: ArrayList<CodeToken>): Int {
        val n = src.length
        var paren = 0
        fun skipOpaque(j0: Int): Int {
            val c = src[j0]
            return if (c == '"' || c == '\'') scanQuoted(src, j0, c, multiline = true) else indexOfAfter(src, "*/", j0 + 2)
        }
        // 这一段到哪里结束：花括号外的第一个 { ; } ——冒号不算，伪类选择器（#c:hover {）里也有冒号
        var structural = from
        while (structural < n) {
            val c = src[structural]
            if (c == '"' || c == '\'' || src.startsWith("/*", structural)) {
                structural = skipOpaque(structural)
                continue
            }
            if (c == '(') paren++
            if (c == ')') paren--
            if (paren <= 0 && (c == '{' || c == ';' || c == '}')) break
            structural++
        }
        if (structural >= n) {
            emit(out, src, from, n, CodeInk.Plain)
            return n
        }
        if (src[structural] == '{') {
            // 嵌套选择器（SCSS / @media 里的规则 / 原生嵌套 CSS）
            emit(out, src, from, structural, CodeInk.Tag)
            return structural
        }
        // 冒号必须在它之前：没有冒号就是空段 / 垃圾，原样发出去
        var j = from
        var colon = -1
        paren = 0
        while (j < structural) {
            val c = src[j]
            if (c == '"' || c == '\'' || src.startsWith("/*", j)) {
                j = skipOpaque(j)
                continue
            }
            if (c == '(') paren++
            if (c == ')') paren--
            if (paren <= 0 && c == ':') {
                colon = j
                break
            }
            j++
        }
        if (colon < 0) {
            emit(out, src, from, structural, CodeInk.Plain)
            return structural
        }
        var nameEnd = colon
        while (nameEnd > from && src[nameEnd - 1].isWhitespace()) nameEnd--
        emit(out, src, from, nameEnd, CodeInk.Key)
        emit(out, src, nameEnd, colon + 1, CodeInk.Punctuation)
        var i = colon + 1
        paren = 0
        while (i < n) {
            val s = i
            val ch = src[i]
            if (paren <= 0 && (ch == ';' || ch == '}')) break
            when {
                ch == '(' -> {
                    i++
                    paren++
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                ch == ')' -> {
                    i++
                    paren--
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                ch.isWhitespace() -> {
                    while (i < n && src[i].isWhitespace()) i++
                    emit(out, src, s, i, CodeInk.Plain)
                }
                ch == ',' -> {
                    i++
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
                src.startsWith("/*", i) -> {
                    i = indexOfAfter(src, "*/", i + 2)
                    emit(out, src, s, i, CodeInk.Comment)
                }
                ch == '"' || ch == '\'' -> {
                    i = scanQuoted(src, i, ch, multiline = true)
                    emit(out, src, s, i, CodeInk.String)
                }
                ch == '#' -> {
                    i++
                    while (i < n && src[i].isLetterOrDigit()) i++
                    emit(out, src, s, i, CodeInk.Literal)
                }
                ch == '!' -> {
                    i++
                    while (i < n && src[i].isLetter()) i++
                    emit(out, src, s, i, CodeInk.Keyword)
                }
                ch.isDigit() || (ch == '.' && i + 1 < n && src[i + 1].isDigit()) || (ch == '-' && i + 1 < n && src[i + 1].isDigit()) ||
                    (ch == '+' && i + 1 < n && src[i + 1].isDigit()) -> {
                    i = endOfNumber(src, i)
                    while (i < n && (src[i] == '%' || src[i].isLetter())) i++
                    emit(out, src, s, i, CodeInk.Literal)
                }
                ch == '@' -> {
                    i++
                    while (i < n && (src[i].isLetterOrDigit() || src[i] == '-')) i++
                    emit(out, src, s, i, CodeInk.Keyword)
                }
                // 连字符标识符整段是一个词：font-size / ease-in-out / --custom-prop
                ch.isLetter() || ch == '_' || ch == '-' -> {
                    // 首字符先吃掉（`--x` 的第一个连字符后面不是标识符字符，不吃就原地打转）；
                    // 连字符只在后面还跟着标识符字符时才并入词——`10px-` 的尾巴留给下一个词
                    i++
                    while (i < n && (src[i].isLetterOrDigit() || src[i] == '_' ||
                            (src[i] == '-' && i + 1 < n && (src[i + 1].isLetterOrDigit() || src[i + 1] == '_')))) i++
                    val k = skipSpaces(src, i, n)
                    val ink = when {
                        k < n && src[k] == '(' -> CodeInk.Function
                        ch == '-' -> CodeInk.Attribute
                        else -> CodeInk.Plain
                    }
                    emit(out, src, s, i, ink)
                }
                else -> {
                    i++
                    emit(out, src, s, i, CodeInk.Punctuation)
                }
            }
        }
        return i
    }
}

// ── 整份文件按格式分派 ──

/** 一份文件正文的渲染方式。 */
enum class FileFormat { MARKDOWN, CSV, CODE }

object FileFormats {

    /** 没有扩展名 / 没有文件名（AI 回答等）按 Markdown；`.md*` 是 Markdown；`.csv .tsv` 走表格；其余按代码。 */
    fun of(fileName: String?): FileFormat = when (extensionOf(fileName)) {
        null, "md", "markdown", "mdx", "mdown", "mkd" -> FileFormat.MARKDOWN
        "csv", "tsv", "tab" -> FileFormat.CSV
        else -> FileFormat.CODE
    }

    /** 按扩展名 / 文件名挑语言；认不出给 [CodeLanguage.PLAIN]（原样等宽，不着色）。 */
    fun languageOf(fileName: String?): CodeLanguage {
        val name = fileName?.substringAfterLast('/')?.substringAfterLast('\\')?.lowercase() ?: return CodeLanguage.PLAIN
        extensionOf(name)?.let { ext -> EXT_LANGUAGE[ext]?.let { return it } }
        if (name == "dockerfile" || name.endsWith(".dockerfile")) return CodeLanguage.DOCKERFILE
        if (name in NAME_LANGUAGE) return NAME_LANGUAGE.getValue(name)
        if (name.startsWith(".env")) return CodeLanguage.INI
        return CodeLanguage.PLAIN
    }

    /** 表格分隔符：`.tsv` / `.tab` 是制表；其余看首行哪个候选出现得最多（欧洲常用 `;`）。 */
    fun csvDelimiter(fileName: String?, firstLine: String): Char {
        if (extensionOf(fileName) in setOf("tsv", "tab")) return '\t'
        var best = ','
        var bestCount = 0
        for (c in charArrayOf(',', ';', '\t')) {
            val count = firstLine.count { it == c }
            if (count > bestCount) {
                best = c
                bestCount = count
            }
        }
        return best
    }

    private fun extensionOf(fileName: String?): String? {
        if (fileName == null) return null
        val base = fileName.substringAfterLast('/').substringAfterLast('\\')
        val dot = base.lastIndexOf('.')
        // 点开头没有扩展名（.env / .gitignore）：按整名判断
        return if (dot <= 0) null else base.substring(dot + 1).lowercase()
    }

    private val EXT_LANGUAGE: Map<String, CodeLanguage> = buildMap {
        for (e in listOf("json", "json5", "jsonc", "jsonl")) put(e, CodeLanguage.JSON)
        for (e in listOf("yaml", "yml")) put(e, CodeLanguage.YAML)
        put("toml", CodeLanguage.TOML)
        for (e in listOf("ini", "cfg", "conf", "properties", "env", "editorconfig", "gitconfig", "gitmodules", "npmrc", "inputrc", "curlrc", "gemrc")) put(e, CodeLanguage.INI)
        for (e in listOf("sh", "bash", "zsh", "fish", "bashrc", "zshrc", "ksh")) put(e, CodeLanguage.SHELL)
        for (e in listOf("py", "pyi", "pyw")) put(e, CodeLanguage.PYTHON)
        for (e in listOf("kt", "kts", "ktml")) put(e, CodeLanguage.KOTLIN)
        for (e in listOf("java", "gradle", "groovy", "jenkinsfile")) put(e, CodeLanguage.JAVA)
        for (e in listOf("c", "h", "m")) put(e, CodeLanguage.C)
        for (e in listOf("cpp", "cc", "cxx", "hpp", "hh", "hxx", "ino")) put(e, CodeLanguage.CPP)
        for (e in listOf("cs", "csx")) put(e, CodeLanguage.CSHARP)
        for (e in listOf("go", "gomod")) put(e, CodeLanguage.GO)
        for (e in listOf("rs")) put(e, CodeLanguage.RUST)
        put("swift", CodeLanguage.SWIFT)
        for (e in listOf("js", "jsx", "mjs", "cjs", "vue", "svelte")) put(e, CodeLanguage.JS)
        for (e in listOf("ts", "tsx", "mts", "cts")) put(e, CodeLanguage.TS)
        put("cj", CodeLanguage.CANGJIE)
        put("dart", CodeLanguage.DART)
        for (e in listOf("scala", "sc")) put(e, CodeLanguage.SCALA)
        for (e in listOf("rb", "ruby", "gemspec", "rake", "podspec")) put(e, CodeLanguage.RUBY)
        for (e in listOf("php", "phtml")) put(e, CodeLanguage.PHP)
        put("lua", CodeLanguage.LUA)
        for (e in listOf("xml", "html", "htm", "xhtml", "svg", "plist", "resx", "xsl", "xslt", "xsd", "wsdl", "csproj", "props", "targets", "iml", "kml", "gpx")) put(e, CodeLanguage.MARKUP)
        for (e in listOf("css", "scss", "sass", "less")) put(e, CodeLanguage.CSS)
        for (e in listOf("sql", "ddl", "dml", "pgsql", "plsql", "mysql")) put(e, CodeLanguage.SQL)
        for (e in listOf("diff", "patch")) put(e, CodeLanguage.DIFF)
        for (e in listOf("mk", "mak", "makefile", "mf", "justfile")) put(e, CodeLanguage.MAKE)
    }

    private val NAME_LANGUAGE: Map<String, CodeLanguage> = mapOf(
        "makefile" to CodeLanguage.MAKE,
        "gnumakefile" to CodeLanguage.MAKE,
        "bsdmakefile" to CodeLanguage.MAKE,
        "justfile" to CodeLanguage.MAKE,
        "rakefile" to CodeLanguage.RUBY,
        "gemfile" to CodeLanguage.RUBY,
        "brewfile" to CodeLanguage.RUBY,
        "podfile" to CodeLanguage.RUBY,
        "vagrantfile" to CodeLanguage.RUBY,
        "procfile" to CodeLanguage.SHELL,
        ".bashrc" to CodeLanguage.SHELL,
        ".bash_profile" to CodeLanguage.SHELL,
        ".bash_aliases" to CodeLanguage.SHELL,
        ".zshrc" to CodeLanguage.SHELL,
        ".zprofile" to CodeLanguage.SHELL,
        ".zshenv" to CodeLanguage.SHELL,
        ".profile" to CodeLanguage.SHELL,
        ".gitignore" to CodeLanguage.INI,
        ".gitattributes" to CodeLanguage.INI,
        ".editorconfig" to CodeLanguage.INI,
        ".npmrc" to CodeLanguage.INI,
        ".gitconfig" to CodeLanguage.INI,
        ".babelrc" to CodeLanguage.JSON,
        ".prettierrc" to CodeLanguage.JSON,
        ".eslintrc" to CodeLanguage.JSON,
    )
}

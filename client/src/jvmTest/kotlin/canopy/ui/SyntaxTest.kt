// SyntaxTest.kt —— 语法着色词法器的判据。
//
// 【核心契约】无损：任何语言 × 任何输入，tokens 接回去必须逐字等于原文。渲染出来少一个字符 = 谎报文件内容。
// 语料里故意放残缺输入（没闭合的串 / 注释、半截围栏、CRLF、混排 emoji）：必须扫到尾，不丢不重不乱序。
// 【角色判据】每种语言挑几个有代表性的词，钉住它的角色——改词表 / 扫描器时这里先红。

package canopy.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SyntaxTest {

    private fun ink(code: String, language: CodeLanguage, piece: String): CodeInk? =
        SyntaxHighlighter.tokens(code, language).firstOrNull { it.text == piece }?.ink

    private val nasty = listOf(
        "", " ", "\n", "\r\n", "a\r\nb\n", "\"unterminated", "'x", "/* never closed", "# comment only\n", "```", "line1\n\nline3  \n",
        "中文 与 emoji 🐬 混排", "a\tb\tc", "\"a\\\"b\"", "-", "0x1F", "…", "key: [1, {a: b}\n", "<div class=\"a", "@", "$", "${", "}",
        "--", "<", ">", "|", "[", "]", "{", "}", "\"", "'", "`", "(", ")", ";", ",", "=", ":", "#", "/", "\\", "x" + "\\u0000" + "y",
    )

    private val samples: Map<CodeLanguage, String> = mapOf(
        CodeLanguage.PLAIN to "just text\nwith lines",
        CodeLanguage.JSON to "{\"name\": \"canopy\", \"count\": 3, \"ok\": true, \"nested\": {\"a\": null}, \"list\": [1, \"x\"], \"bad\": \"x}\"}",
        CodeLanguage.YAML to "name: canopy\nversion: 1.0\ndeps:\n  - name: a\n    version: 2\nscript: |\n  echo hi\n  echo bye\nflow: [1, two]\n# comment\n---\n",
        CodeLanguage.TOML to "[package]\nname = \"x\"\nversion = 0.1\n[deps.a]\npath = '../a'\ninline = { a = 1, b.c = \"x\" }\narr = [1, \"two\"]\n# c\n",
        CodeLanguage.INI to "[core]\nkey = value\nexport KEY=\"quoted value\"\nPATH=\$HOME/bin:\$PATH\n# comment\n; other comment\n",
        CodeLanguage.SHELL to "#!/bin/bash\nexport FOO=bar\nif [ -f \"\$FOO\" ]; then\n  echo \"hi \$FOO\" --loud | tee log\nfi\ncd client && ./gradlew test\n",
        CodeLanguage.DOCKERFILE to "FROM node:20 AS builder\nRUN npm ci --omit=dev\nENV NODE_ENV=production\nCMD [\"node\", \"s.js\"]\n",
        CodeLanguage.PYTHON to "import os\n\n@dataclass\nclass Point:\n    x: int = 0\n\ndef main(args):\n    print(f\"hi {args}\")  # note\n    return None\n",
        CodeLanguage.KOTLIN to "package canopy.ui\n\n@Composable\nfun DocLine(text: AnnotatedString, style: TextStyle = Type.body) {\n    val n = 0x1F + 2.5f\n    val s = \"\"\"raw \"str\"\"\" // c\n    if (n is Int) return\n}\n",
        CodeLanguage.JAVA to "public class Foo extends Bar {\n  private final List<String> xs = new ArrayList<>();\n  int n = 10L;\n}\n",
        CodeLanguage.C to "#include <stdio.h>\nint main(void) { size_t n = 0; /* c */ return 0; }\n",
        CodeLanguage.CPP to "template<class T> struct Foo { constexpr auto x = nullptr; };\n",
        CodeLanguage.CSHARP to "public sealed class Foo : Bar { string s = null; var n = 1; }\n",
        CodeLanguage.GO to "package main\nimport \"fmt\"\ntype Handler func(w http.ResponseWriter)\nfunc main() { s := `raw`; fmt.Println(len(s)) }\n",
        CodeLanguage.RUST to "fn main<'a>(x: &'a str) -> Vec<u8> { let v: Vec<u8> = Vec::new(); println!(\"{}\", x); v }\n",
        CodeLanguage.SWIFT to "class Foo: Bar { let x = 1; func go() throws -> String? { return nil } }\n",
        CodeLanguage.JS to "import x from 'y'\nexport const f = async (a) => { await Promise.all(a); return null }\n",
        CodeLanguage.TS to "interface Foo { a: string }\ntype Bar = Foo | null\nenum E { A }\n",
        CodeLanguage.CANGJIE to "package canopy\nimport std.collection.*\nclass Foo {\n    var x: Int64 = 0\n    func go(s: String): Option<Int64> { return None }\n}\n",
        CodeLanguage.DART to "class Foo extends Bar { final int x = 1; }\n",
        CodeLanguage.SCALA to "object Foo { def go(x: Int): String = null }\n",
        CodeLanguage.RUBY to "class Foo\n  def go(x)\n    @y = \"s\" # c\n    nil\n  end\nend\n",
        CodeLanguage.PHP to "<?php\nnamespace App;\nfunction go(int \$x): ?string { \$y = TRUE; return null; }\n",
        CodeLanguage.LUA to "-- c\nlocal function go(x)\n  return tostring(x) .. \"s\"\nend\n",
        CodeLanguage.MARKUP to "<!DOCTYPE html>\n<!-- c -->\n<div class=\"a\" id='b'>text &amp; more</div>\n<?xml version=\"1.0\"?>\n<br/>\n",
        CodeLanguage.CSS to "@media (min-width: 600px) {\n  .a > b, #c:hover { color: #fff; font-size: 12px; background: rgb(1, 2, 3) !important; }\n}\n/* c */\n.b { gap: var(--space, 4px); }\n",
        CodeLanguage.SQL to "SELECT count(*), name FROM users WHERE id = 1 AND ok = TRUE -- c\n",
        CodeLanguage.DIFF to "diff --git a/x b/x\nindex 1..2 100644\n--- a/x\n+++ b/x\n@@ -1,2 +1,3 @@\n context\n-old\n+new\n\\ No newline at end of file\n",
        CodeLanguage.MAKE to "all: build\n.PHONY: all\nCC ?= gcc\n\t\$(CC) -o x x.c # link\ninclude x.mk\n",
    )

    @Test
    fun everyLanguageRestoresTheSourceVerbatim() {
        assertEquals(CodeLanguage.entries.toSet(), samples.keys, "每种语言都要有自己的语料")
        for (language in CodeLanguage.entries) {
            for (sample in nasty + samples.values) {
                val tokens = SyntaxHighlighter.tokens(sample, language)
                assertEquals(sample, tokens.joinToString("") { it.text }, "$language 逐字还原：${sample.take(40)}")
            }
        }
    }

    @Test
    fun linesDropNewlinesAndCarriageReturnsOnly() {
        for (language in CodeLanguage.entries) {
            for (sample in nasty + samples.values) {
                val rows = SyntaxHighlighter.lines(sample, language)
                assertEquals(sample.replace("\r", ""), rows.joinToString("\n") { row -> row.joinToString("") { it.text } }, "$language 按行还原：${sample.take(40)}")
            }
        }
        fun texts(rows: List<List<CodeToken>>) = rows.map { row -> row.map { it.text } }
        assertEquals(listOf(listOf("a"), listOf("b"), emptyList<String>()), texts(SyntaxHighlighter.lines("a\nb\n", CodeLanguage.PLAIN)))
        assertEquals(listOf(emptyList<String>()), texts(SyntaxHighlighter.lines("", CodeLanguage.PLAIN)))
    }

    @Test
    fun plainLanguageNeverColors() {
        for (sample in samples.values) {
            assertTrue(SyntaxHighlighter.tokens(sample, CodeLanguage.PLAIN).all { it.ink == CodeInk.Plain })
        }
    }

    @Test
    fun jsonKeysStringsNumbersAndLiteralsGetTheirOwnInk() {
        val code = samples.getValue(CodeLanguage.JSON)
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.JSON, "\"name\""))
        assertEquals(CodeInk.String, ink(code, CodeLanguage.JSON, "\"canopy\""))
        assertEquals(CodeInk.Literal, ink(code, CodeLanguage.JSON, "3"))
        assertEquals(CodeInk.Literal, ink(code, CodeLanguage.JSON, "true"))
        assertEquals(CodeInk.Literal, ink(code, CodeLanguage.JSON, "null"))
        assertEquals(CodeInk.Punctuation, ink(code, CodeLanguage.JSON, ":"))
        // 嵌套里的键、值里长得像键（后面不是冒号）的串
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.JSON, "\"a\""))
        assertEquals(CodeInk.String, ink(code, CodeLanguage.JSON, "\"x}\""))
        assertEquals(CodeInk.Comment, ink("// c\n{\"a\": 1}", CodeLanguage.JSON, "// c"))
    }

    @Test
    fun yamlKeysBlockScalarsAndComments() {
        val code = samples.getValue(CodeLanguage.YAML)
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.YAML, "name"))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.YAML, "version"))
        assertEquals(CodeInk.Literal, ink(code, CodeLanguage.YAML, "1.0"))
        assertEquals(CodeInk.Punctuation, ink(code, CodeLanguage.YAML, "-"))
        assertEquals(CodeInk.Tag, ink(code, CodeLanguage.YAML, "|"))
        assertEquals(CodeInk.String, ink(code, CodeLanguage.YAML, "echo hi"), "块标量的内容按字符串色")
        assertEquals(CodeInk.Comment, ink(code, CodeLanguage.YAML, "# comment"))
        assertEquals(CodeInk.Attribute, ink(code, CodeLanguage.YAML, "---"))
        assertEquals(CodeInk.Plain, ink(code, CodeLanguage.YAML, "two"), "流式集合里的纯量不是键")
        // 值里带冒号与井号的纯量整段是一个词：不拆成标点
        assertEquals(CodeInk.Plain, ink("image: registry:5000/app:latest # c", CodeLanguage.YAML, "registry:5000/app:latest"))
    }

    @Test
    fun tomlTablesKeysAndInlineStructures() {
        val code = samples.getValue(CodeLanguage.TOML)
        assertEquals(CodeInk.Type, ink(code, CodeLanguage.TOML, "package"))
        assertEquals(CodeInk.Type, ink(code, CodeLanguage.TOML, "deps.a"))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.TOML, "name"))
        assertEquals(CodeInk.String, ink(code, CodeLanguage.TOML, "\"x\""))
        assertEquals(CodeInk.Literal, ink(code, CodeLanguage.TOML, "0.1"))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.TOML, "a"), "行内表里的键")
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.TOML, "b.c"), "行内表里的点分键")
        assertEquals(CodeInk.Comment, ink(code, CodeLanguage.TOML, "# c"))
        assertEquals(CodeInk.Literal, ink("d = 2026-12-30T10:00:00Z", CodeLanguage.TOML, "2026-12-30T10:00:00Z"), "日期时间是数值色")
    }

    @Test
    fun iniSectionsKeysVariableReferencesAndComments() {
        val code = samples.getValue(CodeLanguage.INI)
        assertEquals(CodeInk.Type, ink(code, CodeLanguage.INI, "core"))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.INI, "key"))
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.INI, "export"))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.INI, "KEY"))
        assertEquals(CodeInk.String, ink(code, CodeLanguage.INI, "\"quoted value\""))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.INI, "\$HOME"))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.INI, "\$PATH"))
        assertEquals(CodeInk.Comment, ink(code, CodeLanguage.INI, "# comment"))
        assertEquals(CodeInk.Comment, ink(code, CodeLanguage.INI, "; other comment"))
        assertEquals(CodeInk.Literal, ink("DEBUG=true\nPORT=8080\nNAME=canopy", CodeLanguage.INI, "true"))
        assertEquals(CodeInk.Literal, ink("DEBUG=true\nPORT=8080\nNAME=canopy", CodeLanguage.INI, "8080"))
        assertEquals(CodeInk.Plain, ink("DEBUG=true\nPORT=8080\nNAME=canopy", CodeLanguage.INI, "canopy"))
    }

    @Test
    fun shellKeywordsCommandsVariablesFlagsAndComments() {
        val code = samples.getValue(CodeLanguage.SHELL)
        assertEquals(CodeInk.Comment, ink(code, CodeLanguage.SHELL, "#!/bin/bash"))
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.SHELL, "export"))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.SHELL, "FOO"))
        assertEquals(CodeInk.Punctuation, ink(code, CodeLanguage.SHELL, "="))
        assertEquals(CodeInk.Plain, ink(code, CodeLanguage.SHELL, "bar"))
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.SHELL, "if"))
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.SHELL, "["))
        assertEquals(CodeInk.Attribute, ink(code, CodeLanguage.SHELL, "-f"))
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.SHELL, "echo"), "内建命令按关键字色")
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.SHELL, "\$FOO"))
        assertEquals(CodeInk.Attribute, ink(code, CodeLanguage.SHELL, "--loud"))
        assertEquals(CodeInk.Function, ink(code, CodeLanguage.SHELL, "tee"), "管道后面的外部命令按函数色")
        assertEquals(CodeInk.Function, ink(code, CodeLanguage.SHELL, "./gradlew"), "&& 后面回到命令位")
        assertEquals(CodeInk.Plain, ink(code, CodeLanguage.SHELL, "client"))
        assertEquals(CodeInk.Plain, ink("$(CC) -o x", CodeLanguage.SHELL, "CC"), "$( 之后是变量名，不是命令")
    }

    @Test
    fun dockerfileDirectivesAndCommands() {
        val code = samples.getValue(CodeLanguage.DOCKERFILE)
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.DOCKERFILE, "FROM"))
        assertEquals(CodeInk.Plain, ink(code, CodeLanguage.DOCKERFILE, "node:20"))
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.DOCKERFILE, "RUN"))
        assertEquals(CodeInk.Function, ink(code, CodeLanguage.DOCKERFILE, "npm"), "RUN 后面是命令")
        assertEquals(CodeInk.Attribute, ink(code, CodeLanguage.DOCKERFILE, "--omit=dev"))
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.DOCKERFILE, "ENV"))
        assertEquals(CodeInk.Key, ink(code, CodeLanguage.DOCKERFILE, "NODE_ENV"))
        assertEquals(CodeInk.Keyword, ink(code, CodeLanguage.DOCKERFILE, "CMD"))
        assertEquals(CodeInk.String, ink(code, CodeLanguage.DOCKERFILE, "\"node\""))
    }

    @Test
    fun cFamilyKeywordsTypesFunctionsLiteralsAndComments() {
        val py = samples.getValue(CodeLanguage.PYTHON)
        assertEquals(CodeInk.Keyword, ink(py, CodeLanguage.PYTHON, "import"))
        assertEquals(CodeInk.Attribute, ink(py, CodeLanguage.PYTHON, "@dataclass"))
        assertEquals(CodeInk.Type, ink(py, CodeLanguage.PYTHON, "Point"), "class 后面是类型")
        assertEquals(CodeInk.Function, ink(py, CodeLanguage.PYTHON, "main"), "def 后面是函数")
        assertEquals(CodeInk.Function, ink(py, CodeLanguage.PYTHON, "print"), "跟着括号的内置函数")
        assertEquals(CodeInk.String, ink(py, CodeLanguage.PYTHON, "\"hi {args}\""))
        assertEquals(CodeInk.Comment, ink(py, CodeLanguage.PYTHON, "# note"))
        assertEquals(CodeInk.Literal, ink(py, CodeLanguage.PYTHON, "None"))

        val kt = samples.getValue(CodeLanguage.KOTLIN)
        assertEquals(CodeInk.Keyword, ink(kt, CodeLanguage.KOTLIN, "package"))
        assertEquals(CodeInk.Attribute, ink(kt, CodeLanguage.KOTLIN, "@Composable"))
        assertEquals(CodeInk.Keyword, ink(kt, CodeLanguage.KOTLIN, "fun"))
        assertEquals(CodeInk.Function, ink(kt, CodeLanguage.KOTLIN, "DocLine"))
        assertEquals(CodeInk.Type, ink(kt, CodeLanguage.KOTLIN, "AnnotatedString"), "大写开头的标识符是类型")
        assertEquals(CodeInk.Literal, ink(kt, CodeLanguage.KOTLIN, "0x1F"))
        assertEquals(CodeInk.Literal, ink(kt, CodeLanguage.KOTLIN, "2.5f"))
        assertEquals(CodeInk.String, ink(kt, CodeLanguage.KOTLIN, "\"\"\"raw \"str\"\"\""), "三引号原串整段是字符串")
        assertEquals(CodeInk.Comment, ink(kt, CodeLanguage.KOTLIN, "// c"))
        assertEquals(CodeInk.Keyword, ink(kt, CodeLanguage.KOTLIN, "is"))
        assertEquals(CodeInk.Type, ink(kt, CodeLanguage.KOTLIN, "Int"))

        val java = samples.getValue(CodeLanguage.JAVA)
        assertEquals(CodeInk.Type, ink(java, CodeLanguage.JAVA, "Foo"), "class 后面是类型")
        assertEquals(CodeInk.Type, ink(java, CodeLanguage.JAVA, "Bar"), "extends 后面是类型")
        assertEquals(CodeInk.Type, ink(java, CodeLanguage.JAVA, "ArrayList"), "new 后面是类型（不当成函数调用）")
        assertEquals(CodeInk.Type, ink(java, CodeLanguage.JAVA, "int"))
        assertEquals(CodeInk.Literal, ink(java, CodeLanguage.JAVA, "10L"))

        assertEquals(CodeInk.Type, ink(samples.getValue(CodeLanguage.C), CodeLanguage.C, "size_t"))
        assertEquals(CodeInk.Literal, ink(samples.getValue(CodeLanguage.SWIFT), CodeLanguage.SWIFT, "nil"))
        assertEquals(CodeInk.Type, ink(samples.getValue(CodeLanguage.TS), CodeLanguage.TS, "Bar"), "type 后面是类型")
        assertEquals(CodeInk.Type, ink(samples.getValue(CodeLanguage.TS), CodeLanguage.TS, "string"))
        assertEquals(CodeInk.Type, ink(samples.getValue(CodeLanguage.CANGJIE), CodeLanguage.CANGJIE, "Int64"))
        assertEquals(CodeInk.Literal, ink(samples.getValue(CodeLanguage.CANGJIE), CodeLanguage.CANGJIE, "None"))
    }

    @Test
    fun declarationHintsOnlyApplyToTheVeryNextWord() {
        val go = samples.getValue(CodeLanguage.GO)
        assertEquals(CodeInk.Type, ink(go, CodeLanguage.GO, "Handler"), "type 后面是类型")
        assertEquals(CodeInk.Plain, ink(go, CodeLanguage.GO, "w"), "func( 之后的参数名不是函数名")
        assertEquals(CodeInk.Function, ink(go, CodeLanguage.GO, "Println"))
        assertEquals(CodeInk.String, ink(go, CodeLanguage.GO, "`raw`"))
        val rs = samples.getValue(CodeLanguage.RUST)
        assertEquals(CodeInk.Keyword, ink(rs, CodeLanguage.RUST, "'a"), "生命周期不是没闭合的字符")
        assertEquals(CodeInk.Type, ink(rs, CodeLanguage.RUST, "u8"))
    }

    @Test
    fun markupCssSqlDiffAndMake() {
        val html = samples.getValue(CodeLanguage.MARKUP)
        assertEquals(CodeInk.Comment, ink(html, CodeLanguage.MARKUP, "<!-- c -->"))
        assertEquals(CodeInk.Keyword, ink(html, CodeLanguage.MARKUP, "<!DOCTYPE html>"))
        assertEquals(CodeInk.Tag, ink(html, CodeLanguage.MARKUP, "div"))
        assertEquals(CodeInk.Attribute, ink(html, CodeLanguage.MARKUP, "class"))
        assertEquals(CodeInk.String, ink(html, CodeLanguage.MARKUP, "\"a\""))
        assertEquals(CodeInk.Plain, ink(html, CodeLanguage.MARKUP, "text &amp; more"))
        assertEquals(CodeInk.Plain, ink("if a < b { }", CodeLanguage.MARKUP, "if a "), "比较符不是标签")

        val css = samples.getValue(CodeLanguage.CSS)
        assertEquals(CodeInk.Keyword, ink(css, CodeLanguage.CSS, "@media"))
        assertEquals(CodeInk.Key, ink(css, CodeLanguage.CSS, "color"))
        assertEquals(CodeInk.Literal, ink(css, CodeLanguage.CSS, "#fff"))
        assertEquals(CodeInk.Key, ink(css, CodeLanguage.CSS, "font-size"), "连字符属性名是一个词")
        assertEquals(CodeInk.Literal, ink(css, CodeLanguage.CSS, "12px"))
        assertEquals(CodeInk.Function, ink(css, CodeLanguage.CSS, "rgb"))
        assertEquals(CodeInk.Keyword, ink(css, CodeLanguage.CSS, "!important"))
        assertEquals(CodeInk.Attribute, ink(css, CodeLanguage.CSS, "--space"), "var() 里的自定义属性名")
        assertEquals(CodeInk.Tag, ink(css, CodeLanguage.CSS, ".a > b, #c:hover "), "嵌在 @media 里的选择器：伪类的冒号不当成声明")
        assertEquals(CodeInk.Comment, ink(css, CodeLanguage.CSS, "/* c */"))

        val sql = samples.getValue(CodeLanguage.SQL)
        assertEquals(CodeInk.Keyword, ink(sql, CodeLanguage.SQL, "SELECT"), "SQL 不分大小写")
        assertEquals(CodeInk.Function, ink(sql, CodeLanguage.SQL, "count"))
        assertEquals(CodeInk.Literal, ink(sql, CodeLanguage.SQL, "TRUE"))
        assertEquals(CodeInk.Comment, ink(sql, CodeLanguage.SQL, "-- c"))

        val diff = samples.getValue(CodeLanguage.DIFF)
        assertEquals(CodeInk.Comment, ink(diff, CodeLanguage.DIFF, "--- a/x"))
        assertEquals(CodeInk.Tag, ink(diff, CodeLanguage.DIFF, "@@ -1,2 +1,3 @@"))
        assertEquals(CodeInk.Plain, ink(diff, CodeLanguage.DIFF, " context"))
        assertEquals(CodeInk.Removed, ink(diff, CodeLanguage.DIFF, "-old"))
        assertEquals(CodeInk.Added, ink(diff, CodeLanguage.DIFF, "+new"))

        val make = samples.getValue(CodeLanguage.MAKE)
        assertEquals(CodeInk.Key, ink(make, CodeLanguage.MAKE, ".PHONY"), "目标是键")
        assertEquals(CodeInk.Key, ink(make, CodeLanguage.MAKE, "CC"), "变量是键")
        assertEquals(CodeInk.Punctuation, ink(make, CodeLanguage.MAKE, "?="))
        assertEquals(CodeInk.Keyword, ink(make, CodeLanguage.MAKE, "include"))
        assertEquals(CodeInk.Comment, ink(make, CodeLanguage.MAKE, "# link"))
        assertEquals(CodeInk.Attribute, ink(make, CodeLanguage.MAKE, "-o"), "配方行按 shell 规则：选项是 Attribute")
    }

    @Test
    fun fenceInfoAndFileNamesResolveToLanguages() {
        assertEquals(CodeLanguage.PLAIN, SyntaxHighlighter.languageFor(null))
        assertEquals(CodeLanguage.PLAIN, SyntaxHighlighter.languageFor(""))
        assertEquals(CodeLanguage.PLAIN, SyntaxHighlighter.languageFor("mermaid"))
        assertEquals(CodeLanguage.JSON, SyntaxHighlighter.languageFor("JSON"))
        assertEquals(CodeLanguage.JS, SyntaxHighlighter.languageFor("js title=\"x.js\""))
        assertEquals(CodeLanguage.JS, SyntaxHighlighter.languageFor("js{:highlight}"))
        assertEquals(CodeLanguage.CPP, SyntaxHighlighter.languageFor("c++"))
        assertEquals(CodeLanguage.CSHARP, SyntaxHighlighter.languageFor("C#"))
        assertEquals(CodeLanguage.SHELL, SyntaxHighlighter.languageFor("sh;bash"))
        assertEquals(CodeLanguage.YAML, SyntaxHighlighter.languageFor("yml "))
        assertEquals(CodeLanguage.SHELL, SyntaxHighlighter.languageFor("shell-session"))

        assertEquals(FileFormat.MARKDOWN, FileFormats.of(null))
        assertEquals(FileFormat.MARKDOWN, FileFormats.of("README.md"))
        assertEquals(FileFormat.MARKDOWN, FileFormats.of("docs/AGENTS.MD"))
        assertEquals(FileFormat.CSV, FileFormats.of("a/b.csv"))
        assertEquals(FileFormat.CSV, FileFormats.of("x.tsv"))
        assertEquals(FileFormat.CODE, FileFormats.of("conf.yml"))

        assertEquals(CodeLanguage.JSON, FileFormats.languageOf("conf/app.json"))
        assertEquals(CodeLanguage.YAML, FileFormats.languageOf("a.YML"))
        assertEquals(CodeLanguage.INI, FileFormats.languageOf(".env"))
        assertEquals(CodeLanguage.INI, FileFormats.languageOf(".env.local"))
        assertEquals(CodeLanguage.INI, FileFormats.languageOf(".gitignore"))
        assertEquals(CodeLanguage.SHELL, FileFormats.languageOf(".bashrc"))
        assertEquals(CodeLanguage.DOCKERFILE, FileFormats.languageOf("Dockerfile"))
        assertEquals(CodeLanguage.DOCKERFILE, FileFormats.languageOf("web.Dockerfile"))
        assertEquals(CodeLanguage.MAKE, FileFormats.languageOf("Makefile"))
        assertEquals(CodeLanguage.CANGJIE, FileFormats.languageOf("kernel/git.cj"))
        assertEquals(CodeLanguage.PLAIN, FileFormats.languageOf("notes.txt"))
        assertEquals(CodeLanguage.PLAIN, FileFormats.languageOf("image.png"))
        assertEquals(CodeLanguage.PLAIN, FileFormats.languageOf(null))
    }

    @Test
    fun codeChunksGroupBandsAndCapTheirLength() {
        fun line(s: String, ink: CodeInk) = listOf(CodeToken(s, ink))
        val chunks = chunkCode(listOf(line(" a", CodeInk.Plain), line("+b", CodeInk.Added), line("+c", CodeInk.Added), line(" d", CodeInk.Plain), line("-e", CodeInk.Removed)))
        assertEquals(listOf(null, CodeInk.Added, null, CodeInk.Removed), chunks.map { it.band })
        assertEquals(listOf(1, 2, 1, 1), chunks.map { it.lines.size })
        val long = chunkCode(List(401) { line("x", CodeInk.Plain) })
        assertEquals(listOf(200, 200, 1), long.map { it.lines.size })
        val addedText = chunkText(chunks[1])
        assertEquals("+b\n+c", addedText.text, "词的文字原样保留（含 diff 的 +/- 标记）")
        assertEquals(2, addedText.spanStyles.size)
        assertTrue(addedText.spanStyles.all { it.item.color == RichInks.code(CodeInk.Added) })
        assertTrue(chunkText(chunks[0]).spanStyles.isEmpty(), "Plain 不加样式段")
    }

    @Test
    fun csvParsesQuotesEmbeddedSeparatorsAndReportsTruncation() {
        val table = parseCsv("a,b\n\"x, y\",\"he said \"\"hi\"\"\"\n\n3,4\r\n", ',')
        assertEquals(listOf(listOf("a", "b"), listOf("x, y", "he said \"hi\""), listOf("3", "4")), table.rows)
        assertTrue(!table.truncated)
        val quoteInField = parseCsv("say \"yes\"\n", ',')
        assertEquals(listOf(listOf("say \"yes\"")), quoteInField.rows, "字段中间的引号是普通字符")
        val multi = parseCsv("a\n\"l1\nl2\"\n", ',')
        assertEquals(listOf(listOf("a"), listOf("l1\nl2")), multi.rows, "引号字段里的换行是内容")
        // 首行是表头：正文 30 行 = 前 31 行；第 32 行在就报截断
        val cut = parseCsv((1..32).joinToString("\n") { "$it,x" } + "\n", ',', maxRows = 30)
        assertTrue(cut.truncated)
        assertEquals(31, cut.rows.size, "表头 + 30 行正文")
        assertEquals("31", cut.rows.last().first())
        val exact = parseCsv((1..31).joinToString("\n") { "$it,x" } + "\n", ',', maxRows = 30)
        assertTrue(!exact.truncated, "正好到上限、后面只有空白不算截断")
        assertEquals(31, exact.rows.size)
        val blankTail = parseCsv((1..31).joinToString("\n") { "$it,x" } + "\n\n\n", ',', maxRows = 30)
        assertTrue(!blankTail.truncated)
        assertEquals(';', FileFormats.csvDelimiter("x.csv", "a;b;c"))
        assertEquals(',', FileFormats.csvDelimiter("x.csv", "a,b;c"))
        assertEquals('\t', FileFormats.csvDelimiter("x.tsv", "a,b"))
    }
}

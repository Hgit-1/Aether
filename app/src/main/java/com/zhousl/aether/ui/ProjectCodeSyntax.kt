package com.zhousl.aether.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SyntaxCharLimit = 65_536
private const val SyntaxSpanLimit = 8_192

internal enum class ProjectCodeDialect {
    Kotlin, Java, JavaScript, TypeScript, Python, Ruby, Php, Rust, Go, C, Cpp, Csharp, Swift,
    Shell, PowerShell, Sql, Yaml, Toml, Json, Jsonc, Xml, Html, Css, Scss, Lua, Dart, Scala,
    Groovy, R, Perl, Elixir, Erlang, Haskell, Zig, Nix, Terraform, Cmake, Make, Docker, Ini,
    Markdown, Proto, Graphql, Vue,
}

private val dialectByExtension = buildMap {
    fun aliases(dialect: ProjectCodeDialect, names: String) {
        names.split(' ').forEach { put(it, dialect) }
    }
    aliases(ProjectCodeDialect.Kotlin, "kt kts")
    aliases(ProjectCodeDialect.Java, "java")
    aliases(ProjectCodeDialect.JavaScript, "js jsx mjs cjs")
    aliases(ProjectCodeDialect.TypeScript, "ts tsx mts cts")
    aliases(ProjectCodeDialect.Python, "py pyi pyw")
    aliases(ProjectCodeDialect.Ruby, "rb rake gemspec")
    aliases(ProjectCodeDialect.Php, "php phtml")
    aliases(ProjectCodeDialect.Rust, "rs")
    aliases(ProjectCodeDialect.Go, "go")
    aliases(ProjectCodeDialect.C, "c")
    aliases(ProjectCodeDialect.Cpp, "h hh hpp hxx cc cpp cxx ino")
    aliases(ProjectCodeDialect.Csharp, "cs csx")
    aliases(ProjectCodeDialect.Swift, "swift")
    aliases(ProjectCodeDialect.Shell, "sh bash zsh ksh fish")
    aliases(ProjectCodeDialect.PowerShell, "ps1 psm1 psd1")
    aliases(ProjectCodeDialect.Sql, "sql")
    aliases(ProjectCodeDialect.Yaml, "yaml yml")
    aliases(ProjectCodeDialect.Toml, "toml")
    aliases(ProjectCodeDialect.Json, "json ipynb")
    aliases(ProjectCodeDialect.Jsonc, "jsonc")
    aliases(ProjectCodeDialect.Xml, "xml svg xhtml plist xaml csproj fsproj props targets")
    aliases(ProjectCodeDialect.Html, "html htm")
    aliases(ProjectCodeDialect.Css, "css")
    aliases(ProjectCodeDialect.Scss, "scss less")
    aliases(ProjectCodeDialect.Lua, "lua")
    aliases(ProjectCodeDialect.Dart, "dart")
    aliases(ProjectCodeDialect.Scala, "scala sc")
    aliases(ProjectCodeDialect.Groovy, "groovy gradle gvy")
    aliases(ProjectCodeDialect.R, "r")
    aliases(ProjectCodeDialect.Perl, "pl pm")
    aliases(ProjectCodeDialect.Elixir, "ex exs")
    aliases(ProjectCodeDialect.Erlang, "erl hrl")
    aliases(ProjectCodeDialect.Haskell, "hs")
    aliases(ProjectCodeDialect.Zig, "zig")
    aliases(ProjectCodeDialect.Nix, "nix")
    aliases(ProjectCodeDialect.Terraform, "tf hcl tfvars")
    aliases(ProjectCodeDialect.Cmake, "cmake")
    aliases(ProjectCodeDialect.Make, "mk")
    aliases(ProjectCodeDialect.Docker, "dockerfile containerfile")
    aliases(ProjectCodeDialect.Ini, "ini cfg conf properties editorconfig env gitconfig")
    aliases(ProjectCodeDialect.Markdown, "md markdown")
    aliases(ProjectCodeDialect.Proto, "proto")
    aliases(ProjectCodeDialect.Graphql, "graphql gql graphqls")
    aliases(ProjectCodeDialect.Vue, "vue svelte")
}

internal fun projectCodeDialect(path: String): ProjectCodeDialect? {
    val name = path.substringAfterLast('/').substringAfterLast('\\').lowercase()
    return when (name) {
        "dockerfile", "containerfile" -> ProjectCodeDialect.Docker
        "makefile", "gnumakefile" -> ProjectCodeDialect.Make
        "cmakelists.txt" -> ProjectCodeDialect.Cmake
        "gemfile", "rakefile", "podfile" -> ProjectCodeDialect.Ruby
        "gradlew", ".bashrc", ".bash_profile", ".zshrc", ".zprofile", ".profile" -> ProjectCodeDialect.Shell
        "justfile", "taskfile" -> ProjectCodeDialect.Make
        ".env", ".gitconfig", ".editorconfig", ".gitmodules" -> ProjectCodeDialect.Ini
        else -> when {
            name.startsWith("dockerfile.") || name.startsWith("containerfile.") -> ProjectCodeDialect.Docker
            name.startsWith(".env.") -> ProjectCodeDialect.Ini
            name == "tsconfig.json" || name == "jsconfig.json" || name.endsWith(".code-workspace") -> ProjectCodeDialect.Jsonc
            else -> dialectByExtension[name.substringAfterLast('.', "")]
        }
    }
}

internal enum class ProjectSyntaxToken { Keyword, Type, StringLiteral, Number, Comment, FunctionName, Property, Tag, Meta }
internal data class ProjectSyntaxSpan(val token: ProjectSyntaxToken, val start: Int, val endExclusive: Int)

private val commonKeywords = words(
    "if else elif elsif then unless when where match switch case default do done fi for foreach in while until repeat " +
        "break continue return yield throw try catch except finally rescue ensure loop goto new typeof instanceof " +
        "is as let var val const mut global local static final volatile abstract sealed public private internal " +
        "protected override open virtual inline unsafe async await awaitable suspend fun func function def fn " +
        "class interface struct enum record protocol trait impl extend extends implements import export package " +
        "module namespace using use include require from typedef type alias extern goto union with of self super this " +
        "true false null nil none undefined NaN Infinity pass assert delete defer select map chan go range lock " +
        "puts vararg infix operator init object extension dynamic explicit implicit sizeof constexpr auto",
)
private val commonTypes = words(
    "string boolean number bigint symbol unknown never void double char byte short int long float bool " +
        "String Boolean Char Byte Short Int Long Float Double Unit Nothing Any Object Integer Number BigInteger " +
        "Result List Map Set Array Vec Option Optional Promise Dict Tuple Collection Comparable Iterable IOException " +
        "u8 u16 u32 u64 u128 isize usize i8 i16 i32 i64 i128 f32 f64 uint int8 int16 int32 int64 uint8 uint16 uint32 uint64",
)
private val sqlKeywords = words(
    "select from where having join inner left right outer full cross natural on as group by order asc desc " +
        "insert into values update set delete truncate create alter drop table index database view with recursive " +
        "union intersect except all distinct case when then else end over partition rows range between exists " +
        "in is null true false not and or like ilike limit offset fetch using returning begin commit rollback",
)
private val sqlTypes = words("text char varchar integer bigint boolean numeric decimal real double date time timestamp json jsonb blob")
private val configLiterals = words("true false null yes no on off inf nan")
private val extraKeywords = mapOf(
    ProjectCodeDialect.Kotlin to words("actual annotation by companion constructor crossinline data delegate expect external get lateinit noinline out reified sealed set tailrec typealias value"),
    ProjectCodeDialect.JavaScript to words("debugger console arguments globalThis get set"),
    ProjectCodeDialect.TypeScript to words("declare satisfies readonly keyof asserts infer intrinsic implements"),
    ProjectCodeDialect.Python to words("None True False and or not nonlocal del lambda assert"),
    ProjectCodeDialect.Rust to words("crate dyn move ref pub mod macro_rules Sized"),
    ProjectCodeDialect.Go to words("make panic recover fallthrough"),
    ProjectCodeDialect.Csharp to words("checked unchecked decimal nullable fixed params var nameof stackalloc add remove"),
    ProjectCodeDialect.Swift to words("guard associatedtype deinit fileprivate inout lazy some any weak unowned"),
    ProjectCodeDialect.Shell to words("export source unset test echo alias"),
    ProjectCodeDialect.Docker to words("from run cmd entrypoint workdir env copy add expose label shell user volume arg onbuild stopsignal healthcheck as"),
    ProjectCodeDialect.Cmake to words("project cmake_minimum_required add_library add_executable target_link_libraries target_include_directories endif endforeach endfunction find_package set"),
    ProjectCodeDialect.Graphql to words("schema query mutation subscription fragment directive scalar input type extend enum interface union implements"),
    ProjectCodeDialect.Proto to words("syntax message optional required repeated reserved oneof service rpc returns option"),
    ProjectCodeDialect.Terraform to words("resource variable terraform provider output data locals module"),
    ProjectCodeDialect.Haskell to words("deriving qualified hiding data newtype mdo then else undef family forall"),
    ProjectCodeDialect.Elixir to words("defmodule defp defmacro receive cond end quote unquote"),
)
private fun words(value: String): Set<String> = value.split(' ').toSet()

private val hashComments = setOf(
    ProjectCodeDialect.Python, ProjectCodeDialect.Ruby, ProjectCodeDialect.Shell, ProjectCodeDialect.PowerShell,
    ProjectCodeDialect.Php, ProjectCodeDialect.Yaml, ProjectCodeDialect.Toml, ProjectCodeDialect.R, ProjectCodeDialect.Perl,
    ProjectCodeDialect.Elixir, ProjectCodeDialect.Nix, ProjectCodeDialect.Terraform, ProjectCodeDialect.Cmake,
    ProjectCodeDialect.Make, ProjectCodeDialect.Docker, ProjectCodeDialect.Ini, ProjectCodeDialect.Graphql,
)
private val sqlLineComments = setOf(ProjectCodeDialect.Sql, ProjectCodeDialect.Lua, ProjectCodeDialect.Haskell)
private val markup = setOf(ProjectCodeDialect.Html, ProjectCodeDialect.Xml, ProjectCodeDialect.Vue)
private val css = setOf(ProjectCodeDialect.Css, ProjectCodeDialect.Scss)
private val config = setOf(ProjectCodeDialect.Json, ProjectCodeDialect.Jsonc, ProjectCodeDialect.Yaml, ProjectCodeDialect.Toml, ProjectCodeDialect.Ini)
private val slashCode = setOf(
    ProjectCodeDialect.Kotlin, ProjectCodeDialect.Java, ProjectCodeDialect.JavaScript, ProjectCodeDialect.TypeScript,
    ProjectCodeDialect.Php, ProjectCodeDialect.Rust, ProjectCodeDialect.Go, ProjectCodeDialect.C, ProjectCodeDialect.Cpp,
    ProjectCodeDialect.Csharp, ProjectCodeDialect.Swift, ProjectCodeDialect.Jsonc, ProjectCodeDialect.Scss,
    ProjectCodeDialect.Dart, ProjectCodeDialect.Scala, ProjectCodeDialect.Groovy, ProjectCodeDialect.Terraform,
    ProjectCodeDialect.Zig, ProjectCodeDialect.Proto,
)
private val multilineTriples = setOf(
    ProjectCodeDialect.Python, ProjectCodeDialect.Kotlin, ProjectCodeDialect.Java, ProjectCodeDialect.Swift,
    ProjectCodeDialect.Dart, ProjectCodeDialect.Scala, ProjectCodeDialect.Groovy, ProjectCodeDialect.Toml, ProjectCodeDialect.Graphql,
)

private class ProjectLineLexer(private val dialect: ProjectCodeDialect) {
    private var closing: String? = null
    private var closingToken = ProjectSyntaxToken.Comment
    private var inTag = false
    private var expectsTag = false
    private val isMarkup = dialect in markup
    private val isCss = dialect in css
    private val isConfig = dialect in config

    fun scan(line: String, remainingSpans: Int): List<ProjectSyntaxSpan> {
        val output = mutableListOf<ProjectSyntaxSpan>()
        var i = 0
        fun token(kind: ProjectSyntaxToken, start: Int, end: Int) {
            if (start < end && output.size < remainingSpans) output.add(ProjectSyntaxSpan(kind, start, end))
        }
        fun multiline(open: String, end: String, kind: ProjectSyntaxToken) {
            val start = i
            val endIndex = line.indexOf(end, i + open.length)
            if (endIndex == -1) {
                closing = end
                closingToken = kind
                i = line.length
            } else i = endIndex + end.length
            token(kind, start, i)
        }
        val head = line.indexOfFirst { !it.isWhitespace() }
        if (closing == null && dialect == ProjectCodeDialect.Markdown && head >= 0) {
            if (line[head] == '#' || line[head] == '>' || line[head].code == 96) {
                token(ProjectSyntaxToken.Meta, head, line.length)
                return output
            }
        }
        while (i < line.length) {
            closing?.let { delimiter ->
                val end = line.indexOf(delimiter, i)
                val boundary = if (end == -1) line.length else end + delimiter.length
                token(closingToken, i, boundary)
                i = boundary
                if (end != -1) closing = null
            }
            if (i >= line.length) break
            val start = i
            val ch = line[i]
            when {
                ch.isWhitespace() -> i++
                isMarkup && line.startsWith("<!--", i) -> multiline("<!--", "-->", ProjectSyntaxToken.Comment)
                isMarkup && line.startsWith("<![CDATA[", i) -> multiline("<![CDATA[", "]]>", ProjectSyntaxToken.StringLiteral)
                dialect == ProjectCodeDialect.Lua && line.startsWith("--[[", i) -> multiline("--[[", "]]", ProjectSyntaxToken.Comment)
                dialect == ProjectCodeDialect.Haskell && line.startsWith("{-", i) -> multiline("{-", "-}", ProjectSyntaxToken.Comment)
                dialect == ProjectCodeDialect.PowerShell && line.startsWith("<#", i) -> multiline("<#", "#>", ProjectSyntaxToken.Comment)
                (dialect in slashCode || isCss || dialect == ProjectCodeDialect.Sql) && line.startsWith("/*", i) ->
                    multiline("/*", "*/", ProjectSyntaxToken.Comment)
                (ch == '#' && dialect in hashComments && (i == head || dialect !in setOf(ProjectCodeDialect.Shell, ProjectCodeDialect.Make) || (i > 0 && line[i-1].isWhitespace()))) ||
                    (dialect == ProjectCodeDialect.Ini && (ch == ';' || ch == '!') && i == head) ||
                    (dialect == ProjectCodeDialect.Erlang && ch == '%') ||
                    (dialect in slashCode && line.startsWith("//", i)) ||
                    (dialect in sqlLineComments && line.startsWith("--", i)) -> {
                    token(ProjectSyntaxToken.Comment, i, line.length)
                    break
                }
                dialect in multilineTriples && (line.startsWith("\"\"\"", i) || line.startsWith("'''", i)) -> {
                    val delimiter = line.substring(i, i + 3)
                    multiline(delimiter, delimiter, ProjectSyntaxToken.StringLiteral)
                }
                ch.code == 96 && dialect in setOf(ProjectCodeDialect.Go, ProjectCodeDialect.JavaScript, ProjectCodeDialect.TypeScript) ->
                    multiline(ch.toString(), ch.toString(), ProjectSyntaxToken.StringLiteral)
                isMarkup && ch == '<' -> {
                    inTag = true; expectsTag = true
                    i++
                    if (line.getOrNull(i) in listOf('/', '!', '?')) i++
                    token(ProjectSyntaxToken.Tag, start, i)
                }
                isMarkup && ch == '>' && inTag -> {
                    inTag = false; expectsTag = false
                    token(ProjectSyntaxToken.Tag, i, i + 1)
                    i++
                }
                isMarkup && !inTag -> i++
                ch == '"' || ch == '\'' || (ch.code == 96 && dialect == ProjectCodeDialect.Markdown) -> {
                    i++
                    while (i < line.length) {
                        val next = line[i++]
                        if (next == '\\') {
                            if (i < line.length) i++
                        } else if (next == ch) {
                            if (dialect == ProjectCodeDialect.Sql && line.getOrNull(i) == ch) i++ else break
                        }
                    }
                    val after = nextNonSpace(line, i)
                    token(
                        if (dialect in setOf(ProjectCodeDialect.Json, ProjectCodeDialect.Jsonc) && after == ':') ProjectSyntaxToken.Property
                        else ProjectSyntaxToken.StringLiteral,
                        start, i,
                    )
                }
                ch.isDigit() || ch == '.' && line.getOrNull(i + 1)?.isDigit() == true -> {
                    i++
                    while (i < line.length) {
                        val next = line[i]
                        if (next.isLetterOrDigit() || next in "._" || (next in "+-" && line[i - 1] in "eEpP")) i++ else break
                    }
                    token(ProjectSyntaxToken.Number, start, i)
                }
                ch == '#' && i == head && dialect in setOf(ProjectCodeDialect.C, ProjectCodeDialect.Cpp, ProjectCodeDialect.Csharp) -> {
                    i++
                    while (i < line.length && line[i].isWhitespace()) i++
                    while (i < line.length && line[i].isLetter()) i++
                    token(ProjectSyntaxToken.Meta, start, i)
                }
                ch == '@' && !isMarkup && !isConfig -> {
                    i++
                    while (i < line.length && line[i].isCodeWord()) i++
                    token(ProjectSyntaxToken.Meta, start, i)
                }
                ch.isCodeWord() || (isCss && ch == '-') -> {
                    i++
                    while (i < line.length && (line[i].isCodeWord() || ((isMarkup || isCss || isConfig) && line[i] == '-' || isMarkup && line[i] == ':'))) i++
                    val word = line.substring(start, i)
                    val after = nextNonSpace(line, i)
                    val kind = when {
                        isMarkup && expectsTag -> ProjectSyntaxToken.Tag.also { expectsTag = false }
                        isMarkup && inTag -> ProjectSyntaxToken.Property
                        isCss && after == ':' -> ProjectSyntaxToken.Property
                        isConfig && (after == ':' || after == '=') -> ProjectSyntaxToken.Property
                        dialect == ProjectCodeDialect.Sql && word.lowercase() in sqlKeywords -> ProjectSyntaxToken.Keyword
                        dialect == ProjectCodeDialect.Sql && word.lowercase() in sqlTypes -> ProjectSyntaxToken.Type
                        isConfig && word.lowercase() in configLiterals -> ProjectSyntaxToken.Keyword
                        dialect == ProjectCodeDialect.Docker && word.lowercase() in extraKeywords[dialect].orEmpty() -> ProjectSyntaxToken.Keyword
                        !isConfig && !isCss && (word in commonKeywords || word in extraKeywords[dialect].orEmpty()) -> ProjectSyntaxToken.Keyword
                        !isConfig && !isCss && word in commonTypes -> ProjectSyntaxToken.Type
                        !isConfig && after == '(' -> ProjectSyntaxToken.FunctionName
                        else -> null
                    }
                    if (kind != null) token(kind, start, i)
                }
                else -> i++
            }
        }
        return output
    }
}
private fun Char.isCodeWord(): Boolean = isLetterOrDigit() || this == '_' || code == 36
private fun nextNonSpace(line: String, offset: Int): Char? {
    var i = offset
    while (i < line.length && line[i].isWhitespace()) i++
    return line.getOrNull(i)
}

internal fun projectSyntaxSpans(dialect: ProjectCodeDialect?, lines: List<String>): List<List<ProjectSyntaxSpan>> {
    if (dialect == null) return List(lines.size) { emptyList() }
    val lexer = ProjectLineLexer(dialect)
    var chars = SyntaxCharLimit
    var spans = SyntaxSpanLimit
    // Once work is exhausted, leave remaining lines plain rather than changing text or skipping lines.
    return lines.map { line ->
        if (chars <= 0 || spans <= 0 || line.length >= chars) {
            chars = 0
            emptyList()
        } else {
            chars -= line.length + 1
            lexer.scan(line, spans).also { spans -= it.size }
        }
    }
}

private fun projectSyntaxColor(token: ProjectSyntaxToken, dark: Boolean): Color = when (token) {
    ProjectSyntaxToken.Keyword -> if (dark) Color(0xFFC586C0) else Color(0xFF0000C8)
    ProjectSyntaxToken.Type -> if (dark) Color(0xFF4EC9B0) else Color(0xFF267466)
    ProjectSyntaxToken.StringLiteral -> if (dark) Color(0xFFCE9178) else Color(0xFFA31515)
    ProjectSyntaxToken.Number -> if (dark) Color(0xFFB5CEA8) else Color(0xFF176B50)
    ProjectSyntaxToken.Comment -> if (dark) Color(0xFF8CB56D) else Color(0xFF416E39)
    ProjectSyntaxToken.FunctionName -> if (dark) Color(0xFFDCDCAA) else Color(0xFF795E26)
    ProjectSyntaxToken.Property -> if (dark) Color(0xFF9CDCFE) else Color(0xFF075589)
    ProjectSyntaxToken.Tag -> if (dark) Color(0xFF75B9ED) else Color(0xFF783249)
    ProjectSyntaxToken.Meta -> if (dark) Color(0xFFCBB0EE) else Color(0xFF6F3584)
}

@Composable
internal fun rememberProjectHighlightedLines(path: String, lines: List<String>): List<AnnotatedString> {
    val dialect = remember(path) { projectCodeDialect(path) }
    val dark = MaterialTheme.colorScheme.surface.luminance() < 0.42f
    val plain = remember(lines) { lines.map { AnnotatedString(it) } }
    var result by remember(dialect, dark, lines) { mutableStateOf(plain) }
    LaunchedEffect(dialect, dark, lines) {
        if (dialect == null) return@LaunchedEffect
        result = withContext(Dispatchers.Default) {
            val spans = projectSyntaxSpans(dialect, lines)
            lines.mapIndexed { i, line ->
                if (spans[i].isEmpty()) plain[i]
                else buildAnnotatedString {
                    append(line)
                    spans[i].forEach { span ->
                        addStyle(SpanStyle(color = projectSyntaxColor(span.token, dark)), span.start, span.endExclusive)
                    }
                }
            }
        }
    }
    return result
}

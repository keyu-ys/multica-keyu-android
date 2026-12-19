package com.mtk.keyu

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import java.time.Instant

/**
 * 面向用户的精炼思考与过程节点：
 * - 不报底层文件名、命令参数、JSON 或日志；
 * - 优先使用模型在工具间吐出的中文阶段旁白与语义化关键转折；
 * - 连续查读/检索/修改按阶段归并升级（如「查阅了 5 处逻辑」「修改了 2 处代码」）；
 * - 明确区分「自己在推进」「等待外部返回」「长时间静默等待」与「正在整理回复」。
 */
data class ThinkingNode(
    val title: String,
    val detail: String = "",
    val isThinking: Boolean = true,
)

enum class ThinkingPhaseKind {
    STARTING,
    ACTIVE,
    WAITING_EXT,
    SILENT_WAIT,
    WRAPPING_UP,
}

data class LiveThinkingDigest(
    val stageLabel: String,
    val isStatic: Boolean,
    val nodes: List<ThinkingNode>,
    val streamingAnswer: String,
    val phaseKind: ThinkingPhaseKind = ThinkingPhaseKind.ACTIVE,
    val lastEventAtMs: Long? = null,
    val waitingHintLabel: String? = null,
    val hasEvents: Boolean = false,
    val liveTokPerSec: Int? = null,
)

private data class CoalescedTaskItem(
    val seq: Int,
    val type: String,
    val tool: String,
    val content: String,
    val summary: String,
    val target: String,
    val command: String,
    val createdAtMs: Long? = null,
)

private enum class ToolKind { READ, SEARCH, WEB_SEARCH, EDIT, WRITE, COMMAND, COLLAB, OTHER }

private fun classifyTool(tool: String): ToolKind {
    val k = tool.trim().lowercase()
    return when {
        k == "write" || k == "write_file" || k == "write_to_file" -> ToolKind.WRITE
        k.contains("edit") || k.contains("patch") || k.contains("replace") -> ToolKind.EDIT
        k.contains("web") || k.contains("url") || k.contains("fetch") || k.contains("browser") -> ToolKind.WEB_SEARCH
        k.contains("grep") || k.contains("search") -> ToolKind.SEARCH
        k.contains("read") || k.contains("view") || k.contains("glob") || k.contains("list") || k.contains("find") -> ToolKind.READ
        k.contains("cmd") || k.contains("command") || k.contains("bash") || k.contains("exec") || k.contains("shell") || k.contains("terminal") -> ToolKind.COMMAND
        k.contains("subagent") || k.contains("workflow") || k == "task" || k == "agent" || k == "send_message" || k == "manage_subagents" -> ToolKind.COLLAB
        else -> ToolKind.OTHER
    }
}

private val CJK_RE = Regex("[\\u4e00-\\u9fff]")
private val BOLD_HEADING_LINE_RE = Regex("^\\s*(?:[-*•]\\s*)?\\*\\*([^*\\n]{2,72})\\*\\*(?:\\s*[:：]\\s*(.*))?$")
private val MD_HEADING_RE = Regex("^\\s*#{1,4}\\s+(.{2,72})$")
private val INLINE_BOLD_START_RE = Regex("^\\s*\\*\\*([^*\\n]{3,60})\\*\\*(?:\\s*[:：]?\\s*(.*))?", RegexOption.DOT_MATCHES_ALL)
private val FILE_PATH_TOKEN_RE = Regex(
    """(?:(?:[A-Za-z0-9_.\-]+/)+[A-Za-z0-9_.\-]+|[A-Za-z0-9_.\-]+)\.(?:kt|kts|java|ts|tsx|js|jsx|mjs|cjs|py|go|rs|swift|dart|md|xml|json|yml|yaml|toml|sh|html|css|scss|sql|gradle|apk|ipa|hap|png|jpg|jpeg|webp|svg|log|txt)\b""",
    RegexOption.IGNORE_CASE
)
private val LINE_REF_RE = Regex("""(?:第\s*\d+(?:\s*[-–~]\s*\d+)?\s*行|\bL\d+(?:-L?\d+)?\b|:\d+(?::\d+)?\b)""")
private val FILLER_LINE_RE = Regex(
    """^(?:嗯|好|好的|行|收到|明白|ok|okay|hmm|alright|sure|got it|let me see|let's see|let me check|one moment)[,.，。!！?？…\s]*$""",
    RegexOption.IGNORE_CASE
)
private val PIVOT_ZH_RE = Regex(
    """(定位|发现|原因|根因|原来|问题在于|关键在于|决定|改为|开始修改|修改完成|改完|已修改|已修复|编译通过|构建通过|打包|装机|安装完成|验证通过|已验证|核验|等子任务|等待.*返回|等待.*完成|收尾|整理结论|汇总)"""
)
private val PIVOT_EN_RE = Regex(
    """\b(root cause|found the|turns out|the issue is|actually,|now i'll|next i'll|fixed|ready to|build succeeded|tests pass|waiting for|delegat)\b""",
    RegexOption.IGNORE_CASE
)
private val LIVE_NARRATION_CUE_RE = Regex(
    """^(?:我先|先|接下来|现在|目前|正在|马上|稍等|等待|等|开始|已定位|已发现|已找到|已修改|已修复|已核验|已验证|刚|让我|再|继续|补充|确认|核对|排查|检查|梳理|编译|打包|构建|安装|测试|let me|i'll|i will|now i|checking|looking|inspecting|reading|searching|updating|editing|fixing|building|compiling|installing|running|testing|verifying|waiting for|found |located )""",
    RegexOption.IGNORE_CASE
)
private val WAITING_EXT_TEXT_RE = Regex(
    """(等待.{0,12}(?:完成|返回|结果|结束|构建|编译|测试|安装|子任务|唤醒|重试|空闲)|等(?:构建|编译|打包|测试|验证|子任务|后台|命令)|waiting for\b.{0,32}(?:finish|complete|return|build|test|subagent|task|command|background|result))""",
    RegexOption.IGNORE_CASE
)
private val STRUCTURED_ANSWER_RE = Regex("""(^|\n)\s*(?:#{1,4}\s+|[-*•]\s+|\d+[.)、]\s+|```|\|.+\|)""")

private val CODE_EXTS = setOf("kt", "kts", "java", "ts", "tsx", "js", "jsx", "mjs", "py", "go", "rs", "swift", "dart", "xml", "json", "yml", "yaml", "toml", "sh", "sql", "gradle", "c", "cpp", "h")
private val DOC_EXTS = setOf("md", "txt", "html", "css", "scss", "svg")

private fun hasCjk(s: String): Boolean = CJK_RE.containsMatchIn(s)

private fun cleanText(raw: String, maxChars: Int = 54): String {
    val s = raw
        .replace(Regex("`([^`]*)`"), "$1")
        .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
        .replace(Regex("\\*([^*]+)\\*"), "$1")
        .replace(Regex("^\\s*(?:#{1,6}\\s+|[-*•>]+\\s+|\\d+[.)、]\\s+)"), "")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trimEnd(':', '：', ';', '；', ',', '，', '。', '.')
    if (s.length <= maxChars) return s
    val cutCandidates = listOf("。", "！", "？", "；", ". ", "! ", "? ")
    for (sep in cutCandidates) {
        val idx = s.indexOf(sep)
        if (idx in 8..maxChars) {
            return s.substring(0, idx).trim()
        }
    }
    var cut = (maxChars - 1).coerceAtLeast(1)
    // 避免把英文单词/文件名/分支名截成半截（如 index.l…）
    fun isAsciiWordChar(c: Char): Boolean =
        (c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '.' || c == '_' || c == '-'
    if (cut < s.length && isAsciiWordChar(s[cut]) && isAsciiWordChar(s[cut - 1])) {
        var back = cut
        while (back > 0 && isAsciiWordChar(s[back - 1])) back--
        if (back >= 12) cut = back
    }
    return s.take(cut).trimEnd('、', '，', ',', ' ', '·', '。', '.', '-', '_') + "…"
}

/** 抹除底层文件路径、文件名与行号引用，避免界面出现 `MainActivity.kt:42` 之类噪音。 */
private fun stripFileTokens(raw: String): String {
    return raw
        .replace(FILE_PATH_TOKEN_RE, "")
        .replace(LINE_REF_RE, "")
        .replace(Regex("「\\s*」|《\\s*》|“\\s*”|\"\\s*\"|'\\s*'"), "")
        .replace(Regex("\\(\\s*[,，、/·\\s]*\\)|（\\s*[,，、/·\\s]*）"), "")
        .replace(Regex("(?:\\s*[、,，/]+\\s*){2,}"), "、")
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('、', ',', '，', '/', '·', ':', '：')
}

private fun cleanDetail(raw: String, maxChars: Int = 280): String {
    val s = raw
        .replace(Regex("```[\\s\\S]*?```"), "")
        .replace(Regex("\\*\\*([^*]+)\\*\\*"), "$1")
        .replace(Regex("`([^`]*)`"), "$1")
        .lines()
        .map { stripFileTokens(it.trim()) }
        .filter { it.length >= 2 }
        .joinToString("\n")
        .trim()
    return if (s.length <= maxChars) s else s.take(maxChars - 1).trimEnd() + "…"
}

private fun targetCategory(target: String): String {
    val ext = target.substringAfterLast('.', "").lowercase()
    return when {
        ext in CODE_EXTS -> "代码"
        ext in DOC_EXTS -> "文档"
        else -> "内容"
    }
}

private fun formatEditBatchLabel(verb: String, targets: Collection<String>): String {
    val distinct = targets.filter { it.isNotBlank() }.distinct()
    val count = distinct.size
    if (count == 0) return if (verb == "新建") "新建了相关内容" else "调整了相关逻辑"
    val cats = distinct.map { targetCategory(it) }.distinct()
    val noun = when {
        cats.size == 1 && cats[0] == "代码" -> "代码"
        cats.size == 1 && cats[0] == "文档" -> "文档"
        else -> "内容"
    }
    return "$verb $count 处$noun"
}

private fun formatExploreBatchLabel(reads: Int, searches: Int, webSearches: Int): String {
    return when {
        webSearches > 0 && reads == 0 && searches == 0 ->
            if (webSearches > 1) "检索了 $webSearches 条外部资料" else "检索外部资料"
        reads + searches <= 1 ->
            if (searches > 0) "排查相关线索" else "查阅相关逻辑"
        searches > 0 && reads > 0 ->
            "梳理了 ${reads + searches} 处线索与逻辑"
        searches > 1 ->
            "排查了 $searches 处线索"
        else ->
            "梳理了 $reads 处相关逻辑"
    }
}

private fun mapWaitingTextToChinese(raw: String): String? {
    val low = raw.lowercase()
    return when {
        low.contains("子任务") || low.contains("subagent") || low.contains("agent") -> "等子任务返回"
        low.contains("编译") || low.contains("构建") || low.contains("打包") || low.contains("build") || low.contains("compil") || low.contains("gradle") -> "等编译打包结果"
        low.contains("测试") || low.contains("验证") || low.contains("test") || low.contains("preflight") -> "等验证测试结果"
        low.contains("安装") || low.contains("装机") || low.contains("install") -> "正在安装到真机"
        low.contains("重试") || low.contains("retry") -> "遇到波动，等待重试"
        low.contains("目录") || low.contains("directory") -> "等待工作目录空闲"
        else -> "等后台结果返回"
    }
}

/**
 * 将纯英文或混杂文件名的工具摘要/思考句翻译归并成简短自然的人话中文；
 * 无清晰语义的零碎探测句返回 null，直接忽略不刷屏。
 */
private fun humanizePhrase(raw: String, allowZhPassThrough: Boolean = true): String? {
    val cleanedRaw = cleanText(raw, 88)
    if (cleanedRaw.length < 2 || FILLER_LINE_RE.matches(cleanedRaw)) return null

    if (hasCjk(cleanedRaw)) {
        if (!allowZhPassThrough) return null
        val noFiles = cleanText(stripFileTokens(cleanedRaw), 54)
        // 避免剥掉文件名后只剩残缺谓语（如「查看」「修改」）
        if (noFiles.length < 3 || noFiles in setOf("查看", "检查", "读取", "修改", "写入", "编辑", "核对", "打开")) {
            return when {
                cleanedRaw.contains("修改") || cleanedRaw.contains("编辑") || cleanedRaw.contains("修复") || cleanedRaw.contains("更新") -> "调整相关逻辑"
                cleanedRaw.contains("查看") || cleanedRaw.contains("读取") || cleanedRaw.contains("检查") || cleanedRaw.contains("核对") -> "查阅相关逻辑"
                cleanedRaw.contains("写入") || cleanedRaw.contains("新建") || cleanedRaw.contains("创建") -> "编写新内容"
                else -> null
            }
        }
        return noFiles
    }

    val low = cleanedRaw.lowercase()
    val isTrivialNoise = low.startsWith("check modification") ||
        low.startsWith("check file timestamp") ||
        low.startsWith("check kotlin file timestamp") ||
        low.startsWith("clean up temp") ||
        low.startsWith("cleanup temp") ||
        low.startsWith("remove temp") ||
        low.startsWith("check for any running") ||
        low.startsWith("list ") ||
        low.startsWith("find ") ||
        low.startsWith("sleep ") ||
        (low.startsWith("wait ") && !WAITING_EXT_TEXT_RE.containsMatchIn(cleanedRaw)) ||
        low == "continue" || low == "done"
    if (isTrivialNoise) return null

    return when {
        WAITING_EXT_TEXT_RE.containsMatchIn(cleanedRaw) -> mapWaitingTextToChinese(cleanedRaw)
        low.contains("root cause") || (low.contains("found") && (low.contains("bug") || low.contains("issue") || low.contains("cause") || low.contains("problem") || low.contains("error"))) -> "定位到关键原因"
        low.contains("compile") || low.contains("assemble") || low.contains("gradle") || low.contains("flutter build") || low.contains("xcodebuild") || (low.contains("build") && !low.contains("rebuild plan")) ->
            if (low.contains("install") || low.contains("deploy")) "编译打包并装机"
            else if (low.contains("pass") || low.contains("succeed") || low.contains("done") || low.contains("complete")) "编译打包完成"
            else "编译打包"
        low.contains("install") && (low.contains("apk") || low.contains("device") || low.contains("app")) -> "安装到真机"
        low.contains("screenshot") || low.contains("screencap") || low.contains("ui ") || low.contains("visual") || low.contains("device check") || low.contains("verify on device") -> "真机核验界面"
        low.contains("preflight") || low.contains("lint") || low.contains("static check") || low.contains("typecheck") -> "执行检查门禁"
        low.contains("test") || low.contains("verify") || low.contains("check effect") || low.contains("retest") || low.contains("regression") ->
            if (low.contains("pass") || low.contains("succeed")) "验证通过" else "运行验证检查"
        low.contains("logcat") || (low.contains("log") && (low.contains("check") || low.contains("read") || low.contains("inspect") || low.contains("analy"))) -> "查看运行日志"
        low.contains("git diff") || low.contains("git status") || low.contains("git log") || low.contains("history") || low.contains("recent commit") || low.contains("changelog") || (low.contains("commit") && (low.contains("check") || low.contains("read") || low.contains("inspect") || low.contains("look"))) -> "核对变更记录"
        low.contains("commit") || low.contains("git push") || low.contains("release") -> "整理提交变更"
        low.contains("subagent") || low.contains("delegate") || low.contains("spawn") || low.contains("dispatch") -> "派发子任务分析"
        low.contains("web") || low.contains("search online") || low.contains("documentation") || low.contains("doc ") -> "检索外部资料"
        low.contains("summary") || low.contains("summarize") || low.contains("final") || low.contains("report") || low.contains("respond") || low.contains("reply") || low.contains("wrap up") -> "整理最终结论"
        low.startsWith("let me ") || low.startsWith("first ") || low.startsWith("checking ") || low.startsWith("inspecting ") || low.startsWith("investigating ") || low.startsWith("reading ") ->
            if (low.contains("edit") || low.contains("patch") || low.contains("apply") || low.contains("update") || low.contains("modify")) "调整相关逻辑"
            else "排查相关链路"
        low.contains("audit") || low.contains("investigat") || low.contains("inspect") || low.contains("trace") || low.contains("debug") || low.contains("diagnos") -> "排查相关链路"
        low.contains("fix") || low.contains("implement") || low.contains("refactor") || low.contains("edit") || low.contains("patch") || low.contains("update") || low.contains("rewrite") || low.contains("add ") || low.contains("apply") -> "调整相关逻辑"
        low.contains("plan") || low.contains("design") || low.contains("architect") || low.contains("compare") || low.contains("trade-off") || low.contains("analyz") -> "梳理方案与思路"
        low.contains("read") || low.contains("check") || low.contains("review") || low.contains("look at") || low.contains("understand") || low.contains("explore") -> "查阅相关逻辑"
        else -> null
    }
}

/** 从一段真实 thinking 文本里提炼出简洁的中文关键转折（避免无小标题时永远死守第一句）。 */
private fun extractThinkingBlocks(thinkingText: String): List<ThinkingNode> {
    val trimmed = thinkingText.trim()
    if (trimmed.isEmpty()) return emptyList()

    val nodes = mutableListOf<ThinkingNode>()
    val lines = trimmed.lines()
    var curTitle: String? = null
    val curBody = StringBuilder()

    fun flushCurrent() {
        val rawTitle = curTitle?.trim().orEmpty()
        val humanTitle = humanizePhrase(rawTitle)
        if (humanTitle != null) {
            val detail = if (hasCjk(rawTitle)) cleanDetail(curBody.toString()) else ""
            nodes.add(ThinkingNode(title = humanTitle, detail = if (detail != humanTitle) detail else "", isThinking = true))
        }
        curTitle = null
        curBody.clear()
    }

    var foundStructuredHeading = false
    for (line in lines) {
        val l = line.trim()
        if (l.isEmpty()) continue
        val mBold = BOLD_HEADING_LINE_RE.matchEntire(l)
        if (mBold != null) {
            foundStructuredHeading = true
            flushCurrent()
            curTitle = mBold.groupValues[1]
            val rest = mBold.groupValues.getOrNull(2)?.trim().orEmpty()
            if (rest.isNotEmpty()) curBody.append(rest).append('\n')
            continue
        }
        val mHash = MD_HEADING_RE.matchEntire(l)
        if (mHash != null) {
            foundStructuredHeading = true
            flushCurrent()
            curTitle = mHash.groupValues[1]
            continue
        }
        if (foundStructuredHeading) {
            curBody.append(l).append('\n')
        }
    }
    if (foundStructuredHeading) {
        flushCurrent()
        if (nodes.isNotEmpty()) return nodes.takeLast(3)
    }

    // 段落开头的 **小标题**
    val paragraphs = trimmed.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
    val paraNodes = mutableListOf<ThinkingNode>()
    for (p in paragraphs) {
        val m = INLINE_BOLD_START_RE.find(p)
        if (m != null) {
            val rawT = m.groupValues[1]
            val t = humanizePhrase(rawT)
            if (t != null) {
                val rest = if (hasCjk(rawT)) cleanDetail(m.groupValues.getOrNull(2).orEmpty()) else ""
                paraNodes.add(ThinkingNode(t, rest, isThinking = true))
            }
        }
    }
    if (paraNodes.isNotEmpty()) return paraNodes.takeLast(3)

    // 无小标题长思考：不再永远死守第一句，而是提取有转折意义的关键句（最多保留首尾各 1 个转折）
    val candidateLines = lines
        .map { it.trim() }
        .filter { line ->
            line.length >= 4 &&
                !line.startsWith("```") &&
                !line.startsWith("{") &&
                !line.startsWith("[") &&
                !FILLER_LINE_RE.matches(line)
        }
    if (candidateLines.isEmpty()) return emptyList()

    val pivotLines = candidateLines.filter { PIVOT_ZH_RE.containsMatchIn(it) || PIVOT_EN_RE.containsMatchIn(it) }
    val picked = when {
        pivotLines.size >= 2 -> listOf(pivotLines.first(), pivotLines.last())
        pivotLines.size == 1 -> listOf(pivotLines.first())
        candidateLines.size >= 3 -> listOf(candidateLines.first(), candidateLines.last())
        else -> listOf(candidateLines.first())
    }
    val out = mutableListOf<ThinkingNode>()
    for (rawLine in picked) {
        val human = humanizePhrase(rawLine) ?: continue
        if (out.lastOrNull()?.title != human) {
            val detail = if (hasCjk(trimmed) && out.isEmpty()) cleanDetail(trimmed) else ""
            out.add(ThinkingNode(human, if (detail.length > human.length + 14) detail else "", isThinking = true))
        }
    }
    return out
}

/** 提取阶段性中文旁白或映射后的英文旁白作为主干重点节点。 */
private fun extractNarrationNode(raw: String): ThinkingNode? {
    val trimmed = raw.trim()
    if (trimmed.length < 4) return null
    val firstLine = trimmed.lines()
        .map { it.trim() }
        .firstOrNull { it.length >= 4 && !FILLER_LINE_RE.matches(it) }
        ?: return null
    val title = humanizePhrase(firstLine) ?: return null
    val detail = if (hasCjk(trimmed)) {
        val cleaned = cleanDetail(trimmed)
        if (cleaned.length > title.length + 14) cleaned else ""
    } else ""
    return ThinkingNode(title = title, detail = detail, isThinking = true)
}

/**
 * 区分末尾正在吐出的 `text` 是「阶段性旁白」还是「正式答复正文」：
 * 只有真正在组织正式答复时才切到「正在整理回复」，避免工具前一句旁白把状态误切走。
 */
private fun isLiveProgressNarration(raw: String): Boolean {
    val trimmed = raw.trim()
    if (trimmed.isEmpty() || trimmed.length > 180) return false
    if (STRUCTURED_ANSWER_RE.containsMatchIn(trimmed)) return false
    if (trimmed.lines().count { it.isNotBlank() } > 2) return false
    return looksLikeLeadingProgress(trimmed) ||
        WAITING_EXT_TEXT_RE.containsMatchIn(trimmed) ||
        LIVE_NARRATION_CUE_RE.containsMatchIn(trimmed)
}

/** 根据命令内容推断简洁人话意图；返回 (标题, 是否在等外部结果)。 */
private fun inferCommandIntent(summary: String, command: String): Pair<String, Boolean>? {
    val cmd = command.lowercase()
    val isTrivialHousekeeping = (cmd.startsWith("rm ") || cmd.startsWith("ls ") || cmd.startsWith("ps ") ||
        cmd.startsWith("echo ") || cmd.startsWith("cat ") || cmd.startsWith("head ") || cmd.startsWith("tail ") ||
        cmd.startsWith("mkdir ") || cmd.startsWith("wc ") || cmd.startsWith("pwd") || cmd.startsWith("sleep ")) &&
        !cmd.contains("gradlew") && !cmd.contains("adb install")

    if (!isTrivialHousekeeping) {
        when {
            cmd.contains("gradlew") && (cmd.contains("assemblerelease") || cmd.contains("assembledebug") || cmd.contains("build")) ->
                return (if (cmd.contains("adb install")) "等编译打包并装机" else "等编译打包结果") to true
            cmd.contains("flutter build") || cmd.contains("go build") || cmd.contains("npm run build") || cmd.contains("pnpm build") || cmd.contains("xcodebuild") || cmd.contains("hvigor") ->
                return "等编译打包结果" to true
            cmd.contains("adb install") ->
                return "正在安装到真机" to true
            cmd.contains("screencap") || cmd.contains("uiautomator") || cmd.contains("dumpsys") || (cmd.contains("adb ") && cmd.contains("input ")) ->
                return "真机核验界面" to false
            cmd.contains("logcat") ->
                return "查看真机日志" to false
            cmd.contains("adb devices") ->
                return "核对连接设备" to false
            cmd.contains("preflight") || cmd.contains("tsc ") || cmd.contains("eslint") || cmd.contains("lint") ->
                return "执行检查门禁" to true
            cmd.contains("flutter test") || cmd.contains("go test") || cmd.contains("pytest") || cmd.contains("npm test") || cmd.contains("pnpm test") || (cmd.contains("gradlew") && cmd.contains("test")) ->
                return "等验证测试结果" to true
            cmd.contains("attachment download") ->
                return "下载消息附件" to true
            cmd.contains("attachment upload") ->
                return "上传交付附件" to true
            cmd.contains("git commit") || cmd.contains("git push") || cmd.contains("git tag") ->
                return "提交代码变更" to false
            cmd.contains("git diff") || cmd.contains("git status") || cmd.contains("git log") || cmd.contains("git show") ->
                return "核对变更记录" to false
            cmd.contains("multica ") ->
                return "同步协作状态" to false
            cmd.contains("grep ") || cmd.contains("rg ") ->
                return null // 零散 grep 归入探索计数
        }
    }

    if (summary.isNotBlank()) {
        val mapped = humanizePhrase(summary)
        if (mapped != null) {
            val isWait = mapped.startsWith("等") || mapped.contains("编译") || mapped.contains("安装到真机") || mapped.contains("测试")
            return mapped to isWait
        }
    }

    return null
}

private fun isExploreCommand(command: String): Boolean {
    val cmd = command.trim().lowercase()
    return cmd.startsWith("grep ") || cmd.startsWith("rg ") || cmd.startsWith("find ") ||
        cmd.startsWith("ls ") || cmd.startsWith("cat ") || cmd.startsWith("head ") || cmd.startsWith("tail ")
}

private fun liveCommandStatusLabel(item: CoalescedTaskItem): Pair<String, ThinkingPhaseKind> {
    val intent = inferCommandIntent(item.summary, item.command)
    if (intent != null) {
        val (title, isWait) = intent
        return title to (if (isWait) ThinkingPhaseKind.WAITING_EXT else ThinkingPhaseKind.ACTIVE)
    }
    return if (isExploreCommand(item.command)) {
        "排查相关线索" to ThinkingPhaseKind.ACTIVE
    } else {
        "执行排查与核验" to ThinkingPhaseKind.ACTIVE
    }
}

private fun coalesceTaskMessages(messages: List<TaskMsg>): List<CoalescedTaskItem> {
    if (messages.isEmpty()) return emptyList()
    val sorted = messages.sortedBy { it.seq }
    val out = mutableListOf<CoalescedTaskItem>()
    var lastSameTypeAtMs: Long? = null
    for (m in sorted) {
        val curMs = parseEpochMs(m.createdAt)
        val prev = out.lastOrNull()
        val gapMs = if (lastSameTypeAtMs != null && curMs != null) curMs - lastSameTypeAtMs else 0L
        val isCrossTurnText = prev != null && prev.type == "text" && m.type == "text" &&
            prev.content.isNotBlank() && m.content.isNotBlank() && gapMs >= 1_500L &&
            prev.content.trimEnd().lastOrNull() in setOf('.', '。', '!', '！', '?', '？', '…', '\n')
        val isNewThoughtSegment = prev != null && prev.type == "thinking" && m.type == "thinking" &&
            prev.content.isNotBlank() && m.content.isNotBlank() &&
            (gapMs >= 2_000L || BOLD_HEADING_LINE_RE.matches(m.content.trim().lineSequence().firstOrNull().orEmpty()))
        if (prev != null && (prev.type == "thinking" || prev.type == "text") && prev.type == m.type && !isCrossTurnText && !isNewThoughtSegment) {
            out[out.lastIndex] = prev.copy(
                content = prev.content + m.content,
                createdAtMs = curMs ?: prev.createdAtMs
            )
        } else {
            out.add(CoalescedTaskItem(m.seq, m.type, m.tool, m.content, m.summary, m.target, m.command, curMs))
        }
        if ((m.type == "text" || m.type == "thinking") && curMs != null) {
            lastSameTypeAtMs = curMs
        } else if (m.type != "text" && m.type != "thinking") {
            lastSameTypeAtMs = null
        }
    }
    return out
}

private data class StreamChunk(val tsMs: Long, val tokens: Double)

private const val STREAM_GAP_MAX_MS = 1_200L
private const val STREAM_MIN_SPAN_MS = 600L
private const val STREAM_MIN_CHUNKS = 3
private const val STREAM_MIN_DELTA_TOKENS = 12.0
private const val LIVE_WINDOW_MS = 4_000L

private fun estimateTokenCount(text: String): Double {
    var sum = 0.0
    for (c in text) {
        sum += when {
            c in '\u4e00'..'\u9fff' || c in '\u3000'..'\u303f' || c in '\uff00'..'\uffef' -> 0.65
            c.isWhitespace() -> 0.15
            else -> 0.28
        }
    }
    return sum
}

private fun extractStreamingSegments(rawMessages: List<TaskMsg>): List<List<StreamChunk>> {
    if (rawMessages.isEmpty()) return emptyList()
    val sorted = rawMessages.sortedBy { it.seq }
    val segments = mutableListOf<List<StreamChunk>>()
    var cur = mutableListOf<StreamChunk>()
    var curType = ""
    var prevMs = -1L

    fun flush() {
        if (cur.isNotEmpty()) {
            segments.add(cur)
            cur = mutableListOf()
        }
        curType = ""
        prevMs = -1L
    }

    for (m in sorted) {
        val isStreamType = m.type == "text" || m.type == "thinking"
        val curMs = if (isStreamType && m.content.isNotBlank()) parseEpochMs(m.createdAt) else null
        if (!isStreamType || m.content.isBlank() || curMs == null) {
            flush()
            continue
        }
        if (cur.isNotEmpty() && (m.type != curType || curMs < prevMs || (curMs - prevMs) > STREAM_GAP_MAX_MS)) {
            flush()
        }
        curType = m.type
        prevMs = curMs
        cur.add(StreamChunk(curMs, estimateTokenCount(m.content)))
    }
    flush()
    return segments
}

/**
 * 估算当前正在连续流式吐字的输出速率（约 XX tok/s）：
 * - 仅在最新事件仍为 text/thinking、至少 3 段且持续 >=0.6s、增量 >=12 tok 时返回；
 * - 剔除首段生成前耗时，仅用 [win.drop(1)] 计算，避免工具等待与短句瞬发失真。
 */
fun extractLiveTokPerSec(rawMessages: List<TaskMsg>): Int? {
    if (rawMessages.isEmpty()) return null
    val latest = rawMessages.maxByOrNull { it.seq } ?: return null
    if (latest.type != "text" && latest.type != "thinking") return null
    val seg = extractStreamingSegments(rawMessages).lastOrNull() ?: return null
    val tailMs = seg.last().tsMs
    var startIdx = seg.lastIndex
    while (startIdx > 0 && (tailMs - seg[startIdx - 1].tsMs) <= LIVE_WINDOW_MS) {
        startIdx--
    }
    val win = if (seg.size - startIdx >= STREAM_MIN_CHUNKS) seg.subList(startIdx, seg.size) else seg
    if (win.size < STREAM_MIN_CHUNKS) return null
    val spanMs = win.last().tsMs - win.first().tsMs
    if (spanMs < STREAM_MIN_SPAN_MS) return null
    val deltaTokens = win.drop(1).sumOf { it.tokens }
    if (deltaTokens < STREAM_MIN_DELTA_TOKENS) return null
    val tps = kotlin.math.round(deltaTokens / (spanMs / 1000.0)).toInt()
    return tps.takeIf { it in 5..600 }
}

/**
 * 计算整次任务中所有有效连续流式段的综合输出速率（约 XX tok/s）：
 * - 严格剔除工具等待、思考静默与不足 0.6s 的瞬发短段；
 * - 无达标流式段时返回 null。
 */
fun extractSettledTokPerSec(rawMessages: List<TaskMsg>): Int? {
    var totalDeltaTokens = 0.0
    var totalSpanMs = 0L
    for (seg in extractStreamingSegments(rawMessages)) {
        if (seg.size < STREAM_MIN_CHUNKS) continue
        val spanMs = seg.last().tsMs - seg.first().tsMs
        if (spanMs < STREAM_MIN_SPAN_MS) continue
        val deltaTokens = seg.drop(1).sumOf { it.tokens }
        if (deltaTokens < STREAM_MIN_DELTA_TOKENS) continue
        totalDeltaTokens += deltaTokens
        totalSpanMs += spanMs
    }
    if (totalSpanMs < STREAM_MIN_SPAN_MS || totalDeltaTokens < STREAM_MIN_DELTA_TOKENS) return null
    val tps = kotlin.math.round(totalDeltaTokens / (totalSpanMs / 1000.0)).toInt()
    return tps.takeIf { it in 5..600 }
}

/**
 * 单次回复的真实耗时三段拆解：
 * - toolMs：配对的 tool_use → tool_result 执行耗时（不含模型思考）
 * - genMs：所有 >=2 段连续流式 text/thinking 的输出时长
 * - thinkMs：其余模型思考与首响等待时间
 */
data class TaskTimingBreakdown(
    val totalMs: Long,
    val thinkMs: Long,
    val toolMs: Long,
    val genMs: Long,
    val tokPerSec: Int? = null,
)

fun extractTaskTimingBreakdown(
    rawMessages: List<TaskMsg>,
    totalElapsedMs: Long?,
): TaskTimingBreakdown? {
    if (rawMessages.isEmpty()) return null
    val sorted = rawMessages.sortedBy { it.seq }
    val validStamps = sorted.mapNotNull { parseEpochMs(it.createdAt) }
    val firstMs = validStamps.minOrNull()
    val lastMs = validStamps.maxOrNull()
    val totalMs = totalElapsedMs?.takeIf { it >= 1_000L }
        ?: if (firstMs != null && lastMs != null && lastMs > firstMs) lastMs - firstMs else 0L
    if (totalMs < 2_500L) return null

    var toolMs = 0L
    var pendingToolStart: Long? = null
    for (m in sorted) {
        val ts = parseEpochMs(m.createdAt) ?: continue
        when (m.type) {
            "tool_use" -> if (pendingToolStart == null) pendingToolStart = ts
            "tool_result" -> {
                val start = pendingToolStart
                if (start != null && ts >= start) {
                    toolMs += (ts - start)
                }
                pendingToolStart = null
            }
        }
    }
    toolMs = toolMs.coerceIn(0L, totalMs)

    val genMs = extractStreamingSegments(rawMessages)
        .filter { it.size >= 2 }
        .sumOf { (it.last().tsMs - it.first().tsMs).coerceAtLeast(0L) }
        .coerceIn(0L, (totalMs - toolMs).coerceAtLeast(0L))

    val thinkMs = (totalMs - toolMs - genMs).coerceAtLeast(0L)
    val tokPerSec = extractSettledTokPerSec(rawMessages)
    return TaskTimingBreakdown(
        totalMs = totalMs,
        thinkMs = thinkMs,
        toolMs = toolMs,
        genMs = genMs,
        tokPerSec = tokPerSec,
    )
}

internal fun formatBriefSec(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    return when {
        safe < 1_000L -> {
            val tenths = ((safe + 50L) / 100L).coerceAtLeast(1L)
            "${tenths / 10}.${tenths % 10}s"
        }
        safe < 10_000L -> String.format(java.util.Locale.US, "%.1fs", safe / 1000.0)
        safe < 60_000L -> "${(safe + 500L) / 1000L}s"
        else -> formatDurationSec(safe / 1000L)
    }
}

/**
 * 从原始任务事件流中提炼面向用户的实时阶段摘要：
 * - 不报文件名，聚焦重点变化与阶段切换；
 * - 区分「自己推进」「等外部返回」「长静默等待」「正在整理回复」；
 * - [lastEventLocalMs] 优先使用客户端实测收到新事件的本机时间戳，避免服务端时钟偏差导致静默误判。
 */
fun extractThinkingDigest(
    pending: PendingTask?,
    rawMessages: List<TaskMsg>,
    nowMs: Long = System.currentTimeMillis(),
    lastEventLocalMs: Long? = null,
): LiveThinkingDigest {
    val items = coalesceTaskMessages(rawMessages)
    val effectiveStatus = when {
        pending?.status == "deferred" -> "deferred"
        items.isNotEmpty() -> "running"
        else -> pending?.status.orEmpty()
    }

    val lastNonTextIdx = items.indexOfLast { it.type != "text" }
    val trailingText = if (items.isNotEmpty() && lastNonTextIdx < items.lastIndex) {
        items.subList(lastNonTextIdx + 1, items.size)
            .filter { it.type == "text" }
            .joinToString("") { it.content }
            .trim()
    } else ""

    val trailingIsNarration = trailingText.isNotEmpty() && isLiveProgressNarration(trailingText)
    val streamingAnswer = if (trailingText.isNotEmpty() && !trailingIsNarration) trailingText else ""

    val nodes = extractThinkingNodesFromCoalesced(
        items = items,
        lastNonTextIdx = lastNonTextIdx,
        includeTrailingNarration = trailingIsNarration,
    )

    val serverLastEventMs = rawMessages.asReversed().firstNotNullOfOrNull { parseEpochMs(it.createdAt) }
    val anchorMs = parseEpochMs(pending?.createdAt)
    val effectiveLastEventMs = lastEventLocalMs ?: serverLastEventMs ?: anchorMs
    val lastNarrationWaitLabel = items.lastOrNull { it.type == "text" && it.content.isNotBlank() }
        ?.content
        ?.takeIf { WAITING_EXT_TEXT_RE.containsMatchIn(it) }
        ?.let { mapWaitingTextToChinese(it) }

    val latestRaw = items.lastOrNull()
    val latestMeaningful = items.lastOrNull { it.type != "error" && it.type != "tool_result" }
    val silenceSec = if (effectiveLastEventMs != null) ((nowMs - effectiveLastEventMs) / 1000L).coerceAtLeast(0L) else 0L

    val (stageLabel, phaseKind, isStatic) = when {
        effectiveStatus == "deferred" -> Triple("遇到波动，等待重试", ThinkingPhaseKind.WAITING_EXT, false)
        effectiveStatus == "waiting_local_directory" -> Triple("等待工作目录空闲", ThinkingPhaseKind.WAITING_EXT, true)
        effectiveStatus == "queued" -> Triple("排队中，等待开始", ThinkingPhaseKind.WAITING_EXT, false)
        effectiveStatus == "dispatched" && items.isEmpty() -> Triple("正在启动", ThinkingPhaseKind.STARTING, false)
        streamingAnswer.isNotEmpty() -> Triple("正在整理回复", ThinkingPhaseKind.WRAPPING_UP, false)
        items.isEmpty() -> when {
            silenceSec >= 22L -> Triple("等模型返回下一步", ThinkingPhaseKind.SILENT_WAIT, false)
            silenceSec >= 7L -> Triple("正在思考", ThinkingPhaseKind.ACTIVE, false)
            else -> Triple("正在理解", ThinkingPhaseKind.STARTING, false)
        }
        trailingIsNarration -> {
            val nar = extractNarrationNode(trailingText)?.title
            val waitingLabel = if (WAITING_EXT_TEXT_RE.containsMatchIn(trailingText)) mapWaitingTextToChinese(trailingText) else null
            when {
                waitingLabel != null -> Triple(waitingLabel, ThinkingPhaseKind.WAITING_EXT, false)
                silenceSec >= 24L -> Triple("等模型返回下一步", ThinkingPhaseKind.SILENT_WAIT, false)
                nar != null -> Triple(nar, ThinkingPhaseKind.ACTIVE, false)
                else -> Triple("正在推进", ThinkingPhaseKind.ACTIVE, false)
            }
        }
        latestRaw?.type == "error" -> Triple("遇到波动，正在调整", ThinkingPhaseKind.ACTIVE, false)
        // 最新事件仍是未返回的 tool_use：明确表达「正在执行 / 正在等外部结果」
        latestRaw?.type == "tool_use" -> {
            when (classifyTool(latestRaw.tool)) {
                ToolKind.COLLAB -> Triple("等子任务返回", ThinkingPhaseKind.WAITING_EXT, false)
                ToolKind.COMMAND -> {
                    val (lbl, kind) = liveCommandStatusLabel(latestRaw)
                    Triple(lbl, kind, false)
                }
                ToolKind.WEB_SEARCH -> Triple("检索外部资料", ThinkingPhaseKind.ACTIVE, false)
                ToolKind.EDIT, ToolKind.WRITE -> Triple(nodes.lastOrNull()?.title ?: "正在调整相关逻辑", ThinkingPhaseKind.ACTIVE, false)
                ToolKind.READ, ToolKind.SEARCH -> Triple(nodes.lastOrNull()?.title ?: "查阅相关逻辑", ThinkingPhaseKind.ACTIVE, false)
                ToolKind.OTHER -> Triple(
                    humanizePhrase(latestRaw.summary) ?: (nodes.lastOrNull()?.title ?: "正在处理"),
                    ThinkingPhaseKind.ACTIVE,
                    false
                )
            }
        }
        // 已拿到 tool_result 或刚结束一段 thinking，但长时间无新动作
        silenceSec >= 22L -> {
            if (lastNarrationWaitLabel != null) {
                Triple(lastNarrationWaitLabel, ThinkingPhaseKind.WAITING_EXT, false)
            } else {
                Triple("等模型返回下一步", ThinkingPhaseKind.SILENT_WAIT, false)
            }
        }
        latestMeaningful?.type == "thinking" -> Triple(nodes.lastOrNull()?.title ?: "正在分析", ThinkingPhaseKind.ACTIVE, false)
        else -> Triple(nodes.lastOrNull()?.title ?: "正在思考", ThinkingPhaseKind.ACTIVE, false)
    }

    return LiveThinkingDigest(
        stageLabel = stageLabel,
        isStatic = isStatic,
        nodes = nodes,
        streamingAnswer = streamingAnswer,
        phaseKind = phaseKind,
        lastEventAtMs = effectiveLastEventMs,
        waitingHintLabel = lastNarrationWaitLabel,
        hasEvents = items.isNotEmpty(),
        liveTokPerSec = extractLiveTokPerSec(rawMessages),
    )
}

fun extractThinkingNodes(rawMessages: List<TaskMsg>): List<ThinkingNode> {
    val items = coalesceTaskMessages(rawMessages)
    val lastNonTextIdx = items.indexOfLast { it.type != "text" }
    return extractThinkingNodesFromCoalesced(items, lastNonTextIdx, includeTrailingNarration = false)
}

/**
 * 提取任务流中「最终正式回复之前」吐出的原始阶段性旁白文本列表，
 * 供落库后的最终正文、详情抽屉与复制全文做精准前缀对照剥离。
 * 规则：
 * 1. 先在原始有序事件流上识别「后台命令/子代理唤醒造成的跨轮文本边界」（相邻两条 text 间隔 >= 1500ms 且前一条以句末标点收尾，
 *    避免将「等待命令完成」的上一轮旁白与唤醒后的最终回复合并成同一块）；
 * 2. 以最后一段非空 text 为正式回复锚点，只要此前存在过工具调用（tool_use / tool_result），
 *    则其之前的所有阶段性 text 均收录为前置旁白；兼容末尾收尾工具与后台命令唤醒，且绝不误吞无工具纯聊回复。
 */
fun extractPreToolNarrations(rawMessages: List<TaskMsg>): List<String> {
    if (rawMessages.isEmpty()) return emptyList()
    val sorted = rawMessages.sortedBy { it.seq }
    val items = mutableListOf<CoalescedTaskItem>()
    var lastTextAtMs: Long? = null
    for (m in sorted) {
        val prev = items.lastOrNull()
        val curMs = parseEpochMs(m.createdAt)
        val isNewTurnText = prev != null && prev.type == "text" && m.type == "text" &&
            prev.content.isNotBlank() && m.content.isNotBlank() &&
            lastTextAtMs != null && curMs != null && (curMs - lastTextAtMs) >= 1_500L &&
            prev.content.trimEnd().lastOrNull() in setOf('.', '。', '!', '！', '?', '？', '…', '\n')
        if (prev != null && (prev.type == "thinking" || prev.type == "text") && prev.type == m.type && !isNewTurnText) {
            items[items.lastIndex] = prev.copy(content = prev.content + m.content)
        } else {
            items.add(CoalescedTaskItem(m.seq, m.type, m.tool, m.content, m.summary, m.target, m.command))
        }
        if (m.type == "text" && curMs != null) {
            lastTextAtMs = curMs
        } else if (m.type != "text") {
            lastTextAtMs = null
        }
    }
    val lastTextIdx = items.indexOfLast { it.type == "text" && it.content.isNotBlank() }
    if (lastTextIdx <= 0) return emptyList()
    val hasAnyToolBeforeFinal = items.subList(0, lastTextIdx)
        .any { it.type == "tool_use" || it.type == "tool_result" }
    if (!hasAnyToolBeforeFinal) return emptyList()
    return items.subList(0, lastTextIdx)
        .filter { it.type == "text" && it.content.isNotBlank() }
        .map { it.content.trim() }
        .filter { it.isNotEmpty() }
}

private fun extractThinkingNodesFromCoalesced(
    items: List<CoalescedTaskItem>,
    lastNonTextIdx: Int,
    includeTrailingNarration: Boolean,
): List<ThinkingNode> {
    if (items.isEmpty()) return emptyList()

    val result = mutableListOf<ThinkingNode>()
    var exploreReads = 0
    var exploreSearches = 0
    var exploreWeb = 0
    var lastExploreNodeIdx = -1

    val editedTargets = linkedSetOf<String>()
    val createdTargets = linkedSetOf<String>()
    var lastEditNodeIdx = -1

    fun pushNode(node: ThinkingNode, replaceIdx: Int = -1): Int {
        val t = node.title.trim()
        if (t.length < 2) return -1
        if (replaceIdx in result.indices) {
            result[replaceIdx] = node.copy(title = t)
            return replaceIdx
        }
        if (result.lastOrNull()?.title == t) return result.lastIndex
        // 避免同类非旁白短词在近 3 步内来回乒乓
        if (!node.isThinking && result.takeLast(3).any { it.title == t }) return -1
        result.add(node.copy(title = t))
        return result.lastIndex
    }

    fun resetExploreGroup() {
        exploreReads = 0
        exploreSearches = 0
        exploreWeb = 0
        lastExploreNodeIdx = -1
    }

    fun resetEditGroup() {
        editedTargets.clear()
        createdTargets.clear()
        lastEditNodeIdx = -1
    }

    fun recordExplore(kind: ToolKind) {
        when (kind) {
            ToolKind.WEB_SEARCH -> exploreWeb++
            ToolKind.SEARCH -> exploreSearches++
            else -> exploreReads++
        }
        val label = formatExploreBatchLabel(exploreReads, exploreSearches, exploreWeb)
        val prevIsFreshExplore = lastExploreNodeIdx == result.lastIndex && lastExploreNodeIdx >= 0
        lastExploreNodeIdx = if (prevIsFreshExplore) {
            pushNode(ThinkingNode(label, isThinking = false), replaceIdx = lastExploreNodeIdx)
        } else {
            // 若紧挨着刚说过一条高质量旁白且只做了 1 次零散读，不急着盖掉旁白
            if (result.lastOrNull()?.isThinking == true && (exploreReads + exploreSearches + exploreWeb) == 1 && kind != ToolKind.WEB_SEARCH) {
                -1
            } else {
                pushNode(ThinkingNode(label, isThinking = false))
            }
        }
    }

    fun recordEdit(kind: ToolKind, target: String) {
        val key = target.ifBlank { "__item_${editedTargets.size + createdTargets.size}" }
        if (kind == ToolKind.WRITE) createdTargets.add(key) else editedTargets.add(key)
        val all = (createdTargets + editedTargets).distinct()
        val verb = if (createdTargets.isNotEmpty() && editedTargets.isEmpty()) "新建" else "修改"
        val label = formatEditBatchLabel(verb, all)
        val prevIsFreshEdit = lastEditNodeIdx == result.lastIndex && lastEditNodeIdx >= 0
        lastEditNodeIdx = if (prevIsFreshEdit) {
            pushNode(ThinkingNode(label, isThinking = false), replaceIdx = lastEditNodeIdx)
        } else {
            pushNode(ThinkingNode(label, isThinking = false))
        }
    }

    val seenCommandLabels = mutableSetOf<String>()

    for (i in items.indices) {
        val item = items[i]
        when (item.type) {
            "thinking" -> {
                resetExploreGroup()
                resetEditGroup()
                for (n in extractThinkingBlocks(item.content)) {
                    pushNode(n)
                }
            }
            "text" -> {
                val isBeforeEnd = i < lastNonTextIdx
                val isLiveTail = includeTrailingNarration && i > lastNonTextIdx
                if ((isBeforeEnd || isLiveTail) && item.content.isNotBlank()) {
                    extractNarrationNode(item.content)?.let { nar ->
                        resetExploreGroup()
                        resetEditGroup()
                        pushNode(nar)
                    }
                }
            }
            "tool_use" -> {
                val kind = classifyTool(item.tool)
                when (kind) {
                    ToolKind.READ, ToolKind.SEARCH, ToolKind.WEB_SEARCH -> {
                        resetEditGroup()
                        recordExplore(kind)
                    }
                    ToolKind.EDIT, ToolKind.WRITE -> {
                        resetExploreGroup()
                        recordEdit(kind, item.target)
                    }
                    ToolKind.COMMAND -> {
                        resetExploreGroup()
                        val intent = inferCommandIntent(item.summary, item.command)
                        if (intent != null) {
                            resetEditGroup()
                            val (label, isWait) = intent
                            val isMajor = isWait || label.contains("核验") || label.contains("提交")
                            if (label !in seenCommandLabels || isMajor) {
                                seenCommandLabels.add(label)
                                pushNode(ThinkingNode(label, isThinking = false))
                            }
                        } else if (isExploreCommand(item.command)) {
                            resetEditGroup()
                            recordExplore(ToolKind.SEARCH)
                        }
                    }
                    ToolKind.COLLAB -> {
                        resetExploreGroup()
                        resetEditGroup()
                        val custom = humanizePhrase(item.summary)
                        val label = if (custom != null && !custom.startsWith("派发")) "协作：$custom" else "派发子任务分析"
                        pushNode(ThinkingNode(label, isThinking = false))
                    }
                    ToolKind.OTHER -> {
                        val custom = humanizePhrase(item.summary)
                        if (custom != null) {
                            resetExploreGroup()
                            resetEditGroup()
                            pushNode(ThinkingNode(custom, isThinking = false))
                        }
                    }
                }
            }
        }
    }
    return result.takeLast(24)
}

internal fun parseEpochMs(iso: String?): Long? = runCatching {
    if (iso.isNullOrBlank()) null else Instant.parse(iso).toEpochMilli()
}.getOrNull()

internal fun formatDurationSec(secs: Long): String {
    val s = secs.coerceAtLeast(0)
    return if (s < 60) "${s}s" else "${s / 60}m ${s % 60}s"
}

/** 提取实时执行步骤单行文案（供子任务条、全局脉络等紧凑区域复用）。 */
internal fun liveStepHeadline(digest: LiveThinkingDigest): String {
    val lastNode = digest.nodes.lastOrNull()?.title?.trim().orEmpty()
    return when {
        digest.phaseKind == ThinkingPhaseKind.WRAPPING_UP -> "正在整理回复"
        digest.phaseKind == ThinkingPhaseKind.WAITING_EXT || digest.phaseKind == ThinkingPhaseKind.SILENT_WAIT -> digest.stageLabel
        digest.stageLabel in setOf("排队中，等待开始", "正在启动", "遇到波动，等待重试", "等待工作目录空闲") -> digest.stageLabel
        lastNode.isNotEmpty() -> lastNode
        else -> digest.stageLabel
    }
}

/** 对话区运行中视图：无框素纸轻轨（默认露出 1 行浅灰上一步 + 当前步，可点开看全部重点）。 */
@Composable
fun LiveThinkingBlock(
    pendingTask: PendingTask?,
    digest: LiveThinkingDigest,
    leadingAvatar: (@Composable () -> Unit)? = null,
    showStreamingPreview: Boolean = false,
) {
    val anchorMs = remember(pendingTask?.taskId) {
        parseEpochMs(pendingTask?.createdAt) ?: System.currentTimeMillis()
    }
    // 计时起点在本次等待期间只往前不往后：发送后任务 id 才分配下来时不重置计时
    var stableAnchor by remember { mutableLongStateOf(anchorMs) }
    LaunchedEffect(pendingTask?.createdAt) {
        val parsed = parseEpochMs(pendingTask?.createdAt)
        if (parsed != null && parsed < stableAnchor) stableAnchor = parsed
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            nowMs = System.currentTimeMillis()
        }
    }
    val elapsedSec = ((nowMs - stableAnchor) / 1000L).coerceAtLeast(0L)
    val silenceRefMs = digest.lastEventAtMs ?: stableAnchor
    val silenceSec = ((nowMs - silenceRefMs) / 1000L).coerceAtLeast(0L)
    val effectiveStage = remember(digest, silenceSec, elapsedSec) {
        when {
            digest.isStatic ||
                digest.phaseKind == ThinkingPhaseKind.WRAPPING_UP ||
                digest.phaseKind == ThinkingPhaseKind.WAITING_EXT -> digest.stageLabel to digest.phaseKind
            !digest.hasEvents -> when {
                elapsedSec >= 22L -> "等模型返回下一步" to ThinkingPhaseKind.SILENT_WAIT
                elapsedSec >= 7L && digest.phaseKind == ThinkingPhaseKind.STARTING -> "正在思考" to ThinkingPhaseKind.ACTIVE
                else -> digest.stageLabel to digest.phaseKind
            }
            silenceSec >= 22L -> {
                if (digest.waitingHintLabel != null) digest.waitingHintLabel to ThinkingPhaseKind.WAITING_EXT
                else "等模型返回下一步" to ThinkingPhaseKind.SILENT_WAIT
            }
            else -> digest.stageLabel to digest.phaseKind
        }
    }
    val liveStageLabel = effectiveStage.first
    val livePhaseKind = effectiveStage.second

    val pulse = rememberInfiniteTransition(label = "thinkPulse")
    val dotAlpha by pulse.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "dotAlpha"
    )

    val nodes = digest.nodes
    // 打开或切回运行中会话时直接落定最新重点；只有零星 1~2 步新到时轻缓过渡，绝不滞后回放
    var shown by remember(pendingTask?.taskId) { mutableIntStateOf(nodes.size) }
    LaunchedEffect(pendingTask?.taskId, nodes.size) {
        if (shown > nodes.size) shown = nodes.size
        if (nodes.size - shown > 2) shown = nodes.size
        while (shown < nodes.size) {
            shown++
            delay(360)
        }
    }

    val visibleNodes = nodes.take(shown.coerceAtMost(nodes.size))
    val catchingUp = shown in 1 until nodes.size
    val isCalmWait = livePhaseKind == ThinkingPhaseKind.WAITING_EXT || livePhaseKind == ThinkingPhaseKind.SILENT_WAIT
    val liveSpeedActive = digest.liveTokPerSec != null && !digest.isStatic && !isCalmWait && silenceSec <= 2L
    var smoothedTps by remember(pendingTask?.taskId) { mutableIntStateOf(0) }
    LaunchedEffect(digest.liveTokPerSec, liveSpeedActive) {
        val raw = digest.liveTokPerSec
        smoothedTps = when {
            !liveSpeedActive || raw == null -> 0
            smoothedTps <= 0 -> raw
            else -> kotlin.math.round(smoothedTps * 0.6 + raw * 0.4).toInt()
        }
    }
    val label = when {
        catchingUp -> visibleNodes.lastOrNull()?.title ?: liveStageLabel
        livePhaseKind == ThinkingPhaseKind.WRAPPING_UP ||
            livePhaseKind == ThinkingPhaseKind.WAITING_EXT ||
            livePhaseKind == ThinkingPhaseKind.SILENT_WAIT ||
            livePhaseKind == ThinkingPhaseKind.STARTING -> liveStageLabel
        visibleNodes.isNotEmpty() -> visibleNodes.last().title
        else -> liveStageLabel
    }

    // 紧邻当前步之前的 1 条已完成重点：让用户一眼看出「刚刚做了什么 → 现在在做什么」
    val prevStepTitle = remember(visibleNodes, label) {
        val last = visibleNodes.lastOrNull()?.title
        val candidate = if (visibleNodes.isNotEmpty() && last != label) {
            last
        } else if (visibleNodes.size >= 2) {
            visibleNodes[visibleNodes.size - 2].title
        } else null
        candidate?.takeIf { it.isNotBlank() && it != label }
    }

    var expanded by remember(pendingTask?.taskId) { mutableStateOf(false) }
    val canExpand = visibleNodes.size >= 2 || (visibleNodes.size == 1 && visibleNodes[0].detail.isNotEmpty())

    val spinAngle by pulse.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(if (isCalmWait) 2400 else 1150, easing = LinearEasing)),
        label = "thinkSpin"
    )
    val density = LocalDensity.current.density
    val shimmerShift by pulse.animateFloat(
        initialValue = -70f * density,
        targetValue = 280f * density,
        animationSpec = infiniteRepeatable(tween(1950, easing = LinearEasing)),
        label = "textShimmer"
    )

    val avatarLead = if (leadingAvatar != null) 27.dp else 0.dp

    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .animateContentSize(animationSpec = tween(220, easing = FastOutSlowInEasing))
    ) {
        if (!expanded) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .pressOutset(6.dp, 3.dp, RoundedCornerShape(9.dp), enabled = canExpand) { expanded = true }
                    .padding(horizontal = 2.dp, vertical = 2.dp)
            ) {
                // 轻轨上行：仅保留紧邻的 1 条浅灰已完成重点，配 1dp 竖发丝直连下方微环
                if (prevStepTitle != null) {
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.Top
                    ) {
                        if (leadingAvatar != null) {
                            Spacer(Modifier.width(avatarLead))
                        }
                        Column(
                            Modifier.width(14.dp).fillMaxHeight(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Spacer(Modifier.height(6.dp))
                            Box(
                                Modifier
                                    .size(4.5.dp)
                                    .background(Color(0xFFB4BAC9), CircleShape)
                            )
                            Box(
                                Modifier
                                    .padding(top = 3.dp, bottom = 1.dp)
                                    .width(1.dp)
                                    .weight(1f)
                                    .heightIn(min = 10.dp)
                                    .background(Color(0xFFE3E7F1))
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        AnimatedContent(
                            targetState = prevStepTitle,
                            transitionSpec = {
                                (fadeIn(tween(240)) + slideInVertically(tween(240)) { it / 2 }) togetherWith
                                    (fadeOut(tween(160)) + slideOutVertically(tween(160)) { -it / 2 })
                            },
                            modifier = Modifier.weight(1f).padding(bottom = 5.dp).clipToBounds(),
                            label = "prevStep"
                        ) { text ->
                            Text(
                                text = text,
                                fontSize = 12.sp,
                                lineHeight = 16.5.sp,
                                color = Brand.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // 轻轨下行：当前正在推进 / 等待外部的实时状态
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (leadingAvatar != null) {
                        leadingAvatar()
                    }
                    LiveStatusRing(
                        spinAngle = spinAngle,
                        isStatic = digest.isStatic,
                        isCalm = isCalmWait
                    )
                    AnimatedContent(
                        targetState = label,
                        transitionSpec = {
                            ((slideInVertically(tween(260)) { it } + fadeIn(tween(260))) togetherWith
                                (slideOutVertically(tween(200)) { -it } + fadeOut(tween(150))))
                                .using(SizeTransform(clip = true))
                        },
                        modifier = Modifier.weight(1f, fill = false).clipToBounds(),
                        label = "liveStage"
                    ) { text ->
                        val textStyle = if (digest.isStatic || isCalmWait) {
                            TextStyle(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Brand.Muted
                            )
                        } else {
                            TextStyle(
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color(0xFF727887),
                                        Brand.Navy,
                                        Color(0xFF7E94DC),
                                        Color(0xFF727887)
                                    ),
                                    start = Offset(shimmerShift - 64f * density, 0f),
                                    end = Offset(shimmerShift + 64f * density, 14f * density)
                                )
                            )
                        }
                        Text(
                            text = text,
                            style = textStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    AnimatedVisibility(
                        visible = liveSpeedActive && smoothedTps > 0,
                        enter = fadeIn(tween(180)),
                        exit = fadeOut(tween(180))
                    ) {
                        Text(
                            "· 约 $smoothedTps tok/s",
                            style = TextStyle(
                                fontSize = 12.sp,
                                color = Brand.IndigoSoft,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (elapsedSec > 0) {
                        Text(
                            "· ${formatDurationSec(elapsedSec)}",
                            style = TextStyle(fontSize = 12.sp, color = Brand.Subtle, fontFeatureSettings = "tnum"),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (canExpand) {
                        AppIcons.ChevronRight(Brand.Subtle, 13.dp)
                    }
                }
            }
        } else {
            // 展开态：顶栏收起触发 + 完整无框重点时间轨
            val headerSummary = when (livePhaseKind) {
                ThinkingPhaseKind.WAITING_EXT -> liveStageLabel
                ThinkingPhaseKind.SILENT_WAIT -> "等模型返回下一步"
                ThinkingPhaseKind.WRAPPING_UP -> "正在整理回复"
                else -> "推进中 · ${visibleNodes.size} 步"
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressOutset(6.dp, 3.dp, RoundedCornerShape(9.dp)) { expanded = false }
                    .padding(vertical = 3.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (leadingAvatar != null) {
                    leadingAvatar()
                }
                LiveStatusRing(
                    spinAngle = spinAngle,
                    isStatic = digest.isStatic,
                    isCalm = isCalmWait
                )
                Text(
                    text = headerSummary,
                    style = TextStyle(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isCalmWait) Brand.Muted else Brand.InkSoft,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                AnimatedVisibility(
                    visible = liveSpeedActive && smoothedTps > 0,
                    enter = fadeIn(tween(180)),
                    exit = fadeOut(tween(180))
                ) {
                    Text(
                        "· 约 $smoothedTps tok/s",
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = Brand.IndigoSoft,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum"
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
                if (elapsedSec > 0) {
                    Text(
                        "· ${formatDurationSec(elapsedSec)}",
                        style = TextStyle(fontSize = 12.sp, color = Brand.Subtle, fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false
                    )
                }
                Box(Modifier.rotate(90f)) {
                    AppIcons.ChevronRight(Brand.Subtle, 13.dp)
                }
            }

            Box(Modifier.padding(start = avatarLead, top = 6.dp)) {
                val railNodes = remember(visibleNodes, livePhaseKind, liveStageLabel) {
                    val tailDistinct = liveStageLabel.isNotBlank() &&
                        visibleNodes.lastOrNull()?.title != liveStageLabel &&
                        (livePhaseKind == ThinkingPhaseKind.WAITING_EXT ||
                            livePhaseKind == ThinkingPhaseKind.SILENT_WAIT ||
                            livePhaseKind == ThinkingPhaseKind.WRAPPING_UP)
                    if (tailDistinct) visibleNodes + ThinkingNode(liveStageLabel, isThinking = false)
                    else visibleNodes
                }
                ThinkingMilestoneRail(
                    nodes = railNodes,
                    isLive = true,
                    activeDotAlpha = if (isCalmWait) 0.55f + 0.35f * dotAlpha else dotAlpha,
                    maxVisibleLive = 6
                )
            }
        }

        if (showStreamingPreview && digest.streamingAnswer.isNotBlank()) {
            val previewText = remember(digest.streamingAnswer) {
                digest.streamingAnswer.trim().takeLast(360)
            }
            Text(
                text = previewText,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = Brand.InkSoft,
                maxLines = 6,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = if (leadingAvatar != null) 27.dp else 22.dp, top = 6.dp, end = 4.dp)
            )
        }
    }
}

@Composable
private fun LiveStatusRing(
    spinAngle: Float,
    isStatic: Boolean,
    isCalm: Boolean,
) {
    Canvas(Modifier.size(14.dp)) {
        val sw = 1.5.dp.toPx()
        val inset = sw / 2f
        val arcSize = Size(size.width - sw, size.height - sw)
        drawCircle(
            color = Color(0xFFE2E6F2),
            radius = (size.minDimension - sw) / 2f,
            style = Stroke(sw)
        )
        if (isStatic) {
            drawArc(
                color = Brand.Lavender,
                startAngle = -90f,
                sweepAngle = 110f,
                useCenter = false,
                topLeft = Offset(inset, inset),
                size = arcSize,
                style = Stroke(sw, cap = StrokeCap.Round)
            )
        } else {
            rotate(spinAngle) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.15f to if (isCalm) Color(0xFFC2CBE6) else Color(0xFFA5B4E4),
                        0.42f to if (isCalm) Brand.IndigoSoft else Color(0xFF3B52A8),
                        0.55f to Color.Transparent
                    ),
                    startAngle = 0f,
                    sweepAngle = if (isCalm) 135f else 175f,
                    useCenter = false,
                    topLeft = Offset(inset, inset),
                    size = arcSize,
                    style = Stroke(sw, cap = StrokeCap.Round)
                )
            }
        }
    }
}

/** 已完成回复上方的极简可折叠思考节点条（默认收起成一行；展开后可选展示耗时三段拆解）。 */
@Composable
fun SettledThinkingSummary(
    nodes: List<ThinkingNode>,
    elapsedMs: Long?,
    tokPerSec: Int? = null,
    breakdown: TaskTimingBreakdown? = null,
    baselineThinkMs: Long? = null,
) {
    val validSpeed = tokPerSec?.takeIf { it > 0 } ?: breakdown?.tokPerSec?.takeIf { it > 0 }
    if (nodes.isEmpty() && validSpeed == null && breakdown == null) return
    val expandable = nodes.isNotEmpty() || breakdown != null
    var expanded by remember(nodes.size, breakdown != null) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Row(
            Modifier
                .pressOutset(6.dp, 3.dp, RoundedCornerShape(9.dp), enabled = expandable) { expanded = !expanded }
                .padding(vertical = 3.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            val label = buildString {
                if (elapsedMs != null && elapsedMs >= 1000L) {
                    append("已思考 ${formatDurationSec(elapsedMs / 1000L)}")
                } else if (nodes.isNotEmpty()) {
                    append("思考过程")
                }
                if (nodes.isNotEmpty()) {
                    append(" · ${nodes.size} 步")
                }
                if (validSpeed != null) {
                    if (isNotEmpty()) append(" · ")
                    append("约 $validSpeed tok/s")
                }
            }
            Text(
                label,
                style = TextStyle(fontSize = 12.sp, color = Brand.Muted, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum")
            )
            if (expandable) {
                Box(Modifier.rotate(if (expanded) 90f else 0f)) {
                    AppIcons.ChevronRight(Brand.Subtle, 13.dp)
                }
            }
        }

        if (expandable) {
            AnimatedVisibility(visible = expanded) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (breakdown != null) {
                        TimingBreakdownStrip(
                            breakdown = breakdown,
                            baselineThinkMs = baselineThinkMs,
                        )
                    }
                    if (nodes.isNotEmpty()) {
                        ThinkingMilestoneRail(
                            nodes = nodes,
                            isLive = false,
                            activeDotAlpha = 1f,
                            maxVisibleLive = 6
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimingBreakdownStrip(
    breakdown: TaskTimingBreakdown,
    baselineThinkMs: Long?,
) {
    val total = breakdown.totalMs.coerceAtLeast(1L)
    val thinkColor = Color(0xFF94A3C8)
    val toolColor = Color(0xFFCBD2DF)
    val genColor = Color(0xFF3B52A8)

    val parts = buildList {
        if (breakdown.thinkMs >= 100L) add(Triple("思考", breakdown.thinkMs, thinkColor))
        if (breakdown.toolMs >= 100L) add(Triple("工具", breakdown.toolMs, toolColor))
        if (breakdown.genMs >= 100L) add(Triple("吐字", breakdown.genMs, genColor))
    }
    if (parts.isEmpty()) return

    val diag: Pair<String, Color>? = when {
        breakdown.toolMs >= 3_000L && breakdown.toolMs * 100L >= total * 55L ->
            "耗时主要在工具执行，模型本身响应正常" to Brand.Muted
        baselineThinkMs != null && baselineThinkMs >= 1_000L &&
            breakdown.thinkMs >= (baselineThinkMs * 2.5).toLong() && breakdown.thinkMs >= 8_000L ->
            "本次思考等待 ${formatBriefSec(breakdown.thinkMs)}，高于近期中位数（${formatBriefSec(baselineThinkMs)}）" to Color(0xFFB45309)
        breakdown.thinkMs >= 10_000L && breakdown.thinkMs * 100L >= total * 70L ->
            "主要耗时在思考与首响等待（可能排队或缓存重建）" to Brand.IndigoSoft
        else -> null
    }

    Column(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFFF7F8FC), RoundedCornerShape(10.dp))
            .border(0.75.dp, Color(0xFFECEFF5), RoundedCornerShape(10.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp)
    ) {
        Row(
            Modifier.fillMaxWidth().height(3.5.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            parts.forEach { (_, ms, color) ->
                val weightVal = (ms.toFloat() / total.toFloat()).coerceAtLeast(0.05f)
                Box(
                    Modifier
                        .weight(weightVal)
                        .fillMaxHeight()
                        .background(color, RoundedCornerShape(2.dp))
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            parts.forEach { (label, ms, color) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(Modifier.size(6.dp).background(color, CircleShape))
                    Text(
                        "$label ${formatBriefSec(ms)}",
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            color = Brand.Muted,
                            fontWeight = FontWeight.Medium,
                            fontFeatureSettings = "tnum"
                        ),
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
        if (diag != null) {
            Spacer(Modifier.height(6.dp))
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color(0xFFEAEFF7)))
            Spacer(Modifier.height(5.dp))
            Text(
                diag.first,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = diag.second,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ThinkingMilestoneRail(
    nodes: List<ThinkingNode>,
    isLive: Boolean,
    activeDotAlpha: Float,
    maxVisibleLive: Int,
) {
    var showAll by remember { mutableStateOf(false) }
    val collapsible = nodes.size > maxVisibleLive
    val hiddenCount = if (collapsible && !showAll) nodes.size - maxVisibleLive else 0
    val displayed = if (hiddenCount > 0) nodes.drop(hiddenCount) else nodes

    Column(Modifier.fillMaxWidth().padding(start = 1.dp)) {
        if (collapsible) {
            Text(
                if (showAll) "收起更早 ${nodes.size - maxVisibleLive} 步" else "展开更早 $hiddenCount 步",
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
                color = Brand.Navy,
                modifier = Modifier
                    .padding(start = 20.dp, bottom = 6.dp)
                    .pressOutset(6.dp, 3.dp, RoundedCornerShape(7.dp)) { showAll = !showAll }
                    .padding(vertical = 1.dp, horizontal = 2.dp)
            )
        }
        displayed.forEachIndexed { idx, node ->
            val isLast = idx == displayed.lastIndex
            val isActive = isLive && isLast
            var detailExpanded by remember(node.title) { mutableStateOf(false) }
            val hasDetail = node.detail.isNotEmpty()

            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    Modifier.width(12.dp).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Spacer(Modifier.height(6.dp))
                    Box(
                        Modifier
                            .size(if (isActive) 5.5.dp else 4.5.dp)
                            .alpha(if (isActive) activeDotAlpha else 0.72f)
                            .background(if (isActive) Brand.Navy else Color(0xFFA9B0BF), CircleShape)
                    )
                    if (!isLast) {
                        Box(
                            Modifier
                                .padding(top = 3.dp)
                                .width(1.dp)
                                .weight(1f)
                                .background(Brand.Border)
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(
                    Modifier
                        .weight(1f)
                        .padding(bottom = if (isLast) 2.dp else 7.dp)
                        .then(
                            if (hasDetail) Modifier.pressOutset(6.dp, 3.dp, RoundedCornerShape(7.dp)) { detailExpanded = !detailExpanded }
                            else Modifier
                        )
                ) {
                    Text(
                        text = node.title,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = if (isActive) Brand.InkSoft else Brand.Muted,
                        fontWeight = if (isActive || node.isThinking) FontWeight.Medium else FontWeight.Normal,
                        maxLines = if (detailExpanded) Int.MAX_VALUE else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    AnimatedVisibility(visible = detailExpanded && hasDetail) {
                        Text(
                            text = node.detail,
                            fontSize = 12.sp,
                            lineHeight = 17.5.sp,
                            color = Brand.Subtle,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

package com.gatar.recipedealer.web

import com.gatar.recipedealer.model.CaptureJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * Shared AI-chat conversations (ChatGPT, Gemini, Claude, …). The person often works a recipe out with the assistant,
 * so the page holds drafts before the final version; Readability glues the answers together without who said what.
 * The phone reads the turns with their roles (`User:` / `Assistant:`) for the server's LLM, which takes the last
 * complete version plus the later changes (backend prompt p6, user 2026-12-01).
 */
object AiChat {
    data class Turn(val role: String, val text: String)

    // same hosts as the backend's LlmInputBuilder.sourceKind
    // share.gemini.google: Gemini's share links (they redirect to gemini.google.com/share/…)
    private val HOSTS = listOf("chatgpt.com", "chat.openai.com", "gemini.google.com", "share.gemini.google", "claude.ai", "perplexity.ai",
        "copilot.microsoft.com", "grok.com", "chat.deepseek.com", "chat.mistral.ai")

    fun isChat(url: String?): Boolean {
        val u = url?.lowercase() ?: return false
        val host = u.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore(':')
        if (u.substringAfter("://").startsWith("g.co/gemini/")) return true
        return HOSTS.any { host == it || host.endsWith(".$it") }
    }

    /** `User:` / `Assistant:` blocks in page order; null without at least one turn of each. */
    fun format(turns: List<Turn>): String? {
        val kept = turns.filter { it.text.isNotBlank() && it.role in ROLES }
        if (kept.none { it.role == "user" } || kept.none { it.role == "assistant" }) return null
        return kept.joinToString("\n\n") { "${ROLES.getValue(it.role)}:\n${it.text.trim()}" }
    }

    /** More than one question: the answers may be drafts, only the server's LLM can tell the final version. */
    fun hasDrafts(turns: List<Turn>) = turns.count { it.role == "user" && it.text.isNotBlank() } > 1

    suspend fun turns(page: PageController): List<Turn> = parse(page.eval(SCRIPT))

    internal fun parse(evalResult: String?): List<Turn> = runCatching {
        // evaluateJavascript returns the script's string result JSON-encoded
        val inner = CaptureJson.parseToJsonElement(evalResult ?: return emptyList()).jsonPrimitive.contentOrNull
            ?: return emptyList()
        CaptureJson.parseToJsonElement(inner).jsonArray.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val role = (o["role"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            val text = (o["text"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
            Turn(role, text)
        }
    }.getOrDefault(emptyList())

    private val ROLES = mapOf("user" to "User", "assistant" to "Assistant")

    /**
     * Turns in document order with `innerText` (keeps line breaks). Buttons of the answers (suggested follow-ups, copy /
     * share) and menus are left out; on the mobile layout the question itself is a button. Off-screen `innerText` can
     * be empty (no layout): then the tree is walked with line breaks around block elements. Screen-reader-only labels
     * are left out (Gemini puts "You said …" before every question). Checked on live share pages (2026-12-01):
     * ChatGPT `li[data-message-role]`; Gemini `user-query` / `message-content` (no `model-response` there). The
     * other selectors (ChatGPT app, Claude, Gemini app) are the sites' known markup, not checked.
     */
    private val SCRIPT = """
(function () {
  var sel = [
    ['[data-message-role="user"],[data-message-author-role="user"]', 'user'],
    ['[data-message-role="assistant"],[data-message-author-role="assistant"]', 'assistant'],
    ['[data-testid="user-message"],user-query', 'user'],
    ['.font-claude-response,.font-claude-message,model-response,message-content', 'assistant']
  ];
  var found = [];
  sel.forEach(function (s) {
    document.querySelectorAll(s[0]).forEach(function (el) { found.push({ el: el, role: s[1] }); });
  });
  // outermost matches only, in page order
  found = found.filter(function (f) {
    return !found.some(function (g) { return g.el !== f.el && g.el.contains(f.el); });
  });
  found.sort(function (a, b) {
    return a.el.compareDocumentPosition(b.el) & Node.DOCUMENT_POSITION_FOLLOWING ? -1 : 1;
  });
  var SKIP = /^(SCRIPT|STYLE|SVG|NOSCRIPT)$/i;
  var NOISE = /^(group|status|menu|menuitem)$/;
  var HIDDEN = '.cdk-visually-hidden,.sr-only,.visually-hidden';
  var BLOCK = /^(P|DIV|LI|UL|OL|H[1-6]|PRE|BLOCKQUOTE|TR|TABLE|SECTION|ARTICLE|HR)$/i;
  // without layout (off-screen WebView) innerText can be empty: walk the tree, a line break around block elements
  function walk(node, parts, skipButtons, root) {
    if (node.nodeType === 3) { parts.push(node.nodeValue); return; }
    if (node.nodeType !== 1 || SKIP.test(node.tagName)) return;
    if (NOISE.test(node.getAttribute('role') || '') || node.matches(HIDDEN)) return;
    if (skipButtons && node.tagName === 'BUTTON') return;
    if (node.tagName === 'BR') { parts.push('\n'); return; }
    var block = BLOCK.test(node.tagName);
    if (block) parts.push('\n');
    if (node.tagName === 'LI' && node !== root) parts.push('- ');
    for (var c = node.firstChild; c; c = c.nextSibling) walk(c, parts, skipButtons, root);
    if (block) parts.push('\n');
  }
  function treeText(el, skipButtons) {
    var parts = [];
    walk(el, parts, skipButtons, el);
    return parts.join('').replace(/[ \t]*\n[ \t]*/g, '\n').replace(/\n{3,}/g, '\n\n').trim();
  }
  var out = found.map(function (f) {
    // the answer's buttons are suggested follow-ups, copy / share; the mobile layout puts the question in a button
    var skipButtons = f.role === 'assistant';
    var noise = '[role=group],[role=status],[role=menu],' + HIDDEN + (skipButtons ? ',button' : '');
    var hidden = Array.prototype.slice.call(f.el.querySelectorAll(noise));
    var before = hidden.map(function (h) { return h.style.display; });
    hidden.forEach(function (h) { h.style.display = 'none'; });
    var text = (f.el.innerText || '').trim();
    hidden.forEach(function (h, i) { h.style.display = before[i]; });
    if (!text) text = treeText(f.el, skipButtons);
    return { role: f.role, text: text };
  });
  return JSON.stringify(out);
})()
""".trimIndent()
}

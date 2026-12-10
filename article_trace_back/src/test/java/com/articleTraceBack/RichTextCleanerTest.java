package com.articleTraceBack;

import com.articleTraceBack.Utils.RichTextCleaner;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 富文本白名单清洗。
 *
 * <p>这是文章正文通往 {@code v-html} 的唯一关卡——脏 HTML 会变成存储型 XSS，
 * 而前端无法补救（富文本要么全转义、排版全毁，要么不转义、有 XSS）。</p>
 *
 * <pre>mvn test -Dtest=RichTextCleanerTest</pre>
 */
public class RichTextCleanerTest {

    @Test
    public void testStripsScriptAndEventHandlers() {
        String dirty = "<p>正文</p><script>alert(1)</script>"
                + "<img src=\"https://a.com/x.png\" onerror=\"alert(2)\">"
                + "<div onclick=\"alert(3)\">点我</div>";

        String clean = RichTextCleaner.cleanToSafeHtml(dirty);

        assertFalse(clean.contains("<script"), "script 标签应被剔除");
        assertFalse(clean.toLowerCase().contains("alert(1)"), "脚本内容不应残留");
        assertFalse(clean.contains("onerror"), "onerror 应被剔除");
        assertFalse(clean.contains("onclick"), "onclick 应被剔除");
        // 正文本身要留住
        assertTrue(clean.contains("正文"));
        assertTrue(clean.contains("点我"));
    }

    @Test
    public void testBlocksJavascriptProtocol() {
        String dirty = "<a href=\"javascript:alert(1)\">链接</a>"
                + "<img src=\"javascript:alert(2)\">";

        String clean = RichTextCleaner.cleanToSafeHtml(dirty);

        assertFalse(clean.contains("javascript:"), "javascript: 伪协议应被挡掉");
        assertTrue(clean.contains("链接"), "链接文字应保留");
    }

    @Test
    public void testKeepsFormattingAndClass() {
        // 存量文章的对齐/缩进靠 class 表达，清洗不能把它抹掉
        String rich = "<p class=\"ql-align-center\"><strong>加粗</strong></p>"
                + "<img src=\"https://a.com/x.png\" alt=\"图\" width=\"100\">"
                + "<a href=\"https://a.com\" target=\"_blank\">站外</a>"
                + "<ul><li>条目</li></ul>";

        String clean = RichTextCleaner.cleanToSafeHtml(rich);

        assertTrue(clean.contains("<strong>"), "加粗应保留");
        assertTrue(clean.contains("ql-align-center"), "class 应保留，否则排版丢失");
        assertTrue(clean.contains("https://a.com/x.png"), "正常图片地址应保留");
        assertTrue(clean.contains("alt=\"图\""), "img 的 alt 应保留");
        assertTrue(clean.contains("target=\"_blank\""), "a 的 target 应保留");
        assertTrue(clean.contains("<li>"), "列表应保留");
    }

    @Test
    public void testKeepsRasterBase64Image() {
        // 编辑器插入的图片就是这个形态：一刀切删掉，作者看到的就是「编辑时看得见、保存后没了」
        String withImage = "<p>前</p><img src=\"data:image/png;base64,AAAA\"><p>后</p>";
        // 有些编辑器会多带一段 charset，不能因此就当成不认识的 data: 删掉
        String withCharset = "<img src=\"data:image/jpeg;charset=utf-8;base64,BBBB\">";

        String clean = RichTextCleaner.cleanToSafeHtml(withImage);

        assertTrue(clean.contains("data:image/png;base64,AAAA"), "位图内联图应保留");
        assertTrue(clean.contains("前") && clean.contains("后"), "正文其余部分不受影响");
        assertTrue(RichTextCleaner.cleanToSafeHtml(withCharset).contains("BBBB"), "带 charset 段的位图也应保留");
    }

    @Test
    public void testDropsNonRasterDataImage() {
        // SVG 能内嵌脚本，而正文是 v-html 直渲染：放进来就是一个存储型 XSS 的口子
        String svg = "<p>前</p><img src=\"data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=\"><p>后</p>";
        String htmlData = "<img src=\"data:text/html;base64,PHNjcmlwdD4=\">";

        String cleanSvg = RichTextCleaner.cleanToSafeHtml(svg);

        assertFalse(cleanSvg.contains("svg"), "SVG 内联图应剔除");
        assertTrue(cleanSvg.contains("前") && cleanSvg.contains("后"), "正文其余部分应保留");
        assertFalse(RichTextCleaner.cleanToSafeHtml(htmlData).contains("text/html"), "非图片 data URI 应剔除");
    }

    @Test
    public void testKeepsSafeInlineStyles() {
        // TipTap 这类编辑器把对齐/颜色写成 style，排版属性要能存住（颜色只认 hex / 命名色，rgb() 会被拒）
        String rich = "<p style=\"text-align: center\">居中</p>"
                + "<span style=\"color: #ff0000\">红色</span>"
                + "<span style=\"background-color: #00ff00\">底色</span>"
                + "<span style=\"font-size: 18px\">字号</span>"
                + "<p style=\"padding-left: 2em\">缩进</p>"
                + "<table style=\"min-width: 50px\"><colgroup><col style=\"min-width: 25px\"></colgroup></table>";

        String clean = RichTextCleaner.cleanToSafeHtml(rich);

        assertTrue(clean.contains("text-align:center"), "对齐应保留");
        assertTrue(clean.contains("color:#ff0000"), "颜色应保留");
        assertTrue(clean.contains("background-color:#00ff00"), "背景色应保留");
        assertTrue(clean.contains("font-size:18px"), "字号应保留");
        assertTrue(clean.contains("padding-left:2em"), "缩进应保留");
        assertTrue(clean.contains("min-width:25px"), "列宽应保留");
    }

    @Test
    public void testDropsDangerousStyles() {
        // 能发请求、能盖页面、能藏内容的属性一律不留
        String dirty = "<p style=\"position: fixed; top: 0; left: 0; z-index: 9999; display: none\">误导</p>"
                + "<div style=\"background-image: url(https://evil.example/x.png)\">追踪</div>"
                + "<span style=\"color: expression(alert(1))\">表达式</span>"
                + "<span style=\"color: var(--x); text-align: center\">混合</span>";

        String clean = RichTextCleaner.cleanToSafeHtml(dirty);

        assertFalse(clean.contains("position"), "position 应剔除");
        assertFalse(clean.contains("z-index"), "z-index 应剔除");
        assertFalse(clean.contains("display"), "display 应剔除");
        assertFalse(clean.toLowerCase().contains("url("), "url() 应剔除，避免外部请求");
        assertFalse(clean.contains("expression"), "expression 应剔除");
        assertFalse(clean.contains("var("), "var() 应剔除");
        // 同一条 style 里的合法声明要留住，非法声明单独丢
        assertTrue(clean.contains("text-align:center"), "混合 style 里的合法声明应保留");
        assertTrue(clean.contains("误导") && clean.contains("追踪"), "正文本身不受影响");
    }

    @Test
    public void testDropsStyleWhenNothingAllowed() {
        String dirty = "<p style=\"position: fixed\">正文</p>";

        String clean = RichTextCleaner.cleanToSafeHtml(dirty);

        assertFalse(clean.contains("style="), "整条都被拒时 style 属性要移除，不留空壳");
        assertTrue(clean.contains("正文"));
    }

    @Test
    public void testKeepsNonAsciiAsPlainText() {
        // 清洗器默认会把全角标点 / emoji 写成数字实体，存进对象存储后与原文混排，
        // 不走 unescape 的下游（导出、直接读对象）会看到 &#xff0c; 这类乱码
        String raw = "<p>中文，标点：测试？emoji 😀</p>";

        String clean = RichTextCleaner.cleanToSafeHtml(raw);

        assertTrue(clean.contains("中文，标点：测试？"), "全角标点应保持原字符：" + clean);
        assertTrue(clean.contains("😀"), "emoji 应保持原字符：" + clean);
        assertFalse(clean.contains("&#"), "不应残留数字实体：" + clean);
    }

    @Test
    public void testAsciiEntitiesStayEncoded() {
        // 只还原码点 ≥ 0x80 的实体：`&#60;` 解出来就是 `<`，会重新变成标签
        String raw = "<p>a &lt; b &#60; c</p>";

        String clean = RichTextCleaner.cleanToSafeHtml(raw);

        assertFalse(clean.contains("<p>a < b"), "小于号不能解成标签：" + clean);
        assertTrue(clean.contains("&lt;"), "ASCII 实体保持编码：" + clean);
    }

    @Test
    public void testNullAndEmptyAreSafe() {
        assertEquals("", RichTextCleaner.cleanToSafeHtml(null));
        assertEquals("", RichTextCleaner.cleanToSafeHtml(""));
    }

    @Test
    public void testPlainTextPassesThrough() {
        assertEquals("就是一段普通文字", RichTextCleaner.cleanToSafeHtml("就是一段普通文字"));
    }

    /** P1-2：img 的 alt / title 要进扫描文本，否则 <img alt="违禁词"> 送审扫不出、渲染时却可见 */
    @Test
    public void testPlainTextIncludesImageAltAndTitle() {
        String html = "<p>正文</p><img src=\"https://a.com/x.png\" alt=\"zz违禁alt\" title=\"zz违禁title\">";
        String text = RichTextCleaner.cleanToPlainText(html);

        assertTrue(text.contains("zz违禁alt"), "alt 应并入扫描文本");
        assertTrue(text.contains("zz违禁title"), "title 应并入扫描文本");
        assertFalse(text.contains("a.com"), "图片地址本身不该进文本");
    }

    /** base64 内联图原先被正则整段剥掉，连 alt 一起丢——恰好是绕过通道 */
    @Test
    public void testPlainTextIncludesBase64ImageAlt() {
        String html = "<img src=\"data:image/png;base64,AAAA\" alt=\"zz违禁base64alt\">";
        String text = RichTextCleaner.cleanToPlainText(html);

        assertTrue(text.contains("zz违禁base64alt"), "base64 图的 alt 也要进扫描文本");
        assertFalse(text.contains("AAAA"), "base64 数据本身不该进文本");
    }

    @Test
    public void testPlainTextDropsImageWithoutAlt() {
        String html = "<p>前</p><img src=\"https://a.com/x.png\"><p>后</p>";
        String text = RichTextCleaner.cleanToPlainText(html);

        assertEquals("前 后", text, "无属性的图片整张移除，不留痕迹");
    }
}

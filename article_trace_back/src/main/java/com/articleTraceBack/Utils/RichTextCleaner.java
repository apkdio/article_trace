package com.articleTraceBack.Utils;


import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Entities;
import org.jsoup.nodes.TextNode;
import org.owasp.html.CssSchema;
import org.owasp.html.HtmlPolicyBuilder;
import org.owasp.html.PolicyFactory;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// 富文本清洗工具

public class RichTextCleaner {

    private RichTextCleaner() {
    }

    /** 允许留在正文里的内联图片：只认位图（{@code data:image/svg+xml} 能内嵌脚本，而正文是 {@code v-html} 直渲染）。 */
    private static final Pattern SAFE_IMAGE_SRC = Pattern.compile(
            "^(?:https?://\\S+|data:image/(?:png|jpe?g|gif|webp|bmp);[^,]*base64,[A-Za-z0-9+/=_\\-\\s]+)$",
            Pattern.CASE_INSENSITIVE);

    /** 链接只认这三种前缀，挡掉 javascript: / vbscript: 之类的伪协议（策略里的 matching 是整串匹配） */
    private static final Pattern SAFE_LINK_HREF = Pattern.compile(
            "^(?:https?://\\S+|mailto:\\S+)$", Pattern.CASE_INSENSITIVE);

    /** 清洗器输出的数字字符引用：{@code &#xff0c;} 或 {@code &#x1f600;} */
    private static final Pattern NON_ASCII_ENTITY = Pattern.compile("&#(?:[xX]([0-9a-fA-F]{1,6})|(\\d{1,7}));");

    /**
     * 正文白名单：标签沿用原来 jsoup relaxed 那套，属性按元素放行。
     * style 交给 CSS schema 逐属性校验——只认排版属性，position / display / url() 这类进不来。
     */
    private static final PolicyFactory POLICY = new HtmlPolicyBuilder()
            .allowElements(
                    "a", "b", "blockquote", "br", "caption", "cite", "code", "col", "colgroup",
                    "dd", "div", "dl", "dt", "em", "h1", "h2", "h3", "h4", "h5", "h6",
                    "i", "li", "ol", "p", "pre", "q", "small", "span", "strike",
                    "strong", "sub", "sup", "table", "tbody", "td", "tfoot", "th", "thead", "tr",
                    "u", "ul", "figure", "figcaption", "hr")
            .allowElements((elementName, attrs) -> {
                if (!"img".equals(elementName)) {
                    return elementName;
                }
                // src 不安全的图片整张丢掉：留一个没 src 的 img 在正文里没有意义
                for (int i = 0, n = attrs.size(); i + 1 < n; i += 2) {
                    if ("src".equals(attrs.get(i))) {
                        return SAFE_IMAGE_SRC.matcher(attrs.get(i + 1).trim()).matches() ? elementName : null;
                    }
                }
                return null;
            }, "img")
            .allowAttributes("class").globally()
            .allowAttributes("alt", "width", "height").onElements("img")
            .allowAttributes("src").matching(SAFE_IMAGE_SRC).onElements("img")
            .allowAttributes("target", "rel").onElements("a")
            .allowAttributes("href").matching(SAFE_LINK_HREF).onElements("a")
            .allowUrlProtocols("http", "https", "mailto", "data")
            .allowStyling(CssSchema.withProperties(List.of(
                    "text-align", "color", "background-color", "font-size",
                    "padding-left", "width", "min-width")))
            .toFactory();

    /** 按白名单清洗富文本并保留排版；正文会经 {@code v-html} 直渲染，因此保存与回显都必须调用。 */
    public static String cleanToSafeHtml(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        // 内联图片（base64）**保留**：编辑器插入的图就是这个形态，早先一刀切删掉，
        // 结果就是「编辑时看得见、保存后没了」。正文最终落在 RustFS 对象里、库里只有对象名，
        // 所以胖的是请求体而不是数据库；非位图的 data: 在 element policy 里整张丢掉。
        return decodeNonAsciiEntities(POLICY.sanitize(html));
    }

    /**
     * 数字实体还原：清洗器会把全角标点、emoji 这类字符写成 {@code &#xff0c;}，
     * 与存量文章的原文字符混在一起，不走 unescape 的下游（导出、直接读对象的脚本）会看到乱码。
     * 只还原码点 ≥ 0x80 的，`&#60;` 这类 ASCII 实体保持编码，避免解出 `<` 重新变成标签。
     */
    private static String decodeNonAsciiEntities(String html) {
        Matcher matcher = NON_ASCII_ENTITY.matcher(html);
        StringBuilder out = new StringBuilder(html.length());
        while (matcher.find()) {
            int codePoint = matcher.group(1) != null
                    ? Integer.parseInt(matcher.group(1), 16)
                    : Integer.parseInt(matcher.group(2));
            boolean printable = codePoint >= 0x80
                    && Character.isValidCodePoint(codePoint)
                    && !(codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE);
            matcher.appendReplacement(out, printable
                    ? Matcher.quoteReplacement(new String(Character.toChars(codePoint)))
                    : Matcher.quoteReplacement(matcher.group()));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /** 清洗富文本为纯文本（去标签 / 脚本 / 图片），用于敏感词校验 */
    public static String cleanToPlainText(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }

        Document.OutputSettings outputSettings = new Document.OutputSettings()
                .prettyPrint(false)   // 不格式化输出，减少空白
                .escapeMode(Entities.EscapeMode.xhtml); // 可选

        Document doc = Jsoup.parse(html);
        doc.outputSettings(outputSettings);

        // 移除所有脚本和样式标签
        doc.select("script, style, link, meta, noscript").remove();

        // img 的属性值不会进 doc.text()：alt / title 里的文字要并入扫描文本，否则
        // <img alt="违禁词"> 送审扫不出来、渲染时却看得见（base64 内联图同理，早先正则整段剥掉时也连 alt 一起丢了）
        for (Element img : doc.select("img")) {
            String attrText = (img.attr("alt").trim() + " " + img.attr("title").trim()).trim();
            if (attrText.isEmpty()) {
                img.remove();
            } else {
                img.replaceWith(new TextNode(" " + attrText + " "));
            }
        }

        // 可选：将 <br> 和块级标签替换为换行符（便于阅读）
        doc.select("br").after("\n");
        doc.select("p, div, h1, h2, h3, h4, h5, h6, li").after("\n");

        // 提取纯文本
        String text = doc.text();

        // 3. 后处理：合并多余空白、去掉首尾空格
        text = text.replaceAll("\\s+", " ").trim();

        return text;
    }
}
package com.articleTraceBack.Utils;


import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Entities;
import org.jsoup.nodes.TextNode;
import org.jsoup.safety.Safelist;

import java.util.Map;
import java.util.regex.Pattern;

// 富文本清洗工具

public class RichTextCleaner {

    private RichTextCleaner() {
    }

    /** 允许留在正文里的内联图片：只认位图（{@code data:image/svg+xml} 能内嵌脚本，而正文是 {@code v-html} 直渲染）。 */
    private static final Pattern RASTER_DATA_IMAGE = Pattern.compile(
            "^data:image/(png|jpe?g|gif|webp|bmp);(?:charset=[^;]+;)?base64,");

    /**
    * 落库/回显用的白名单：在 {@link Safelist#relaxed()} 基础上放行 class（排版依赖它）并限定图片与链接协议。
    * style 只放行给下面的属性级过滤器，逐条挑出排版属性和受限值；脚本、事件属性（on*）一律不在白名单内。
    */
    private static final Safelist SAFELIST = Safelist.relaxed()
            .addTags("figure", "figcaption", "hr")
            .addAttributes(":all", "class", "style")
            .addAttributes("img", "alt", "width", "height")
            .addAttributes("a", "target", "rel")
            .addProtocols("img", "src", "http", "https", "data")
            .addProtocols("a", "href", "http", "https", "mailto");

    /** 颜色只认 #hex 与 rgb()/rgba()：挡掉 url()、var()、expression() 这类能发请求或求值的写法 */
    private static final Pattern STYLE_COLOR = Pattern.compile(
            "^(#[0-9a-fA-F]{3}|#[0-9a-fA-F]{6}|#[0-9a-fA-F]{8}"
                    + "|rgba?\\(\\s*\\d{1,3}\\s*,\\s*\\d{1,3}\\s*,\\s*\\d{1,3}\\s*(,\\s*(0|1|0?\\.\\d+)\\s*)?\\))$");

    /** 尺寸只认纯数字 + 单位：表格列宽、图片宽度用得到 */
    private static final Pattern STYLE_LENGTH = Pattern.compile("^\\d{1,4}(\\.\\d{1,2})?(px|%|em|rem)$");

    /** 放行的排版属性：不碰 position / display / z-index / background-image，样式就既发不出请求也盖不住页面 */
    private static final Map<String, Pattern> SAFE_STYLE_PROPS = Map.of(
            "text-align", Pattern.compile("^(left|center|right|justify)$"),
            "color", STYLE_COLOR,
            "background-color", STYLE_COLOR,
            "width", STYLE_LENGTH,
            "min-width", STYLE_LENGTH
    );

    /** 按白名单清洗富文本并保留排版；正文会经 {@code v-html} 直渲染，因此保存与回显都必须调用。 */
    public static String cleanToSafeHtml(String html) {
        if (html == null || html.isEmpty()) {
            return "";
        }
        // 内联图片（base64）**保留**：编辑器插入的图就是这个形态，早先一刀切删掉，
        // 结果就是「编辑时看得见、保存后没了」。正文最终落在 RustFS 对象里、库里只有对象名，
        // 所以胖的是请求体而不是数据库；非位图的 data: 由下面那步剔掉。
        Document.OutputSettings outputSettings = new Document.OutputSettings().prettyPrint(false);
        String cleaned = Jsoup.clean(html, "", SAFELIST, outputSettings);
        Document doc = Jsoup.parse(cleaned);
        doc.outputSettings(outputSettings);
        boolean changed = dropNonRasterDataImages(doc);
        changed |= filterUnsafeStyles(doc);
        return changed ? doc.body().html() : cleaned;
    }

    /** 删掉 src 是 {@code data:} 但非位图的 img：只认 png / jpeg / gif / webp / bmp 的 base64 位图，防止内嵌脚本。 */
    private static boolean dropNonRasterDataImages(Document doc) {
        boolean changed = false;
        for (Element img : doc.select("img[src]")) {
            String src = img.attr("src").trim().toLowerCase();
            if (src.startsWith("data:") && !RASTER_DATA_IMAGE.matcher(src).find()) {
                img.remove();
                changed = true;
            }
        }
        return changed;
    }

    /**
     * style 属性级过滤：只留 {@link #SAFE_STYLE_PROPS} 里的声明，值必须整体匹配。
     * 整条被删空的元素去掉 style，避免落库一堆空壳。
     */
    private static boolean filterUnsafeStyles(Document doc) {
        boolean changed = false;
        for (Element el : doc.select("[style]")) {
            String original = el.attr("style");
            StringBuilder kept = new StringBuilder();
            for (String declaration : original.split(";")) {
                int colon = declaration.indexOf(':');
                if (colon <= 0) {
                    continue;
                }
                String name = declaration.substring(0, colon).trim().toLowerCase();
                String value = declaration.substring(colon + 1).trim();
                Pattern allowed = SAFE_STYLE_PROPS.get(name);
                if (allowed != null && allowed.matcher(value).matches()) {
                    if (kept.length() > 0) {
                        kept.append("; ");
                    }
                    kept.append(name).append(": ").append(value);
                }
            }
            if (kept.length() == 0) {
                el.removeAttr("style");
            } else {
                el.attr("style", kept.toString());
            }
            changed |= !kept.toString().equals(original);
        }
        return changed;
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
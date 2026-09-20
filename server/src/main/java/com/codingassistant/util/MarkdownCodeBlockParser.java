package com.codingassistant.util;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 按 CommonMark 围栏的顺序提取原始代码，代码块序号与前端 markdown-it 保持一致。
 */
@Component
public class MarkdownCodeBlockParser {

    private static final Pattern OPENING = Pattern.compile("(?m)^ {0,3}(`{3,}|~{3,})([^\\r\\n]*)(?:\\R|$)");
    private static final Pattern CLOSING = Pattern.compile("(?m)^ {0,3}(`{3,}|~{3,})[ \\t]*(?:\\R|$)");

    public List<CodeBlock> parse(String markdown) {
        List<CodeBlock> blocks = new ArrayList<>();
        Matcher opening = OPENING.matcher(markdown);
        int searchFrom = 0;
        while (opening.find(searchFrom)) {
            String marker = opening.group(1);
            String info = opening.group(2).trim();
            // CommonMark 不允许反引号围栏的 info string 再包含反引号。
            if (marker.charAt(0) == '`' && info.indexOf('`') >= 0) {
                searchFrom = opening.end();
                continue;
            }
            Matcher closing = CLOSING.matcher(markdown);
            closing.region(opening.end(), markdown.length());
            boolean found = false;
            while (closing.find()) {
                String closingMarker = closing.group(1);
                if (closingMarker.charAt(0) == marker.charAt(0) && closingMarker.length() >= marker.length()) {
                    blocks.add(new CodeBlock(language(info), markdown.substring(opening.end(), closing.start())));
                    searchFrom = closing.end();
                    found = true;
                    break;
                }
            }
            // CommonMark 允许围栏直到文档结尾而不显式关闭。
            if (!found) {
                blocks.add(new CodeBlock(language(info), markdown.substring(opening.end())));
                break;
            }
        }
        return blocks;
    }

    private String language(String info) {
        if (info.isBlank()) return "";
        return info.split("\\s+", 2)[0].toLowerCase();
    }

    public record CodeBlock(String language, String code) {
    }
}

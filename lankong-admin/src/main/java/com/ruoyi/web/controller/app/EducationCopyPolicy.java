package com.ruoyi.web.controller.app;

import com.ruoyi.common.exception.ServiceException;
import com.ruoyi.system.domain.AppGoods;
import com.ruoyi.system.domain.AppGoodsRelated;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Native admin write guard. Never modifies published copy or guesses course facts. */
final class EducationCopyPolicy
{
    private static final Pattern SCHEDULE = Pattern.compile("(?:上课时间|授课时间|课程时间)[：:\\s]*[^\\n；;。]*[0-9０-９]|周[一二三四五六日天][^\\n；;。]{0,25}[0-9０-９]{1,2}\\s*[：:]\\s*[0-9０-９]{2}|每周\\s*[0-9０-９一二两三四五六七八九十]+\\s*次");
    private static final Pattern VENUE_LABEL = Pattern.compile("(?:授课地点|上课地点|教学地点)[：:\\s]*[^\\n；;。]+");
    private static final Pattern VENUE = Pattern.compile("[\\p{IsHan}]{1,14}(?:路|街|巷|弄)\\s*[0-9０-９]+\\s*号");
    private static final Pattern LOGISTICS = Pattern.compile("线下报名|报名地点|现场报名|缴费|退费|退款|政策|签到");
    private static final Pattern CAPACITY = Pattern.compile("(?:班级上限|开班下限|班级人数)[：:\\s]*[0-9０-９]+|(?:满|最多|不超过|限招|至少)\\s*[0-9０-９]+\\s*(?:名|人)|[0-9０-９]+\\s*(?:名|人)(?:开班|上限)");
    private static final Pattern LESSONS = Pattern.compile("课次[：:\\s]*[0-9０-９]+|共\\s*[0-9０-９]+\\s*(?:次课|节课|课次)");
    private static final Pattern DATES = Pattern.compile("开课(?:日期|时间)?[：:\\s]*[0-9０-９]|[0-9０-９]{1,2}\\s*月(?:份|\\s*[0-9０-９]{1,2}\\s*[日号])?\\s*开课|报名(?:开始|截止)[：:\\s]*[0-9０-９]|[0-9０-９]{1,2}\\s*月\\s*[0-9０-９]{1,2}\\s*[日号](?:起开始|起|开始|截止)报名");

    private EducationCopyPolicy() { }

    static void validate(AppGoods goods)
    {
        if (!"education".equals(goods.getGoodsType())) return;
        String main = text(goods.getContent());
        List<String> issues = new ArrayList<>();
        Set<String> used = new HashSet<>();
        Set<String> labels = new HashSet<>();
        Set<String> mainParagraphs = paragraphs(main);
        if (goods.getFeatures() != null)
        {
            for (AppGoodsRelated section : goods.getFeatures())
            {
                if (section == null) continue;
                String name = sectionName(section);
                String copy = text(section.getContent());
                if (name.isEmpty() || copy.isEmpty()) continue;
                String id = section.getSectionId();
                boolean labelNew = labels.add(name);
                if (!used.add(id == null || id.isEmpty() ? name : id) || !labelNew) issues.add(name + "：重复栏目");
                String condensed = compact(copy);
                if (hasHeading(main, name) || (condensed.length() >= 16 && compact(main).contains(condensed))
                        || paragraphs(copy).stream().anyMatch(mainParagraphs::contains))
                    issues.add("商品正文：与「" + name + "」重复");
                checkCopy(name, copy, issues);
            }
        }
        checkCopy("简介", text(goods.getDescription()), issues);
        checkCopy("商品正文", main, issues);
        if (!issues.isEmpty())
        {
            throw new ServiceException(
                    "请先整理课程文案：" + String.join("；", issues.subList(0, Math.min(3, issues.size())))
                    + "。时间、地点、人数等只填在课程信息，正文与栏目各写一次。");
        }
    }

    private static void checkCopy(String name, String copy, List<String> issues)
    {
        if (SCHEDULE.matcher(copy).find()) issues.add(name + "：上课时间");
        for (String line : copy.split("[\\n；;。]+"))
        {
            if (VENUE_LABEL.matcher(line).find() || (VENUE.matcher(line).find() && !LOGISTICS.matcher(line).find()))
            {
                issues.add(name + "：授课地点");
                break;
            }
        }
        if (CAPACITY.matcher(copy).find()) issues.add(name + "：开班人数");
        if (LESSONS.matcher(copy).find()) issues.add(name + "：课次");
        if (DATES.matcher(copy).find()) issues.add(name + "：开课或报名日期");
    }

    private static String sectionName(AppGoodsRelated section)
    {
        String id = section.getSectionId();
        if ("course_content".equals(id)) return "课程内容";
        if ("signup_info".equals(id)) return "报名信息";
        if ("signup_notice".equals(id)) return "报名须知";
        // Never echo arbitrary custom markup or control characters in an API error.
        String name = text(section.getSectionName());
        return name.length() <= 30 && !name.isEmpty() && !name.contains("\n") ? name : "课程栏目";
    }

    private static boolean hasHeading(String copy, String name)
    {
        for (String line : copy.split("\\n"))
            if (line.trim().replaceFirst("[：:]$", "").equals(name)) return true;
        return false;
    }

    private static String text(String html)
    {
        if (html == null) return "";
        return html.replaceAll("(?i)</(?:p|div|h[1-6]|li)>|<br\\s*/?>", "\n")
                .replaceAll("<[^>]*>", "").replaceAll("(?i)&(?:nbsp|#160|#xA0|lt|gt|quot|apos|#39);", " ")
                .replace("&amp;", "&").replaceAll("[\\u00a0\\u200b\\u3000]", " ").trim();
    }

    private static Set<String> paragraphs(String value)
    {
        Set<String> result = new HashSet<>();
        for (String line : value.split("\\n"))
        {
            String normalized = compact(line);
            if (normalized.length() >= 16) result.add(normalized);
        }
        return result;
    }

    private static String compact(String value)
    {
        return value.replaceAll("\\s", "");
    }
}

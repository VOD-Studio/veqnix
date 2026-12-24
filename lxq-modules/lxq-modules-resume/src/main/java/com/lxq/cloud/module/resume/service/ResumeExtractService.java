package com.lxq.cloud.module.resume.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lxq.cloud.module.resume.entity.Candidate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 简历高保真结构化提取服务：
 * 同时供筛选流程（ExtractNode）与「我的简历」附件直接生成复用。
 * 优先按原始段落结构无损拆解，真实模式下叠加 AI 高保真提取并用启发式结果兜底缺漏字段，
 * 确保生成后的结构化简历与原始附件高度一致、不丢项不编造。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ResumeExtractService {

    private static final int MAX_AI_INPUT_CHARS = 12000;
    private static final int MAX_EXPERIENCE_CHARS = 20000;
    private static final int MAX_TECH_STACK_CHARS = 2048;

    private static final List<String> DFC_SCHOOLS = List.of(
            "清华", "北京大学", "复旦", "浙江大学", "上海交通", "南京大学", "中国科学技术",
            "哈尔滨工业", "华中科技", "武汉大学", "中山大学", "西安交通", "同济", "北京航空航天",
            "中国人民大学", "北京师范大学", "北京理工大学", "南开大学", "天津大学", "大连理工",
            "吉林大学", "东南大学", "厦门大学", "山东大学", "中南大学", "华南理工", "四川大学",
            "重庆大学", "电子科技", "西北工业", "兰州大学", "国防科技", "华东师范", "东北大学",
            "中国农业大学", "中国海洋大学", "湖南大学", "郑州大学", "云南大学", "新疆大学",
            "西北农林", "中央民族大学");

    private static final List<String> SKILL_CATALOG = List.of(
            "Java", "Spring Boot", "Spring Cloud", "Spring", "MyBatis", "JPA", "Hibernate", "Netty",
            "Kotlin", "Scala", "Go", "Golang", "Python", "Django", "FastAPI", "Flask", "PyTorch", "TensorFlow",
            "C++", "C#", ".NET", "Rust", "PHP", "Laravel", "Ruby", "Node.js", "Express", "NestJS",
            "JavaScript", "TypeScript", "Vue3", "Vue", "Vue-Router", "Pinia", "Vuex", "React", "Next.js",
            "Nuxt", "Angular", "Svelte", "HTML5", "CSS3", "SCSS", "Sass", "Less", "Tailwind",
            "ElementPlus", "Element UI", "Ant Design", "ECharts", "Webpack", "Vite", "UniApp", "微信小程序",
            "Flutter", "React Native", "Swift", "Objective-C", "Android", "iOS", "HarmonyOS",
            "MySQL", "PostgreSQL", "Oracle", "SQL Server", "MongoDB", "Redis", "Elasticsearch", "ClickHouse", "SQLite",
            "Kafka", "RocketMQ", "RabbitMQ", "Pulsar", "Nginx", "Docker", "Kubernetes", "K8s", "Linux",
            "Jenkins", "GitLab CI", "GitHub Actions", "Git", "Prometheus", "Grafana", "Zookeeper", "Nacos",
            "Dubbo", "gRPC", "GraphQL", "RESTful", "WebSocket", "OAuth2", "JWT", "LLM", "LangChain", "RAG",
            "Figma", "Sketch", "Axure", "Photoshop", "SQL", "Spark", "Flink", "Hadoop", "Hive", "Airflow");

    private static final Set<String> NON_NAME_LINES = Set.of(
            "个人简历", "简历", "个人履历", "履历", "基本信息", "个人信息", "求职意向", "求职简历",
            "工作经历", "工作经验", "项目经历", "项目经验", "教育经历", "教育背景", "专业技能",
            "自我评价", "个人总结", "校园经历", "荣誉奖项", "resume", "curriculum vitae", "cv");

    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)(1[3-9]\\d)[\\s-]?(\\d{4})[\\s-]?(\\d{4})(?!\\d)");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern TARGET_PATTERN = Pattern.compile(
            "(?:求职意向|期望职位|期望岗位|应聘岗位|应聘职位|意向岗位|目标岗位|意向职位)[:：\\s]*([^\\n|｜/；;]{2,32})");
    private static final Pattern EXPLICIT_NAME_PATTERN = Pattern.compile(
            "(?:姓\\s*名|Name)[:：\\s]*([\\u4e00-\\u9fa5]{2,5}|[A-Za-z][A-Za-z .·'-]{1,24})");
    private static final Pattern PURE_CN_NAME_LINE = Pattern.compile("^[\\u4e00-\\u9fa5·]{2,5}$");
    private static final Pattern PURE_EN_NAME_LINE = Pattern.compile("^[A-Za-z][A-Za-z .·'-]{2,24}$");
    private static final Pattern SCHOOL_PATTERN = Pattern.compile(
            "([\\u4e00-\\u9fa5A-Za-z]{2,20}(?:大学|学院|University|Institute))");
    private static final Pattern AGE_PATTERN = Pattern.compile("(?:年龄[:：\\s]*(\\d{2}))|(?:(\\d{2})\\s*岁)");
    private static final Pattern BIRTH_YEAR_PATTERN = Pattern.compile(
            "(?:出生(?:年月|日期)?|生日)[:：\\s]*((?:19[6-9]|200)\\d)[年./-]");
    private static final Pattern WORK_YEARS_PATTERN = Pattern.compile(
            "(?:工作(?:经验|年限)[:：\\s]*(\\d{1,2})\\s*年)|(?:(\\d{1,2})\\s*年(?:工作|开发|设计|产品|运营|行业)?经验)");
    private static final Pattern YEAR_RANGE_PATTERN = Pattern.compile("(20\\d{2}|199\\d)[./年-]\\d{1,2}\\s*[-~至到—]+\\s*(20\\d{2}|至今|现在)");
    private static final Pattern LEADING_BULLET_PATTERN = Pattern.compile("^[\\s•·●▪▸▶★☆◆◇■□○\\-*+\\d.、)）]+");

    private final AiService aiService;
    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 规范化附件提取出的纯文本：统一换行符、去除零宽字符与冗余空行，同时完整保留段落层次。
     */
    public String normalizeRawText(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String normalized = raw
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .replace("\uFEFF", "")
                .replace("\u200B", "")
                .replace('\u00A0', ' ');
        StringBuilder out = new StringBuilder();
        int blankStreak = 0;
        for (String line : normalized.split("\n", -1)) {
            String trimmed = line.replaceAll("[ \\t]+", " ").trim();
            if (trimmed.isEmpty()) {
                blankStreak++;
                if (blankStreak <= 1 && out.length() > 0) {
                    out.append('\n');
                }
            } else {
                blankStreak = 0;
                if (out.length() > 0) {
                    out.append('\n');
                }
                out.append(trimmed);
            }
        }
        return out.toString().trim();
    }

    /**
     * 提取结构化字段。AI 启用时先做高保真 AI 提取，再以确定性分段解析补全遗漏字段。
     */
    public Map<String, Object> extractStructured(String rawText) {
        String text = normalizeRawText(rawText);
        if (text.isBlank()) {
            return Map.of();
        }
        Map<String, Object> heuristic = heuristicParse(text);
        if (aiService == null || aiService.isMock()) {
            return heuristic;
        }
        Map<String, Object> aiResult = aiParse(text);
        if (aiResult.isEmpty()) {
            return heuristic;
        }
        Map<String, Object> merged = new LinkedHashMap<>(heuristic);
        for (Map.Entry<String, Object> entry : aiResult.entrySet()) {
            Object val = entry.getValue();
            if (isMeaningful(val)) {
                // 对工作/项目经历，若确定性分段提取出更完整原文，避免 AI 过度缩写
                if (("workExperience".equals(entry.getKey()) || "projectExperience".equals(entry.getKey()))
                        && heuristic.get(entry.getKey()) instanceof String hText
                        && val instanceof String aText
                        && hText.length() > aText.length() * 2
                        && hText.length() >= 80) {
                    merged.put(entry.getKey(), hText);
                } else {
                    merged.put(entry.getKey(), val);
                }
            }
        }
        return merged;
    }

    /**
     * 将提取结果写回 Candidate。
     *
     * @param overwriteIdentity true：附件直接生成模式，姓名/手机/邮箱/意向岗位均按附件覆盖；
     *                          false：投递流程模式，保留表单提交的姓名/手机/邮箱/意向岗位（由冲突节点比对）
     */
    public void applyToCandidate(Candidate c, Map<String, Object> map, boolean overwriteIdentity) {
        if (map == null || map.isEmpty()) {
            return;
        }
        if (overwriteIdentity) {
            String name = asTrimmedString(map.get("name"));
            if (!name.isBlank()) {
                c.setName(truncate(name, 64));
            }
            String phone = asTrimmedString(map.get("phone"));
            if (!phone.isBlank()) {
                c.setPhone(truncate(phone, 32));
            }
            String email = asTrimmedString(map.get("email"));
            if (!email.isBlank()) {
                c.setEmail(truncate(email, 128));
            }
            String target = asTrimmedString(map.get("targetPosition"));
            if (!target.isBlank() && (c.getTargetPosition() == null || c.getTargetPosition().isBlank())) {
                c.setTargetPosition(truncate(target, 128));
            }
        }
        String gender = asTrimmedString(map.get("gender"));
        if ("男".equals(gender) || "女".equals(gender)) {
            c.setGender(gender);
        }
        Integer age = toInt(map.get("age"));
        if (age != null && age >= 16 && age <= 100) {
            c.setAge(age);
        }
        String school = asTrimmedString(map.get("school"));
        if (!school.isBlank()) {
            c.setSchool(truncate(school, 128));
        }
        String education = normalizeEducation(asTrimmedString(map.get("education")));
        if (!education.isBlank()) {
            c.setEducation(truncate(education, 32));
        }
        if (map.get("fullTime") != null) {
            c.setFullTime(Boolean.parseBoolean(String.valueOf(map.get("fullTime"))));
        }
        String techStack = asTrimmedString(map.get("techStack"));
        if (!techStack.isBlank()) {
            c.setTechStack(truncate(techStack, MAX_TECH_STACK_CHARS));
        }
        Integer workYears = toInt(map.get("workYears"));
        if (workYears != null && workYears >= 0 && workYears <= 80) {
            c.setWorkYears(workYears);
        }
        String workExp = asTrimmedString(map.get("workExperience"));
        if (!workExp.isBlank()) {
            c.setWorkExperience(truncate(workExp, MAX_EXPERIENCE_CHARS));
        }
        String projExp = asTrimmedString(map.get("projectExperience"));
        if (!projExp.isBlank()) {
            c.setProjectExperience(truncate(projExp, MAX_EXPERIENCE_CHARS));
        }
        if (c.getSchool() != null && !c.getSchool().isBlank()) {
            c.setDoubleFirstClass(isDoubleFirstClassSchool(c.getSchool()));
        } else if (c.getDoubleFirstClass() == null) {
            c.setDoubleFirstClass(false);
        }
    }

    public boolean isDoubleFirstClassSchool(String school) {
        if (school == null || school.isBlank()) {
            return false;
        }
        return DFC_SCHOOLS.stream().anyMatch(school::contains);
    }

    /** 确定性分段解析：按简历常见中英文分节标题精准切分，完整保留工作/项目原文。 */
    public Map<String, Object> heuristicParse(String rawText) {
        String text = normalizeRawText(rawText);
        Map<String, Object> map = new LinkedHashMap<>();
        if (text.isBlank()) {
            return map;
        }

        Map<String, List<String>> sections = splitSections(text);
        String headerBlock = String.join("\n", sections.getOrDefault("header", List.of()));
        String educationBlock = String.join("\n", sections.getOrDefault("education", List.of()));
        String skillsBlock = String.join("\n", sections.getOrDefault("skills", List.of()));
        String workBlock = String.join("\n", sections.getOrDefault("work", List.of()));
        String projectBlock = String.join("\n", sections.getOrDefault("project", List.of()));
        String summaryBlock = String.join("\n", sections.getOrDefault("summary", List.of()));

        // 1. 姓名
        String name = extractName(headerBlock.isBlank() ? text : headerBlock);
        if (!name.isBlank()) {
            map.put("name", name);
        }

        // 2. 手机号与邮箱
        Matcher phoneM = PHONE_PATTERN.matcher(text);
        if (phoneM.find()) {
            map.put("phone", phoneM.group(1) + phoneM.group(2) + phoneM.group(3));
        }
        Matcher emailM = EMAIL_PATTERN.matcher(text);
        if (emailM.find()) {
            map.put("email", emailM.group());
        }

        // 3. 意向岗位
        Matcher targetM = TARGET_PATTERN.matcher(text);
        if (targetM.find()) {
            String target = cleanInlineValue(targetM.group(1));
            if (!target.isBlank()) {
                map.put("targetPosition", truncate(target, 30));
            }
        }

        // 4. 性别与年龄（优先看页眉基本信息区，避免误匹配正文中的“男女”）
        String metaScope = headerBlock.isBlank() ? text.substring(0, Math.min(400, text.length())) : headerBlock;
        Matcher genderExplicit = Pattern.compile("性别[:：\\s]*(男|女)").matcher(text);
        if (genderExplicit.find()) {
            map.put("gender", genderExplicit.group(1));
        } else if (Pattern.compile("(?:^|[\\s|｜/·,，])女(?:$|[\\s|｜/·,，])").matcher(metaScope).find()) {
            map.put("gender", "女");
        } else if (Pattern.compile("(?:^|[\\s|｜/·,，])男(?:$|[\\s|｜/·,，])").matcher(metaScope).find()) {
            map.put("gender", "男");
        }

        Matcher ageM = AGE_PATTERN.matcher(metaScope);
        boolean ageFound = ageM.find();
        if (!ageFound) {
            ageM = AGE_PATTERN.matcher(text);
            ageFound = ageM.find();
        }
        if (ageFound) {
            String val = ageM.group(1) != null ? ageM.group(1) : ageM.group(2);
            Integer parsedAge = toInt(val);
            if (parsedAge != null && parsedAge >= 16 && parsedAge <= 80) {
                map.put("age", parsedAge);
            }
        } else {
            Matcher birthM = BIRTH_YEAR_PATTERN.matcher(text);
            if (birthM.find()) {
                int birthYear = Integer.parseInt(birthM.group(1));
                int age = LocalDate.now().getYear() - birthYear;
                if (age >= 16 && age <= 80) {
                    map.put("age", age);
                }
            }
        }

        // 5. 教育经历（学校、学历、全日制）
        String eduScope = educationBlock.isBlank() ? text : educationBlock;
        Matcher schoolM = SCHOOL_PATTERN.matcher(eduScope);
        if (schoolM.find()) {
            map.put("school", schoolM.group(1).trim());
        }
        for (String edu : List.of("博士", "硕士", "研究生", "本科", "学士", "大专", "专科")) {
            if (eduScope.contains(edu)) {
                map.put("education", normalizeEducation(edu));
                break;
            }
        }
        map.put("fullTime", !text.contains("非全日制") && !text.contains("在职研究生") && !text.contains("函授"));

        // 6. 工作年限
        Matcher yearsM = WORK_YEARS_PATTERN.matcher(text);
        if (yearsM.find()) {
            String g = yearsM.group(1) != null ? yearsM.group(1) : yearsM.group(2);
            Integer years = toInt(g);
            if (years != null && years >= 0 && years <= 60) {
                map.put("workYears", years);
            }
        } else if (!workBlock.isBlank()) {
            Integer inferred = inferWorkYearsFromRanges(workBlock);
            if (inferred != null) {
                map.put("workYears", inferred);
            }
        }

        // 7. 技能栈（结合技能分节与全文本技术关键词）
        String skills = extractSkills(skillsBlock, text);
        if (!skills.isBlank()) {
            map.put("techStack", skills);
        }

        // 8. 工作经历与项目经历：优先保留完整分段原文；无明确分节时按关键词提取兜底
        String finalWork = !workBlock.isBlank()
                ? workBlock
                : extractFallbackLines(text, List.of("公司", "科技", "互联网", "研发", "工程师", "经理", "实习"));
        String finalProject = !projectBlock.isBlank()
                ? projectBlock
                : extractFallbackLines(text, List.of("项目", "系统", "平台", "应用"));
        if (!summaryBlock.isBlank() && finalWork.isBlank()) {
            finalWork = summaryBlock;
        }
        if (!finalWork.isBlank()) {
            map.put("workExperience", truncate(finalWork, MAX_EXPERIENCE_CHARS));
        }
        if (!finalProject.isBlank()) {
            map.put("projectExperience", truncate(finalProject, MAX_EXPERIENCE_CHARS));
        }

        return map;
    }

    /** AI 高保真提取（真实模式），异常时返回空 map 由启发式兜底。 */
    private Map<String, Object> aiParse(String text) {
        String clipped = text.length() > MAX_AI_INPUT_CHARS ? text.substring(0, MAX_AI_INPUT_CHARS) : text;
        String prompt = """
                你是专业简历结构化解析助手。请严格忠实于简历原文，提取所有结构化字段，仅返回合法 JSON，不要输出任何额外说明或 Markdown 围栏：
                {
                  "name": "候选人姓名",
                  "targetPosition": "意向岗位/求职意向",
                  "gender": "男或女，未提及留空",
                  "age": 0,
                  "phone": "11位手机号，未提及留空",
                  "email": "邮箱，未提及留空",
                  "school": "毕业院校",
                  "education": "博士/硕士/本科/大专/其他",
                  "fullTime": true,
                  "workYears": 0,
                  "techStack": "核心技能，英文逗号分隔，尽量完整保留原文技能词",
                  "workExperience": "完整保留原文所有工作/实习经历（公司、时间、岗位、职责与业绩），用换行分隔，严禁删减或编造",
                  "projectExperience": "完整保留原文所有项目经历（项目名称、时间、角色、技术栈、核心内容与量化成果），用换行分隔，严禁删减或编造"
                }
                规则：
                1. 严禁虚构简历中未出现的内容，缺失的数值填 null，缺失的文本填 ""。
                2. workExperience 和 projectExperience 必须与附件内容完全对应、逐条保留细节。
                简历原文：
                """ + clipped;
        try {
            String json = aiService.chat(prompt);
            if (json == null || json.isBlank()) {
                return Map.of();
            }
            json = json.replaceAll("(?s)```json|```", "").trim();
            int start = json.indexOf('{');
            int end = json.lastIndexOf('}');
            if (start >= 0 && end > start) {
                json = json.substring(start, end + 1);
            }
            return objectMapper.readValue(json, new TypeReference<>() { });
        } catch (Exception e) {
            log.warn("AI 简历高保真解析失败，降级确定性分段解析: {}", e.getMessage());
            return Map.of();
        }
    }

    private Map<String, List<String>> splitSections(String text) {
        Map<String, List<String>> sections = new LinkedHashMap<>();
        String current = "header";
        sections.put(current, new ArrayList<>());

        for (String rawLine : text.split("\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) {
                continue;
            }
            String detected = detectSectionKey(line);
            if (detected != null) {
                current = detected;
                sections.computeIfAbsent(current, k -> new ArrayList<>());
                String remainder = stripSectionHeading(line);
                if (!remainder.isBlank()) {
                    sections.get(current).add(remainder);
                }
                continue;
            }
            sections.computeIfAbsent(current, k -> new ArrayList<>()).add(line);
        }
        return sections;
    }

    private String detectSectionKey(String line) {
        String cleaned = line.replaceAll("^[\\s\\[【(（●◆■▸▶★☆\\-_=—·•]+", "")
                .replaceAll("[\\s\\]】)）:：\\-_=—]+$", "")
                .trim();
        if (cleaned.isEmpty() || cleaned.length() > 24) {
            // 允许“专业技能：Java, Vue”这类带冒号内联标题
            int colon = Math.max(line.indexOf('：'), line.indexOf(':'));
            if (colon > 0 && colon <= 14) {
                String head = line.substring(0, colon).trim();
                return matchHeadingName(head);
            }
            return null;
        }
        return matchHeadingName(cleaned);
    }

    private String matchHeadingName(String head) {
        String lower = head.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        if (lower.matches("^(教育经历|教育背景|学历背景|学历信息|education|academicbackground)$")) {
            return "education";
        }
        if (lower.matches("^(专业技能|技术栈|核心技能|技能清单|技术能力|个人技能|技能特长|skills|technicalskills)$")) {
            return "skills";
        }
        if (lower.matches("^(工作经历|工作经验|实习经历|实习经验|工作履历|职业经历|工作与实习经历|workexperience|experience|employment)$")) {
            return "work";
        }
        if (lower.matches("^(项目经历|项目经验|代表项目|核心项目|个人项目|projectexperience|projects)$")) {
            return "project";
        }
        if (lower.matches("^(自我评价|个人总结|个人简介|个人优势|优势亮点|荣誉奖项|获奖经历|校园经历|summary|profile|aboutme)$")) {
            return "summary";
        }
        if (lower.matches("^(基本信息|个人信息|联系方式|个人资料|basicinfo|personalinfo)$")) {
            return "header";
        }
        return null;
    }

    private String stripSectionHeading(String line) {
        int colon = Math.max(line.indexOf('：'), line.indexOf(':'));
        if (colon > 0 && colon <= 14) {
            return line.substring(colon + 1).trim();
        }
        return "";
    }

    private String extractName(String headerText) {
        Matcher explicit = EXPLICIT_NAME_PATTERN.matcher(headerText);
        if (explicit.find()) {
            String candidate = explicit.group(1).trim();
            if (!isNonNameLine(candidate)) {
                return candidate;
            }
        }
        String[] lines = headerText.split("\n");
        int checked = 0;
        for (String line : lines) {
            if (checked++ >= 6) {
                break;
            }
            String trimmed = line.trim();
            if (trimmed.isEmpty() || isNonNameLine(trimmed)) {
                continue;
            }
            // 常见格式：“张三 | Java高级开发” 或 “张三  男  28岁”
            String firstToken = trimmed.split("[|｜/\\s]+")[0].trim();
            if (PURE_CN_NAME_LINE.matcher(firstToken).matches() && !isNonNameLine(firstToken)) {
                return firstToken;
            }
            if (PURE_EN_NAME_LINE.matcher(trimmed).matches() && !trimmed.contains("@") && !isNonNameLine(trimmed)) {
                return trimmed;
            }
        }
        return "";
    }

    private boolean isNonNameLine(String text) {
        String lower = text.trim().toLowerCase(Locale.ROOT);
        if (NON_NAME_LINES.contains(lower)) {
            return true;
        }
        return lower.contains("简历") || lower.contains("意向") || lower.contains("手机")
                || lower.contains("邮箱") || lower.contains("电话") || lower.contains("微信")
                || lower.contains("学历") || lower.contains("大学") || lower.contains("学院")
                || lower.contains("技能") || lower.contains("经历") || lower.contains("评价");
    }

    private String extractSkills(String skillsBlock, String fullText) {
        Set<String> found = new LinkedHashSet<>();
        String lowerFull = fullText.toLowerCase(Locale.ROOT);
        for (String skill : SKILL_CATALOG) {
            String lowerSkill = skill.toLowerCase(Locale.ROOT);
            if (lowerSkill.length() <= 2) {
                Pattern word = Pattern.compile("(?<![A-Za-z0-9])" + Pattern.quote(lowerSkill) + "(?![A-Za-z0-9])");
                if (word.matcher(lowerFull).find()) {
                    found.add(skill);
                }
            } else if (lowerFull.contains(lowerSkill)) {
                found.add(skill);
            }
        }
        // 如果技能分节里有额外短标签（如“熟悉 Pinia、ElementPlus、WebRTC”），也补充进去
        if (!skillsBlock.isBlank() && found.size() < 6) {
            for (String line : skillsBlock.split("\n")) {
                String clean = LEADING_BULLET_PATTERN.matcher(line).replaceFirst("").trim();
                for (String token : clean.split("[,，、/|｜;；]+")) {
                    String t = token.trim();
                    if (t.length() >= 2 && t.length() <= 24 && !t.contains("熟练") && !t.contains("熟悉") && !t.contains("了解")) {
                        found.add(t);
                        if (found.size() >= 16) {
                            break;
                        }
                    }
                }
            }
        }
        return truncate(String.join(", ", found), MAX_TECH_STACK_CHARS);
    }

    private Integer inferWorkYearsFromRanges(String workBlock) {
        Matcher m = YEAR_RANGE_PATTERN.matcher(workBlock);
        int earliest = Integer.MAX_VALUE;
        int latest = 0;
        int currentYear = LocalDate.now().getYear();
        while (m.find()) {
            int start = Integer.parseInt(m.group(1));
            int end = ("至今".equals(m.group(2)) || "现在".equals(m.group(2)))
                    ? currentYear
                    : Integer.parseInt(m.group(2));
            earliest = Math.min(earliest, start);
            latest = Math.max(latest, end);
        }
        if (earliest <= latest && earliest < Integer.MAX_VALUE) {
            int span = Math.max(1, latest - earliest);
            return Math.min(span, 45);
        }
        return null;
    }

    private String extractFallbackLines(String text, List<String> keywords) {
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (keywords.stream().anyMatch(trimmed::contains)) {
                if (sb.length() > 0) {
                    sb.append('\n');
                }
                sb.append(trimmed);
                if (++count >= 40) {
                    break;
                }
            }
        }
        return sb.toString();
    }

    private String normalizeEducation(String edu) {
        if (edu == null || edu.isBlank()) {
            return "";
        }
        if (edu.contains("博士")) return "博士";
        if (edu.contains("硕士") || edu.contains("研究生")) return "硕士";
        if (edu.contains("本科") || edu.contains("学士")) return "本科";
        if (edu.contains("大专") || edu.contains("专科")) return "大专";
        return edu.trim();
    }

    private String cleanInlineValue(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("[\\s]+", " ").replaceAll("^[：:、,，]+|[：:、,，。]+$", "").trim();
    }

    private boolean isMeaningful(Object value) {
        if (value == null) return false;
        if (value instanceof String s) return !s.isBlank();
        if (value instanceof Number n) return n.intValue() > 0;
        return true;
    }

    private String asTrimmedString(Object value) {
        return value == null ? "" : String.valueOf(value).trim();
    }

    private Integer toInt(Object o) {
        if (o == null) return null;
        try {
            double parsed = Double.parseDouble(String.valueOf(o).trim());
            return (int) parsed;
        } catch (Exception e) {
            return null;
        }
    }

    private String truncate(String s, int maxLen) {
        if (s == null) return "";
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}

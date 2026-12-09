package com.ca.report.it.util;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONArray;
import com.alibaba.fastjson2.JSONObject;

/** Approved explicit calendar. Loading or inspecting a plan never writes tasks or changes the clock. */
public final class QcSchedulePlan
{
    public static final String RESOURCE = "qc/catalog/2026/schedule.json";
    private static final Set<String> BLOCKED_CODES = Set.of("RB", "BF", "SJXH", "ZGZL");
    private final int assessmentYear;
    private final String revision;
    private final boolean readyForActivation;
    private final LocalDate latestMaterialDueInclusive;
    private final LocalDate reviewCompleteBefore;
    private final List<Batch> batches;
    private final List<Blocker> blockers;
    private final List<PackageDefinition> packages;
    private final Map<String, LocalDate> manualProfiles;

    public QcSchedulePlan()
    {
        this(readResource());
    }

    /** Also permits deterministic validation of a proposed plan without installing it. */
    public QcSchedulePlan(String json)
    {
        try
        {
            JSONObject root = JSON.parseObject(json);
            require(root != null && root.getIntValue("schemaVersion") == 1, "排程版本不支持");
            assessmentYear = root.getIntValue("assessmentYear");
            require(assessmentYear == 2026, "本版本仅包含已核对的2026年度排程");
            revision = text(root, "revision");
            readyForActivation = root.getBooleanValue("readyForActivation");
            require(root.getBooleanValue("doesNotMigrateHistoricalTasks"), "排程不得迁移历史任务");
            require(!root.getBooleanValue("latePenalty"), "当前排程不扣迟交分");
            latestMaterialDueInclusive = date(root, "latestMaterialDueInclusive");
            reviewCompleteBefore = date(root, "reviewCompleteBefore");
            require(latestMaterialDueInclusive.equals(LocalDate.of(2026, 11, 10)), "最晚材料收口日不一致");
            require(reviewCompleteBefore.equals(LocalDate.of(2026, 11, 15)), "年度复核收口日不一致");

            List<PackageDefinition> packageRows = new ArrayList<>();
            for (Object value : array(root, "packages"))
            {
                JSONObject row = (JSONObject) value;
                packageRows.add(new PackageDefinition(text(row, "code"), text(row, "name"),
                    text(row, "type"), strings(row, "members"), strings(row, "linkedCodes")));
            }
            packages = List.copyOf(packageRows);
            List<Blocker> blockerRows = new ArrayList<>();
            for (Object value : array(root, "blockers"))
            {
                JSONObject row = (JSONObject) value;
                blockerRows.add(new Blocker(text(row, "code"), text(row, "kind"),
                    text(row, "reason"), row.getBooleanValue("requiredForAnnualSeal")));
            }
            blockers = List.copyOf(blockerRows);

            List<Batch> batchRows = new ArrayList<>();
            for (Object value : array(root, "batches"))
            {
                JSONObject row = (JSONObject) value;
                List<LocalDate> reminders = strings(row, "remindDates").stream().map(LocalDate::parse).toList();
                batchRows.add(new Batch(text(row, "key"), text(row, "code"), text(row, "variant"),
                    text(row, "phase"), row.getString("collectionKey"), date(row, "openDate"),
                    date(row, "normalDue"), row.getBooleanValue("lateEnabled"), row.getIntValue("graceDays"),
                    reminders, row.getString("packageCode"), row.getString("packageKey"),
                    date(row, "materialPeriodStart"), date(row, "materialPeriodEnd"),
                    date(row, "reportThrough"), text(row, "periodLabel")));
            }
            batches = List.copyOf(batchRows);
            LinkedHashMap<String, LocalDate> profiles = new LinkedHashMap<>();
            JSONObject rawProfiles = root.getJSONObject("manualProfiles");
            require(rawProfiles != null, "缺少人工测验时间配置");
            rawProfiles.forEach((key, value) -> profiles.put(key, LocalDate.parse(String.valueOf(value))));
            manualProfiles = Collections.unmodifiableMap(profiles);
            validate(root.getIntValue("ordinaryItemCount"), root.getIntValue("executableBatchCount"));
        }
        catch (IllegalArgumentException exception)
        {
            throw exception;
        }
        catch (Exception exception)
        {
            throw new IllegalArgumentException("质控排程配置无效", exception);
        }
    }

    public int assessmentYear() { return assessmentYear; }
    public String revision() { return revision; }
    public boolean readyForActivation() { return readyForActivation; }
    public LocalDate latestMaterialDueInclusive() { return latestMaterialDueInclusive; }
    public LocalDate reviewCompleteBefore() { return reviewCompleteBefore; }
    public List<Batch> batches() { return batches; }
    public List<Batch> batches(String code) { return batches.stream().filter(row -> row.code().equals(code)).toList(); }
    public List<Blocker> blockers() { return blockers; }
    public List<PackageDefinition> packages() { return packages; }
    public Map<String, LocalDate> manualProfiles() { return manualProfiles; }

    /** qc_it_task.period_key is limited to 32 characters; preserve full variant identity in the registration key. */
    public static String taskPeriod(Batch batch)
    {
        String variant = switch (batch.variant())
        {
            case "Q4_WITH_AUDIT", "Q4_WITH_PUBLICITY" -> "QUARTER";
            case "MONTHLY_WITH_SAMPLES" -> "MONTHLY";
            case "ANNUAL_AUDIT" -> "AUDIT";
            case "ANNUAL_PUBLICITY" -> "PUBLICITY";
            case "ANNUAL_SAMPLES" -> "SAMPLES";
            default -> batch.variant();
        };
        String period = batch.key().substring(batch.key().lastIndexOf(':') + 1);
        return "2026-N05-" + batch.code() + "-" + variant + "-" + period;
    }

    /** A ready ordinary schedule does not imply the paused rules and special adapters are ready. */
    public boolean hasAnnualSealBlockers()
    {
        return blockers.stream().anyMatch(Blocker::requiredForAnnualSeal);
    }

    public Batch batch(String key)
    {
        return batches.stream().filter(row -> row.key().equals(key)).findFirst()
            .orElseThrow(() -> new IllegalArgumentException("排程批次不存在：" + key));
    }

    public Profile profile(String name)
    {
        LocalDate referenceDate = manualProfiles.get(name);
        require(referenceDate != null, "人工测验时间配置不存在：" + name);
        return profileAt(referenceDate);
    }

    /** Pure date classification for manual QA; production must supply its real business clock. */
    public Profile profileAt(LocalDate referenceDate)
    {
        Objects.requireNonNull(referenceDate, "referenceDate");
        return new Profile(referenceDate,
            batches.stream().filter(row -> row.openDate().equals(referenceDate)).map(Batch::key).toList(),
            batches.stream().filter(row -> !referenceDate.isBefore(row.openDate())
                && !referenceDate.isAfter(row.normalDue())).map(Batch::key).toList(),
            batches.stream().filter(row -> row.lateEnabled() && referenceDate.isAfter(row.normalDue())
                && !referenceDate.isAfter(row.finalDueInclusive())).map(Batch::key).toList(),
            batches.stream().filter(row -> referenceDate.isAfter(row.finalDueInclusive())).map(Batch::key).toList(),
            batches.stream().filter(row -> row.remindDates().contains(referenceDate)).map(Batch::key).toList());
    }

    private void validate(int expectedItems, int expectedBatches)
    {
        require(expectedItems == 33 && expectedBatches == 93 && batches.size() == expectedBatches,
            "须完整覆盖已核对的33普通事项、93批次");
        Set<String> seenKeys = new HashSet<>(), seenCodes = new HashSet<>(), blocked = new HashSet<>();
        Set<String> taskPeriods = new HashSet<>();
        Map<String, PackageDefinition> packageByCode = new HashMap<>();
        for (PackageDefinition row : packages)
        {
            require(packageByCode.put(row.code(), row) == null && !row.members().isEmpty(), "合并包重复或成员为空");
            require(Set.of("BATCH", "ANNUAL_COLLECTION").contains(row.type()), "合并包类型不支持");
            require(new HashSet<>(row.members()).size() == row.members().size(), "合并包成员重复");
        }
        require(packageByCode.keySet().equals(Set.of("P1", "P2", "P3", "P4", "P5")), "须保留五个包的明确用途");
        for (Blocker row : blockers)
        {
            require(blocked.add(row.code()) && row.requiredForAnnualSeal(), "专用通道或暂停项未保留封分阻断");
        }
        require(blocked.equals(BLOCKED_CODES), "RB、BF、SJXH、ZGZL须明确保留待完成边界");
        Map<String, Batch> packageWindow = new HashMap<>();
        Map<String, Batch> annualCollections = new HashMap<>();
        for (Batch row : batches)
        {
            require(seenKeys.add(row.key()) && row.key().startsWith(assessmentYear + ":" + row.code() + ":"), "批次键重复或年度/事项不一致");
            require(taskPeriod(row).length() <= 32 && taskPeriods.add(taskPeriod(row)), "正式任务期间超长或截短后重名");
            require(!blocked.contains(row.code()), "不得伪造专用通道或暂停事项的普通任务");
            seenCodes.add(row.code());
            require(!row.openDate().isAfter(row.normalDue()) && !row.normalDue().isAfter(row.finalDueInclusive()), "填报窗口先后顺序错误");
            require(row.graceDays() >= 0 && row.graceDays() <= 15 && row.lateEnabled() == (row.graceDays() > 0), "补交开关或天数不一致");
            require(!row.finalDueInclusive().isAfter(latestMaterialDueInclusive), "材料窗口超出11月10日");
            require(!row.materialPeriodStart().isAfter(row.materialPeriodEnd())
                && !row.reportThrough().isBefore(row.materialPeriodStart())
                && !row.reportThrough().isAfter(row.materialPeriodEnd())
                && !row.reportThrough().isAfter(row.finalDueInclusive()), "材料期间或可报截至日无效");
            require(("STAGE".equals(row.phase()) || !row.remindDates().isEmpty())
                && new HashSet<>(row.remindDates()).size() == row.remindDates().size(), "提醒日期为空或重复");
            for (LocalDate remind : row.remindDates())
            {
                require(!remind.isBefore(row.openDate()) && !remind.isAfter(row.finalDueInclusive()), "提醒日期超出材料开放窗口");
            }
            require(Set.of("BATCH", "STAGE", "FINAL").contains(row.phase()), "批次阶段无效");
            if ("BATCH".equals(row.phase()))
            {
                require(row.collectionKey() == null, "独立批次不得伪装年度集合");
            }
            else
            {
                require(Set.of("PX", "ZHLC", "LZDG").contains(row.code())
                    && Objects.equals(row.collectionKey(), assessmentYear + ":" + row.code() + ":COLLECTION"), "年度集合身份不一致");
                require(row.variant().equals("STAGE".equals(row.phase()) ? "PHASE" : "FINAL"), "年度阶段规则不一致");
                LocalDate opening = "FINAL".equals(row.phase()) && !"PX".equals(row.code())
                    ? LocalDate.of(assessmentYear, 10, 1) : LocalDate.of(assessmentYear - 1, 11, 5);
                require(row.openDate().equals(opening), "年度任务开放日不一致");
                if ("FINAL".equals(row.phase()))
                {
                    require(annualCollections.put(row.collectionKey(), row) == null
                        && row.finalDueInclusive().equals(LocalDate.of(2026, 11, 4)), "年度收口集合重复或延期");
                }
            }
            require((row.packageCode() == null) == (row.packageKey() == null), "合并包身份不完整");
            if (row.packageCode() != null)
            {
                PackageDefinition pack = packageByCode.get(row.packageCode());
                require(pack != null && pack.members().contains(row.code()), "事项不属于指定合并包");
                require("ANNUAL_COLLECTION".equals(pack.type()) == !"BATCH".equals(row.phase()), "账号年度组合不能生成旧季度包");
                require(row.packageKey().startsWith(assessmentYear + "-" + row.packageCode() + "-"), "合并包年度身份错误");
                Batch first = packageWindow.putIfAbsent(row.packageKey(), row);
                require(first == null || first.openDate().equals(row.openDate()) && first.normalDue().equals(row.normalDue())
                    && first.finalDueInclusive().equals(row.finalDueInclusive()), "同一合并包必须使用统一窗口");
            }
        }
        require(seenCodes.size() == expectedItems, "普通事项覆盖不完整");
        require(Collections.disjoint(seenCodes, blocked) && seenCodes.size() + blocked.size() == 37, "37项登记边界不完整");
        for (Batch row : batches)
        {
            if ("STAGE".equals(row.phase()))
            {
                Batch collection = annualCollections.get(row.collectionKey());
                require(collection != null && row.finalDueInclusive().isBefore(collection.finalDueInclusive()), "阶段任务须关联唯一后续年度集合");
            }
        }
    }

    private static String readResource()
    {
        try (InputStream input = QcSchedulePlan.class.getClassLoader().getResourceAsStream(RESOURCE))
        {
            if (input == null) { throw new IllegalStateException("质控排程资源不存在：" + RESOURCE); }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        catch (Exception exception)
        {
            throw new IllegalStateException("质控排程资源读取失败：" + RESOURCE, exception);
        }
    }

    private static JSONArray array(JSONObject object, String key)
    {
        JSONArray values = object.getJSONArray(key);
        require(values != null, "缺少列表：" + key);
        return values;
    }

    private static List<String> strings(JSONObject object, String key)
    {
        return array(object, key).stream().map(value -> {
            require(value instanceof String && !((String) value).isBlank(), "列表含无效文本：" + key);
            return (String) value;
        }).toList();
    }

    private static String text(JSONObject object, String key)
    {
        String value = object.getString(key);
        require(value != null && !value.isBlank(), "缺少文本：" + key);
        return value;
    }

    private static LocalDate date(JSONObject object, String key) { return LocalDate.parse(text(object, key)); }
    private static void require(boolean condition, String message)
    {
        if (!condition) { throw new IllegalArgumentException("质控排程配置：" + message); }
    }

    public record Batch(String key, String code, String variant, String phase, String collectionKey,
        LocalDate openDate, LocalDate normalDue, boolean lateEnabled, int graceDays,
        List<LocalDate> remindDates, String packageCode, String packageKey,
        LocalDate materialPeriodStart, LocalDate materialPeriodEnd, LocalDate reportThrough, String periodLabel)
    {
        public Batch { remindDates = List.copyOf(remindDates); }
        public LocalDate finalDueInclusive() { return normalDue.plusDays(lateEnabled ? graceDays : 0); }
        /** Exclusive end: all submissions on the final inclusive day remain allowed. */
        public LocalDateTime finalEndAt() { return finalDueInclusive().plusDays(1).atStartOfDay(); }
        public int effectiveGraceDays() { return (int) ChronoUnit.DAYS.between(normalDue, finalDueInclusive()); }
    }

    public record PackageDefinition(String code, String name, String type, List<String> members, List<String> linkedCodes)
    {
        public PackageDefinition { members = List.copyOf(members); linkedCodes = List.copyOf(linkedCodes); }
    }

    public record Blocker(String code, String kind, String reason, boolean requiredForAnnualSeal) { }

    public record Profile(LocalDate referenceDate, List<String> openingKeys, List<String> openKeys,
        List<String> graceKeys, List<String> frozenKeys, List<String> dueReminderKeys)
    {
        public Profile
        {
            openingKeys = List.copyOf(openingKeys); openKeys = List.copyOf(openKeys);
            graceKeys = List.copyOf(graceKeys); frozenKeys = List.copyOf(frozenKeys);
            dueReminderKeys = List.copyOf(dueReminderKeys);
        }
    }
}

package com.sam.closedloop.album.data

/**
 * Conservative, local-only project normalization. Hospital wording is always kept on the
 * measurement; this mapping only chooses the personal comparison category.
 */
object ProjectTaxonomy {
    private val groupOrder = listOf(
        "糖代谢", "肾功能", "血脂", "肝功能", "眼底", "足部检查", "心血管", "其他检查",
    )
    private val whitespaceRegex = Regex("\\s+")
    private val normalizeSeparatorRegex = Regex("[\\s._·:：()（）|丨¦/\\-]")
    private val qualitativeResultRegex =
        Regex("弱阳性|阳性(?:\\([0-9+－-]+\\))?|阴性|未检出|未见|正常|异常|可疑|痕量|±|\\+{1,4}|-{1,4}")
    data class Suggestion(
        val categoryName: String,
        val groupName: String,
        val exactAlias: Boolean,
    )

    fun suggestMeasurement(originalName: String, result: String): Suggestion {
        val compactName = normalize(originalName)
        val qualitative = result.replace(whitespaceRegex, "").matches(qualitativeResultRegex)
        return when {
            qualitative && compactName == "白细胞" -> Suggestion("尿白细胞", "尿常规", true)
            qualitative && compactName == "红细胞" -> Suggestion("尿红细胞", "尿常规", true)
            qualitative && compactName in setOf("胆红素", "胆红索", "胆红奏") ->
                Suggestion("尿胆红素", "尿常规", true)
            else -> suggest(originalName)
        }
    }

    fun suggest(originalName: String): Suggestion {
        val compact = normalize(originalName)
        val canonical = when {
            compact.contains("糖化血红蛋白") || compact.contains("hba1c") || compact == "a1c" -> "糖化血红蛋白"
            compact.contains("糖尿病自身抗体") || compact.contains("胰岛自身抗体") ||
                compact.contains("亡身抗体") -> "胰岛自身抗体检查"
            compact.containsAny("glu2h", "glucose2h") ||
                compact.contains("2h") && compact.containsAny("血糖", "葡萄糖") -> "餐后血糖"
            compact.containsAny("glu0h", "glucose0h") ||
                compact.contains("0h") && compact.containsAny("血糖", "葡萄糖") -> "空腹血糖"
            compact.contains("空腹") && (compact.contains("血糖") || compact.contains("葡萄糖")) || compact == "fbg" -> "空腹血糖"
            (compact.contains("餐后") || compact.contains("饭后")) &&
                (compact.contains("血糖") || compact.contains("葡萄糖")) || compact == "pbg" -> "餐后血糖"
            compact.contains("尿微量白蛋白肌酐比") || compact.contains("尿白蛋白肌酐比") ||
                (compact.contains("尿微量白蛋白") && compact.contains("尿肌酐")) || compact == "acr" -> "尿白蛋白/肌酐比"
            compact.contains("尿微量白蛋白") || compact == "malb" -> "尿微量白蛋白"
            compact.contains("估算肾小球滤过率") || compact.contains("肾小球滤过率") || compact.contains("egfr") -> "肾小球滤过率"
            compact.contains("尿胆原") -> "尿胆原"
            compact.contains("尿胆红") -> "尿胆红素"
            compact.contains("尿糖") -> "尿糖"
            compact.contains("尿蛋白") -> "尿蛋白"
            compact.contains("尿酮") -> "尿酮体"
            compact.contains("尿隐血") -> "尿隐血"
            compact.containsAny("葡萄糖", "葡蔔糖", "蔔蔔糖", "血葡萄", "血葡蔔") -> "葡萄糖"
            compact.contains("c肽") || compact.contains("cpeptide") -> "C 肽"
            compact.contains("抗胰岛素抗体") -> "胰岛素抗体"
            compact.contains("胰岛素") || compact == "ins" -> "胰岛素"

            compact.contains("丙氨酸氨基转移酶") || compact.contains("谷丙转氨酶") ||
                compact.contains("丙氮酸氨基转移酶") || compact.contains("丙氯酸氨基转移酶") ||
                compact.contains("丙氫酸氫基转移酶") || compact.contains("丙氨駿氨基转移酶") ||
                (compact.startsWith("丙") && compact.containsAny("转移", "转務")) || compact.contains("alt") -> "谷丙转氨酶"
            compact.contains("天门冬氨酸氨基转移酶") || compact.contains("天冬氨酸氨基转移") ||
                compact.contains("天冬氮酸氨基转移") || compact.contains("天冬氬酸氫基转移") ||
                (compact.contains("天冬") && compact.contains("转移")) ||
                compact.contains("谷草转氨酶") || compact.contains("ast") -> "谷草转氨酶"
            compact.containsAny("谷氨酰转移", "谷氨酰转肽", "谷氯酰转肽", "ggt") -> "γ-谷氨酰转肽酶"
            compact.contains("碱性磷酸酶") || compact.contains("alp") -> "碱性磷酸酶"
            compact.contains("前白蛋白") -> "前白蛋白"
            compact.contains("总蛋白") -> "总蛋白"
            compact.contains("白球比") || compact == "ag" -> "白蛋白/球蛋白比"
            compact.contains("白蛋白") -> "白蛋白"
            compact.contains("球蛋白") -> "球蛋白"
            compact.contains("直接胆红") || compact.contains("直技胆红") || compact.contains("直援胆红") -> "直接胆红素"
            compact.contains("总胆红") -> "总胆红素"
            compact.containsAny("胆红素", "胆红索", "胆红奏") -> "胆红素"
            compact.contains("胆碱酯酶") -> "胆碱酯酶"

            compact == "肌酐" || compact.startsWith("肌酐cr") || compact.startsWith("肌酐crea") ||
                compact == "creatinine" || compact == "肌醉" -> "肌酐"
            compact.containsAny("尿素", "尿索", "尿秦") -> "尿素"
            compact.contains("尿酸碱度") -> "尿酸碱度"
            compact.startsWith("尿酸") || compact == "ua" -> "尿酸"
            compact.contains("胱抑素") -> "胱抑素 C"

            compact.contains("总高密度脂蛋白胆固醇") -> "总胆固醇/高密度脂蛋白比值"
            compact.contains("总胆固醇") || compact == "tc" -> "总胆固醇"
            compact.contains("甘油三酯") || compact.contains("三酰甘油") || compact == "tg" -> "甘油三酯"
            compact.contains("低密度脂蛋白") ||
                (compact.startsWith("低密") && compact.contains("脂蛋白")) ||
                compact.contains("ldlc") || compact == "ldl" -> "低密度脂蛋白"
            compact.contains("高密度脂蛋白") || compact.contains("hdlc") || compact == "hdl" -> "高密度脂蛋白"
            compact.contains("脂蛋白a") -> "脂蛋白(a)"
            compact.contains("游离脂肪酸") -> "游离脂肪酸"

            compact.contains("白细胞酯酶") -> "尿白细胞酯酶"
            compact.contains("亚硝酸盐") || compact.contains("nit") -> "尿亚硝酸盐"
            compact == "蛋白" -> "尿蛋白"
            compact == "酮体" -> "尿酮体"
            compact.contains("尿隐血") || compact.contains("潜血") -> "尿隐血"
            compact.contains("尿比重") || compact == "比重" -> "尿比重"
            compact.contains("酸碱度") -> "尿酸碱度"
            compact.contains("脂肪球") -> "尿脂肪球"
            compact.contains("真菌") -> "尿真菌"

            compact.containsAny("有核红细胞", "有孩红细胞", "有枝红细胞", "有桉红细胞") ->
                if (compact.contains("%") || compact.contains("百分") || compact.contains("比率")) {
                    "有核红细胞百分比"
                } else {
                    "有核红细胞计数"
                }
            compact.contains("白细胞计数") || compact.endsWith("wbc") || compact == "白细胞" -> "白细胞计数"
            compact.contains("红细胞计数") || compact.endsWith("rbc") || compact == "红细胞" -> "红细胞计数"
            compact.contains("血红蛋白") || compact.endsWith("hb") -> "血红蛋白"
            compact.contains("红细胞压积") || compact.contains("红细胞比积") || compact.contains("血细胞比容") || compact.endsWith("hct") -> "红细胞压积"
            compact.contains("红细胞平均体积") || compact.contains("红细胞乎均体积") ||
                compact.contains("红细胞平均休积") || compact.contains("红细胞乎均休积") ||
                compact.contains("平均红细胞休积") || compact.endsWith("mcv") -> "平均红细胞体积"
            compact.contains("红细胞平均hb浓度") || compact.contains("平均红细胞血红蛋自浓度") || compact.endsWith("mchc") -> "平均红细胞血红蛋白浓度"
            compact.contains("红细胞平均hb含量") || compact.contains("红细胞平均hb合量") || compact.endsWith("mch") -> "平均红细胞血红蛋白含量"
            compact.contains("rdw") && compact.containsAny("sd", "标准差", "标准佳差", "标准美") -> "红细胞分布宽度-SD"
            compact.contains("rdw") || compact.contains("红细胞分布宽度") -> "红细胞分布宽度-CV"
            compact.contains("血小板计数") || compact.contains("血小板扳计数") || compact.endsWith("plt") -> "血小板计数"
            compact.contains("血小板平均") || compact.contains("血小扳平均") ||
                compact.contains("平均血小板") || compact.endsWith("mpv") -> "平均血小板体积"
            compact.contains("血小板分布") || compact.contains("血小扳分布") || compact.contains("血小板扳分布") || compact.endsWith("pdw") -> "血小板分布宽度"
            compact.contains("血小板压积") || compact.contains("血小板比积") || compact.contains("血小扳比积") || compact.endsWith("pct") -> "血小板压积"
            compact.contains("大血小") -> "大血小板比率"
            compact.contains("中间细胞") -> if (compact.contains("计数") || compact.contains("绝对")) "中间细胞绝对值" else "中间细胞百分比"
            compact.contains("中性粒") -> if (compact.contains("计数") || compact.contains("绝对") || compact.endsWith("neut")) "中性粒细胞绝对值" else "中性粒细胞百分比"
            compact.containsAny("淋巴细胞", "淋已细胞") -> if (compact.contains("计数") || compact.contains("绝对") || compact.endsWith("lymph")) "淋巴细胞绝对值" else "淋巴细胞百分比"
            compact.containsAny("单核细胞", "单桉细胞", "单桉组胞", "单该细胞", "单孩细胞", "单枝细胞", "单枚细胞") -> if (compact.contains("计数") || compact.contains("绝对") || compact.endsWith("mono")) "单核细胞绝对值" else "单核细胞百分比"
            compact.contains("嗜酸") -> if (compact.contains("计数") || compact.contains("绝对") || compact.endsWith("eos")) "嗜酸性粒细胞绝对值" else "嗜酸性粒细胞百分比"
            compact.contains("嗜碱") -> if (compact.contains("计数") || compact.contains("绝对") || compact.endsWith("baso")) "嗜碱性粒细胞绝对值" else "嗜碱性粒细胞百分比"

            compact.contains("促甲状腺") || compact == "tsh" -> "促甲状腺激素"
            compact.contains("游离三碘") || compact == "ft3" -> "游离三碘甲状腺原氨酸"
            compact.contains("游离甲状腺素") || compact == "ft4" -> "游离甲状腺素"
            compact.contains("甲状腺") -> cleanDisplayName(originalName)

            compact.contains("纤维蛋白原降解") || compact.contains("纤维蛋白原降解") -> "纤维蛋白(原)降解产物"
            compact.contains("d二聚体") -> "D-二聚体"
            compact.contains("纤维蛋白原") -> "纤维蛋白原"
            compact.contains("凝血酶") -> cleanDisplayName(originalName)
            compact.contains("pt国际") -> "凝血酶原时间国际标准化比值"
            compact.contains("pt活动") -> "凝血酶原时间活动度"

            compact == "钾" -> "钾"
            compact in setOf("钠", "鈉") -> "钠"
            compact == "氯" -> "氯"
            compact == "钙" -> "钙"
            compact == "镁" -> "镁"
            compact.contains("无机磷") -> "无机磷"
            compact.contains("二氧化碳总量") -> "二氧化碳总量"
            compact.contains("阴离子间") -> "阴离子间隙"

            compact.contains("肌酸激酶mb") -> "肌酸激酶-MB"
            compact.contains("肌酸激酶") -> "肌酸激酶"
            compact.contains("乳酸") && compact.contains("氢酶") || compact.contains("乳酸脫氢酶") -> "乳酸脱氢酶"
            compact.contains("肌钙蛋白") -> "肌钙蛋白"
            compact.contains("羟丁酸") && compact.contains("氢酶") -> "α-羟丁酸脱氢酶"
            compact.contains("同型半胱") -> "同型半胱氨酸"
            compact.containsAny("甲胎蛋白", "afp") -> "甲胎蛋白"
            compact.containsAny("癌胚抗原", "瘟胚抗原", "cea") -> "癌胚抗原"
            compact.contains("前列腺特异") || compact.contains("psa") -> "前列腺特异性抗原"
            compact.contains("鳞状细胞相关抗原") -> "鳞状细胞癌相关抗原"
            compact.contains("神经元") && compact.contains("烯醇化酶") -> "神经元特异性烯醇化酶"
            compact.contains("丙型") && compact.contains("抗体") -> "丙型肝炎病毒抗体"
            compact.contains("梅毒") -> "梅毒螺旋体抗体"
            compact.contains("eb病毒") -> "EB 病毒抗体"

            compact.startsWith("收缩压") -> "收缩压"
            compact.startsWith("舒张压") -> "舒张压"
            compact.startsWith("身高") -> "身高"
            compact.startsWith("体重") || compact.startsWith("休重") -> "体重"
            compact == "心率" || compact == "hr" -> "心率"
            compact.contains("渗透压") -> "渗透压"
            compact.contains("钙磷乘") -> "钙磷乘积"
            (compact.contains("谷氨酸") || compact.contains("氮酸")) && compact.contains("羧酶抗体") ->
                "谷氨酸脱羧酶抗体"
            compact.contains("胰岛细胞") && compact.containsAny("抗", "坑") -> "胰岛细胞抗体"
            compact.contains("蛋白酪氨酸磷酸酶") -> "蛋白酪氨酸磷酸酶抗体"
            compact.containsAny("补体", "补休") && compact.containsAny("c1q", "clq", "cig", "c1g") -> "补体 C1q"
            else -> cleanDisplayName(originalName)
        }
        val group = groupFor(canonical)
        return Suggestion(
            categoryName = canonical,
            groupName = group,
            exactAlias = normalize(canonical) != compact || canonical in VaultState.presetNames || group != "其他项目",
        )
    }

    fun groupFor(name: String): String {
        val value = normalize(name)
        return when {
            value.contains("糖代谢") -> "糖代谢"
            value.contains("血常规") -> "血常规"
            value.contains("血脂") -> "血脂"
            value.contains("肾功能") -> "肾功能"
            value.contains("肝功能") -> "肝功能"
            value.contains("尿常规") || value.contains("尿液分析") -> "尿常规"
            value.contains("甲状腺") || value.contains("甲功") -> "甲状腺"
            value.contains("电解质") -> "电解质"
            value.contains("凝血功能") || value.contains("凝血") -> "凝血功能"
            value.contains("心肌酶") -> "心肌酶"
            value.contains("肿瘤标志物") || value.contains("肿瘤标记物") -> "肿瘤标志物"
            value.contains("感染筛查") -> "感染筛查"
            listOf("眼底", "视网膜", "眼科").any(value::contains) -> "眼底"
            listOf("糖尿病足", "足部").any(value::contains) -> "足部检查"
            value.contains("骨密度") -> "骨密度"
            listOf("心电图", "动态心电", "holter", "ecg").any(value::contains) -> "心电图"
            listOf("超声", "彩超", "b超", "多普勒").any(value::contains) -> "超声"
            listOf("肺功能", "肺活量").any(value::contains) -> "肺功能检查"
            listOf("影像检查", "放射检查", "磁共振", "核磁", "x线", "x光").any(value::contains) ||
                value in setOf("ct", "mri") ||
                ((value.contains("ct") || value.contains("mri")) &&
                    listOf("检查", "报告", "影像", "胸", "肺", "头", "颅", "腹").any(value::contains)) ->
                "X线 / CT / MRI"
            value.contains("其他检查") -> "其他检查"
            listOf("糖化", "血糖", "葡萄糖", "c肽", "胰岛素").any(value::contains) -> "糖代谢"
            listOf("肌酐", "尿素", "尿酸", "肾小球", "白蛋白肌酐", "微量白蛋白", "胱抑素").any(value::contains) -> "肾功能"
            listOf("胆固醇", "甘油三酯", "脂蛋白", "载脂蛋白", "游离脂肪酸").any(value::contains) -> "血脂"
            listOf("尿糖", "尿蛋白", "尿胆原", "尿胆红", "尿酮", "尿比重", "尿酸碱", "尿亚硝", "尿隐血", "尿白细胞", "尿脂肪", "尿真菌").any(value::contains) -> "尿常规"
            listOf("转氨酶", "转移酶", "胆红素", "总蛋白", "白蛋白", "球蛋白", "碱性磷酸酶", "谷氨酰", "胆碱酯酶").any(value::contains) -> "肝功能"
            listOf("白细胞", "红细胞", "血红蛋白", "血小板", "中性粒", "淋巴细胞", "单核细胞", "中间细胞", "嗜酸", "嗜碱", "血细胞").any(value::contains) -> "血常规"
            listOf("促甲状腺", "甲状腺", "游离三碘", "游离甲状腺", "tsh", "ft3", "ft4").any(value::contains) -> "甲状腺"
            listOf("纤维蛋白", "凝血酶", "d二聚体", "国际标准化").any(value::contains) -> "凝血功能"
            listOf("肌酸激酶", "乳酸脱氢酶", "羟丁酸脱氢酶", "肌钙蛋白").any(value::contains) -> "心肌酶"
            listOf("钾", "钠", "氯", "钙", "镁", "无机磷", "二氧化碳", "阴离子间隙", "渗透压").any(value::contains) -> "电解质"
            listOf("甲胎蛋白", "癌胚抗原", "前列腺特异", "鳞状细胞癌", "神经元特异性烯醇化酶").any(value::contains) -> "肿瘤标志物"
            listOf("肝炎病毒", "eb病毒", "梅毒").any(value::contains) -> "感染筛查"
            listOf("胰岛自身抗体", "糖尿病自身抗体", "胰岛细胞抗体", "胰岛素抗体", "谷氨酸脱羧酶抗体", "蛋白酪氨酸磷酸酶抗体").any(value::contains) -> "胰岛自身抗体"
            value.contains("补体") -> "免疫补体"
            value.contains("同型半胱") -> "心血管风险"
            listOf("收缩压", "舒张压", "体重指数", "身高", "体重", "心率").any(value::contains) -> "体格检查"
            listOf("颜色", "性状", "清晰度", "透明度").any(value::contains) -> "外观性状"
            listOf("c反应蛋白", "降钙素原", "血沉").any(value::contains) -> "炎症指标"
            else -> "其他项目"
        }
    }

    fun groupRank(name: String): Int = groupOrder.indexOf(canonicalGroup(name)).takeIf { it >= 0 } ?: groupOrder.size

    fun groupNames(): List<String> = groupOrder

    /** Finds every coarse group explicitly named by a report title/project label. */
    fun thematicGroups(text: String): Set<String> {
        val value = normalize(text)
        val groups = linkedSetOf<String>()
        val explicitNames = linkedMapOf(
            "糖代谢" to listOf("糖代谢", "糖化血红蛋白", "血糖", "葡萄糖", "c肽", "胰岛素"),
            "血常规" to listOf("血常规", "血细胞分析"),
            "血脂" to listOf("血脂", "脂类"),
            "肾功能" to listOf("肾功能", "肾功"),
            "肝功能" to listOf("肝功能", "肝功"),
            "尿常规" to listOf("尿常规", "尿液分析"),
            "甲状腺" to listOf("甲状腺", "甲功"),
            "电解质" to listOf("电解质"),
            "凝血功能" to listOf("凝血功能", "凝血四项"),
            "心肌酶" to listOf("心肌酶"),
            "肿瘤标志物" to listOf("肿瘤标志物", "肿瘤标记物"),
            "感染筛查" to listOf("感染筛查"),
            "胰岛自身抗体" to listOf("胰岛自身抗体", "糖尿病自身抗体"),
        )
        explicitNames.forEach { (group, aliases) ->
            if (aliases.any(value::contains)) groups += group
        }
        if (groups.isEmpty()) {
            groupFor(text).takeUnless { it in setOf("其他项目", "其他检查") }?.let(groups::add)
        }
        return groups
    }

    /** Older fine categories remain stored; every screen uses these diabetes-focused groups. */
    fun canonicalGroup(name: String): String = when (normalize(name)) {
        "" -> ""
        "糖代谢", "糖化", "胰岛自身抗体" -> "糖代谢"
        "肾功能", "尿常规" -> "肾功能"
        "血脂" -> "血脂"
        "肝功能" -> "肝功能"
        "眼底", "眼底检查" -> "眼底"
        "足部检查", "糖尿病足" -> "足部检查"
        "心血管", "心血管风险", "心电图", "心电检查", "心肌酶" -> "心血管"
        else -> "其他检查"
    }

    fun mutuallyExclusiveGroups(names: Iterable<String>): Set<String> =
        names.map(::canonicalGroup).filter(String::isNotBlank).toCollection(linkedSetOf())

    fun normalize(value: String): String = value.lowercase()
        .replace('細', '细')
        .replace('體', '体')
        .replace('積', '积')
        .replace('數', '数')
        .replace('脫', '脱')
        .replace(normalizeSeparatorRegex, "")

    private fun cleanDisplayName(value: String): String = value.trim()
        .trim('|', '丨', '¦', '.', '。', ',', '，', ':', '：')
        .replace(whitespaceRegex, " ")
        .take(40)

    private fun String.containsAny(vararg values: String): Boolean = values.any(::contains)
}

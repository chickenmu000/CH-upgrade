package com.ch.upgrade.appraise;

import com.ch.rpgcore.stat.Stat;
import com.ch.upgrade.CHUpgrade;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.*;

/**
 * 감정 설정 (appraise.yml). 관리 GUI 에서 바꾸면 바로 저장해요.
 *
 *   gold        감정 1번 골드
 *   materials   재료 ID(강화 재료 목록) -> 개수
 *   lines       옵션 줄 수(2~5) -> 확률 가중치
 *   options     스탯 -> 최소% · 최대% · 가중치 (가중치 0 = 안 나옴)
 */
public final class AppraiseConfig {

    public static final class Range {
        public double min, max, weight;

        Range(double min, double max, double weight) {
            this.min = min;
            this.max = max;
            this.weight = weight;
        }
    }

    private final CHUpgrade plugin;
    public double gold = 1000;
    public final Map<String, Integer> materials = new LinkedHashMap<>();
    public final TreeMap<Integer, Double> lines = new TreeMap<>();
    public final EnumMap<Stat, Range> options = new EnumMap<>(Stat.class);

    public AppraiseConfig(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    private File file() {
        return new File(plugin.getDataFolder(), "appraise.yml");
    }

    public void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file());
        gold = y.getDouble("gold", 1000);
        materials.clear();
        ConfigurationSection ms = y.getConfigurationSection("materials");
        if (ms != null) for (String k : ms.getKeys(false)) materials.put(k, Math.max(0, ms.getInt(k)));

        lines.clear();
        ConfigurationSection ls = y.getConfigurationSection("lines");
        double[] defLines = {40, 30, 20, 10};
        for (int n = 2; n <= 5; n++) {
            lines.put(n, ls == null ? defLines[n - 2] : Math.max(0, ls.getDouble(String.valueOf(n), defLines[n - 2])));
        }

        options.clear();
        ConfigurationSection os = y.getConfigurationSection("options");
        for (Stat s : Stat.values()) {
            if (s.hidden()) continue; // 방어력은 없앴어요
            Range def = defaults(s);
            ConfigurationSection o = os == null ? null : os.getConfigurationSection(s.korean());
            if (o != null) def = new Range(o.getDouble("min", def.min), o.getDouble("max", def.max), o.getDouble("weight", def.weight));
            options.put(s, def);
        }
        if (!file().exists()) save();
    }

    private static Range defaults(Stat s) {
        return switch (s) {
            case ATTACK, MAGIC -> new Range(1, 6, 10);
            case HEALTH, DEFENSE -> new Range(1, 8, 10);
            case CRIT_CHANCE -> new Range(0.5, 4, 8);
            case CRIT_DAMAGE -> new Range(2, 12, 8);
            case SPEED -> new Range(0.5, 3, 5);
            case EVASION -> new Range(0.5, 3, 6);
            case COOLDOWN -> new Range(0.5, 4, 6);
        };
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.options().setHeader(List.of(
                "CH-upgrade 장비 감정 설정 (/강화관리 -> 감정 설정 GUI 에서 바꿀 수 있어요)",
                "gold: 감정 1번 골드 / materials: 재료 ID -> 개수 (재료는 강화 재료 목록과 같아요)",
                "lines: 옵션 줄 수 -> 확률 가중치 / options: 스탯 -> 최소%, 최대%, 가중치(0 = 안 나옴)",
                "공격력·마력·체력 % = 장비 합계의 %, 나머지(치명타·이속·회피·쿨감) = 그 수치에 +%"));
        y.set("gold", gold);
        for (Map.Entry<String, Integer> e : materials.entrySet()) y.set("materials." + e.getKey(), e.getValue());
        if (materials.isEmpty()) y.createSection("materials");
        for (Map.Entry<Integer, Double> e : lines.entrySet()) y.set("lines." + e.getKey(), e.getValue());
        for (Map.Entry<Stat, Range> e : options.entrySet()) {
            String p = "options." + e.getKey().korean() + ".";
            y.set(p + "min", e.getValue().min);
            y.set(p + "max", e.getValue().max);
            y.set(p + "weight", e.getValue().weight);
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file());
        } catch (IOException ex) {
            plugin.getLogger().warning("appraise.yml 저장 실패: " + ex.getMessage());
        }
    }

    /** 이 줄 수가 나올 확률 % */
    public double lineChance(int n) {
        double total = 0;
        for (double w : lines.values()) total += w;
        return total <= 0 ? 0 : lines.getOrDefault(n, 0.0) / total * 100;
    }
}

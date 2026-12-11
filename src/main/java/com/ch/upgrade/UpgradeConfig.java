package com.ch.upgrade;

import com.ch.rpgcore.equip.WeaponType;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

/** config.yml (단계·직업 %) + materials.yml (등록한 재료 아이템). */
public final class UpgradeConfig {

    /** 한 단계 설정. 키 = 강화 후 단계. */
    public static final class Step {
        public double chance = 100;
        public double gold = 0;
        public int pity = 0;
        public int levelUp = 0;
        public final Map<String, Integer> materials = new LinkedHashMap<>();
    }

    private final CHUpgrade plugin;
    private final TreeMap<Integer, Step> steps = new TreeMap<>();
    private final EnumMap<WeaponType, Double> jobPercent = new EnumMap<>(WeaponType.class);
    private final Map<String, ItemStack> materials = new LinkedHashMap<>();
    private int maxLevel = 20;

    public UpgradeConfig(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.reloadConfig();
        var c = plugin.getConfig();
        maxLevel = Math.max(1, c.getInt("max-level", 20));

        jobPercent.clear();
        ConfigurationSection jp = c.getConfigurationSection("job-percent");
        for (WeaponType w : WeaponType.values()) {
            double def = 5.0;
            // 예전 설정(대검·단검)이 있으면 검 값으로
            if (jp != null && !jp.contains(w.korean()) && w.korean().equals("검")) {
                def = jp.getDouble("대검", jp.getDouble("단검", 5.0));
            }
            // 예전 설정(피스톨)이 있으면 활 값으로
            if (jp != null && !jp.contains(w.korean()) && w.korean().equals("활")) {
                def = jp.getDouble("피스톨", 5.0);
            }
            jobPercent.put(w, jp == null ? def : jp.getDouble(w.korean(), def));
        }

        steps.clear();
        ConfigurationSection lv = c.getConfigurationSection("levels");
        if (lv != null) {
            for (String k : lv.getKeys(false)) {
                int n;
                try {
                    n = Integer.parseInt(k);
                } catch (NumberFormatException e) {
                    continue;
                }
                ConfigurationSection s = lv.getConfigurationSection(k);
                if (s == null) continue;
                Step st = new Step();
                st.chance = s.getDouble("chance", 100);
                st.gold = s.getDouble("gold", 0);
                st.pity = s.getInt("pity", 0);
                st.levelUp = s.getInt("level", 0);
                ConfigurationSection m = s.getConfigurationSection("materials");
                if (m != null) for (String id : m.getKeys(false)) st.materials.put(id, m.getInt(id));
                steps.put(n, st);
            }
        }

        materials.clear();
        File mf = new File(plugin.getDataFolder(), "materials.yml");
        if (mf.exists()) {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(mf);
            ConfigurationSection ms = y.getConfigurationSection("materials");
            if (ms != null) {
                for (String id : ms.getKeys(false)) {
                    ItemStack it = ms.getItemStack(id);
                    if (it != null && !it.getType().isAir()) materials.put(id, it);
                }
            }
        }
    }

    public void save() {
        var c = plugin.getConfig();
        c.set("max-level", maxLevel);
        for (WeaponType w : WeaponType.values()) c.set("job-percent." + w.korean(), jobPercent.get(w));
        c.set("levels", null);
        for (Map.Entry<Integer, Step> e : steps.entrySet()) {
            String base = "levels." + e.getKey() + ".";
            Step s = e.getValue();
            c.set(base + "chance", s.chance);
            c.set(base + "gold", s.gold);
            c.set(base + "pity", s.pity);
            c.set(base + "level", s.levelUp);
            for (Map.Entry<String, Integer> m : s.materials.entrySet()) c.set(base + "materials." + m.getKey(), m.getValue());
        }
        plugin.saveConfig();

        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<String, ItemStack> e : materials.entrySet()) y.set("materials." + e.getKey(), e.getValue());
        try {
            y.save(new File(plugin.getDataFolder(), "materials.yml"));
        } catch (IOException ex) {
            plugin.getLogger().log(Level.SEVERE, "materials.yml 저장 실패", ex);
        }
    }

    public int maxLevel() { return maxLevel; }
    public void maxLevel(int v) { maxLevel = Math.max(1, v); }

    /** 단계 설정 (없으면 새로 만들어요). */
    public Step step(int toLevel) {
        return steps.computeIfAbsent(toLevel, k -> new Step());
    }

    public Step stepOrNull(int toLevel) {
        return steps.get(toLevel);
    }

    public double jobPercent(WeaponType w) {
        return w == null ? 0 : jobPercent.getOrDefault(w, 5.0);
    }

    public void jobPercent(WeaponType w, double v) {
        jobPercent.put(w, v);
    }

    public Map<String, ItemStack> materials() { return materials; }
}

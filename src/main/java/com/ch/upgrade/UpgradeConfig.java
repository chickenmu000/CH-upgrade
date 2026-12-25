package com.ch.upgrade;

import com.ch.rpgcore.equip.ItemType;
import com.ch.rpgcore.equip.WeaponType;
import com.ch.rpgcore.item.Grade;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

/** config.yml (단계·직업 %·등급·장비 ID) + materials.yml (등록한 재료 아이템). */
public final class UpgradeConfig {

    /** 한 단계 설정. 키 = 강화 후 단계. */
    public static final class Step {
        public double chance = 100;
        public double gold = 0;
        public int pity = 0;
        public int levelUp = 0;
        /** 이 단계에서 원래 스탯의 몇 % 가 오르는지 (NaN = 설정 없음 → job-percent 사용) */
        public double percent = Double.NaN;
        public final Map<String, Integer> materials = new LinkedHashMap<>();
    }

    /** 장비 등급 (도전자 → 숙련자 → 장인 → 초월자). 적힌 순서 = 승급 순서. */
    public static final class Tier {
        public String name;
        public double goldMultiplier = 1;   // 강화 골드 배율
        public double promoteGold = 0;      // 이 등급 +최대 → 다음 등급 승급 비용
        public int promoteEssence = 0;      // 승급에 드는 심연 정수 (CH-Play 재료)
        public double attack = 0;           // 무기 +0 공격력(마력)
        public double armorHealth = 0;      // 방어구 4부위 체력 합계
        public Grade grade = null;          // CH-RPGcore 등급 (이름 색)
    }

    /** ItemsAdder ID 로 지정한 장비 */
    public static final class ItemDef {
        public String id;
        public String tier;
        public ItemType type;
        public WeaponType weapon;
        public String name;
        public String next;                 // 승급하면 바뀔 아이템 ID (무기)
    }

    private final CHUpgrade plugin;
    private final TreeMap<Integer, Step> steps = new TreeMap<>();
    private final EnumMap<WeaponType, Double> jobPercent = new EnumMap<>(WeaponType.class);
    private final Map<String, ItemStack> materials = new LinkedHashMap<>();
    private final LinkedHashMap<String, Tier> tiers = new LinkedHashMap<>();
    private final Map<String, ItemDef> items = new HashMap<>();
    private final EnumMap<WeaponType, Double> weaponMultiplier = new EnumMap<>(WeaponType.class);
    private final EnumMap<ItemType, Double> armorSplit = new EnumMap<>(ItemType.class);
    private boolean autoApply = true;
    private boolean untradeable = true;
    /** 방어구 강화 · 승급 골드 배율 (무기보다 비싸게) */
    private double armorCost = 1.5;
    private int maxLevel = 20;

    public UpgradeConfig(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.reloadConfig();
        var c = plugin.getConfig();
        maxLevel = Math.max(1, c.getInt("max-level", 20));
        armorCost = Math.max(0, c.getDouble("armor-cost-multiplier", 1.5));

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
                if (s.contains("percent")) st.percent = s.getDouble("percent");
                ConfigurationSection m = s.getConfigurationSection("materials");
                if (m != null) for (String id : m.getKeys(false)) st.materials.put(id, m.getInt(id));
                steps.put(n, st);
            }
        }

        loadEquipment(c);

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
            if (!Double.isNaN(s.percent)) c.set(base + "percent", s.percent);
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

    // ── 등급 · 장비 ID ───────────────────────────────────────────────

    private void loadEquipment(org.bukkit.configuration.file.FileConfiguration c) {
        autoApply = c.getBoolean("auto-apply", true);
        untradeable = c.getBoolean("untradeable", true);

        tiers.clear();
        ConfigurationSection ts = c.getConfigurationSection("tiers");
        if (ts != null) {
            for (String k : ts.getKeys(false)) {
                ConfigurationSection t = ts.getConfigurationSection(k);
                if (t == null) continue;
                Tier tier = new Tier();
                tier.name = k;
                tier.goldMultiplier = t.getDouble("gold-multiplier", 1);
                tier.promoteGold = t.getDouble("promote-gold", 0);
                // 없으면 등급 순서대로 0 · 1 · 2 (도전자→숙련자 0, 숙련자→장인 1, 장인→초월자 2)
                tier.promoteEssence = Math.max(0, t.getInt("promote-essence", Math.max(0, tiers.size())));
                tier.attack = t.getDouble("attack", 0);
                tier.armorHealth = t.getDouble("armor-health", 0);
                tier.grade = Grade.parse(t.getString("grade", null));
                tiers.put(k, tier);
            }
        }

        weaponMultiplier.clear();
        ConfigurationSection wm = c.getConfigurationSection("weapon-multiplier");
        if (wm != null) {
            for (String k : wm.getKeys(false)) {
                WeaponType w = WeaponType.parse(k);
                if (w != null) weaponMultiplier.put(w, wm.getDouble(k, 1));
            }
        }

        armorSplit.clear();
        ConfigurationSection as = c.getConfigurationSection("armor-split");
        if (as != null) {
            for (String k : as.getKeys(false)) {
                ItemType t = ItemType.parse(k);
                if (t != null) armorSplit.put(t, as.getDouble(k, 0));
            }
        }

        items.clear();
        ConfigurationSection is = c.getConfigurationSection("items");
        if (is != null) {
            for (String k : is.getKeys(false)) {
                ConfigurationSection d = is.getConfigurationSection(k);
                if (d == null) continue;
                ItemDef def = new ItemDef();
                def.id = normalizeId(k);
                def.tier = d.getString("tier", null);
                def.type = ItemType.parse(d.getString("type", "무기"));
                def.weapon = WeaponType.parse(d.getString("weapon", null));
                def.name = d.getString("name", null);
                String next = d.getString("next", null);
                def.next = next == null || next.isBlank() || next.equals("없음") ? null : normalizeId(next);
                if (def.type == null) {
                    plugin.getLogger().warning("items." + k + ": type 을 알 수 없어요 (모자/상의/하의/신발/무기)");
                    continue;
                }
                if (def.type == ItemType.WEAPON && def.weapon == null) {
                    plugin.getLogger().warning("items." + k + ": 무기인데 weapon(활/검/스태프/힐링 스태프)이 없어요");
                    continue;
                }
                if (def.tier == null || !tiers.containsKey(def.tier)) {
                    plugin.getLogger().warning("items." + k + ": tier '" + def.tier + "' 가 tiers 에 없어요");
                    continue;
                }
                items.put(def.id, def);
            }
        }
    }

    /** "ia:elitecreatures:sword" → "elitecreatures:sword" (소문자) */
    public static String normalizeId(String id) {
        if (id == null) return null;
        String t = id.trim().toLowerCase(Locale.ROOT);
        if (t.startsWith("ia:")) t = t.substring(3);
        return t;
    }

    public boolean autoApply() { return autoApply; }
    public boolean untradeable() { return untradeable; }
    public double armorCost() { return armorCost; }

    /** 방어구 승급: 같은 부위의 다음 등급 방어구 (없으면 null) */
    public ItemDef nextArmor(ItemDef from) {
        if (from == null || from.type == ItemType.WEAPON) return null;
        List<String> order = new ArrayList<>(tiers.keySet());
        int i = order.indexOf(from.tier);
        if (i < 0 || i + 1 >= order.size()) return null;
        String nt = order.get(i + 1);
        for (ItemDef d : items.values()) if (d.type == from.type && nt.equals(d.tier)) return d;
        return null;
    }
    public Map<String, ItemDef> items() { return items; }
    public ItemDef item(String id) { return id == null ? null : items.get(normalizeId(id)); }
    public Tier tier(String name) { return name == null ? null : tiers.get(name); }
    public Collection<Tier> tiers() { return tiers.values(); }

    public double weaponMultiplier(WeaponType w) {
        return w == null ? 1 : weaponMultiplier.getOrDefault(w, 1.0);
    }

    public double armorSplit(ItemType t) {
        return armorSplit.getOrDefault(t, 0.0);
    }

    /** 단계별 percent 를 하나라도 적었으면 그걸로 계산 */
    public boolean stepPercentMode() {
        for (Step s : steps.values()) if (!Double.isNaN(s.percent)) return true;
        return false;
    }

    /** +level 강의 스탯 배율 (원래 스탯 × 이 값) */
    public double multiplierAt(WeaponType w, int level) {
        if (stepPercentMode()) {
            double sum = 0;
            for (int i = 1; i <= level; i++) {
                Step s = steps.get(i);
                if (s != null && !Double.isNaN(s.percent)) sum += s.percent;
            }
            return 1 + sum / 100.0;
        }
        return 1 + jobPercent(w) * level / 100.0;
    }

    /** 설정이 바뀌었는지 아이템에 적어 두는 값 (바뀌면 스탯을 다시 계산해요) */
    public String stamp(ItemDef def) {
        Tier t = tier(def.tier);
        StringBuilder sb = new StringBuilder();
        sb.append(untradeable).append('|').append(def.tier).append('|').append(def.type).append('|').append(def.weapon).append('|').append(def.name)
          .append('|').append(t.attack).append('|').append(t.armorHealth).append('|').append(t.grade)
          .append('|').append(weaponMultiplier(def.weapon)).append('|').append(armorSplit(def.type));
        for (int i = 1; i <= maxLevel; i++) sb.append(',').append(multiplierAt(def.weapon, i));
        return Integer.toHexString(sb.toString().hashCode());
    }
}

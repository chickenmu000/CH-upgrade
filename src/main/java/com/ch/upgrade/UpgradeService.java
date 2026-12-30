package com.ch.upgrade;

import com.ch.rpgcore.CHRPGCore;
import com.ch.rpgcore.equip.EquipSlot;
import com.ch.rpgcore.equip.ItemType;
import com.ch.rpgcore.equip.WeaponType;
import com.ch.rpgcore.item.RpgItems;
import com.ch.rpgcore.stat.Stat;
import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 강화 계산
 *   - 처음 강화할 때 무기의 "원래 스탯·착용 레벨" 을 아이템에 저장 (ch-upgrade:base_*)
 *   - +N 강의 스탯 = 원래 스탯 × 배율 (단계별 percent 누적, 없으면 1 + 직업% × N / 100)
 *   - 골드 = 단계 골드 × 장비 등급 배율 (도전자 1, 숙련자 4 ...)
 *   - +최대 강화 무기는 다음 등급 무기로 승급 (+0, 등급 공격력)
 *   - 착용 레벨 = 원래 레벨 + 1~N 단계 레벨 증가량 합
 *   - 실패 횟수(ch-upgrade:fails)가 그 단계 의지 횟수 이상이면 100% 성공
 *   - 실패해도 하락·파괴 없음
 */
public final class UpgradeService {

    /** 무기가 어디 있는지: 인벤토리 칸 번호, 또는 -1 = 장비창 무기 칸 */
    /** invSlot >= 0: 인벤토리 칸 · -1 무기 / -2 모자 / -3 상의 / -4 하의 / -5 신발 (장비창) */
    public record Source(int invSlot) {
        public boolean equipped() { return invSlot < 0; }

        public EquipSlot slot() {
            return switch (invSlot) {
                case -2 -> EquipSlot.HAT;
                case -3 -> EquipSlot.TOP;
                case -4 -> EquipSlot.BOTTOM;
                case -5 -> EquipSlot.SHOES;
                default -> EquipSlot.WEAPON;
            };
        }
    }

    private static final int[] EQUIPPED = {-1, -2, -3, -4, -5};

    public enum Result { SUCCESS, FAIL, MAX, NO_GOLD, NO_MATERIAL, NOT_WEAPON, CHANGED, PROMOTED, NO_NEXT }

    /** 승급 정보: 지금 무기 → 다음 무기, 비용 */
    public record PromoteInfo(UpgradeConfig.ItemDef from, UpgradeConfig.ItemDef to, double gold, int essence) {}

    private static final org.bukkit.NamespacedKey CHPLAY_MAT = new org.bukkit.NamespacedKey("ch-play", "material");

    /** 심연 정수 (CH-Play 재료) 갯수 */
    public int essence(Player p) {
        int n = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (isEssence(it)) n += it.getAmount();
        return n;
    }

    public static boolean isEssence(ItemStack it) {
        return it != null && it.hasItemMeta()
                && "abyss_essence".equals(it.getItemMeta().getPersistentDataContainer().get(CHPLAY_MAT, org.bukkit.persistence.PersistentDataType.STRING));
    }

    /** 화면에 보여줄 심연 정수 */
    public static ItemStack essenceIcon(int n) {
        ItemStack it = new ItemStack(org.bukkit.Material.ECHO_SHARD, Math.max(1, Math.min(64, n)));
        var m = it.getItemMeta();
        m.displayName(RpgItems.color("&5&l심연 정수"));
        m.setItemModel(new org.bukkit.NamespacedKey("chplay", "abyss_essence"));
        it.setItemMeta(m);
        return it;
    }

    private void takeEssence(Player p, int n) {
        ItemStack[] c = p.getInventory().getStorageContents();
        for (int i = 0; i < c.length && n > 0; i++) {
            if (!isEssence(c[i])) continue;
            int take = Math.min(n, c[i].getAmount());
            c[i].setAmount(c[i].getAmount() - take);
            n -= take;
            p.getInventory().setItem(i, c[i].getAmount() <= 0 ? null : c[i]);
        }
    }

    private final CHUpgrade plugin;
    private final NamespacedKey baseSavedKey, baseLevelKey, failsKey;
    private final Map<Stat, NamespacedKey> baseStatKeys = new EnumMap<>(Stat.class);
    private Economy economy;

    public UpgradeService(CHUpgrade plugin) {
        this.plugin = plugin;
        baseSavedKey = new NamespacedKey(plugin, "base_saved");
        baseLevelKey = new NamespacedKey(plugin, "base_level");
        failsKey = new NamespacedKey(plugin, "fails");
        for (Stat s : Stat.values()) baseStatKeys.put(s, new NamespacedKey(plugin, "base_" + s.key()));
    }

    public void hookEconomy() {
        economy = null;
        if (Bukkit.getPluginManager().getPlugin("Vault") == null) return;
        RegisteredServiceProvider<Economy> rsp = Bukkit.getServicesManager().getRegistration(Economy.class);
        if (rsp != null) economy = rsp.getProvider();
    }

    public boolean hasEconomy() { return economy != null; }

    public double balance(Player p) {
        return economy == null ? 0 : economy.getBalance(p);
    }

    // ── 무기 찾기 ─────────────────────────────────────────────────────

    public static boolean isWeapon(ItemStack item) {
        return RpgItems.getType(item) == ItemType.WEAPON;
    }

    public static boolean isArmor(ItemStack item) {
        ItemType t = RpgItems.getType(item);
        return t == ItemType.HAT || t == ItemType.TOP || t == ItemType.BOTTOM || t == ItemType.SHOES;
    }

    /** 강화할 수 있는 장비: 무기 · 강화 설정에 있는 방어구 */
    public boolean upgradeable(ItemStack item) {
        if (item == null || item.getType().isAir() || RpgItems.isCombatCopy(item)) return false;
        if (isWeapon(item)) return true;
        return isArmor(item) && plugin.config().item(plugin.auto().idOf(item)) != null;
    }

    public ItemStack read(Player p, Source src) {
        if (src.equipped()) return CHRPGCore.get().equipment().get(p.getUniqueId(), src.slot());
        ItemStack it = p.getInventory().getItem(src.invSlot());
        return it == null ? null : it.clone();
    }

    public void write(Player p, Source src, ItemStack item) {
        if (src.equipped()) {
            CHRPGCore.get().equipment().set(p.getUniqueId(), src.slot(), item);
            CHRPGCore.get().stats().recalc(p);
            CHRPGCore.get().skillEngine().sendSlots(p);
        } else {
            p.getInventory().setItem(src.invSlot(), item);
        }
    }

    /** 강화창 왼쪽 목록: 장비창 무기 + 인벤토리 무기 */
    public List<Source> weapons(Player p) {
        List<Source> out = new ArrayList<>();
        for (int e : EQUIPPED) if (upgradeable(read(p, new Source(e)))) out.add(new Source(e));
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            ItemStack it = inv.getItem(i);
            if (upgradeable(it)) out.add(new Source(i));
        }
        return out;
    }

    // ── 수치 ──────────────────────────────────────────────────────────

    public int level(ItemStack item) {
        return RpgItems.getEnhance(item);
    }

    public int fails(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return 0;
        Integer v = item.getItemMeta().getPersistentDataContainer().get(failsKey, PersistentDataType.INTEGER);
        return v == null ? 0 : v;
    }

    /** 원래(0강) 스탯 */
    public Map<Stat, Double> baseStats(ItemStack item) {
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        if (!pdc.has(baseSavedKey, PersistentDataType.BYTE)) return RpgItems.getStats(item);
        Map<Stat, Double> out = new EnumMap<>(Stat.class);
        for (Stat s : Stat.values()) {
            if (s.hidden()) continue;
            Double v = pdc.get(baseStatKeys.get(s), PersistentDataType.DOUBLE);
            if (v != null && v != 0) out.put(s, v);
        }
        return out;
    }

    public int baseLevelReq(ItemStack item) {
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        if (!pdc.has(baseSavedKey, PersistentDataType.BYTE)) return RpgItems.getLevelReq(item);
        Integer v = pdc.get(baseLevelKey, PersistentDataType.INTEGER);
        return v == null ? 0 : v;
    }

    /** +level 강일 때의 스탯 */
    public Map<Stat, Double> statsAt(ItemStack item, int level) {
        double mult = plugin.config().multiplierAt(RpgItems.getWeaponType(item), level);
        Map<Stat, Double> out = new EnumMap<>(Stat.class);
        for (Map.Entry<Stat, Double> e : baseStats(item).entrySet()) {
            out.put(e.getKey(), Math.round(e.getValue() * mult * 100.0) / 100.0);
        }
        return out;
    }

    /** +level 강일 때의 착용 레벨 */
    public int levelReqAt(ItemStack item, int level) {
        int req = baseLevelReq(item);
        for (int i = 1; i <= level; i++) {
            UpgradeConfig.Step s = plugin.config().stepOrNull(i);
            if (s != null) req += s.levelUp;
        }
        return req;
    }

    /** 이번 강화에 드는 골드 = 단계 골드 × 장비 등급 배율 */
    public double goldFor(ItemStack item, UpgradeConfig.Step step) {
        if (step == null) return 0;
        UpgradeConfig.Tier t = plugin.config().tier(plugin.auto().tierOf(item));
        double armor = isArmor(item) ? plugin.config().armorCost() : 1;
        return Math.round(step.gold * (t == null ? 1 : t.goldMultiplier) * armor);
    }

    /** +최대 강화이고 다음 등급 무기가 정해져 있으면 승급 정보, 아니면 null */
    public PromoteInfo promoteInfo(ItemStack item) {
        if (!upgradeable(item) || level(item) < plugin.config().maxLevel()) return null;
        UpgradeConfig.ItemDef from = plugin.config().item(plugin.auto().idOf(item));
        if (from == null) return null;
        // 무기: next 로 정한 무기 / 방어구: 같은 부위의 다음 등급 방어구
        UpgradeConfig.ItemDef to = isWeapon(item)
                ? (from.next == null ? null : plugin.config().item(from.next))
                : plugin.config().nextArmor(from);
        if (to == null) return null;
        UpgradeConfig.Tier t = plugin.config().tier(from.tier);
        double gold = t == null ? 0 : t.promoteGold * (isArmor(item) ? plugin.config().armorCost() : 1);
        return new PromoteInfo(from, to, Math.round(gold), t == null ? 0 : t.promoteEssence);
    }

    /** 승급하면 받을 무기의 +0 스탯 */
    public Map<Stat, Double> promotedStats(PromoteInfo info) {
        return plugin.auto().baseStatsFor(info.to());
    }

    /** 승급: 골드를 내고 다음 등급 무기(+0)로 바꿔요. 실패 없음. */
    public Result promote(Player p, Source src, ItemStack expected) {
        ItemStack item = read(p, src);
        if (!upgradeable(item)) return Result.NOT_WEAPON;
        if (expected != null && !item.isSimilar(expected)) return Result.CHANGED;
        PromoteInfo info = promoteInfo(item);
        if (info == null) return Result.MAX;
        if (info.gold() > 0 && economy != null && economy.getBalance(p) < info.gold()) return Result.NO_GOLD;
        if (info.essence() > 0 && essence(p) < info.essence()) return Result.NO_MATERIAL;

        ItemStack next = ItemsAdderHook.create(info.to().id);
        if (next == null) return Result.NO_NEXT;
        plugin.auto().apply(next, true);
        if (!upgradeable(next)) return Result.NO_NEXT;
        if (RpgItems.isUntradeable(item)) RpgItems.setUntradeable(next, true);

        carrySkin(item, next);
        plugin.appraise().carry(item, next);
        if (info.gold() > 0 && economy != null) economy.withdrawPlayer(p, info.gold());
        if (info.essence() > 0) takeEssence(p, info.essence());
        write(p, src, next);
        return Result.PROMOTED;
    }

    // ── CH-Play 도구 스킨: 승급해도 바른 스킨을 그대로 옮겨요 ──
    private static final org.bukkit.NamespacedKey SKIN = org.bukkit.NamespacedKey.fromString("ch-play:toolskin");
    private static final org.bukkit.NamespacedKey SKIN_MODEL = org.bukkit.NamespacedKey.fromString("ch-play:toolskin_orig_model");
    private static final org.bukkit.NamespacedKey SKIN_CMD = org.bukkit.NamespacedKey.fromString("ch-play:toolskin_orig_cmd");

    @SuppressWarnings("deprecation")
    static void carrySkin(ItemStack from, ItemStack to) {
        try {
            if (from == null || to == null || !from.hasItemMeta()) return;
            org.bukkit.inventory.meta.ItemMeta fm = from.getItemMeta();
            var fp = fm.getPersistentDataContainer();
            String id = fp.get(SKIN, org.bukkit.persistence.PersistentDataType.STRING);
            if (id == null) return;
            org.bukkit.inventory.meta.ItemMeta tm = to.getItemMeta();
            var tp = tm.getPersistentDataContainer();
            // 새 아이템의 원래 모양을 기억 (되돌리기용)
            String model = tm.hasItemModel() && tm.getItemModel() != null ? tm.getItemModel().toString() : "";
            String cmd = "";
            if (tm.hasCustomModelData()) {
                try {
                    java.util.StringJoiner j = new java.util.StringJoiner(",");
                    for (Float f : tm.getCustomModelDataComponent().getFloats()) j.add(String.valueOf(f));
                    cmd = "f:" + j;
                } catch (Throwable t) {
                    cmd = "i:" + tm.getCustomModelData();
                }
            }
            tp.set(SKIN_MODEL, org.bukkit.persistence.PersistentDataType.STRING, model);
            tp.set(SKIN_CMD, org.bukkit.persistence.PersistentDataType.STRING, cmd);
            tp.set(SKIN, org.bukkit.persistence.PersistentDataType.STRING, id);
            // 스킨 모양 옮기기
            // 예전 스킨은 모델 없이 재료 번호만 있어요 → 원래 재료 모델을 박아서 승급 뒤에도 같은 모양
            tm.setItemModel(fm.hasItemModel() ? fm.getItemModel() : from.getType().getKey());
            try {
                if (fm.hasCustomModelData()) tm.setCustomModelDataComponent(fm.getCustomModelDataComponent());
                else tm.setCustomModelData(null);
            } catch (Throwable t) {
                tm.setCustomModelData(fm.hasCustomModelData() ? fm.getCustomModelData() : null);
            }
            to.setItemMeta(tm);
        } catch (Throwable ignored) {
        }
    }

    /** 이번 시도 성공 확률 (의지 가득이면 100) */
    public double chanceNow(ItemStack item) {
        int next = level(item) + 1;
        UpgradeConfig.Step s = plugin.config().stepOrNull(next);
        if (s == null) return 100;
        if (s.pity > 0 && fails(item) >= s.pity) return 100;
        return Math.max(0, Math.min(100, s.chance));
    }

    public int countMaterial(Player p, ItemStack mat) {
        int n = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) {
            if (it != null && it.isSimilar(mat)) n += it.getAmount();
        }
        return n;
    }

    /** 재료 가져가기 (다른 기능용) */
    public void take(Player p, ItemStack mat, int amount) {
        takeMaterial(p, mat, amount);
    }

    /** 골드 빼기 (경제 없으면 무시) */
    public void withdraw(Player p, double amount) {
        if (economy != null && amount > 0) economy.withdrawPlayer(p, amount);
    }

    private void takeMaterial(Player p, ItemStack mat, int amount) {
        ItemStack[] contents = p.getInventory().getStorageContents();
        for (int i = 0; i < contents.length && amount > 0; i++) {
            ItemStack it = contents[i];
            if (it == null || !it.isSimilar(mat)) continue;
            int take = Math.min(amount, it.getAmount());
            it.setAmount(it.getAmount() - take);
            amount -= take;
            p.getInventory().setItem(i, it.getAmount() <= 0 ? null : it);
        }
    }

    // ── 강화 시도 ─────────────────────────────────────────────────────

    /**
     * @param expected 화면에 보여준 무기 (그새 바뀌었으면 CHANGED)
     */
    public Result attempt(Player p, Source src, ItemStack expected) {
        ItemStack item = read(p, src);
        if (!upgradeable(item)) return Result.NOT_WEAPON;
        if (expected != null && !item.isSimilar(expected)) return Result.CHANGED;

        int cur = level(item);
        if (cur >= plugin.config().maxLevel()) {
            return promoteInfo(item) != null ? promote(p, src, expected) : Result.MAX;
        }
        UpgradeConfig.Step step = plugin.config().step(cur + 1);
        double gold = goldFor(item, step);

        // 재료·골드 확인
        Map<String, ItemStack> mats = plugin.config().materials();
        for (Map.Entry<String, Integer> m : step.materials.entrySet()) {
            ItemStack mat = mats.get(m.getKey());
            if (mat == null || m.getValue() <= 0) continue;
            if (countMaterial(p, mat) < m.getValue()) return Result.NO_MATERIAL;
        }
        if (gold > 0 && economy != null && economy.getBalance(p) < gold) return Result.NO_GOLD;

        // 소모
        for (Map.Entry<String, Integer> m : step.materials.entrySet()) {
            ItemStack mat = mats.get(m.getKey());
            if (mat != null && m.getValue() > 0) takeMaterial(p, mat, m.getValue());
        }
        if (gold > 0 && economy != null) economy.withdrawPlayer(p, gold);

        // 처음이면 원래 스탯 저장
        saveBase(item);

        double chance = chanceNow(item);
        boolean success = chance >= 100 || ThreadLocalRandom.current().nextDouble() * 100 < chance;
        if (success) {
            int next = cur + 1;
            for (Stat s : Stat.values()) RpgItems.setStat(item, s, 0);
            for (Map.Entry<Stat, Double> e : statsAt(item, next).entrySet()) RpgItems.setStat(item, e.getKey(), e.getValue());
            RpgItems.setLevelReq(item, levelReqAt(item, next));
            RpgItems.setEnhance(item, next);
            setFails(item, 0);
        } else {
            setFails(item, fails(item) + 1);
        }
        write(p, src, item);
        try {
            com.ch.rpgcore.api.ActionHook.fire(p, "upgrade");
        } catch (Throwable ignored) {
        }
        return success ? Result.SUCCESS : Result.FAIL;
    }

    /** 관리자 테스트용: 바로 +level 로 맞추기 (실패 횟수 초기화) */
    public void setLevelDirect(ItemStack item, int level) {
        saveBase(item);
        for (Stat s : Stat.values()) RpgItems.setStat(item, s, 0);
        for (Map.Entry<Stat, Double> e : statsAt(item, level).entrySet()) RpgItems.setStat(item, e.getKey(), e.getValue());
        RpgItems.setLevelReq(item, levelReqAt(item, level));
        RpgItems.setEnhance(item, level);
        setFails(item, 0);
    }

    /** 원래(+0) 스탯을 이 값으로 덮어써요 (자동 장비 적용용) */
    public void setBase(ItemStack item, Map<Stat, Double> stats, int levelReq) {
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        for (NamespacedKey k : baseStatKeys.values()) pdc.remove(k);
        for (Map.Entry<Stat, Double> e : stats.entrySet()) {
            pdc.set(baseStatKeys.get(e.getKey()), PersistentDataType.DOUBLE, e.getValue());
        }
        pdc.set(baseLevelKey, PersistentDataType.INTEGER, levelReq);
        pdc.set(baseSavedKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
    }

    private void saveBase(ItemStack item) {
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        if (pdc.has(baseSavedKey, PersistentDataType.BYTE)) return;
        for (Map.Entry<Stat, Double> e : RpgItems.getStats(item).entrySet()) {
            pdc.set(baseStatKeys.get(e.getKey()), PersistentDataType.DOUBLE, e.getValue());
        }
        pdc.set(baseLevelKey, PersistentDataType.INTEGER, RpgItems.getLevelReq(item));
        pdc.set(baseSavedKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
    }

    private void setFails(ItemStack item, int n) {
        ItemMeta meta = item.getItemMeta();
        if (n <= 0) meta.getPersistentDataContainer().remove(failsKey);
        else meta.getPersistentDataContainer().set(failsKey, PersistentDataType.INTEGER, n);
        item.setItemMeta(meta);
    }

    public static String job(ItemStack item) {
        WeaponType w = RpgItems.getWeaponType(item);
        return w == null ? "-" : w.korean();
    }
}

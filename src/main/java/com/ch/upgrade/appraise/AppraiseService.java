package com.ch.upgrade.appraise;

import com.ch.rpgcore.CHRPGCore;
import com.ch.rpgcore.equip.EquipSlot;
import com.ch.rpgcore.item.RpgItems;
import com.ch.rpgcore.stat.Stat;
import com.ch.upgrade.CHUpgrade;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** 감정: 골드 + 재료 -> 옵션 2~5줄 랜덤 (스탯 %). 다시 감정하면 옵션이 새로 바뀌어요. */
public final class AppraiseService {

    /** 감정할 장비 위치: 장비창 칸(slot) 또는 인벤토리 칸(inv) */
    public record Source(EquipSlot slot, int inv) {
        public boolean equipped() { return slot != null; }
    }

    public enum Result { OK, NO_ITEM, CHANGED, NO_GOLD, NO_MATERIAL, NO_OPTIONS }

    private final CHUpgrade plugin;
    private final AppraiseConfig config;

    public AppraiseService(CHUpgrade plugin) {
        this.plugin = plugin;
        this.config = new AppraiseConfig(plugin);
        config.load();
    }

    public AppraiseConfig config() { return config; }

    public ItemStack read(Player p, Source src) {
        if (src.equipped()) return CHRPGCore.get().equipment().get(p.getUniqueId(), src.slot());
        ItemStack it = p.getInventory().getItem(src.inv());
        return it == null ? null : it.clone();
    }

    private void write(Player p, Source src, ItemStack item) {
        if (src.equipped()) {
            CHRPGCore.get().equipment().set(p.getUniqueId(), src.slot(), item);
            CHRPGCore.get().stats().recalc(p);
        } else {
            p.getInventory().setItem(src.inv(), item);
        }
    }

    /** 감정할 수 있는 장비: 장비창 + 인벤토리 */
    public List<Source> items(Player p) {
        List<Source> out = new ArrayList<>();
        for (EquipSlot s : EquipSlot.values()) {
            ItemStack it = CHRPGCore.get().equipment().get(p.getUniqueId(), s);
            if (RpgItems.isEquipment(it)) out.add(new Source(s, -1));
        }
        for (int i = 0; i < 36; i++) {
            ItemStack it = p.getInventory().getItem(i);
            if (RpgItems.isEquipment(it) && !RpgItems.isCombatCopy(it)) out.add(new Source(null, i));
        }
        return out;
    }

    /** 재료 ID -> (필요, 가진 수) */
    public Map<String, int[]> materialState(Player p) {
        Map<String, int[]> out = new LinkedHashMap<>();
        for (Map.Entry<String, Integer> m : config.materials.entrySet()) {
            ItemStack mat = plugin.config().materials().get(m.getKey());
            if (mat == null || m.getValue() <= 0) continue;
            out.put(m.getKey(), new int[]{m.getValue(), plugin.service().countMaterial(p, mat)});
        }
        return out;
    }

    public Result appraise(Player p, Source src, ItemStack expected, List<RpgItems.Option> result) {
        ItemStack item = read(p, src);
        if (!RpgItems.isEquipment(item)) return Result.NO_ITEM;
        if (expected != null && !item.isSimilar(expected)) return Result.CHANGED;
        for (int[] st : materialState(p).values()) if (st[1] < st[0]) return Result.NO_MATERIAL;
        if (config.gold > 0 && plugin.service().hasEconomy() && plugin.service().balance(p) < config.gold) return Result.NO_GOLD;

        List<RpgItems.Option> opts = roll();
        if (opts.isEmpty()) return Result.NO_OPTIONS;

        // 소모
        for (Map.Entry<String, Integer> m : config.materials.entrySet()) {
            ItemStack mat = plugin.config().materials().get(m.getKey());
            if (mat != null && m.getValue() > 0) plugin.service().take(p, mat, m.getValue());
        }
        if (config.gold > 0) plugin.service().withdraw(p, config.gold);

        RpgItems.setOptions(item, opts);
        write(p, src, item);
        result.addAll(opts);
        return Result.OK;
    }

    /** 줄 수 뽑고, 줄마다 스탯·수치 뽑기 (같은 스탯이 두 줄 나올 수도 있어요) */
    public List<RpgItems.Option> roll() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Integer picked = pick(config.lines, r);
        int lines = picked == null ? 2 : picked;
        Map<Stat, Double> weights = new EnumMap<>(Stat.class);
        for (Map.Entry<Stat, AppraiseConfig.Range> e : config.options.entrySet()) {
            if (e.getValue().weight > 0) weights.put(e.getKey(), e.getValue().weight);
        }
        List<RpgItems.Option> out = new ArrayList<>();
        if (weights.isEmpty()) return out;
        for (int i = 0; i < lines; i++) {
            Stat s = pick(weights, r);
            AppraiseConfig.Range range = config.options.get(s);
            double lo = Math.min(range.min, range.max), hi = Math.max(range.min, range.max);
            double v = lo + r.nextDouble() * (hi - lo);
            v = Math.round(v * 10) / 10.0; // 소수 첫째 자리
            out.add(new RpgItems.Option(s, v));
        }
        return out;
    }

    private static <K> K pick(Map<K, Double> weights, ThreadLocalRandom r) {
        double total = 0;
        for (double w : weights.values()) total += Math.max(0, w);
        if (total <= 0) return null;
        double x = r.nextDouble() * total;
        K last = null;
        for (Map.Entry<K, Double> e : weights.entrySet()) {
            if (e.getValue() <= 0) continue;
            last = e.getKey();
            x -= e.getValue();
            if (x < 0) return e.getKey();
        }
        return last;
    }
}

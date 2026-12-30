package com.ch.upgrade.appraise;

import com.ch.rpgcore.item.RpgItems;
import com.ch.rpgcore.stat.Stat;
import com.ch.upgrade.CHUpgrade;
import com.ch.upgrade.UpgradeService;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.*;

/** 장비 감정: 비용 계산 · 굴리기 · 아이템에 쓰기 */
public final class AppraiseService {

    public enum Result { OK, NO_GOLD, NO_SHARD, CHANGED, NOT_ITEM }

    private static final NamespacedKey CHPLAY_MAT = new NamespacedKey("ch-play", "material");

    private final CHUpgrade plugin;
    private final NamespacedKey optTierKey;
    private final Random rnd = new Random();

    public AppraiseService(CHUpgrade plugin) {
        this.plugin = plugin;
        this.optTierKey = new NamespacedKey(plugin, "opt_tier");
    }

    // ── 아이템 정보 ──

    public int tier(ItemStack item) {
        return AppraiseRules.tier(plugin.auto().tierOf(item));
    }

    public String tierName(ItemStack item) {
        return AppraiseRules.TIERS.get(tier(item));
    }

    public static boolean weapon(ItemStack item) {
        return UpgradeService.isWeapon(item);
    }

    public static boolean magic(ItemStack item) {
        return UpgradeService.job(item).contains("스태프");
    }

    public List<AppraiseRules.Line> lines(ItemStack item) {
        List<AppraiseRules.Line> out = new ArrayList<>();
        for (RpgItems.Option o : RpgItems.getOptions(item)) out.add(new AppraiseRules.Line(o.stat().name(), o.pct()));
        return out;
    }

    /** 감정했던 등급 (없으면 -1) */
    public int appraisedTier(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return -1;
        String t = item.getItemMeta().getPersistentDataContainer().get(optTierKey, PersistentDataType.STRING);
        return t == null ? -1 : AppraiseRules.tier(t);
    }

    /** 지금 등급보다 낮은 등급에서 감정한 옵션이면 true (다시 감정하면 더 좋아요) */
    public boolean outdated(ItemStack item) {
        if (!RpgItems.isAppraised(item) || RpgItems.getOptions(item).isEmpty()) return false;
        int at = appraisedTier(item);
        return at >= 0 ? at < tier(item) : RpgItems.getOptionNote(item) != null;
    }

    public static String betterNote(String tier) {
        return "&e✦ " + tier + " 등급으로 다시 감정하면 더 좋은 옵션이 나와요";
    }

    // ── 비용 ──

    public AppraiseRules.Cost cost(ItemStack item, int locks) {
        int t = tier(item);
        long[] gold = {20000, 60000, 150000, 350000};
        int[] shards = {1, 2, 3, 4};
        String tn = AppraiseRules.TIERS.get(t);
        long g = plugin.getConfig().getLong("appraise.gold." + tn, gold[t]);
        int s = plugin.getConfig().getInt("appraise.shards." + tn, shards[t]);
        if (UpgradeService.isArmor(item)) g = Math.round(g * plugin.getConfig().getDouble("appraise.armor-gold", 0.6));
        double mul = plugin.getConfig().getDouble("appraise.lock-gold-multiplier", 2.0);
        int add = plugin.getConfig().getInt("appraise.lock-shard-add", 2);
        return AppraiseRules.cost(g, s, locks, mul, add);
    }

    public int shards(Player p) {
        int n = 0;
        for (ItemStack it : p.getInventory().getStorageContents()) if (isShard(it)) n += it.getAmount();
        return n;
    }

    public static boolean isShard(ItemStack it) {
        return it != null && it.hasItemMeta()
                && "abyss_shard".equals(it.getItemMeta().getPersistentDataContainer().get(CHPLAY_MAT, PersistentDataType.STRING));
    }

    private void takeShards(Player p, int n) {
        ItemStack[] c = p.getInventory().getStorageContents();
        for (int i = 0; i < c.length && n > 0; i++) {
            if (!isShard(c[i])) continue;
            int take = Math.min(n, c[i].getAmount());
            c[i].setAmount(c[i].getAmount() - take);
            n -= take;
            p.getInventory().setItem(i, c[i].getAmount() <= 0 ? null : c[i]);
        }
    }

    /** 화면에 보여줄 심연 조각 */
    public static ItemStack shardIcon(int n) {
        ItemStack it = new ItemStack(org.bukkit.Material.ECHO_SHARD, Math.max(1, Math.min(64, n)));
        ItemMeta m = it.getItemMeta();
        m.displayName(RpgItems.color("&5심연 조각"));
        m.setItemModel(new NamespacedKey("chplay", "abyss_shard"));
        it.setItemMeta(m);
        return it;
    }

    // ── 감정 ──

    /**
     * 감정해요. 성공하면 잠근 줄이 맨 앞으로 와요 (잠금 번호 0..k-1).
     */
    public Result appraise(Player p, UpgradeService.Source src, ItemStack expected, Set<Integer> locks) {
        UpgradeService svc = plugin.service();
        ItemStack item = svc.read(p, src);
        if (item == null || !svc.upgradeable(item)) return Result.NOT_ITEM;
        if (expected != null && !item.isSimilar(expected)) return Result.CHANGED;
        int t = tier(item);
        List<AppraiseRules.Line> cur = lines(item);
        Set<Integer> lk = new HashSet<>();
        for (int i : locks) if (i >= 0 && i < cur.size()) lk.add(i);
        while (lk.size() > AppraiseRules.maxLocks(cur.size(), t)) lk.remove(lk.iterator().next());
        AppraiseRules.Cost c = cost(item, lk.size());
        if (c.gold() > 0 && svc.hasEconomy() && svc.balance(p) < c.gold()) return Result.NO_GOLD;
        if (c.shards() > 0 && shards(p) < c.shards()) return Result.NO_SHARD;

        List<AppraiseRules.Line> next = AppraiseRules.roll(t, weapon(item), magic(item), cur, lk, rnd);
        List<RpgItems.Option> opts = new ArrayList<>();
        for (AppraiseRules.Line l : next) {
            Stat st = Stat.parse(l.stat());
            if (st != null) opts.add(new RpgItems.Option(st, l.pct()));
        }
        if (c.gold() > 0 && svc.hasEconomy()) svc.withdraw(p, c.gold());
        if (c.shards() > 0) takeShards(p, c.shards());

        RpgItems.setOptions(item, opts);
        RpgItems.setOptionNote(item, null);
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(optTierKey, PersistentDataType.STRING, AppraiseRules.TIERS.get(t));
        item.setItemMeta(meta);
        RpgItems.refresh(item);
        svc.write(p, src, item);
        locks.clear();
        for (int i = 0; i < lk.size(); i++) locks.add(i);
        try {
            com.ch.rpgcore.api.ActionHook.fire(p, "appraise");
        } catch (Throwable ignored) {
        }
        return Result.OK;
    }

    /** 승급: 옵션은 그대로 옮기고, 다시 감정하면 좋아진다는 안내를 붙여요 */
    public void carry(ItemStack from, ItemStack to) {
        try {
            List<RpgItems.Option> opts = RpgItems.getOptions(from);
            if (!RpgItems.isAppraised(from) || opts.isEmpty()) return;
            RpgItems.setOptions(to, opts);
            ItemMeta fm = from.getItemMeta();
            String t = fm.getPersistentDataContainer().get(optTierKey, PersistentDataType.STRING);
            ItemMeta tm = to.getItemMeta();
            if (t != null) tm.getPersistentDataContainer().set(optTierKey, PersistentDataType.STRING, t);
            to.setItemMeta(tm);
            RpgItems.setOptionNote(to, betterNote(tierName(to)));
        } catch (Throwable ignored) {
        }
    }
}

package com.ch.upgrade.appraise;

import com.ch.rpgcore.CHRPGCore;
import com.ch.rpgcore.item.RpgItems;
import com.ch.rpgcore.stat.Stat;
import com.ch.upgrade.CHUpgrade;
import com.ch.upgrade.UpgradeService;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/**
 * 감정창 (54칸)
 *
 *   [장비 목록 3열]  .  [선택한 장비]  .
 *                    [줄1][줄2][줄3][줄4][줄5]   ← 클릭하면 잠금 / 풀기
 *                    [   등급 · 안내   ]
 *                    [심연 조각]  [골드]
 *                    [   감정 하기   ]
 */
public final class AppraiseGui implements InventoryHolder {

    public static final int[] LIST = {0, 1, 2, 9, 10, 11, 18, 19, 20, 27, 28, 29, 36, 37, 38, 45, 46, 47};
    public static final int SELECTED = 13, INFO = 31, SHARD = 39, GOLD = 41, BUTTON = 49;
    public static final int[] LINES = {21, 22, 23, 24, 25};

    private final CHUpgrade plugin;
    private final UUID owner;
    private final boolean modded;
    private final Inventory inventory;
    private final Map<Integer, UpgradeService.Source> listed = new HashMap<>();
    private UpgradeService.Source selected;
    private ItemStack snapshot;
    private final Set<Integer> locks = new HashSet<>();

    public AppraiseGui(CHUpgrade plugin, Player p) {
        this.plugin = plugin;
        this.owner = p.getUniqueId();
        this.modded = CHRPGCore.get().clientChannel().isModded(p);
        this.inventory = Bukkit.createInventory(this, 54, RpgItems.color("&8감정"));
        render();
    }

    @Override
    public Inventory getInventory() { return inventory; }

    public UUID owner() { return owner; }
    public boolean modded() { return modded; }
    public UpgradeService.Source sourceAt(int raw) { return listed.get(raw); }
    public UpgradeService.Source selected() { return selected; }
    public ItemStack snapshot() { return snapshot; }
    public Set<Integer> locks() { return locks; }

    public void select(UpgradeService.Source src) {
        if (selected == null || selected.invSlot() != src.invSlot()) locks.clear();
        selected = src;
        render();
    }

    /** 줄 잠금 / 풀기. 못 하면 false */
    public boolean toggle(int line) {
        Player p = Bukkit.getPlayer(owner);
        if (p == null || selected == null) return false;
        ItemStack item = plugin.service().read(p, selected);
        if (item == null) return false;
        AppraiseService a = plugin.appraise();
        int n = a.lines(item).size();
        if (line < 0 || line >= n) return false;
        if (locks.contains(line)) locks.remove(line);
        else {
            if (locks.size() >= AppraiseRules.maxLocks(n, a.tier(item))) return false;
            locks.add(line);
        }
        render();
        return true;
    }

    public void render() {
        Player p = Bukkit.getPlayer(owner);
        if (p == null) return;
        renderInventory(p);
        if (modded) sendState(p);
    }

    private static String fmt(double v) {
        return Stat.number(v);
    }

    private void renderInventory(Player p) {
        UpgradeService svc = plugin.service();
        AppraiseService a = plugin.appraise();
        inventory.clear();
        listed.clear();
        if (!modded) {
            ItemStack filler = simple(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
            for (int i = 0; i < 54; i++) inventory.setItem(i, filler);
            ItemStack empty = simple(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
            for (int s : LIST) inventory.setItem(s, empty);
        }
        List<UpgradeService.Source> items = svc.weapons(p);
        if (selected != null && items.stream().noneMatch(w -> w.invSlot() == selected.invSlot())) {
            selected = null;
            locks.clear();
        }
        if (selected == null && !items.isEmpty()) selected = items.get(0);
        for (int i = 0; i < items.size() && i < LIST.length; i++) {
            UpgradeService.Source src = items.get(i);
            ItemStack it = svc.read(p, src);
            if (it == null) continue;
            ItemStack show = it.clone();
            ItemMeta meta = show.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.add(Component.empty());
            lore.add(RpgItems.color(src.equipped() ? "&6[장착 중]" : "&8[인벤토리]"));
            lore.add(RpgItems.color(selected != null && selected.invSlot() == src.invSlot() ? "&a▶ 선택됨" : "&e클릭: 선택"));
            meta.lore(lore);
            show.setItemMeta(meta);
            inventory.setItem(LIST[i], show);
            listed.put(LIST[i], src);
        }
        if (selected == null) {
            snapshot = null;
            inventory.setItem(SELECTED, simple(Material.BARRIER, "&7감정할 장비가 없어요",
                    List.of("&8RPG 무기·방어구를 인벤토리에 넣거나", "&8장비창에 끼면 여기에 나와요.")));
            return;
        }
        ItemStack item = svc.read(p, selected);
        snapshot = item == null ? null : item.clone();
        if (item == null) return;
        inventory.setItem(SELECTED, item.clone());

        int t = a.tier(item);
        List<AppraiseRules.Line> lines = a.lines(item);
        int max = AppraiseRules.maxLines(t);
        for (int i = 0; i < LINES.length; i++) {
            if (i < lines.size()) {
                AppraiseRules.Line l = lines.get(i);
                Stat st = Stat.parse(l.stat());
                String name = st == null ? l.stat() : st.display();
                boolean lk = locks.contains(i);
                inventory.setItem(LINES[i], simple(lk ? Material.LIME_STAINED_GLASS_PANE : Material.WHITE_STAINED_GLASS_PANE,
                        (lk ? "&a[잠금] " : "&f") + name + " +" + fmt(l.pct()) + "%",
                        List.of(lk ? "&a잠금: 다음 감정에서 그대로" : "&7다음 감정에서 새로 바뀌어요", "&e클릭: " + (lk ? "잠금 풀기" : "잠그기"))));
            } else if (i < max) {
                inventory.setItem(LINES[i], simple(Material.GRAY_STAINED_GLASS_PANE, "&8빈 줄", List.of("&8감정하면 생길 수 있어요")));
            } else if (!modded) {
                inventory.setItem(LINES[i], simple(Material.BLACK_STAINED_GLASS_PANE, "&8" + AppraiseRules.TIERS.get(t) + " 등급은 최대 " + max + "줄", List.of()));
            }
        }
        List<String> info = new ArrayList<>();
        info.add("&7" + AppraiseRules.TIERS.get(t) + " 등급: 옵션 " + AppraiseRules.minLines(t) + "~" + max + "줄");
        for (AppraiseRules.Kind k : AppraiseRules.pool(AppraiseService.weapon(item), AppraiseService.magic(item))) {
            Stat st = Stat.parse(k.stat());
            info.add("&8· &f" + (st == null ? k.stat() : st.display()) + " &7" + fmt(k.min(t)) + "~" + fmt(k.max(t)) + "%");
        }
        if (a.outdated(item)) info.add(AppraiseService.betterNote(AppraiseRules.TIERS.get(t)));
        info.add("&8잠그면 비용이 크게 늘어요 (줄마다 골드 ×2, 조각 +2배)");
        inventory.setItem(INFO, simple(Material.AMETHYST_SHARD, "&d감정 안내", info));

        AppraiseRules.Cost c = a.cost(item, locks.size());
        int have = a.shards(p);
        ItemStack sh = AppraiseService.shardIcon(c.shards());
        ItemMeta sm = sh.getItemMeta();
        sm.lore(List.of(RpgItems.color((have >= c.shards() ? "&a" : "&c") + "보유 " + have + " / 필요 " + c.shards())));
        sh.setItemMeta(sm);
        inventory.setItem(SHARD, sh);
        double bal = svc.balance(p);
        boolean goldOk = c.gold() <= 0 || !svc.hasEconomy() || bal >= c.gold();
        inventory.setItem(GOLD, simple(Material.GOLD_INGOT, (goldOk ? "&6" : "&c") + String.format(Locale.ROOT, "%,d", c.gold()) + " 골드",
                List.of("&7보유 " + String.format(Locale.ROOT, "%,d", Math.round(bal)))));
        boolean can = goldOk && have >= c.shards();
        inventory.setItem(BUTTON, simple(can ? Material.ENCHANTED_BOOK : Material.BOOK, can ? "&d&l감정 하기" : "&7감정 하기",
                List.of(locks.isEmpty() ? "&7옵션을 모두 새로 굴려요" : "&a잠근 " + locks.size() + "줄은 그대로, 나머지만 새로")));
    }

    /**
     * 클라 모드 감정 화면 상태
     * apr|선택|등급|최소줄|최대줄|잠금수|최대잠금|골드|보유골드|골드충분|경제|조각보유|조각필요|가능|안내|줄들|옵션표
     *   줄들 = 이름,값,잠금,색;...   옵션표 = 이름,최소,최대,색;...
     */
    private void sendState(Player p) {
        UpgradeService svc = plugin.service();
        AppraiseService a = plugin.appraise();
        int selIdx = -1;
        for (int i = 0; i < LIST.length; i++) {
            UpgradeService.Source src = listed.get(LIST[i]);
            if (src != null && selected != null && src.invSlot() == selected.invSlot()) selIdx = i;
        }
        ItemStack item = selected == null ? null : svc.read(p, selected);
        StringBuilder sb = new StringBuilder("apr|").append(selIdx);
        if (item == null) {
            sb.append("|도전자|0|0|0|0|0|0|0|0|0|0|0|||");
            CHRPGCore.get().clientChannel().send(p, sb.toString());
            return;
        }
        int t = a.tier(item);
        List<AppraiseRules.Line> lines = a.lines(item);
        AppraiseRules.Cost c = a.cost(item, locks.size());
        double bal = svc.balance(p);
        boolean goldOk = c.gold() <= 0 || !svc.hasEconomy() || bal >= c.gold();
        int have = a.shards(p);
        StringBuilder ls = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            Stat st = Stat.parse(lines.get(i).stat());
            if (ls.length() > 0) ls.append(';');
            ls.append(st == null ? lines.get(i).stat() : st.display()).append(',').append('+').append(fmt(lines.get(i).pct())).append('%')
              .append(',').append(locks.contains(i) ? 1 : 0).append(',').append(String.format("%06X", st == null ? 0xFFFFFF : st.rgb()));
        }
        StringBuilder pool = new StringBuilder();
        for (AppraiseRules.Kind k : AppraiseRules.pool(AppraiseService.weapon(item), AppraiseService.magic(item))) {
            Stat st = Stat.parse(k.stat());
            if (pool.length() > 0) pool.append(';');
            pool.append(st == null ? k.stat() : st.display()).append(',').append(fmt(k.min(t))).append(',').append(fmt(k.max(t)))
                .append(',').append(String.format("%06X", st == null ? 0xFFFFFF : st.rgb()));
        }
        String note = a.outdated(item) ? AppraiseService.betterNote(AppraiseRules.TIERS.get(t)).replace("|", "") : "";
        sb.append('|').append(AppraiseRules.TIERS.get(t))
          .append('|').append(AppraiseRules.minLines(t)).append('|').append(AppraiseRules.maxLines(t))
          .append('|').append(locks.size()).append('|').append(AppraiseRules.maxLocks(lines.size(), t))
          .append('|').append(c.gold()).append('|').append(Math.round(bal)).append('|').append(goldOk ? 1 : 0)
          .append('|').append(svc.hasEconomy() ? 1 : 0)
          .append('|').append(have).append('|').append(c.shards())
          .append('|').append(goldOk && have >= c.shards() ? 1 : 0)
          .append('|').append(note).append('|').append(ls).append('|').append(pool);
        CHRPGCore.get().clientChannel().send(p, sb.toString());
    }

    static ItemStack simple(Material mat, String name, List<String> lore) {
        ItemStack item = new ItemStack(mat);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(RpgItems.color(name));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(RpgItems.color(s));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }
}

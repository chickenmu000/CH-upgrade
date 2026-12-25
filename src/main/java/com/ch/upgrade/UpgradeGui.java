package com.ch.upgrade;

import com.ch.rpgcore.CHRPGCore;
import com.ch.rpgcore.item.RpgItems;
import com.ch.rpgcore.stat.Stat;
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
 * 강화창 (54칸)
 *
 *   [무기][무기][무기] .  [   선택한 무기   ]  .  [강화 전][→][강화 후]
 *   [무기][무기][무기] .  [확률·대장장이 의지]
 *   [무기][무기][무기] .  [재료][재료][재료]
 *   [무기][무기][무기] .  [   소모 골드     ]
 *   ...                    [   강화 하기     ]
 *
 * 무기는 옮기지 않고 그 자리(인벤토리 칸 / 장비창)에서 바로 강화해요.
 */
public final class UpgradeGui implements InventoryHolder {

    /** 왼쪽 무기 목록 칸 (3열 × 6줄) */
    public static final int[] LIST = {0, 1, 2, 9, 10, 11, 18, 19, 20, 27, 28, 29, 36, 37, 38, 45, 46, 47};
    public static final int SELECTED = 13, INFO = 22, GOLD = 40, BUTTON = 49;
    public static final int[] MATS = {30, 31, 32, 39, 41};
    public static final int BEFORE = 15, ARROW = 16, AFTER = 17;

    private final CHUpgrade plugin;
    private final UUID owner;
    private final boolean modded;
    private final Inventory inventory;
    private final Map<Integer, UpgradeService.Source> listed = new HashMap<>();
    private UpgradeService.Source selected;
    private ItemStack selectedSnapshot;

    public UpgradeGui(CHUpgrade plugin, Player owner) {
        this.plugin = plugin;
        this.owner = owner.getUniqueId();
        this.modded = CHRPGCore.get().clientChannel().isModded(owner);
        this.inventory = Bukkit.createInventory(this, 54,
                RpgItems.color(plugin.getConfig().getString("gui-title", "&8강화")));
        render();
    }

    @Override
    public Inventory getInventory() { return inventory; }

    public UUID owner() { return owner; }
    public UpgradeService.Source sourceAt(int raw) { return listed.get(raw); }
    public UpgradeService.Source selected() { return selected; }
    public ItemStack selectedSnapshot() { return selectedSnapshot; }

    public void select(UpgradeService.Source src) {
        selected = src;
        render();
    }

    public boolean modded() { return modded; }

    public void render() {
        Player p = Bukkit.getPlayer(owner);
        if (p == null) return;
        renderInventory(p);
        if (modded) sendClientState(p);
    }

    /**
     * 클라 모드 강화 화면용 상태 (CH-RPGcore 채널로 전송). 아이콘은 상자 칸의 아이템을 그대로 써요.
     *
     * upg|선택번호|현재강|최대강|최대여부|확률|실패|의지|골드|보유골드|골드충분|경제있음|레벨전|레벨후|재료|스탯|강화가능
     *   재료 = 칸,보유,필요;...   스탯 = 이름,전,후;...
     */
    private void sendClientState(Player p) {
        UpgradeService svc = plugin.service();
        StringBuilder sb = new StringBuilder("upg");
        int selIdx = -1;
        for (int i = 0; i < LIST.length; i++) {
            UpgradeService.Source src = listed.get(LIST[i]);
            if (src != null && selected != null && src.invSlot() == selected.invSlot()) selIdx = i;
        }
        ItemStack item = selected == null ? null : svc.read(p, selected);
        if (item == null) {
            sb.append("|-1|0|").append(plugin.config().maxLevel()).append("|0|0|0|0|0|0|0|0|0|0|||0");
            CHRPGCore.get().clientChannel().send(p, sb.toString());
            return;
        }
        int cur = svc.level(item);
        int max = plugin.config().maxLevel();
        boolean isMax = cur >= max;
        UpgradeService.PromoteInfo promo = isMax ? svc.promoteInfo(item) : null;
        if (promo != null) {
            sendPromoteState(p, sb, selIdx, item, cur, max, promo);
            return;
        }
        UpgradeConfig.Step step = isMax ? null : plugin.config().step(cur + 1);
        double gold = step == null ? 0 : svc.goldFor(item, step);
        double bal = svc.balance(p);
        boolean goldOk = step == null || gold <= 0 || !svc.hasEconomy() || bal >= gold;

        StringBuilder mats = new StringBuilder();
        boolean matsOk = true;
        if (step != null) {
            int i = 0;
            for (var m : step.materials.entrySet()) {
                if (i >= MATS.length) break;
                ItemStack mat = plugin.config().materials().get(m.getKey());
                if (mat == null || m.getValue() <= 0) continue;
                int have = svc.countMaterial(p, mat);
                matsOk &= have >= m.getValue();
                if (mats.length() > 0) mats.append(';');
                mats.append(MATS[i]).append(',').append(have).append(',').append(m.getValue());
                i++;
            }
        }
        StringBuilder stats = new StringBuilder();
        var before = svc.statsAt(item, cur);
        var after = svc.statsAt(item, isMax ? cur : cur + 1);
        for (Stat s : Stat.values()) {
            if (s.hidden()) continue;
            if (!before.containsKey(s) && !after.containsKey(s)) continue;
            if (stats.length() > 0) stats.append(';');
            stats.append(s.display()).append(',').append(s.format(before.getOrDefault(s, 0.0)))
                 .append(',').append(s.format(after.getOrDefault(s, 0.0)));
        }
        sb.append('|').append(selIdx).append('|').append(cur).append('|').append(max).append('|').append(isMax ? 1 : 0)
          .append('|').append(fmt(isMax ? 0 : svc.chanceNow(item)))
          .append('|').append(svc.fails(item)).append('|').append(step == null ? 0 : step.pity)
          .append('|').append(Math.round(gold)).append('|').append(Math.round(bal)).append('|').append(goldOk ? 1 : 0)
          .append('|').append(svc.hasEconomy() ? 1 : 0)
          .append('|').append(svc.levelReqAt(item, cur)).append('|').append(svc.levelReqAt(item, isMax ? cur : cur + 1))
          .append('|').append(mats).append('|').append(stats)
          .append('|').append(!isMax && goldOk && matsOk ? 1 : 0);
        CHRPGCore.get().clientChannel().send(p, sb.toString());
    }

    /**
     * 승급 가능한 +최대 무기: 클라 모드 화면에는 "강화 하기" 대신 승급으로 보내요 (확률 100%, 승급 골드, 승급 후 능력치).
     * 마지막에 |1 (승급 표시) 을 붙여요. 예전 모드는 이 칸을 무시해요.
     */
    private void sendPromoteState(Player p, StringBuilder sb, int selIdx, ItemStack item, int cur, int max,
                                  UpgradeService.PromoteInfo promo) {
        UpgradeService svc = plugin.service();
        double bal = svc.balance(p);
        boolean goldOk = promo.gold() <= 0 || !svc.hasEconomy() || bal >= promo.gold();
        int ess = promo.essence(), have = svc.essence(p);
        boolean essOk = have >= ess;
        String mats = ess > 0 ? MATS[0] + "," + have + "," + ess : "";
        StringBuilder stats = new StringBuilder();
        var before = svc.statsAt(item, cur);
        var after = svc.promotedStats(promo);
        for (Stat s : Stat.values()) {
            if (s.hidden()) continue;
            if (!before.containsKey(s) && !after.containsKey(s)) continue;
            if (stats.length() > 0) stats.append(';');
            stats.append(s.display()).append(',').append(s.format(before.getOrDefault(s, 0.0)))
                 .append(',').append(s.format(after.getOrDefault(s, 0.0)));
        }
        sb.append('|').append(selIdx).append('|').append(cur).append('|').append(max).append("|0")
          .append("|100|0|0")
          .append('|').append(Math.round(promo.gold())).append('|').append(Math.round(bal)).append('|').append(goldOk ? 1 : 0)
          .append('|').append(svc.hasEconomy() ? 1 : 0)
          .append("|0|0")
          .append('|').append(mats).append('|').append(stats)
          .append('|').append(goldOk && essOk ? 1 : 0)
          .append("|1");
        CHRPGCore.get().clientChannel().send(p, sb.toString());
    }

    private void renderInventory(Player p) {
        UpgradeService svc = plugin.service();
        inventory.clear();
        listed.clear();

        if (!modded) {
            ItemStack filler = simple(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
            for (int i = 0; i < 54; i++) inventory.setItem(i, filler);
            ItemStack empty = simple(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
            for (int s : LIST) inventory.setItem(s, empty);
        }

        // 왼쪽 무기 목록
        List<UpgradeService.Source> weapons = svc.weapons(p);
        if (selected != null && weapons.stream().noneMatch(w -> w.invSlot() == selected.invSlot())) selected = null;
        if (selected == null && !weapons.isEmpty()) selected = weapons.get(0);
        for (int i = 0; i < weapons.size() && i < LIST.length; i++) {
            UpgradeService.Source src = weapons.get(i);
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
            selectedSnapshot = null;
            inventory.setItem(SELECTED, simple(Material.BARRIER, "&7강화할 장비가 없어요",
                    List.of("&8RPG 무기·방어구를 인벤토리에 넣거나", "&8장비창에 끼면 여기에 나와요.")));
            return;
        }

        ItemStack item = svc.read(p, selected);
        selectedSnapshot = item == null ? null : item.clone();
        if (item == null) return;
        inventory.setItem(SELECTED, item.clone());

        int cur = svc.level(item);
        int max = plugin.config().maxLevel();
        boolean isMax = cur >= max;
        UpgradeConfig.Step step = isMax ? null : plugin.config().step(cur + 1);

        // +최대 강화 → 승급
        UpgradeService.PromoteInfo promo = isMax ? svc.promoteInfo(item) : null;
        if (promo != null) {
            renderPromote(p, item, cur, promo);
            return;
        }

        // 확률 · 대장장이의 의지
        if (isMax) {
            inventory.setItem(INFO, simple(Material.NETHER_STAR, "&6최대 강화 (+" + cur + ")", List.of("&7더 이상 강화할 수 없어요.")));
        } else {
            double chance = svc.chanceNow(item);
            int fails = svc.fails(item);
            List<String> lore = new ArrayList<>();
            lore.add("&7" + cur + "강 → " + (cur + 1) + "강");
            lore.add("&e강화 성공 확률 " + fmt(chance) + "%");
            if (step.pity > 0) {
                int shown = Math.min(fails, step.pity);
                lore.add("");
                lore.add("&b대장장이의 의지 &f" + shown + " / " + step.pity);
                lore.add(bar(shown, step.pity));
                lore.add(fails >= step.pity ? "&a다음 강화는 100% 성공!" : "&8" + (step.pity - fails) + "번 더 실패하면 다음은 100% 성공");
            }
            lore.add("");
            lore.add("&8실패해도 단계가 내려가지 않아요.");
            inventory.setItem(INFO, simple(Material.EXPERIENCE_BOTTLE, "&f" + plainName(item), lore));
        }

        // 재료
        boolean enoughAll = true;
        if (!isMax) {
            int i = 0;
            for (Map.Entry<String, Integer> m : step.materials.entrySet()) {
                if (i >= MATS.length) break;
                ItemStack mat = plugin.config().materials().get(m.getKey());
                if (mat == null || m.getValue() <= 0) continue;
                int have = plugin.service().countMaterial(p, mat);
                boolean ok = have >= m.getValue();
                enoughAll &= ok;
                ItemStack show = mat.clone();
                show.setAmount(Math.max(1, Math.min(64, m.getValue())));
                ItemMeta meta = show.getItemMeta();
                List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
                lore.add(Component.empty());
                lore.add(RpgItems.color((ok ? "&a" : "&c") + "보유 " + have + " &7/ 필요 " + m.getValue()));
                meta.lore(lore);
                show.setItemMeta(meta);
                inventory.setItem(MATS[i++], show);
            }
        }

        // 골드
        boolean goldOk = true;
        if (!isMax) {
            List<String> lore = new ArrayList<>();
            double needGold = svc.goldFor(item, step);
            if (needGold <= 0) {
                lore.add("&7골드가 들지 않아요.");
            } else if (!svc.hasEconomy()) {
                lore.add("&8(서버에 Vault 경제가 없어서 골드를 쓰지 않아요)");
            } else {
                double bal = svc.balance(p);
                goldOk = bal >= needGold;
                lore.add((goldOk ? "&a" : "&c") + "보유 " + money(bal));
            }
            inventory.setItem(GOLD, simple(Material.GOLD_INGOT, "&6소모 골드 &f" + money(svc.goldFor(item, step)), lore));
        }

        // 강화 전 / 후
        inventory.setItem(BEFORE, statsItem(Material.BOOK, "&7강화 전 능력치 (+" + cur + ")",
                svc.levelReqAt(item, cur), svc.statsAt(item, cur), null));
        if (!isMax) {
            inventory.setItem(ARROW, simple(Material.SPECTRAL_ARROW, "&f→", List.of()));
            inventory.setItem(AFTER, statsItem(Material.ENCHANTED_BOOK, "&a강화 후 능력치 (+" + (cur + 1) + ")",
                    svc.levelReqAt(item, cur + 1), svc.statsAt(item, cur + 1), svc.statsAt(item, cur)));
        }

        // 버튼
        if (isMax) {
            inventory.setItem(BUTTON, simple(Material.BARRIER, "&7최대 강화", List.of()));
        } else if (!enoughAll || !goldOk) {
            inventory.setItem(BUTTON, simple(Material.BARRIER, "&c강화 하기",
                    List.of(!enoughAll ? "&c재료가 부족해요." : "&c골드가 부족해요.")));
        } else {
            inventory.setItem(BUTTON, simple(Material.ANVIL, "&a&l강화 하기",
                    List.of("&7성공 확률 &e" + fmt(svc.chanceNow(item)) + "%", "", "&e클릭!")));
        }
    }

    /** 승급 화면 (상자): 정보 · 골드 · 승급 전/후 · 승급 하기 */
    private void renderPromote(Player p, ItemStack item, int cur, UpgradeService.PromoteInfo promo) {
        UpgradeService svc = plugin.service();
        String toName = promo.to().name != null ? promo.to().name : promo.to().id;
        inventory.setItem(INFO, simple(Material.NETHER_STAR, "&6&l승급 가능!", List.of(
                "&7+" + cur + " 최대 강화를 달성했어요.",
                "",
                "&f" + promo.from().tier + " &7→ &e" + promo.to().tier,
                "&7받는 장비: &f" + toName + " &7(+0)",
                "",
                "&a승급은 100% 성공해요.",
                "&8강화 수치는 +0 부터 다시 시작해요.")));

        boolean goldOk = true;
        List<String> lore = new ArrayList<>();
        if (promo.gold() <= 0) {
            lore.add("&7골드가 들지 않아요.");
        } else if (!svc.hasEconomy()) {
            lore.add("&8(서버에 Vault 경제가 없어서 골드를 쓰지 않아요)");
        } else {
            double bal = svc.balance(p);
            goldOk = bal >= promo.gold();
            lore.add((goldOk ? "&a" : "&c") + "보유 " + money(bal));
        }
        inventory.setItem(GOLD, simple(Material.GOLD_INGOT, "&6승급 골드 &f" + money(promo.gold()), lore));
        boolean essOk = true;
        if (promo.essence() > 0) {
            int have = svc.essence(p);
            essOk = have >= promo.essence();
            ItemStack ess = UpgradeService.essenceIcon(promo.essence());
            ItemMeta em = ess.getItemMeta();
            em.lore(List.of(RpgItems.color("&7승급에 " + promo.essence() + "개 필요"),
                    RpgItems.color((essOk ? "&a" : "&c") + "보유 " + have + "개"),
                    RpgItems.color("&8CH-Play 상급 제작대에서 만들어요")));
            ess.setItemMeta(em);
            inventory.setItem(MATS[0], ess);
        }

        var before = svc.statsAt(item, cur);
        inventory.setItem(BEFORE, statsItem(Material.BOOK, "&7승급 전 능력치 (+" + cur + ")", 0, before, null));
        inventory.setItem(ARROW, simple(Material.SPECTRAL_ARROW, "&f→", List.of()));
        inventory.setItem(AFTER, statsItem(Material.ENCHANTED_BOOK, "&e승급 후 능력치 (" + promo.to().tier + " +0)",
                0, svc.promotedStats(promo), before));

        if (!goldOk || !essOk) {
            inventory.setItem(BUTTON, simple(Material.BARRIER, "&c승급 하기", List.of(!goldOk ? "&c골드가 부족해요." : "&c심연 정수가 부족해요.")));
        } else {
            inventory.setItem(BUTTON, simple(Material.BEACON, "&e&l승급 하기",
                    List.of("&7" + promo.from().tier + " → " + promo.to().tier, "", "&e클릭!")));
        }
    }

    private ItemStack statsItem(Material mat, String title, int levelReq, Map<Stat, Double> stats, Map<Stat, Double> before) {
        List<String> lore = new ArrayList<>();
        lore.add("&7레벨: &f" + levelReq);
        for (Map.Entry<Stat, Double> e : stats.entrySet()) {
            Stat s = e.getKey();
            String line = "&7" + s.display() + ": &f" + s.format(e.getValue());
            if (before != null) {
                double diff = e.getValue() - before.getOrDefault(s, 0.0);
                if (Math.abs(diff) > 1e-9) line += " &a(+" + s.format(diff) + ")";
            }
            lore.add(line);
        }
        return simple(mat, title, lore);
    }

    private static String bar(int cur, int max) {
        int total = 20;
        int filled = max <= 0 ? 0 : Math.min(total, Math.round(total * cur / (float) max));
        return "&b" + "|".repeat(filled) + "&8" + "|".repeat(total - filled);
    }

    static String fmt(double v) {
        return Stat.number(v);
    }

    static String money(double v) {
        return String.format(Locale.ROOT, "%,d", Math.round(v));
    }

    private static String plainName(ItemStack item) {
        Component n = item.getItemMeta() != null && item.getItemMeta().displayName() != null
                ? item.getItemMeta().displayName() : Component.translatable(item.translationKey());
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(n);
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

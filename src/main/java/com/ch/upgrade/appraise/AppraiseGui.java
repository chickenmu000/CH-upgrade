package com.ch.upgrade.appraise;

import com.ch.rpgcore.item.RpgItems;
import com.ch.rpgcore.stat.Stat;
import com.ch.upgrade.CHUpgrade;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Duration;
import java.util.*;
import java.util.function.Consumer;

/**
 * 감정 창.
 *  PLAYER  /감정 : 위 세 줄 = 내 장비(장비창 + 인벤토리), 고르고 [감정하기]
 *  ADMIN   /강화관리 -> 감정 설정 : 골드 · 줄 수 확률 · 스탯별 범위 · 재료
 */
public final class AppraiseGui implements InventoryHolder {

    public enum Page { PLAYER, ADMIN }

    public interface Action {
        void run(Player p, ClickType click);
    }

    private final CHUpgrade plugin;
    private final Page page;
    private final Player viewer;
    private final Inventory inventory;
    private final Map<Integer, Action> actions = new HashMap<>();
    private AppraiseService.Source selected;
    private ItemStack selectedSnapshot;

    public AppraiseGui(CHUpgrade plugin, Page page, Player viewer) {
        this.plugin = plugin;
        this.page = page;
        this.viewer = viewer;
        this.inventory = Bukkit.createInventory(this, 54,
                RpgItems.color(page == Page.PLAYER ? "&8장비 감정" : "&8강화 관리 - 감정 설정"));
        render();
    }

    @Override
    public Inventory getInventory() { return inventory; }
    public Action action(int slot) { return actions.get(slot); }

    private AppraiseService svc() { return plugin.appraise(); }
    private AppraiseConfig cfg() { return plugin.appraise().config(); }

    private void set(int slot, ItemStack item, Action a) {
        inventory.setItem(slot, item);
        if (a != null) actions.put(slot, a);
    }

    static ItemStack item(Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(RpgItems.color(name).decoration(TextDecoration.ITALIC, false));
        List<Component> l = new ArrayList<>();
        for (String s : lore) l.add(RpgItems.color(s).decoration(TextDecoration.ITALIC, false));
        meta.lore(l);
        meta.addItemFlags(ItemFlag.values());
        it.setItemMeta(meta);
        return it;
    }

    static String fmt(double v) {
        return Stat.number(v);
    }

    public void render() {
        inventory.clear();
        actions.clear();
        if (page == Page.PLAYER) renderPlayer();
        else renderAdmin();
    }

    private void ask(Player p, String prompt, Consumer<String> onInput) {
        plugin.chat().ask(p, prompt, onInput, () -> {
            render();
            p.openInventory(inventory);
        });
    }

    // ------------------------------------------------------------------ 플레이어

    private void renderPlayer() {
        Player p = viewer;
        List<AppraiseService.Source> list = svc().items(p);
        if (selected != null && !list.contains(selected)) selected = null;
        if (selected == null && !list.isEmpty()) selected = list.get(0);

        for (int i = 0; i < Math.min(27, list.size()); i++) {
            AppraiseService.Source src = list.get(i);
            ItemStack it = svc().read(p, src);
            if (it == null) continue;
            ItemStack icon = it.clone();
            icon.setAmount(1);
            ItemMeta meta = icon.getItemMeta();
            List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
            lore.add(Component.empty());
            if (src.equipped()) lore.add(RpgItems.color("&6[장착 중] " + src.slot().label()).decoration(TextDecoration.ITALIC, false));
            lore.add(RpgItems.color(src.equals(selected) ? "&a▶ 선택됨" : "&e클릭: 선택").decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            if (src.equals(selected)) {
                meta.addEnchant(Enchantment.UNBREAKING, 1, true);
                meta.addItemFlags(ItemFlag.HIDE_ENCHANTS);
            }
            icon.setItemMeta(meta);
            set(i, icon, (pl, c) -> {
                selected = src;
                pl.playSound(pl.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.3f);
                render();
            });
        }
        if (list.isEmpty()) {
            inventory.setItem(13, item(Material.BARRIER, "&c감정할 장비가 없어요", List.of("&7장비를 인벤토리에 넣거나 장비창에 끼세요.")));
        }

        ItemStack pane = item(Material.GRAY_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 27; i < 54; i++) inventory.setItem(i, pane);

        // 선택한 장비
        selectedSnapshot = selected == null ? null : svc().read(p, selected);
        if (selectedSnapshot != null) {
            ItemStack show = selectedSnapshot.clone();
            show.setAmount(1);
            inventory.setItem(31, show);
        }

        // 비용
        boolean eco = plugin.service().hasEconomy();
        double bal = plugin.service().balance(p);
        set(38, item(Material.GOLD_INGOT, "&6골드 &f" + fmt(cfg().gold), List.of(
                !eco ? "&7(경제 플러그인 없음 - 골드 안 씀)"
                        : (bal >= cfg().gold ? "&a" : "&c") + "가진 골드: " + fmt(bal))), null);
        List<String> ml = new ArrayList<>();
        Map<String, int[]> mats = svc().materialState(p);
        for (Map.Entry<String, int[]> e : mats.entrySet()) {
            int[] st = e.getValue();
            ml.add((st[1] >= st[0] ? "&a" : "&c") + e.getKey() + " &f" + st[1] + "&7/" + st[0]);
        }
        if (ml.isEmpty()) ml.add("&7재료 필요 없음");
        set(40, item(Material.CHEST, "&e재료", ml), null);
        List<String> info = new ArrayList<>();
        for (int n = 2; n <= 5; n++) info.add("&7" + n + "줄 &f" + fmt(Math.round(cfg().lineChance(n) * 10) / 10.0) + "%");
        info.add("");
        for (Map.Entry<Stat, AppraiseConfig.Range> e : cfg().options.entrySet()) {
            if (e.getValue().weight <= 0) continue;
            info.add(e.getKey().color() + e.getKey().display() + " &7+" + fmt(e.getValue().min) + "~" + fmt(e.getValue().max) + "%");
        }
        info.add("");
        info.add("&8다시 감정하면 옵션이 새로 바뀌어요.");
        set(42, item(Material.KNOWLEDGE_BOOK, "&b감정 옵션", info), null);

        boolean already = selectedSnapshot != null && RpgItems.isAppraised(selectedSnapshot);
        set(49, item(Material.AMETHYST_SHARD, already ? "&d다시 감정하기" : "&d감정하기", List.of(
                "&7옵션 2~5줄이 랜덤으로 붙어요.",
                already ? "&c지금 옵션은 사라지고 새로 바뀌어요." : "",
                "",
                "&e클릭: 감정")), (pl, c) -> doAppraise(pl));
    }

    private void doAppraise(Player p) {
        if (selected == null) return;
        List<RpgItems.Option> got = new ArrayList<>();
        AppraiseService.Result r = svc().appraise(p, selected, selectedSnapshot, got);
        switch (r) {
            case OK -> {
                p.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.6f, 1.2f);
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.4f);
                p.showTitle(Title.title(RpgItems.color("&d감정 완료"), RpgItems.color("&7옵션 " + got.size() + "줄"),
                        Title.Times.times(Duration.ofMillis(150), Duration.ofMillis(1200), Duration.ofMillis(300))));
                plugin.msg(p, "&d감정 완료! &7옵션 " + got.size() + "줄");
                for (RpgItems.Option o : got) {
                    p.sendMessage(RpgItems.color("  &3◇ " + o.stat().color() + o.stat().display() + " &f+" + fmt(o.pct()) + "%"));
                }
            }
            case NO_GOLD -> fail(p, "골드가 부족해요.");
            case NO_MATERIAL -> fail(p, "재료가 부족해요.");
            case CHANGED -> fail(p, "장비가 바뀌었어요. 다시 골라 주세요.");
            case NO_ITEM -> fail(p, "감정할 장비가 없어요.");
            case NO_OPTIONS -> fail(p, "나올 수 있는 옵션이 없어요. (관리자: 감정 설정 확인)");
        }
        render();
    }

    private void fail(Player p, String text) {
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 0.6f, 1f);
        plugin.msg(p, "&c" + text);
    }

    // ------------------------------------------------------------------ 관리자

    private void renderAdmin() {
        AppraiseConfig c = cfg();
        ItemStack pane = item(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
        for (int i = 0; i < 54; i++) inventory.setItem(i, pane);

        set(10, item(Material.GOLD_INGOT, "&6감정 골드 &f" + fmt(c.gold), List.of("", "&e클릭: 입력")),
                (p, k) -> ask(p, "&f감정 1번 골드를 입력하세요.", t -> {
                    c.gold = Math.max(0, Double.parseDouble(t.replace(",", "")));
                    c.save();
                }));

        int[] lineSlots = {12, 13, 14, 15};
        for (int n = 2; n <= 5; n++) {
            int lines = n;
            ItemStack it = item(Material.PAPER, "&f" + n + "줄 &7가중치 &f" + fmt(c.lines.get(n)),
                    List.of("&7확률 " + fmt(Math.round(c.lineChance(n) * 10) / 10.0) + "%", "", "&e클릭: 가중치 입력 (0 = 안 나옴)"));
            it.setAmount(n);
            set(lineSlots[n - 2], it, (p, k) -> ask(p, "&f" + lines + "줄 가중치를 입력하세요. &7(클수록 잘 나와요)", t -> {
                c.lines.put(lines, Math.max(0, Double.parseDouble(t)));
                c.save();
            }));
        }

        set(16, item(Material.KNOWLEDGE_BOOK, "&7사용법", List.of(
                "&7플레이어: &f/감정",
                "&7옵션 줄 수는 가중치 비율로 뽑아요.",
                "&7줄마다 스탯을 가중치로 뽑고, 최소~최대 % 사이 랜덤.",
                "",
                "&7공격력·마력·체력·방어력: 장비 합계의 %",
                "&7치명타·이속·회피·쿨감: 그 수치에 +%")), null);

        // 스탯 9종
        int slot = 27;
        for (Map.Entry<Stat, AppraiseConfig.Range> e : c.options.entrySet()) {
            Stat s = e.getKey();
            AppraiseConfig.Range r = e.getValue();
            boolean on = r.weight > 0;
            set(slot++, item(on ? Material.LIME_DYE : Material.GRAY_DYE, s.color() + s.display() + (on ? "" : " &8(꺼짐)"), List.of(
                    "&7범위 &f+" + fmt(r.min) + "% ~ +" + fmt(r.max) + "%",
                    "&7가중치 &f" + fmt(r.weight),
                    "",
                    "&e좌클릭: 범위 입력 (예: 1 5)",
                    "&e우클릭: 가중치 입력 (0 = 안 나옴)")), (p, k) -> {
                if (k.isRightClick()) {
                    ask(p, "&f" + s.display() + " 가중치를 입력하세요.", t -> {
                        r.weight = Math.max(0, Double.parseDouble(t));
                        c.save();
                    });
                } else {
                    ask(p, "&f" + s.display() + " 범위를 입력하세요. &7(최소 최대, 예: 1 5)", t -> {
                        String[] a = t.trim().split("[\\s~\\-]+");
                        if (a.length < 2) throw new NumberFormatException();
                        r.min = Double.parseDouble(a[0]);
                        r.max = Double.parseDouble(a[1]);
                        c.save();
                    });
                }
            });
        }

        // 재료 (강화 재료 목록에서)
        int ms = 36;
        for (Map.Entry<String, ItemStack> e : plugin.config().materials().entrySet()) {
            if (ms > 44) break;
            String id = e.getKey();
            int need = c.materials.getOrDefault(id, 0);
            ItemStack icon = e.getValue().clone();
            icon.setAmount(Math.max(1, Math.min(64, need)));
            ItemMeta meta = icon.getItemMeta();
            List<Component> lore = new ArrayList<>();
            lore.add(RpgItems.color("&7재료 ID: &f" + id).decoration(TextDecoration.ITALIC, false));
            lore.add(RpgItems.color(need > 0 ? "&a감정에 " + need + "개 사용" : "&8사용 안 함").decoration(TextDecoration.ITALIC, false));
            lore.add(Component.empty());
            lore.add(RpgItems.color("&e클릭: 개수 입력 (0 = 사용 안 함)").decoration(TextDecoration.ITALIC, false));
            meta.lore(lore);
            icon.setItemMeta(meta);
            set(ms++, icon, (p, k) -> ask(p, "&f" + id + " 개수를 입력하세요. &7(0 = 사용 안 함)", t -> {
                int n = Math.max(0, Integer.parseInt(t.trim()));
                if (n == 0) c.materials.remove(id);
                else c.materials.put(id, n);
                c.save();
            }));
        }
        if (plugin.config().materials().isEmpty()) {
            inventory.setItem(40, item(Material.BARRIER, "&c등록한 재료가 없어요", List.of("&7강화 관리 → 재료에서 먼저 등록하세요.")));
        }

        set(45, item(Material.OAK_DOOR, "&7◀ 강화 관리", List.of()), (p, k) ->
                Bukkit.getScheduler().runTask(plugin, () -> plugin.openAdmin(p)));
    }
}

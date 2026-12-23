package com.ch.upgrade;

import com.ch.rpgcore.equip.WeaponType;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 강화 관리 GUI 클릭. 모든 변경은 바로 저장. */
public final class AdminListener implements Listener {

    private final CHUpgrade plugin;
    /** 재료 삭제 확인 (한 번 더 누르면 삭제) */
    private final Map<UUID, String> deleteConfirm = new HashMap<>();

    public AdminListener(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof AdminGui) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof AdminGui gui)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.hasPermission("chupgrade.admin")) return;
        if (e.getClickedInventory() == null || !e.getClickedInventory().equals(e.getView().getTopInventory())) return;
        int slot = e.getRawSlot();
        ClickType click = e.getClick();
        UpgradeConfig cfg = plugin.config();

        switch (gui.page()) {
            case MAIN -> {
                if (slot < 45 && slot + 1 <= cfg.maxLevel()) open(p, AdminGui.Page.STEP, slot + 1);
                else if (slot == AdminGui.MAIN_JOBS) open(p, AdminGui.Page.JOBS, 0);
                else if (slot == AdminGui.MAIN_AUTO) {
                    int n = plugin.auto().scanAll(true);
                    plugin.msg(p, "장비 " + n + "개에 다시 적용했어요.");
                }
                else if (slot == AdminGui.MAIN_MATS) open(p, AdminGui.Page.MATERIALS, 0);
                else if (slot == AdminGui.MAIN_MAX) {
                    numberInput(p, click, 1, 5, cfg.maxLevel(), "최대 강화 단계",
                            v -> cfg.maxLevel((int) Math.round(v)), () -> open(p, AdminGui.Page.MAIN, 0), gui);
                }
            }
            case STEP -> {
                int n = gui.step();
                UpgradeConfig.Step s = cfg.step(n);
                Runnable back = () -> open(p, AdminGui.Page.STEP, n);
                switch (slot) {
                    case AdminGui.S_CHANCE -> numberInput(p, click, 1, 10, s.chance, "+" + n + " 성공 확률 (%)",
                            v -> s.chance = clamp(v, 0, 100), back, gui);
                    case AdminGui.S_GOLD -> numberInput(p, click, 100, 1000, s.gold, "+" + n + " 소모 골드",
                            v -> s.gold = Math.max(0, Math.round(v)), back, gui);
                    case AdminGui.S_PITY -> numberInput(p, click, 1, 5, s.pity, "+" + n + " 대장장이의 의지 (실패 횟수, 0 = 없음)",
                            v -> s.pity = (int) Math.max(0, Math.round(v)), back, gui);
                    case AdminGui.S_LEVEL -> numberInput(p, click, 1, 5, s.levelUp, "+" + n + " 착용 레벨 증가",
                            v -> s.levelUp = (int) Math.max(0, Math.round(v)), back, gui);
                    case AdminGui.S_ADD_MAT -> {
                        if (cfg.materials().isEmpty()) {
                            plugin.actionBar(p, "&7먼저 재료 관리에서 재료를 등록해 주세요.");
                            return;
                        }
                        open(p, AdminGui.Page.PICK, n);
                    }
                    case AdminGui.S_PREV -> { if (n > 1) open(p, AdminGui.Page.STEP, n - 1); }
                    case AdminGui.S_NEXT -> { if (n < cfg.maxLevel()) open(p, AdminGui.Page.STEP, n + 1); }
                    case AdminGui.S_BACK -> open(p, AdminGui.Page.MAIN, 0);
                    case AdminGui.S_COPY -> plugin.chat().ask(p, "&e+" + n + " 설정을 복사할 단계 범위를 입력하세요. &7(예: 6-20 또는 7)",
                            text -> {
                                int[] r = range(text);
                                int count = 0;
                                for (int t = r[0]; t <= r[1] && t <= cfg.maxLevel(); t++) {
                                    if (t == n) continue;
                                    UpgradeConfig.Step d = cfg.step(t);
                                    d.chance = s.chance;
                                    d.gold = s.gold;
                                    d.pity = s.pity;
                                    d.levelUp = s.levelUp;
                                    d.materials.clear();
                                    d.materials.putAll(s.materials);
                                    count++;
                                }
                                cfg.save();
                                plugin.msg(p, "&a" + count + "개 단계에 복사했어요.");
                            }, back);
                    default -> {
                        String id = gui.materialAt(slot);
                        if (id == null) return;
                        int cur = s.materials.getOrDefault(id, 0);
                        numberInput(p, click, 1, 10, cur, "+" + n + " 재료 " + id + " 개수 (0 = 빼기)", v -> {
                            int c = (int) Math.max(0, Math.round(v));
                            if (c <= 0) s.materials.remove(id);
                            else s.materials.put(id, c);
                        }, back, gui);
                    }
                }
            }
            case PICK -> {
                if (slot == AdminGui.BACK) {
                    open(p, AdminGui.Page.STEP, gui.step());
                    return;
                }
                String id = gui.materialAt(slot);
                if (id == null) return;
                UpgradeConfig.Step s = cfg.step(gui.step());
                s.materials.putIfAbsent(id, 1);
                cfg.save();
                click(p);
                open(p, AdminGui.Page.STEP, gui.step());
            }
            case MATERIALS -> {
                if (slot == AdminGui.BACK) {
                    open(p, AdminGui.Page.MAIN, 0);
                    return;
                }
                if (slot == AdminGui.M_REGISTER) {
                    ItemStack hand = p.getInventory().getItemInMainHand();
                    if (hand.getType().isAir()) {
                        plugin.actionBar(p, "&c등록할 아이템을 손에 들고 눌러 주세요.");
                        return;
                    }
                    ItemStack one = hand.clone();
                    one.setAmount(1);
                    plugin.chat().ask(p, "&e재료 ID 를 입력하세요. &7(예: 강철, 띄어쓰기 없이)", text -> {
                        String id = text.replace(" ", "");
                        if (id.isEmpty() || id.contains(".")) {
                            plugin.msg(p, "&c쓸 수 없는 ID 예요.");
                            return;
                        }
                        cfg.materials().put(id, one);
                        cfg.save();
                        plugin.msg(p, "&a재료 &f" + id + " &a등록 완료.");
                    }, () -> open(p, AdminGui.Page.MATERIALS, 0));
                    return;
                }
                String id = gui.materialAt(slot);
                if (id == null) return;
                if (click == ClickType.SHIFT_RIGHT) {
                    if (id.equals(deleteConfirm.get(p.getUniqueId()))) {
                        deleteConfirm.remove(p.getUniqueId());
                        cfg.materials().remove(id);
                        for (int t = 1; t <= cfg.maxLevel(); t++) {
                            UpgradeConfig.Step s = cfg.stepOrNull(t);
                            if (s != null) s.materials.remove(id);
                        }
                        cfg.save();
                        plugin.actionBar(p, "&e재료 " + id + " 삭제 완료");
                        gui.render();
                    } else {
                        deleteConfirm.put(p.getUniqueId(), id);
                        plugin.actionBar(p, "&c한 번 더 쉬프트+우클릭하면 " + id + " 을(를) 삭제해요.");
                    }
                    return;
                }
                if (click == ClickType.LEFT) {
                    ItemStack give = cfg.materials().get(id).clone();
                    give.setAmount(Math.min(64, give.getMaxStackSize()));
                    p.getInventory().addItem(give).values().forEach(l -> p.getWorld().dropItemNaturally(p.getLocation(), l));
                    click(p);
                }
            }
            case JOBS -> {
                if (slot == AdminGui.BACK) {
                    open(p, AdminGui.Page.MAIN, 0);
                    return;
                }
                WeaponType w = gui.jobAt(slot);
                if (w == null) return;
                numberInput(p, click, 0.5, 1, cfg.jobPercent(w), w.korean() + " 1단계당 증가율 (%)",
                        v -> cfg.jobPercent(w, Math.max(0, Math.round(v * 100) / 100.0)), () -> open(p, AdminGui.Page.JOBS, 0), gui);
            }
        }
    }

    /** 좌/우 ±작게, 쉬프트 ±크게, Q = 채팅 입력. 바뀌면 저장하고 다시 그림. */
    private void numberInput(Player p, ClickType click, double small, double big, double current, String label,
                             java.util.function.DoubleConsumer apply, Runnable reopen, AdminGui gui) {
        double delta = switch (click) {
            case LEFT -> small;
            case RIGHT -> -small;
            case SHIFT_LEFT -> big;
            case SHIFT_RIGHT -> -big;
            default -> Double.NaN;
        };
        if (click == ClickType.DROP || click == ClickType.CONTROL_DROP) {
            plugin.chat().ask(p, "&e" + label + " &7(지금: " + UpgradeGui.fmt(current) + ")", text -> {
                apply.accept(Double.parseDouble(text.replace(",", "").replace("%", "")));
                plugin.config().save();
            }, reopen);
            return;
        }
        if (Double.isNaN(delta)) return;
        apply.accept(current + delta);
        plugin.config().save();
        click(p);
        gui.render();
    }

    private void open(Player p, AdminGui.Page page, int step) {
        p.openInventory(new AdminGui(plugin, page, step).getInventory());
    }

    private static void click(Player p) {
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.3f);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int[] range(String text) {
        String t = text.replace(" ", "");
        if (t.contains("-")) {
            String[] a = t.split("-", 2);
            int x = Integer.parseInt(a[0]), y = Integer.parseInt(a[1]);
            return new int[]{Math.max(1, Math.min(x, y)), Math.max(x, y)};
        }
        int n = Integer.parseInt(t);
        return new int[]{n, n};
    }
}

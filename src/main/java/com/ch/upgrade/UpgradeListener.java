package com.ch.upgrade;

import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

/** 강화창 클릭. 모든 클릭은 취소하고 직접 처리 (아이템 이동 없음). */
public final class UpgradeListener implements Listener {

    private final CHUpgrade plugin;

    public UpgradeListener(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof UpgradeGui gui)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p) || !p.getUniqueId().equals(gui.owner())) return;
        if (e.getClickedInventory() == null || !e.getClickedInventory().equals(e.getView().getTopInventory())) return;
        if (e.getClick() != ClickType.LEFT && e.getClick() != ClickType.RIGHT) return;

        int raw = e.getRawSlot();
        UpgradeService.Source src = gui.sourceAt(raw);
        if (src != null) {
            gui.select(src);
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f, 1.2f);
            return;
        }
        if (raw != UpgradeGui.BUTTON || gui.selected() == null) return;

        UpgradeService.Result r = plugin.service().attempt(p, gui.selected(), gui.selectedSnapshot());
        if (gui.modded() && (r == UpgradeService.Result.SUCCESS || r == UpgradeService.Result.FAIL
                || r == UpgradeService.Result.PROMOTED)) {
            com.ch.rpgcore.CHRPGCore.get().clientChannel().send(p, "upg_result|" + (r == UpgradeService.Result.FAIL ? 0 : 1)
                    + (r == UpgradeService.Result.PROMOTED ? "|promote" : ""));
        }
        switch (r) {
            case SUCCESS -> {
                p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.8f, 1.2f);
                p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
                p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 40, 0.4, 0.6, 0.4, 0.3);
                plugin.actionBar(p, "&a&l강화 성공!");
            }
            case FAIL -> {
                p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.6f, 0.8f);
                p.getWorld().spawnParticle(Particle.SMOKE, p.getLocation().add(0, 1, 0), 20, 0.3, 0.4, 0.3, 0.02);
                plugin.actionBar(p, "&c강화 실패... &7대장장이의 의지가 쌓였어요.");
            }
            case PROMOTED -> {
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.0f);
                p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 60, 0.5, 0.8, 0.5, 0.05);
                plugin.actionBar(p, "&6&l승급 성공! &e다음 등급 장비를 얻었어요.");
            }
            case NO_NEXT -> plugin.actionBar(p, "&c다음 등급 장비를 만들 수 없어요. (ItemsAdder ID 확인)");
            case MAX -> plugin.actionBar(p, "&7이미 최대 강화예요.");
            case NO_GOLD -> plugin.actionBar(p, "&c골드가 부족해요.");
            case NO_MATERIAL -> plugin.actionBar(p, "&c재료가 부족해요.");
            case NOT_WEAPON, CHANGED -> plugin.actionBar(p, "&7장비가 바뀌었어요. 다시 골라 주세요.");
        }
        gui.render();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof UpgradeGui) e.setCancelled(true);
    }
}

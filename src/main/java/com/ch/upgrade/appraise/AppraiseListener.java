package com.ch.upgrade.appraise;

import com.ch.upgrade.CHUpgrade;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

/** 감정 창 클릭: 아이템은 못 옮기고, 칸에 붙은 동작만 실행 */
public final class AppraiseListener implements Listener {

    private final CHUpgrade plugin;

    public AppraiseListener(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof AppraiseGui gui)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int raw = e.getRawSlot();
        if (raw < 0 || raw >= e.getView().getTopInventory().getSize()) return;
        AppraiseGui.Action a = gui.action(raw);
        if (a == null) return;
        try {
            a.run(p, e.getClick());
        } catch (RuntimeException ex) {
            plugin.msg(p, "&c처리 중 오류: " + ex.getMessage());
            plugin.getLogger().warning("감정 창 오류: " + ex);
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof AppraiseGui) e.setCancelled(true);
    }
}

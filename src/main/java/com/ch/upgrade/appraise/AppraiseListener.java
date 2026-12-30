package com.ch.upgrade.appraise;

import com.ch.rpgcore.CHRPGCore;
import com.ch.upgrade.CHUpgrade;
import com.ch.upgrade.UpgradeService;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

/** 대장장이 고르기 · 감정창 클릭 (모든 클릭은 취소하고 직접 처리) */
public final class AppraiseListener implements Listener {

    private final CHUpgrade plugin;

    public AppraiseListener(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        Object h = e.getView().getTopInventory().getHolder();
        if (!(h instanceof ForgeGui) && !(h instanceof AppraiseGui)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() == null || !e.getClickedInventory().equals(e.getView().getTopInventory())) return;
        if (e.getClick() != ClickType.LEFT && e.getClick() != ClickType.RIGHT) return;
        int raw = e.getRawSlot();

        if (h instanceof ForgeGui f) {
            if (!p.getUniqueId().equals(f.owner())) return;
            if (raw == ForgeGui.UPGRADE || raw == ForgeGui.APPRAISE) {
                p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.2f);
                // 같은 클릭 안에서 창을 바꾸면 꼬일 수 있어서 다음 틱에 열어요
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (raw == ForgeGui.UPGRADE) plugin.open(p);
                    else plugin.openAppraise(p);
                });
            }
            return;
        }
        AppraiseGui gui = (AppraiseGui) h;
        if (!p.getUniqueId().equals(gui.owner())) return;
        UpgradeService.Source src = gui.sourceAt(raw);
        if (src != null) {
            gui.select(src);
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.2f, 1.2f);
            return;
        }
        for (int i = 0; i < AppraiseGui.LINES.length; i++) {
            if (raw != AppraiseGui.LINES[i]) continue;
            boolean ok = gui.toggle(i);
            p.playSound(p.getLocation(), ok ? Sound.BLOCK_IRON_TRAPDOOR_CLOSE : Sound.BLOCK_NOTE_BLOCK_BASS, 0.2f, ok ? 1.4f : 0.6f);
            if (!ok) plugin.actionBar(p, "&7더 잠글 수 없어요 &8(적어도 한 줄은 새로 굴려야 해요)");
            return;
        }
        if (raw != AppraiseGui.BUTTON || gui.selected() == null) return;
        AppraiseService.Result r = plugin.appraise().appraise(p, gui.selected(), gui.snapshot(), gui.locks());
        if (gui.modded()) CHRPGCore.get().clientChannel().send(p, "apr_result|" + (r == AppraiseService.Result.OK ? 1 : 0));
        switch (r) {
            case OK -> {
                p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.2f, 1.2f);
                p.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.2f, 1.0f);
                p.getWorld().spawnParticle(Particle.ENCHANT, p.getLocation().add(0, 1.2, 0), 60, 0.5, 0.6, 0.5, 0.6);
                plugin.actionBar(p, "&d&l감정 완료!");
            }
            case NO_GOLD -> plugin.actionBar(p, "&c골드가 부족해요.");
            case NO_SHARD -> plugin.actionBar(p, "&c심연 조각이 부족해요. &7(레이드에서 얻어요)");
            case CHANGED, NOT_ITEM -> plugin.actionBar(p, "&7장비가 바뀌었어요. 다시 골라 주세요.");
        }
        gui.render();
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        Object h = e.getView().getTopInventory().getHolder();
        if (h instanceof ForgeGui || h instanceof AppraiseGui) e.setCancelled(true);
    }
}

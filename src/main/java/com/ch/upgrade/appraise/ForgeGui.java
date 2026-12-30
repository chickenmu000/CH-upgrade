package com.ch.upgrade.appraise;

import com.ch.rpgcore.CHRPGCore;
import com.ch.rpgcore.item.RpgItems;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.List;
import java.util.UUID;

/** /강화 · 대장장이 NPC: 강화하기 / 감정하기 고르기 (54칸, 클라 모드는 카드 두 장으로 그려요) */
public final class ForgeGui implements InventoryHolder {

    public static final int UPGRADE = 20, APPRAISE = 24;

    private final UUID owner;
    private final Inventory inventory;

    public ForgeGui(Player p) {
        this.owner = p.getUniqueId();
        this.inventory = Bukkit.createInventory(this, 54, RpgItems.color("&8대장장이"));
        boolean modded = CHRPGCore.get().clientChannel().isModded(p);
        if (!modded) {
            ItemStack filler = AppraiseGui.simple(Material.BLACK_STAINED_GLASS_PANE, " ", List.of());
            for (int i = 0; i < 54; i++) inventory.setItem(i, filler);
        }
        inventory.setItem(UPGRADE, AppraiseGui.simple(Material.ANVIL, "&6&l강화하기",
                List.of("&7무기·방어구를 강화하고", "&7+20 이 되면 다음 등급으로 승급해요.", "", "&e클릭")));
        inventory.setItem(APPRAISE, AppraiseGui.simple(Material.AMETHYST_CLUSTER, "&d&l감정하기",
                List.of("&7장비에 무작위 옵션을 붙여요.", "&7등급이 높을수록 줄 수와 % 가 커져요.", "&7원하는 줄은 잠그고 나머지만 다시!", "", "&e클릭")));
    }

    @Override
    public Inventory getInventory() { return inventory; }

    public UUID owner() { return owner; }
}

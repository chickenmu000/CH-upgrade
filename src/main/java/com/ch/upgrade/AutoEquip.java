package com.ch.upgrade;

import com.ch.rpgcore.CHRPGCore;
import com.ch.rpgcore.equip.EquipSlot;
import com.ch.rpgcore.equip.ItemType;
import com.ch.rpgcore.item.RpgItems;
import com.ch.rpgcore.stat.Stat;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;

import java.util.EnumMap;
import java.util.Map;

/**
 * config.yml 의 items 에 적은 ItemsAdder 장비를 자동으로 RPG 장비로 만들어요.
 *   - 부위·무기 종류·등급·이름·스탯(밸런스표 등급별 +0 수치)을 넣고
 *   - 강화된 무기는 그 강화 단계 스탯으로 다시 계산
 *   - 아이템에 설정 도장(ch-upgrade:auto)을 찍어 두고, config 가 바뀌면 다시 적용
 * 플레이어 인벤토리와 장비창을 2초마다 확인해요.
 */
public final class AutoEquip implements Listener {

    private final CHUpgrade plugin;
    private final NamespacedKey stampKey, tierKey, idKey;

    public AutoEquip(CHUpgrade plugin) {
        this.plugin = plugin;
        stampKey = new NamespacedKey(plugin, "auto");
        tierKey = new NamespacedKey(plugin, "tier");
        idKey = new NamespacedKey(plugin, "item_id");
        Bukkit.getScheduler().runTaskTimer(plugin, () -> tick(), 100L, 40L);
    }

    // ── 읽기 ──────────────────────────────────────────────────────────

    /** 장비 등급 이름 (도전자 등), 자동 적용된 장비가 아니면 null */
    public String tierOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        return item.getItemMeta().getPersistentDataContainer().get(tierKey, PersistentDataType.STRING);
    }

    /** 아이템 ID (자동 적용 때 적어 둔 값, 없으면 ItemsAdder 에서) */
    public String idOf(ItemStack item) {
        if (item == null || item.getType().isAir()) return null;
        if (item.hasItemMeta()) {
            String saved = item.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
            if (saved != null) return saved;
        }
        return ItemsAdderHook.idOf(item);
    }

    /** 그 장비의 +0 스탯 (밸런스표: 무기 = 등급 공격력 × 직업 배율, 방어구 = 등급 체력 × 부위 비율) */
    public Map<Stat, Double> baseStatsFor(UpgradeConfig.ItemDef def) {
        Map<Stat, Double> out = new EnumMap<>(Stat.class);
        UpgradeConfig.Tier t = plugin.config().tier(def.tier);
        if (t == null) return out;
        if (def.type == ItemType.WEAPON) {
            double v = Math.round(t.attack * plugin.config().weaponMultiplier(def.weapon));
            if (v != 0) out.put(def.weapon.damageStat(), v);   // 활·검 = 공격력, 스태프·힐링 스태프 = 마력
        } else {
            double v = Math.round(t.armorHealth * plugin.config().armorSplit(def.type) / 100.0);
            if (v != 0) out.put(Stat.HEALTH, v);
        }
        return out;
    }

    // ── 적용 ──────────────────────────────────────────────────────────

    /**
     * @param force true 면 도장이 같아도 다시 적용
     * @return 아이템을 바꿨으면 true (호출한 쪽에서 그 칸에 다시 넣어 줘야 해요)
     */
    public boolean apply(ItemStack item, boolean force) {
        if (item == null || item.getType().isAir() || RpgItems.isCombatCopy(item)) return false;
        String id = idOf(item);
        UpgradeConfig.ItemDef def = plugin.config().item(id);
        if (def == null) return false;
        String stamp = plugin.config().stamp(def);
        if (!force && item.hasItemMeta()
                && stamp.equals(item.getItemMeta().getPersistentDataContainer().get(stampKey, PersistentDataType.STRING))) {
            return false;
        }
        UpgradeConfig.Tier tier = plugin.config().tier(def.tier);

        RpgItems.setType(item, def.type);
        if (def.type == ItemType.WEAPON) RpgItems.setWeaponType(item, def.weapon);
        if (tier.grade != null) RpgItems.setGrade(item, tier.grade);
        if (def.name != null && !def.name.isBlank()) RpgItems.rename(item, def.name);

        // 원래(+0) 스탯을 등급 수치로 저장하고, 지금 강화 단계에 맞춰 다시 계산
        plugin.service().setBase(item, baseStatsFor(def), 0);
        int lv = def.type == ItemType.WEAPON ? RpgItems.getEnhance(item) : 0;
        for (Stat s : Stat.values()) RpgItems.setStat(item, s, 0);
        for (Map.Entry<Stat, Double> e : plugin.service().statsAt(item, lv).entrySet()) {
            RpgItems.setStat(item, e.getKey(), e.getValue());
        }
        RpgItems.setLevelReq(item, 0);
        if (plugin.config().untradeable()) RpgItems.setUntradeable(item, true);

        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(stampKey, PersistentDataType.STRING, stamp);
        pdc.set(tierKey, PersistentDataType.STRING, def.tier);
        pdc.set(idKey, PersistentDataType.STRING, def.id);
        item.setItemMeta(meta);
        return true;
    }

    /** 한 플레이어의 인벤토리 + 장비창. 바꾼 개수 */
    public int scan(Player p, boolean force) {
        if (!plugin.config().autoApply() && !force) return 0;
        int changed = 0;
        PlayerInventory inv = p.getInventory();
        for (int i = 0; i < 41; i++) {
            ItemStack it = inv.getItem(i);
            if (it == null || it.getType().isAir()) continue;
            ItemStack copy = it.clone();
            if (apply(copy, force)) {
                inv.setItem(i, copy);
                changed++;
            }
        }
        boolean equipChanged = false;
        var store = CHRPGCore.get().equipment();
        for (EquipSlot slot : EquipSlot.values()) {
            ItemStack it = store.get(p.getUniqueId(), slot);
            if (it == null || it.getType().isAir()) continue;
            ItemStack copy = it.clone();
            if (apply(copy, force)) {
                store.set(p.getUniqueId(), slot, copy);
                equipChanged = true;
                changed++;
            }
        }
        if (equipChanged) {
            CHRPGCore.get().stats().recalc(p);
            CHRPGCore.get().skillEngine().sendSlots(p);
        }
        return changed;
    }

    public int scanAll(boolean force) {
        int n = 0;
        for (Player p : Bukkit.getOnlinePlayers()) n += scan(p, force);
        return n;
    }

    private void tick() {
        if (!plugin.config().autoApply() || plugin.config().items().isEmpty()) return;
        scanAll(false);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && plugin.config().autoApply()) scan(p, false);
        }, 20L);
    }
}

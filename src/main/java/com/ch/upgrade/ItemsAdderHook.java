package com.ch.upgrade;

import org.bukkit.Bukkit;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;

/**
 * ItemsAdder 연결 (리플렉션 — ItemsAdder 가 없어도 플러그인은 켜져요).
 *   - idOf(item): 아이템의 ItemsAdder ID ("elitecreatures:goblin_assortment-goblin_sword"), 아니면 null
 *   - create(id): 그 ID 의 아이템 새로 만들기 (승급용)
 */
public final class ItemsAdderHook {

    private static boolean tried = false;
    private static Method byItemStack, getInstance, getNamespacedID, getItemStack;

    private ItemsAdderHook() {}

    private static synchronized boolean ready() {
        if (byItemStack != null) return true;
        if (tried) return false;
        Plugin ia = Bukkit.getPluginManager().getPlugin("ItemsAdder");
        if (ia == null || !ia.isEnabled()) return false; // 아직 안 켜졌으면 다음에 다시 시도
        tried = true;
        try {
            Class<?> cs = Class.forName("dev.lone.itemsadder.api.CustomStack", true, ia.getClass().getClassLoader());
            byItemStack = cs.getMethod("byItemStack", ItemStack.class);
            getInstance = cs.getMethod("getInstance", String.class);
            getNamespacedID = cs.getMethod("getNamespacedID");
            getItemStack = cs.getMethod("getItemStack");
            return true;
        } catch (Throwable t) {
            byItemStack = null;
            Bukkit.getLogger().warning("[CH-upgrade] ItemsAdder API 를 찾지 못했어요: " + t);
            return false;
        }
    }

    public static boolean available() {
        return ready();
    }

    /** ItemsAdder 아이템이면 "namespace:id" (소문자), 아니면 null */
    public static String idOf(ItemStack item) {
        if (item == null || item.getType().isAir() || !ready()) return null;
        try {
            Object cs = byItemStack.invoke(null, item);
            if (cs == null) return null;
            Object id = getNamespacedID.invoke(cs);
            return id == null ? null : UpgradeConfig.normalizeId(id.toString());
        } catch (Throwable t) {
            return null;
        }
    }

    /** 그 ID 의 새 아이템 (없으면 null) */
    public static ItemStack create(String id) {
        if (id == null || !ready()) return null;
        try {
            Object cs = getInstance.invoke(null, UpgradeConfig.normalizeId(id));
            if (cs == null) return null;
            ItemStack it = (ItemStack) getItemStack.invoke(cs);
            return it == null ? null : it.clone();
        } catch (Throwable t) {
            return null;
        }
    }
}

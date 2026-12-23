package com.ch.upgrade;

import com.ch.rpgcore.equip.WeaponType;
import com.ch.rpgcore.item.RpgItems;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import net.kyori.adventure.text.Component;

import java.util.*;

/**
 * 강화 관리 GUI (관리자). 화면 종류는 Page 로 구분.
 *
 * MAIN      단계 목록(+1 ~ +최대) / 직업 % / 재료 관리 / 최대 단계
 * STEP      한 단계 편집: 확률·골드·의지·레벨·재료, 이전/다음, 범위 복사
 * MATERIALS 등록한 재료: 손에 든 아이템 등록, 받기, 삭제
 * PICK      단계에 넣을 재료 고르기
 * JOBS      직업(무기 종류)별 1단계당 %
 *
 * 숫자 조작 (공통)
 *   좌클릭 +작게 / 우클릭 -작게 / 쉬프트+좌 +크게 / 쉬프트+우 -크게 / Q(버리기 키) 채팅으로 직접 입력
 */
public final class AdminGui implements InventoryHolder {

    public enum Page { MAIN, STEP, MATERIALS, PICK, JOBS }

    // MAIN
    public static final int MAIN_JOBS = 46, MAIN_AUTO = 47, MAIN_MATS = 48, MAIN_MAX = 50, MAIN_HELP = 52;
    // STEP
    public static final int S_CHANCE = 10, S_GOLD = 12, S_PITY = 14, S_LEVEL = 16;
    public static final int[] S_MATS = {28, 29, 30, 31, 32, 33, 34};
    public static final int S_ADD_MAT = 35;
    public static final int S_PREV = 45, S_BACK = 49, S_NEXT = 53, S_COPY = 47, S_PREVIEW = 51;
    // MATERIALS / PICK / JOBS
    public static final int M_REGISTER = 49, BACK = 45;
    public static final int[] J_SLOTS = {19, 21, 23, 25};

    private final CHUpgrade plugin;
    private final Page page;
    private final int step;
    private final Inventory inventory;
    /** 칸 -> 재료 ID (STEP 재료칸, MATERIALS, PICK) */
    private final Map<Integer, String> matAt = new HashMap<>();

    public AdminGui(CHUpgrade plugin, Page page, int step) {
        this.plugin = plugin;
        this.page = page;
        this.step = step;
        String title = switch (page) {
            case MAIN -> "&8강화 관리";
            case STEP -> "&8강화 관리 - +" + (step - 1) + " → +" + step;
            case MATERIALS -> "&8강화 관리 - 재료";
            case PICK -> "&8+" + step + " 단계에 넣을 재료 고르기";
            case JOBS -> "&8강화 관리 - 직업별 증가율";
        };
        this.inventory = Bukkit.createInventory(this, 54, RpgItems.color(title));
        render();
    }

    @Override
    public Inventory getInventory() { return inventory; }
    public Page page() { return page; }
    public int step() { return step; }
    public String materialAt(int slot) { return matAt.get(slot); }

    public void render() {
        inventory.clear();
        matAt.clear();
        UpgradeConfig cfg = plugin.config();
        switch (page) {
            case MAIN -> {
                int max = Math.min(cfg.maxLevel(), 45);
                for (int n = 1; n <= max; n++) {
                    UpgradeConfig.Step s = cfg.step(n);
                    List<String> lore = new ArrayList<>(stepSummary(s));
                    lore.add("");
                    lore.add("&e클릭: 편집");
                    Material icon = s.chance >= 100 ? Material.LIME_DYE : s.chance >= 50 ? Material.YELLOW_DYE
                            : s.chance >= 20 ? Material.ORANGE_DYE : Material.RED_DYE;
                    ItemStack it = item(icon, "&f+" + (n - 1) + " → &a+" + n, lore);
                    it.setAmount(Math.max(1, Math.min(64, n)));
                    inventory.setItem(n - 1, it);
                }
                inventory.setItem(MAIN_JOBS, item(Material.IRON_SWORD, "&b직업별 증가율", jobLore()));
                inventory.setItem(MAIN_AUTO, item(Material.AMETHYST_SHARD, "&d장비 자동 적용",
                        List.of("&7config.yml items 에 적은 ItemsAdder 장비: &f" + cfg.items().size() + "개",
                                "&7등급: &f" + cfg.tiers().size() + "개"
                                        + (ItemsAdderHook.available() ? "" : " &c(ItemsAdder 없음)"),
                                "", "&e클릭: 접속 중인 모든 플레이어 장비에 다시 적용")));
                inventory.setItem(MAIN_MATS, item(Material.CHEST, "&6재료 관리",
                        List.of("&7등록한 재료: &f" + cfg.materials().size() + "개", "", "&e클릭: 열기")));
                inventory.setItem(MAIN_MAX, number(Material.NETHER_STAR, "&d최대 강화 &f+" + cfg.maxLevel(), "1", "5",
                        List.of("&8(45 넘는 단계는 /강화관리 단계 로 편집)")));
                inventory.setItem(MAIN_HELP, item(Material.BOOK, "&7도움말", List.of(
                        "&7단계 = 강화 후 단계 (+4 → +5 는 5단계)",
                        "&7모든 변경은 바로 저장돼요.",
                        "",
                        "&7숫자: 좌/우클릭 ±, 쉬프트 크게,",
                        "&7Q 키(버리기)로 채팅 직접 입력")));
            }
            case STEP -> {
                UpgradeConfig.Step s = cfg.step(step);
                inventory.setItem(S_CHANCE, number(Material.EXPERIENCE_BOTTLE, "&e성공 확률 &f" + UpgradeGui.fmt(s.chance) + "%", "1", "10", List.of()));
                inventory.setItem(S_GOLD, number(Material.GOLD_INGOT, "&6소모 골드 &f" + UpgradeGui.money(s.gold), "100", "1,000", List.of()));
                inventory.setItem(S_PITY, number(Material.ANVIL, "&b대장장이의 의지 &f" + (s.pity > 0 ? s.pity + "번 실패 → 확정" : "없음"), "1", "5",
                        List.of("&80 = 의지 없음")));
                inventory.setItem(S_LEVEL, number(Material.EXPERIENCE_BOTTLE, "&a착용 레벨 &f+" + s.levelUp, "1", "5", List.of()));

                inventory.setItem(19, item(Material.PAPER, "&7재료 →", List.of("&8오른쪽 칸: 이 단계 재료", "&8좌/우클릭 ±1, 쉬프트 ±10", "&80개가 되면 빠져요")));
                int i = 0;
                for (Map.Entry<String, Integer> m : s.materials.entrySet()) {
                    if (i >= S_MATS.length) break;
                    ItemStack mat = cfg.materials().get(m.getKey());
                    if (mat == null) continue;
                    ItemStack show = mat.clone();
                    show.setAmount(Math.max(1, Math.min(64, m.getValue())));
                    ItemMeta meta = show.getItemMeta();
                    List<Component> lore = new ArrayList<>();
                    lore.add(RpgItems.color("&7ID: &f" + m.getKey() + "  &7개수: &f" + m.getValue()));
                    lore.add(RpgItems.color("&8좌 +1 / 우 -1 / 쉬프트 ±10 / Q 직접 입력"));
                    meta.lore(lore);
                    show.setItemMeta(meta);
                    inventory.setItem(S_MATS[i], show);
                    matAt.put(S_MATS[i], m.getKey());
                    i++;
                }
                inventory.setItem(S_ADD_MAT, item(Material.LIME_STAINED_GLASS_PANE, "&a재료 추가", List.of("&7등록한 재료 중에서 골라요")));

                if (step > 1) inventory.setItem(S_PREV, item(Material.ARROW, "&7◀ +" + (step - 1) + " 단계", List.of()));
                inventory.setItem(S_COPY, item(Material.WRITABLE_BOOK, "&e이 설정을 다른 단계에 복사",
                        List.of("&7클릭 후 채팅에 범위 입력 (예: 6-20)", "&8확률·골드·의지·레벨·재료 전부 복사")));
                inventory.setItem(S_BACK, item(Material.OAK_DOOR, "&7목록으로", List.of()));
                inventory.setItem(S_PREVIEW, item(Material.SPYGLASS, "&7요약", stepSummary(s)));
                if (step < cfg.maxLevel()) inventory.setItem(S_NEXT, item(Material.ARROW, "&7+" + (step + 1) + " 단계 ▶", List.of()));
            }
            case MATERIALS, PICK -> {
                int slot = 0;
                for (Map.Entry<String, ItemStack> e : cfg.materials().entrySet()) {
                    if (slot >= 45) break;
                    ItemStack show = e.getValue().clone();
                    ItemMeta meta = show.getItemMeta();
                    List<Component> lore = meta.lore() == null ? new ArrayList<>() : new ArrayList<>(meta.lore());
                    lore.add(Component.empty());
                    lore.add(RpgItems.color("&7ID: &f" + e.getKey()));
                    if (page == Page.PICK) {
                        lore.add(RpgItems.color("&e클릭: 이 단계 재료로 추가 (1개)"));
                    } else {
                        lore.add(RpgItems.color("&e좌클릭: 64개 받기"));
                        lore.add(RpgItems.color("&c쉬프트+우클릭: 삭제 (모든 단계에서 빠져요)"));
                    }
                    meta.lore(lore);
                    show.setItemMeta(meta);
                    inventory.setItem(slot, show);
                    matAt.put(slot, e.getKey());
                    slot++;
                }
                if (page == Page.MATERIALS) {
                    inventory.setItem(M_REGISTER, item(Material.HOPPER, "&a손에 든 아이템 등록",
                            List.of("&7클릭 후 채팅에 재료 ID 입력 (예: 강철)", "&8손에 든 아이템 1개가 재료가 돼요")));
                }
                inventory.setItem(BACK, item(Material.OAK_DOOR, "&7뒤로", List.of()));
            }
            case JOBS -> {
                WeaponType[] ws = WeaponType.values();
                Material[] icons = {Material.BOW, Material.IRON_SWORD, Material.BLAZE_ROD, Material.NOTE_BLOCK};
                for (int i = 0; i < ws.length && i < J_SLOTS.length; i++) {
                    double pct = cfg.jobPercent(ws[i]);
                    inventory.setItem(J_SLOTS[i], number(icons[i], "&b" + ws[i].korean() + " &f1단계당 +" + UpgradeGui.fmt(pct) + "%", "0.5", "1",
                            List.of("&8+10강이면 원래 스탯의 +" + UpgradeGui.fmt(pct * 10) + "%")));
                }
                inventory.setItem(BACK, item(Material.OAK_DOOR, "&7뒤로", List.of()));
            }
        }
    }

    public WeaponType jobAt(int slot) {
        for (int i = 0; i < J_SLOTS.length; i++) if (J_SLOTS[i] == slot) return WeaponType.values()[i];
        return null;
    }

    private List<String> stepSummary(UpgradeConfig.Step s) {
        List<String> lore = new ArrayList<>();
        lore.add("&7확률 &e" + UpgradeGui.fmt(s.chance) + "%");
        lore.add("&7골드 &6" + UpgradeGui.money(s.gold));
        lore.add("&7의지 &b" + (s.pity > 0 ? s.pity + "번 실패 → 확정" : "없음"));
        lore.add("&7착용 레벨 &a+" + s.levelUp);
        if (s.materials.isEmpty()) lore.add("&7재료 &8없음");
        else for (Map.Entry<String, Integer> m : s.materials.entrySet()) lore.add("&7재료 &f" + m.getKey() + " x" + m.getValue());
        return lore;
    }

    private List<String> jobLore() {
        List<String> lore = new ArrayList<>();
        for (WeaponType w : WeaponType.values()) lore.add("&7" + w.korean() + " &f+" + UpgradeGui.fmt(plugin.config().jobPercent(w)) + "% / 단계");
        lore.add("");
        lore.add("&e클릭: 편집");
        return lore;
    }

    private static ItemStack number(Material mat, String name, String small, String big, List<String> extra) {
        List<String> lore = new ArrayList<>();
        lore.add("&8좌클릭 +" + small + " / 우클릭 -" + small);
        lore.add("&8쉬프트+좌 +" + big + " / 쉬프트+우 -" + big);
        lore.add("&8Q(버리기 키): 채팅으로 직접 입력");
        lore.addAll(extra);
        return item(mat, name, lore);
    }

    static ItemStack item(Material mat, String name, List<String> lore) {
        return UpgradeGui.simple(mat, name, lore);
    }
}

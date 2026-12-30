package com.ch.upgrade;

import com.ch.rpgcore.equip.ItemType;
import com.ch.rpgcore.equip.WeaponType;
import com.ch.rpgcore.item.RpgItems;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.*;
import java.util.stream.Collectors;

/**
 * /강화                                       강화창
 * /강화관리                                   관리 GUI (아래 명령어도 그대로 쓸 수 있어요)
 *
 * /강화관리 단계 <단계|시작-끝> 확률 <%>
 * /강화관리 단계 <단계|시작-끝> 골드 <골드>
 * /강화관리 단계 <단계|시작-끝> 의지 <실패 횟수>   (0 = 없음)
 * /강화관리 단계 <단계|시작-끝> 레벨 <착용레벨 증가>
 * /강화관리 단계 <단계|시작-끝> 재료 <재료ID> <개수>   (0 = 빼기)
 * /강화관리 정보 [단계]
 * /강화관리 재료등록 <ID>      손에 든 아이템을 재료로 등록
 * /강화관리 재료목록 | 재료삭제 <ID> | 재료받기 <ID> [개수]
 * /강화관리 직업 <무기종류> <%>  1단계당 스탯 증가율
 * /강화관리 최대 <단계>
 * /강화관리 강화 <단계>        손에 든 무기를 그 단계로 바로 맞추기 (테스트용)
 * /강화관리 리로드
 */
public final class Commands implements TabExecutor {

    private static final List<String> SUBS = List.of("단계", "정보", "재료등록", "재료목록", "재료삭제", "재료받기",
            "직업", "최대", "강화", "지급", "장비적용", "장비갱신", "아이디", "리로드");
    private static final List<String> GIVE_KINDS = List.of("활", "검", "스태프", "힐링스태프",
            "투구", "흉갑", "레깅스", "부츠", "방어구세트");
    private static final List<String> FIELDS = List.of("확률", "골드", "의지", "레벨", "재료");

    private final CHUpgrade plugin;

    public Commands(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("강화")) {
            // /강화 → 강화하기 / 감정하기 고르기 · /강화 강화 · /강화 감정 은 바로
            if (sender instanceof Player p) {
                if (args.length > 0 && args[0].equals("감정")) plugin.openAppraise(p);
                else if (args.length > 0 && args[0].equals("강화")) plugin.open(p);
                else plugin.openForge(p);
            }
            else sender.sendMessage("플레이어만 쓸 수 있어요.");
            return true;
        }
        if (args.length == 0) {
            // 인자 없이 치면 관리 GUI
            if (sender instanceof Player p) plugin.openAdmin(p);
            else plugin.msg(sender, "&7/강화관리 " + String.join(" | ", SUBS));
            return true;
        }
        UpgradeConfig cfg = plugin.config();
        try {
            switch (args[0]) {
                case "단계" -> {
                    if (args.length < 4) {
                        plugin.msg(sender, "&7/강화관리 단계 <단계|시작-끝> <확률|골드|의지|레벨> <값>");
                        plugin.msg(sender, "&7/강화관리 단계 <단계|시작-끝> 재료 <재료ID> <개수>");
                        return true;
                    }
                    int[] range = range(args[1]);
                    for (int n = range[0]; n <= range[1]; n++) {
                        UpgradeConfig.Step s = cfg.step(n);
                        switch (args[2]) {
                            case "확률" -> s.chance = Math.max(0, Math.min(100, Double.parseDouble(args[3].replace("%", ""))));
                            case "골드" -> s.gold = Math.max(0, Double.parseDouble(args[3].replace(",", "")));
                            case "의지" -> s.pity = Math.max(0, Integer.parseInt(args[3]));
                            case "레벨" -> s.levelUp = Integer.parseInt(args[3]);
                            case "재료" -> {
                                if (args.length < 5) {
                                    plugin.msg(sender, "&7/강화관리 단계 " + args[1] + " 재료 <재료ID> <개수>");
                                    return true;
                                }
                                if (!cfg.materials().containsKey(args[3])) {
                                    plugin.msg(sender, "&c없는 재료예요: " + args[3] + " &7(/강화관리 재료목록)");
                                    return true;
                                }
                                int count = Integer.parseInt(args[4]);
                                if (count <= 0) s.materials.remove(args[3]);
                                else s.materials.put(args[3], count);
                            }
                            default -> {
                                plugin.msg(sender, "&c항목: " + String.join(", ", FIELDS));
                                return true;
                            }
                        }
                    }
                    cfg.save();
                    plugin.msg(sender, "&a" + args[1] + "단계 " + args[2] + " 변경 완료");
                    if (range[0] == range[1]) info(sender, range[0]);
                }
                case "정보" -> {
                    if (args.length >= 2) {
                        info(sender, Integer.parseInt(args[1]));
                    } else {
                        plugin.msg(sender, "&6최대 +" + cfg.maxLevel() + " &7| 직업별 1단계당: " + Arrays.stream(WeaponType.values())
                                .map(w -> w.korean() + " " + UpgradeGui.fmt(cfg.jobPercent(w)) + "%")
                                .collect(Collectors.joining(", ")));
                        for (int n = 1; n <= cfg.maxLevel(); n++) {
                            UpgradeConfig.Step s = cfg.stepOrNull(n);
                            if (s == null) continue;
                            sender.sendMessage(RpgItems.color(" &f+" + n + " &7확률 &e" + UpgradeGui.fmt(s.chance) + "% &7골드 &6"
                                    + UpgradeGui.money(s.gold) + " &7의지 &b" + s.pity + " &7레벨 +" + s.levelUp
                                    + (s.materials.isEmpty() ? "" : " &7재료 " + s.materials)));
                        }
                    }
                }
                case "재료등록" -> {
                    Player p = player(sender);
                    if (p == null) return true;
                    if (args.length < 2) {
                        plugin.msg(sender, "&7/강화관리 재료등록 <ID>  (손에 든 아이템)");
                        return true;
                    }
                    ItemStack hand = p.getInventory().getItemInMainHand();
                    if (hand.getType().isAir()) {
                        plugin.msg(sender, "&c손에 아이템을 들어 주세요.");
                        return true;
                    }
                    ItemStack one = hand.clone();
                    one.setAmount(1);
                    cfg.materials().put(args[1], one);
                    cfg.save();
                    plugin.msg(sender, "&a재료 &f" + args[1] + " &a등록 완료. 이제 &f/강화관리 단계 1-20 재료 " + args[1] + " 5");
                }
                case "재료목록" -> {
                    if (cfg.materials().isEmpty()) plugin.msg(sender, "&7등록한 재료가 없어요. /강화관리 재료등록 <ID>");
                    else plugin.msg(sender, "&6재료: &f" + String.join(", ", cfg.materials().keySet()));
                }
                case "재료삭제" -> {
                    if (args.length < 2 || cfg.materials().remove(args[1]) == null) {
                        plugin.msg(sender, "&c없는 재료예요.");
                        return true;
                    }
                    for (int n = 1; n <= cfg.maxLevel(); n++) {
                        UpgradeConfig.Step s = cfg.stepOrNull(n);
                        if (s != null) s.materials.remove(args[1]);
                    }
                    cfg.save();
                    plugin.msg(sender, "&e재료 " + args[1] + " 을(를) 지웠어요. (모든 단계에서 빠져요)");
                }
                case "재료받기" -> {
                    Player p = player(sender);
                    if (p == null) return true;
                    ItemStack mat = args.length >= 2 ? cfg.materials().get(args[1]) : null;
                    if (mat == null) {
                        plugin.msg(sender, "&c없는 재료예요. (/강화관리 재료목록)");
                        return true;
                    }
                    int amount = args.length >= 3 ? Math.max(1, Integer.parseInt(args[2])) : 64;
                    while (amount > 0) {
                        ItemStack give = mat.clone();
                        int n = Math.min(amount, give.getMaxStackSize());
                        give.setAmount(n);
                        p.getInventory().addItem(give).values().forEach(l -> p.getWorld().dropItemNaturally(p.getLocation(), l));
                        amount -= n;
                    }
                    plugin.msg(sender, "&a재료를 받았어요.");
                }
                case "직업" -> {
                    WeaponType w = args.length >= 3 ? WeaponType.parse(args[1]) : null;
                    if (w == null) {
                        plugin.msg(sender, "&7/강화관리 직업 <" + WeaponType.allKorean() + "> <1단계당 %>");
                        return true;
                    }
                    cfg.jobPercent(w, Double.parseDouble(args[2].replace("%", "")));
                    cfg.save();
                    plugin.msg(sender, "&a" + w.korean() + " 은(는) 1단계당 원래 스탯의 " + UpgradeGui.fmt(cfg.jobPercent(w)) + "% 올라가요.");
                }
                case "최대" -> {
                    cfg.maxLevel(Integer.parseInt(args[1]));
                    cfg.save();
                    plugin.msg(sender, "&a최대 강화를 +" + cfg.maxLevel() + " 로 정했어요.");
                }
                case "강화" -> {
                    Player p = player(sender);
                    if (p == null) return true;
                    int target = Integer.parseInt(args[1]);
                    ItemStack hand = p.getInventory().getItemInMainHand();
                    if (!plugin.service().upgradeable(hand)) {
                        plugin.msg(sender, "&cRPG 무기·방어구를 손에 들어 주세요.");
                        return true;
                    }
                    plugin.service().setLevelDirect(hand, Math.max(0, Math.min(cfg.maxLevel(), target)));
                    p.getInventory().setItemInMainHand(hand);
                    plugin.msg(sender, "&a손에 든 장비를 +" + RpgItems.getEnhance(hand) + " 로 맞췄어요.");
                }
                case "장비적용" -> {
                    // 손에 든 ItemsAdder 장비에 지금 설정을 바로 적용 (도장이 같아도 다시)
                    Player p = player(sender);
                    if (p == null) return true;
                    ItemStack hand = p.getInventory().getItemInMainHand().clone();
                    String id = plugin.auto().idOf(hand);
                    if (plugin.auto().apply(hand, true)) {
                        p.getInventory().setItemInMainHand(hand);
                        plugin.msg(sender, "&a적용했어요: &f" + id);
                    } else {
                        plugin.msg(sender, "&cconfig.yml items 에 없는 아이템이에요. &7(ID: " + (id == null ? "ItemsAdder 아이템 아님" : id) + ")");
                    }
                }
                case "지급" -> give(sender, args);
                case "장비갱신" -> {
                    int n = plugin.auto().scanAll(true);
                    plugin.msg(sender, "&a접속 중인 플레이어 장비 " + n + "개에 다시 적용했어요.");
                }
                case "아이디" -> {
                    Player p = player(sender);
                    if (p == null) return true;
                    String id = ItemsAdderHook.idOf(p.getInventory().getItemInMainHand());
                    plugin.msg(sender, id == null ? "&7손에 든 아이템은 ItemsAdder 아이템이 아니에요." : "&f" + id);
                }
                case "리로드" -> {
                    cfg.load();
                    plugin.service().hookEconomy();
                    int n = plugin.auto().scanAll(false);
                    plugin.msg(sender, "&a다시 불러왔어요. &7(바뀐 장비 " + n + "개 다시 적용)");
                }
                default -> plugin.msg(sender, "&7/강화관리 " + String.join(" | ", SUBS));
            }
        } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
            plugin.msg(sender, "&c숫자를 확인해 주세요.");
        }
        return true;
    }

    private void info(CommandSender to, int n) {
        UpgradeConfig.Step s = plugin.config().step(n);
        to.sendMessage(RpgItems.color("&6── +" + (n - 1) + " → +" + n + " ──"));
        to.sendMessage(RpgItems.color(" &7확률 &e" + UpgradeGui.fmt(s.chance) + "%  &7골드 &6" + UpgradeGui.money(s.gold)));
        to.sendMessage(RpgItems.color(" &7대장장이의 의지 &b" + (s.pity > 0 ? s.pity + "번 실패하면 확정" : "없음")
                + "  &7착용레벨 +" + s.levelUp));
        to.sendMessage(RpgItems.color(" &7재료 " + (s.materials.isEmpty() ? "없음" : s.materials.toString())));
    }

    private static int[] range(String text) {
        if (text.contains("-")) {
            String[] p = text.split("-", 2);
            int a = Integer.parseInt(p[0].trim()), b = Integer.parseInt(p[1].trim());
            return new int[]{Math.max(1, Math.min(a, b)), Math.max(1, Math.max(a, b))};
        }
        int n = Math.max(1, Integer.parseInt(text.trim()));
        return new int[]{n, n};
    }

    /**
     * /강화관리 지급 <플레이어> <등급> <종류> [강화]
     *   종류: 활 / 검 / 스태프 / 힐링스태프 / 투구 / 흉갑 / 레깅스 / 부츠 / 방어구세트
     */
    private void give(CommandSender sender, String[] args) {
        if (args.length < 4) {
            plugin.msg(sender, "&7/강화관리 지급 <플레이어> <등급> <종류> [강화]");
            plugin.msg(sender, "&7종류: " + String.join(" / ", GIVE_KINDS));
            return;
        }
        Player target = Bukkit.getPlayerExact(args[1]);
        if (target == null) {
            plugin.msg(sender, "&c접속 중인 플레이어가 아니에요: " + args[1]);
            return;
        }
        String tier = args[2];
        if (plugin.config().tier(tier) == null) {
            List<String> names = new ArrayList<>();
            for (UpgradeConfig.Tier t : plugin.config().tiers()) names.add(t.name);
            plugin.msg(sender, "&c등급을 확인해 주세요: " + String.join(" / ", names));
            return;
        }
        // 종류 (띄어 쓴 "힐링 스태프" 도 받아요) + 마지막 숫자 = 강화
        List<String> rest = new ArrayList<>(Arrays.asList(args).subList(3, args.length));
        int level = 0;
        if (rest.size() > 1 && rest.get(rest.size() - 1).matches("\\+?\\d+")) {
            level = Integer.parseInt(rest.remove(rest.size() - 1).replace("+", ""));
        }
        String kind = String.join("", rest);

        List<ItemType> armor = switch (kind) {
            case "투구", "모자", "헬멧" -> List.of(ItemType.HAT);
            case "흉갑", "상의", "갑옷" -> List.of(ItemType.TOP);
            case "레깅스", "하의", "바지" -> List.of(ItemType.BOTTOM);
            case "부츠", "신발" -> List.of(ItemType.SHOES);
            case "방어구세트", "방어구", "세트" -> List.of(ItemType.HAT, ItemType.TOP, ItemType.BOTTOM, ItemType.SHOES);
            default -> null;
        };
        WeaponType weapon = armor == null ? WeaponType.parse(kind) : null;
        if (armor == null && weapon == null) {
            plugin.msg(sender, "&c종류를 확인해 주세요: " + String.join(" / ", GIVE_KINDS));
            return;
        }

        List<UpgradeConfig.ItemDef> defs = new ArrayList<>();
        for (UpgradeConfig.ItemDef d : plugin.config().items().values()) {
            if (!tier.equals(d.tier)) continue;
            if (weapon != null && d.type == ItemType.WEAPON && d.weapon == weapon) defs.add(d);
            if (armor != null && armor.contains(d.type)) defs.add(d);
        }
        if (defs.isEmpty()) {
            plugin.msg(sender, "&cconfig.yml items 에 " + tier + " " + kind + " 가 없어요.");
            return;
        }
        if (weapon != null) defs = defs.subList(0, 1);
        defs.sort(Comparator.comparingInt(d -> d.type.ordinal()));

        int given = 0;
        for (UpgradeConfig.ItemDef d : defs) {
            ItemStack item = ItemsAdderHook.create(d.id);
            if (item == null) {
                plugin.msg(sender, "&cItemsAdder 에서 아이템을 만들 수 없어요: &f" + d.id);
                continue;
            }
            plugin.auto().apply(item, true);
            if (d.type == ItemType.WEAPON && level > 0) {
                plugin.service().setLevelDirect(item, Math.min(level, plugin.config().maxLevel()));
            }
            for (ItemStack left : target.getInventory().addItem(item).values()) {
                target.getWorld().dropItemNaturally(target.getLocation(), left);
            }
            given++;
        }
        if (given > 0) {
            String what = weapon != null
                    ? tier + "의 " + weapon.korean() + (level > 0 ? " +" + Math.min(level, plugin.config().maxLevel()) : "")
                    : tier + " 방어구 " + given + "개";
            plugin.msg(sender, "&a" + target.getName() + " 에게 " + what + " 지급했어요.");
            if (!sender.equals(target)) plugin.msg(target, "&a" + what + " 을(를) 받았어요.");
        }
    }

    private Player player(CommandSender s) {
        if (s instanceof Player p) return p;
        s.sendMessage("플레이어만 쓸 수 있어요.");
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (!command.getName().equals("강화관리")) return out;
        if (args.length == 1) out.addAll(SUBS);
        else if (args.length == 2 && args[0].equals("직업")) for (WeaponType w : WeaponType.values()) out.add(w.korean());
        else if (args.length == 2 && args[0].equals("지급")) for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        else if (args.length == 3 && args[0].equals("지급")) for (UpgradeConfig.Tier t : plugin.config().tiers()) out.add(t.name);
        else if (args.length == 4 && args[0].equals("지급")) out.addAll(GIVE_KINDS);
        else if (args.length == 5 && args[0].equals("지급")) out.addAll(List.of("0", "10", "15", "20"));
        else if (args.length == 2 && (args[0].equals("재료삭제") || args[0].equals("재료받기"))) out.addAll(plugin.config().materials().keySet());
        else if (args.length == 3 && args[0].equals("단계")) out.addAll(FIELDS);
        else if (args.length == 4 && args[0].equals("단계") && args[2].equals("재료")) out.addAll(plugin.config().materials().keySet());
        String last = args[args.length - 1];
        return out.stream().filter(s -> s.startsWith(last)).collect(Collectors.toList());
    }
}

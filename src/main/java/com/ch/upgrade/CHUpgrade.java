package com.ch.upgrade;

import com.ch.rpgcore.item.RpgItems;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** CH-upgrade: 무기 강화 (CH-RPGcore 필요). */
public final class CHUpgrade extends JavaPlugin {

    private UpgradeConfig config;
    private UpgradeService service;
    private ChatInput chat;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        config = new UpgradeConfig(this);
        config.load();
        service = new UpgradeService(this);
        appraise = new com.ch.upgrade.appraise.AppraiseService(this);
        // Vault 경제는 다른 플러그인이 다 켜진 뒤 연결
        Bukkit.getScheduler().runTask(this, () -> {
            service.hookEconomy();
            getLogger().info(service.hasEconomy() ? "Vault 경제 연결 완료" : "Vault 경제 없음 - 골드는 쓰지 않아요.");
        });

        chat = new ChatInput(this);
        getServer().getPluginManager().registerEvents(new UpgradeListener(this), this);
        getServer().getPluginManager().registerEvents(new AdminListener(this), this);
        getServer().getPluginManager().registerEvents(new com.ch.upgrade.appraise.AppraiseListener(this), this);
        auto = new AutoEquip(this);
        getServer().getPluginManager().registerEvents(auto, this);
        getServer().getPluginManager().registerEvents(chat, this);
        Commands cmd = new Commands(this);
        for (String n : new String[]{"강화", "강화관리"}) {
            PluginCommand pc = getCommand(n);
            if (pc != null) {
                pc.setExecutor(cmd);
                pc.setTabCompleter(cmd);
            }
        }
        getLogger().info("CH-upgrade 켜짐 (최대 +" + config.maxLevel() + ", 재료 " + config.materials().size()
                + "개, 자동 장비 " + config.items().size() + "개)");
    }

    @Override
    public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            Object h = p.getOpenInventory().getTopInventory().getHolder();
            if (h instanceof UpgradeGui || h instanceof AdminGui || h instanceof com.ch.upgrade.appraise.AppraiseGui
                    || h instanceof com.ch.upgrade.appraise.ForgeGui) p.closeInventory();
        }
    }

    public UpgradeConfig config() { return config; }
    public UpgradeService service() { return service; }
    private com.ch.upgrade.appraise.AppraiseService appraise;
    public com.ch.upgrade.appraise.AppraiseService appraise() { return appraise; }

    /** 대장장이: 강화하기 / 감정하기 고르기 */
    public void openForge(Player p) {
        if (com.ch.rpgcore.CHRPGCore.get().clientChannel().isModded(p))
            com.ch.rpgcore.CHRPGCore.get().clientChannel().send(p, "open_gui|forge");
        p.openInventory(new com.ch.upgrade.appraise.ForgeGui(p).getInventory());
    }

    public void openAppraise(Player p) {
        if (config.autoApply()) auto.scan(p, false);
        if (com.ch.rpgcore.CHRPGCore.get().clientChannel().isModded(p))
            com.ch.rpgcore.CHRPGCore.get().clientChannel().send(p, "open_gui|appraise");
        p.openInventory(new com.ch.upgrade.appraise.AppraiseGui(this, p).getInventory());
    }
    public ChatInput chat() { return chat; }
    private AutoEquip auto;
    public AutoEquip auto() { return auto; }

    public void openAdmin(Player p) {
        p.openInventory(new AdminGui(this, AdminGui.Page.MAIN, 0).getInventory());
    }

    public void open(Player p) {
        // ItemsAdder 장비를 먼저 RPG 장비로 (강화 목록에 나오게)
        if (config.autoApply()) auto.scan(p, false);
        // 클라 모드 사용자: 바로 다음 상자를 강화 화면으로 그려 달라고 알려요
        if (com.ch.rpgcore.CHRPGCore.get().clientChannel().isModded(p)) {
            com.ch.rpgcore.CHRPGCore.get().clientChannel().send(p, "open_gui|upgrade");
        }
        p.openInventory(new UpgradeGui(this, p).getInventory());
    }

    public void msg(CommandSender to, String text) {
        to.sendMessage(RpgItems.color("&6[강화] &f" + text));
    }

    public void actionBar(Player p, String text) {
        p.sendActionBar(RpgItems.color(text));
    }
}

package com.ch.upgrade;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** GUI 에서 숫자·이름을 채팅으로 입력받기. "취소" 면 그냥 돌아가요. */
public final class ChatInput implements Listener {

    private record Pending(Consumer<String> onInput, Runnable reopen, long until) {}

    private final CHUpgrade plugin;
    private final Map<UUID, Pending> pending = new HashMap<>();

    public ChatInput(CHUpgrade plugin) {
        this.plugin = plugin;
    }

    /** 창을 닫고 채팅 입력을 기다려요. 입력 후 onInput 실행 -> reopen. */
    public void ask(Player p, String prompt, Consumer<String> onInput, Runnable reopen) {
        pending.put(p.getUniqueId(), new Pending(onInput, reopen, System.currentTimeMillis() + 60_000));
        p.closeInventory();
        plugin.msg(p, prompt);
        plugin.msg(p, "&8채팅에 입력하세요. (취소: &f취소&8, 60초)");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Pending pd = pending.get(e.getPlayer().getUniqueId());
        if (pd == null) return;
        e.setCancelled(true);
        pending.remove(e.getPlayer().getUniqueId());
        if (System.currentTimeMillis() > pd.until()) return;
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            if (!text.equals("취소")) {
                try {
                    pd.onInput().accept(text);
                } catch (NumberFormatException ex) {
                    plugin.msg(p, "&c숫자로 입력해 주세요.");
                }
            }
            pd.reopen().run();
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        pending.remove(e.getPlayer().getUniqueId());
    }
}

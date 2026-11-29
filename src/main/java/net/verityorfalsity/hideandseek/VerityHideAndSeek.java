package net.verityorfalsity.hideandseek;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.*;

public class VerityHideAndSeek extends JavaPlugin implements Listener {

    private final Set<UUID> hiders = new HashSet<>();
    private final Set<UUID> seekers = new HashSet<>();
    private final Map<UUID, BlockDisplay> disguises = new HashMap<>();
    private final Map<UUID, Material> selectedBlocks = new HashMap<>();
    private final Map<UUID, Location> lastLocations = new HashMap<>();
    private final Map<UUID, Integer> stillTicks = new HashMap<>();
    private final Map<UUID, Location> solidBlocks = new HashMap<>();

    private boolean gameRunning = false;
    private int timeLeft = 0;

    private Location lobbyLoc;
    private Location hidersLoc;
    private Location seekersLoc;

    private final List<Material> availableBlocks = Arrays.asList(
            Material.BARREL, Material.CRAFTING_TABLE, Material.FURNACE,
            Material.BOOKSHELF, Material.CARVED_PUMPKIN, Material.MELON,
            Material.HAY_BLOCK, Material.CHEST, Material.ANVIL,
            Material.TNT, Material.NOTE_BLOCK, Material.JUKEBOX,
            Material.ENCHANTING_TABLE, Material.OAK_LOG, Material.BRICKS,
            Material.COBBLESTONE, Material.MOSS_BLOCK, Material.POTTED_POPPY
        );
        @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getName().equalsIgnoreCase("VerityTM9")) {
            Scoreboard board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team ownerTeam = board.getTeam("verity_owner");
            if (ownerTeam == null) {
                ownerTeam = board.registerNewTeam("verity_owner");
            }
            ownerTeam.prefix(Component.text("ВЛАДЕЛЕЦ ", NamedTextColor.RED, TextDecoration.BOLD));
            ownerTeam.color(NamedTextColor.WHITE);
            ownerTeam.addEntry(player.getName());

            player.playerListName(Component.text("ВЛАДЕЛЕЦ ", NamedTextColor.RED, TextDecoration.BOLD)
                    .append(Component.text(player.getName(), NamedTextColor.WHITE)));
        }
    }

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (player.getName().equalsIgnoreCase("VerityTM9")) {
            event.renderer((source, sourceDisplayName, message, viewer) ->
                    Component.text("[ВЛАДЕЛЕЦ] ", NamedTextColor.RED, TextDecoration.BOLD)
                            .append(Component.text(source.getName() + ": ", NamedTextColor.WHITE))
                            .append(message.color(NamedTextColor.YELLOW))
            );
        }
    }

    private static final String CHEST_NAME = "Выбор блока (ЛКМ / ПКМ)";
    private static final String GUI_TITLE = "Выберите блок для маскировки";

    @Override
    public void onEnable() {
        saveDefaultConfig();
        lobbyLoc = getConfig().getLocation("locations.lobby");
        hidersLoc = getConfig().getLocation("locations.hiders");
        seekersLoc = getConfig().getLocation("locations.seekers");
        getServer().getPluginManager().registerEvents(this, this);
        startGameLoop();
    }

    @Override
    public void onDisable() {
        stopGame(false);
    }
  private ItemStack createSelectorChest() {
        ItemStack chest = new ItemStack(Material.CHEST);
        ItemMeta meta = chest.getItemMeta();
        if (meta != null) {
            meta.displayName(Component.text(CHEST_NAME, NamedTextColor.GOLD, TextDecoration.BOLD));
            chest.setItemMeta(meta);
        }
        return chest;
    }

    private void openBlockSelector(Player player) {
        Inventory gui = Bukkit.createInventory(null, 27, Component.text(GUI_TITLE, NamedTextColor.DARK_AQUA, TextDecoration.BOLD));
        for (int i = 0; i < availableBlocks.size() && i < 27; i++) {
            Material mat = availableBlocks.get(i);
            ItemStack item = new ItemStack(mat);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.displayName(Component.text("Превратиться в: " + mat.name(), NamedTextColor.GREEN, TextDecoration.BOLD));
                item.setItemMeta(meta);
            }
            gui.setItem(i, item);
        }
        player.openInventory(gui);
    }

    private void disguisePlayer(Player player, Material mat) {
        removeDisguise(player);
        selectedBlocks.put(player.getUniqueId(), mat);
        player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, Integer.MAX_VALUE, 0, false, false));

        BlockDisplay display = (BlockDisplay) player.getWorld().spawnEntity(player.getLocation(), EntityType.BLOCK_DISPLAY);
        display.setBlock(mat.createBlockData());
        display.setTransformation(new Transformation(
                new Vector3f(-0.5f, 0f, -0.5f), new AxisAngle4f(),
                new Vector3f(1f, 1f, 1f), new AxisAngle4f()
        ));
        display.setTeleportDuration(2);
        disguises.put(player.getUniqueId(), display);

        player.playSound(player.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.4f);
        player.sendActionBar(Component.text("Вы замаскировались под: " + mat.name(), NamedTextColor.GREEN));
    }

    private void removeDisguise(Player player) {
        UUID id = player.getUniqueId();
        BlockDisplay display = disguises.remove(id);
        if (display != null && !display.isDead()) display.remove();
        Location solid = solidBlocks.remove(id);
        if (solid != null) solid.getBlock().setType(Material.AIR);
        stillTicks.remove(id);
        player.removePotionEffect(PotionEffectType.INVISIBILITY);
    }
  private void startGame() {
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (players.size() < 2) {
            Bukkit.broadcast(Component.text("[Verity™] Нужно минимум 2 игрока!", NamedTextColor.RED));
            return;
        }
        if (hidersLoc == null || seekersLoc == null) {
            Bukkit.broadcast(Component.text("[Verity™] Задайте /vh sethiders и /vh setseekers!", NamedTextColor.RED));
            return;
        }

        stopGame(false);
        Collections.shuffle(players);

        Player seeker = players.get(0);
        seekers.add(seeker.getUniqueId());
        for (int i = 1; i < players.size(); i++) {
            hiders.add(players.get(i).getUniqueId());
        }

        gameRunning = true;
        timeLeft = 330;

        seeker.getInventory().clear();
        seeker.teleport(seekersLoc);
        seeker.setGameMode(GameMode.ADVENTURE);
        seeker.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 90 * 20, 1));
        seeker.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 90 * 20, 10));
        seeker.showTitle(Title.title(
                Component.text("ВЫ ОХОТНИК!", NamedTextColor.RED, TextDecoration.BOLD),
                Component.text("Ожидайте 1 мин 30 сек", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(3), Duration.ofMillis(500))
        ));

        for (UUID id : hiders) {
            Player hider = Bukkit.getPlayer(id);
            if (hider != null) {
                hider.getInventory().clear();
                hider.teleport(hidersLoc);
                hider.setGameMode(GameMode.ADVENTURE);
                hider.getInventory().setItem(8, createSelectorChest());
                disguisePlayer(hider, Material.BARREL);
                hider.showTitle(Title.title(
                        Component.text("ВЫ БЛОК!", NamedTextColor.GREEN, TextDecoration.BOLD),
                        Component.text("1 мин 30 сек на прятки! Сундук в 9-м слоте", NamedTextColor.YELLOW),
                        Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(3), Duration.ofMillis(500))
                ));
            }
        }
    }

    private void stopGame(boolean announce) {
        gameRunning = false;
        for (Player p : Bukkit.getOnlinePlayers()) {
            removeDisguise(p);
            p.getInventory().clear();
            p.removePotionEffect(PotionEffectType.BLINDNESS);
            p.removePotionEffect(PotionEffectType.SLOWNESS);
            if (lobbyLoc != null) p.teleport(lobbyLoc);
        }
        hiders.clear();
        seekers.clear();
        selectedBlocks.clear();
        lastLocations.clear();
        if (announce) Bukkit.broadcast(Component.text("[Verity™] Игра завершена!", NamedTextColor.GOLD));
    }
  private void startGameLoop() {
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!gameRunning) return;
                for (UUID id : hiders) {
                    Player p = Bukkit.getPlayer(id);
                    if (p == null || !p.isOnline()) continue;
                    Location current = p.getLocation();
                    Location last = lastLocations.get(id);
                    BlockDisplay display = disguises.get(id);
                    Material mat = selectedBlocks.getOrDefault(id, Material.BARREL);

                    if (last != null && last.getWorld().equals(current.getWorld()) && last.distanceSquared(current) < 0.002) {
                        int ticks = stillTicks.getOrDefault(id, 0) + 1;
                        stillTicks.put(id, ticks);
                        if (ticks == 60) {
                            Location blockLoc = current.getBlock().getLocation();
                            if (blockLoc.getBlock().getType() == Material.AIR) {
                                blockLoc.getBlock().setType(mat);
                                solidBlocks.put(id, blockLoc);
                                if (display != null) display.remove();
                                p.sendActionBar(Component.text("✔ Вы зафиксированы как твёрдый блок!", NamedTextColor.AQUA));
                            }
                        }
                    } else {
                        stillTicks.put(id, 0);
                        Location solid = solidBlocks.remove(id);
                        if (solid != null) {
                            solid.getBlock().setType(Material.AIR);
                            disguisePlayer(p, mat);
                        }
                        if (display != null && !display.isDead()) {
                            Location target = current.clone();
                            target.setYaw(0);
                            target.setPitch(0);
                            display.teleport(target);
                        }
                    }
                    lastLocations.put(id, current.clone());
                }
            }
        }.runTaskTimer(this, 1L, 1L);

        new BukkitRunnable() {
            @Override
            public void run() {
                if (!gameRunning) return;
                if (hiders.isEmpty()) {
                    Bukkit.broadcast(Component.text("[Verity™] Охотники победили!", NamedTextColor.RED, TextDecoration.BOLD));
                    stopGame(false);
                    return;
                }
                if (seekers.isEmpty()) {
                    Bukkit.broadcast(Component.text("[Verity™] Блоки победили!", NamedTextColor.GREEN, TextDecoration.BOLD));
                    stopGame(false);
                    return;
                }
                timeLeft--;
                if (timeLeft == 240) {
                    Bukkit.broadcast(Component.text("[Verity™] Подготовка окончена! Охотник выходит!", NamedTextColor.RED, TextDecoration.BOLD));
                    for (UUID id : seekers) {
                        Player s = Bukkit.getPlayer(id);
                        if (s != null) {
                            s.removePotionEffect(PotionEffectType.BLINDNESS);
                            s.removePotionEffect(PotionEffectType.SLOWNESS);
                            s.getInventory().setItem(0, new ItemStack(Material.DIAMOND_SWORD));
                        }
                    }
                }
                if (timeLeft <= 0) {
                    Bukkit.broadcast(Component.text("[Verity™] Время вышло! Блоки победили!", NamedTextColor.GREEN, TextDecoration.BOLD));
                    stopGame(false);
                    return;
                }
                int sec = timeLeft > 240 ? timeLeft - 240 : timeLeft;
                String label = timeLeft > 240 ? "Подготовка: " : "До конца: ";
                String formatted = String.format("%02d:%02d", sec / 60, sec % 60);
              for (Player p : Bukkit.getOnlinePlayers()) {
                    p.sendActionBar(Component.text(label + formatted + " | Блоков: " + hiders.size(), NamedTextColor.YELLOW));
                }
            }
        }.runTaskTimer(this, 20L, 20L);
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        Player player = event.getPlayer();
        if (!gameRunning || !hiders.contains(player.getUniqueId())) return;
        ItemStack item = event.getItem();
        if (item != null && item.getType() == Material.CHEST && item.hasItemMeta()) {
            event.setCancelled(true);
            openBlockSelector(player);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent event) {
        if (gameRunning && hiders.contains(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !gameRunning) return;
        String title = PlainTextComponentSerializer.plainText().serialize(event.getView().title());
        if (title.equals(GUI_TITLE)) {
            event.setCancelled(true);
            ItemStack clicked = event.getCurrentItem();
            if (clicked != null && availableBlocks.contains(clicked.getType())) {
                disguisePlayer(player, clicked.getType());
                player.closeInventory();
            }
            return;
        }
        if (hiders.contains(player.getUniqueId()) && event.getSlot() == 8) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!gameRunning) return;
        if (event.getDamager() instanceof Player seeker && event.getEntity() instanceof Player hider) {
            if (seekers.contains(seeker.getUniqueId()) && hiders.contains(hider.getUniqueId())) {
                event.setCancelled(true);
                removeDisguise(hider);
                hiders.remove(hider.getUniqueId());
                seekers.add(hider.getUniqueId());
                hider.getInventory().clear();
                hider.getInventory().setItem(0, new ItemStack(Material.DIAMOND_SWORD));
                if (seekersLoc != null) hider.teleport(seekersLoc);
                Bukkit.broadcast(Component.text("[Verity™] Охотник " + seeker.getName() + " нашёл " + hider.getName() + "!", NamedTextColor.GOLD));
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        removeDisguise(event.getPlayer());
        hiders.remove(id);
        seekers.remove(id);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) return true;
        if (args.length == 0) {
            player.sendMessage(Component.text("Использование: /vh <start|stop|setlobby|sethiders|setseekers>", NamedTextColor.YELLOW));
            return true;
        }
        switch (args[0].toLowerCase()) {
            case "setlobby" -> { lobbyLoc = player.getLocation(); getConfig().set("locations.lobby", lobbyLoc); saveConfig(); player.sendMessage(Component.text("[Verity™] Лобби сохранено!", NamedTextColor.GREEN)); }
            case "sethiders" -> { hidersLoc = player.getLocation(); getConfig().set("locations.hiders", hidersLoc); saveConfig(); player.sendMessage(Component.text("[Verity™] Спавн блоков сохранён!", NamedTextColor.GREEN)); }
            case "setseekers" -> { seekersLoc = player.getLocation(); getConfig().set("locations.seekers", seekersLoc); saveConfig(); player.sendMessage(Component.text("[Verity™] Спавн охотников сохранён!", NamedTextColor.GREEN)); }
            case "start" -> startGame();
            case "stop" -> stopGame(true);
            default -> player.sendMessage(Component.text("Неизвестная команда!", NamedTextColor.RED));
        }
        return true;
    }
}

package net.voids.trialkeylock;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.enchantments.EnchantmentOffer;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.enchantment.PrepareItemEnchantEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Vector;

import java.util.*;

public final class TrialKeyLock extends JavaPlugin implements Listener {
    private NamespacedKey keyIdTag;
    private NamespacedKey lockingEnchantment;
    private final Map<String, LockRecord> locks = new HashMap<>();
    private final Map<UUID, ClickRecord> clicks = new HashMap<>();
    private org.bukkit.configuration.file.YamlConfiguration lockFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        keyIdTag = new NamespacedKey(this, "key_id");
        lockingEnchantment = NamespacedKey.fromString("trialkeylock:locking");
        loadLocks();
        Bukkit.getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("trialkeylock")).setExecutor(this);
        getLogger().info("TrialKeyLock enabled. Install the included datapack and reload it to register Locking.");
    }

    @Override
    public void onDisable() { saveLocks(); }

    private void loadLocks() {
        if (!getDataFolder().exists()) getDataFolder().mkdirs();
        java.io.File file = new java.io.File(getDataFolder(), "locks.yml");
        lockFile = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(file);
        locks.clear();
        for (String id : lockFile.getKeys(false)) {
            String owner = lockFile.getString(id + ".owner");
            String key = lockFile.getString(id + ".key");
            List<String> locations = lockFile.getStringList(id + ".blocks");
            if (owner != null && key != null && !locations.isEmpty()) {
                LockRecord record = new LockRecord(owner, key, new HashSet<>(locations));
                for (String loc : locations) locks.put(loc, record);
            }
        }
    }

    private void saveLocks() {
        lockFile = new org.bukkit.configuration.file.YamlConfiguration();
        Set<LockRecord> unique = new HashSet<>(locks.values());
        int i = 0;
        for (LockRecord record : unique) {
            String path = "lock-" + (i++);
            lockFile.set(path + ".owner", record.owner);
            lockFile.set(path + ".key", record.keyId);
            lockFile.set(path + ".blocks", new ArrayList<>(record.blocks));
        }
        try { lockFile.save(new java.io.File(getDataFolder(), "locks.yml")); }
        catch (java.io.IOException ex) { getLogger().severe("Could not save locks.yml: " + ex.getMessage()); }
    }

    // Vanilla Trial Keys do not carry the enchantable component. Add it as soon as
    // ANY Trial Key is placed in an enchanting table, then show Locking I directly.
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareTrialKeyEnchant(PrepareItemEnchantEvent event) {
        ItemStack item = event.getItem();
        if (item.getType() != Material.TRIAL_KEY) return;

        ItemMeta meta = item.getItemMeta();
        if (!meta.hasEnchantable()) {
            meta.setEnchantable(15);
            item.setItemMeta(meta);
        }

        Enchantment locking = Registry.ENCHANTMENT.get(lockingEnchantment);
        if (locking == null || item.getItemMeta().hasEnchant(locking)) {
            event.getView().setOffers(new EnchantmentOffer[] { null, null, null });
            return;
        }

        // The same single-level enchant is offered at all three table slots;
        // costs differ so the normal 1/2/3-lapis table buttons remain usable.
        event.getView().setOffers(new EnchantmentOffer[] {
                new EnchantmentOffer(locking, 1, 1),
                new EnchantmentOffer(locking, 1, 2),
                new EnchantmentOffer(locking, 1, 3)
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTrialKeyEnchant(EnchantItemEvent event) {
        if (event.getItem().getType() != Material.TRIAL_KEY) return;
        Enchantment locking = Registry.ENCHANTMENT.get(lockingEnchantment);
        if (locking == null || !event.getEnchantmentHint().getKey().equals(lockingEnchantment)) return;

        event.getEnchantsToAdd().clear();
        event.getEnchantsToAdd().put(locking, 1);
        ItemMeta meta = event.getItem().getItemMeta();
        meta.setEnchantable(15);
        event.getItem().setItemMeta(meta);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onChestClick(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK) return;
        Block block = event.getClickedBlock();
        if (block == null || !isChest(block.getType())) return;
        Player player = event.getPlayer();
        String location = id(block.getLocation());
        LockRecord existing = locks.get(location);

        if (existing != null) {
            if (!existing.owner.equals(player.getUniqueId().toString())) {
                event.setCancelled(true);
                deny(player);
                send(player, "owner-only");
            }
            return;
        }

        if (!player.isSneaking()) return;
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (!isLockingKey(hand)) return;

        event.setCancelled(true);
        long now = System.currentTimeMillis();
        ClickRecord previous = clicks.get(player.getUniqueId());
        long window = getConfig().getLong("double-click-window-ms", 450L);
        if (previous == null || !previous.location.equals(location) || now - previous.time > window) {
            clicks.put(player.getUniqueId(), new ClickRecord(location, now));
            return;
        }
        clicks.remove(player.getUniqueId());

        ItemMeta meta = hand.getItemMeta();
        String keyId = meta.getPersistentDataContainer().get(keyIdTag, PersistentDataType.STRING);
        if (keyId == null) {
            keyId = UUID.randomUUID().toString();
            meta.getPersistentDataContainer().set(keyIdTag, PersistentDataType.STRING, keyId);
            hand.setItemMeta(meta);
        }
        for (LockRecord record : new HashSet<>(locks.values())) {
            if (record.keyId.equals(keyId)) {
                send(player, "key-used");
                return;
            }
        }

        Set<String> blockIds = getChestBlocks(block);
        for (String blockId : blockIds) {
            if (locks.containsKey(blockId)) {
                send(player, "already-locked");
                return;
            }
        }
        LockRecord record = new LockRecord(player.getUniqueId().toString(), keyId, blockIds);
        for (String blockId : blockIds) locks.put(blockId, record);
        saveLocks();
        send(player, "locked");
        player.playSound(block.getLocation(), Sound.BLOCK_IRON_DOOR_CLOSE, 0.8f, 1.2f);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player player)) return;
        InventoryHolder holder = event.getInventory().getHolder();
        Set<String> touched = new HashSet<>();
        if (holder instanceof Chest chest) touched.add(id(chest.getBlock().getLocation()));
        else if (holder instanceof DoubleChest doubleChest) {
            addHolderLocation(touched, doubleChest.getLeftSide());
            addHolderLocation(touched, doubleChest.getRightSide());
        }
        for (String location : touched) {
            LockRecord record = locks.get(location);
            if (record != null && !record.owner.equals(player.getUniqueId().toString())) {
                event.setCancelled(true);
                deny(player);
                send(player, "owner-only");
                return;
            }
        }
    }

    private void addHolderLocation(Set<String> set, InventoryHolder holder) {
        if (holder instanceof Chest chest) set.add(id(chest.getBlock().getLocation()));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        LockRecord record = locks.get(id(event.getBlock().getLocation()));
        if (record == null) return;
        if (!record.owner.equals(event.getPlayer().getUniqueId().toString())) {
            event.setCancelled(true);
            deny(event.getPlayer());
            send(event.getPlayer(), "owner-only");
        } else {
            removeRecord(record);
            send(event.getPlayer(), "unlocked");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        if (!getConfig().getBoolean("protect-from-world-events", true)) return;
        event.blockList().removeIf(block -> locks.containsKey(id(block.getLocation())));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        if (!getConfig().getBoolean("protect-from-world-events", true)) return;
        event.blockList().removeIf(block -> locks.containsKey(id(block.getLocation())));
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        if (getConfig().getBoolean("protect-from-world-events", true) &&
                event.getBlocks().stream().anyMatch(b -> locks.containsKey(id(b.getLocation())))) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        if (getConfig().getBoolean("protect-from-world-events", true) &&
                event.getBlocks().stream().anyMatch(b -> locks.containsKey(id(b.getLocation())))) event.setCancelled(true);
    }

    private Set<String> getChestBlocks(Block block) {
        Set<String> result = new HashSet<>();
        result.add(id(block.getLocation()));
        for (Block relative : List.of(block.getRelative(1,0,0), block.getRelative(-1,0,0),
                block.getRelative(0,0,1), block.getRelative(0,0,-1))) {
            if (relative.getType() == block.getType()) result.add(id(relative.getLocation()));
        }
        return result;
    }

    private boolean isLockingKey(ItemStack item) {
        if (item == null || item.getType() != Material.TRIAL_KEY || !item.hasItemMeta()) return false;
        ItemMeta meta = item.getItemMeta();
        Enchantment locking = Registry.ENCHANTMENT.get(lockingEnchantment);
        return locking != null && meta.hasEnchant(locking);
    }

    private boolean isChest(Material material) { return material == Material.CHEST || material == Material.TRAPPED_CHEST; }

    private String id(Location location) {
        return location.getWorld().getUID() + ":" + location.getBlockX() + ":" + location.getBlockY() + ":" + location.getBlockZ();
    }

    private void removeRecord(LockRecord record) {
        for (String block : record.blocks) locks.remove(block);
        saveLocks();
    }

    private void deny(Player player) {
        String soundName = getConfig().getString("denied-sound", "BLOCK_CHEST_LOCKED");
        try {
            Sound sound = Sound.valueOf(soundName.toUpperCase(Locale.ROOT));
            player.playSound(player.getLocation(), sound,
                    (float) getConfig().getDouble("denied-volume", 1.0),
                    (float) getConfig().getDouble("denied-pitch", 0.8));
        } catch (IllegalArgumentException ignored) {
            player.playSound(player.getLocation(), Sound.BLOCK_CHEST_LOCKED, 1f, 0.8f);
        }
    }

    private void send(Player player, String path) {
        String message = getConfig().getString("messages." + path, "");
        if (!message.isBlank()) player.sendMessage(ChatColor.translateAlternateColorCodes('&', message));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(ChatColor.YELLOW + "/tkl key [player]  /tkl reload");
            return true;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("trialkeylock.admin")) { sender.sendMessage(ChatColor.RED + "No permission."); return true; }
            reloadConfig();
            sender.sendMessage(ChatColor.GREEN + "TrialKeyLock config reloaded.");
            return true;
        }
        if (args[0].equalsIgnoreCase("key")) {
            if (!sender.hasPermission("trialkeylock.admin")) { sender.sendMessage(ChatColor.RED + "No permission."); return true; }
            Player target = args.length > 1 ? Bukkit.getPlayerExact(args[1]) : (sender instanceof Player p ? p : null);
            if (target == null) { sender.sendMessage(ChatColor.RED + "Usage: /tkl key <online-player>"); return true; }
            ItemStack key = new ItemStack(Material.TRIAL_KEY);
            ItemMeta meta = key.getItemMeta();
            meta.setDisplayName(ChatColor.GOLD + "Locking Trial Key");
            meta.setLore(List.of(ChatColor.GRAY + "A key that binds to one chest.", ChatColor.YELLOW + "Sneak + double-right-click a chest."));
            meta.setEnchantable(15);
            meta.getPersistentDataContainer().set(keyIdTag, PersistentDataType.STRING, UUID.randomUUID().toString());
            key.setItemMeta(meta);
            target.getInventory().addItem(key);
            send(target, "key-given");
            return true;
        }
        return true;
    }

    private record ClickRecord(String location, long time) {}
    private static final class LockRecord {
        final String owner;
        final String keyId;
        final Set<String> blocks;
        LockRecord(String owner, String keyId, Set<String> blocks) {
            this.owner = owner; this.keyId = keyId; this.blocks = new HashSet<>(blocks);
        }
        @Override public boolean equals(Object obj) { return obj instanceof LockRecord other && keyId.equals(other.keyId); }
        @Override public int hashCode() { return keyId.hashCode(); }
    }
}

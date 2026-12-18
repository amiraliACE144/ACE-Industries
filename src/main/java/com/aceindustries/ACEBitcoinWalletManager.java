package com.aceindustries;

import io.github.thebusybiscuit.slimefun5.api.items.SlimefunItem;
import org.bukkit.ChatColor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.math.BigInteger;
import java.text.NumberFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent, unlimited-balance in-game Bitcoin wallet.
 * The crafted Slimefun Wallet item is the access key; balances are stored per player UUID.
 * Physical Bitcoin tokens can be deposited into or withdrawn from the account.
 */
public final class ACEBitcoinWalletManager implements CommandExecutor {

    private static final String CURRENCY = "bitcoin";
    private static final BigInteger ZERO = BigInteger.ZERO;

    private final JavaPlugin plugin;
    private final SlimefunItem walletItem;
    private final SlimefunItem bitcoinItem;
    private final File balanceFile;
    private final Map<UUID, BigInteger> balances = new LinkedHashMap<>();

    public ACEBitcoinWalletManager(JavaPlugin plugin, SlimefunItem walletItem, SlimefunItem bitcoinItem) {
        this.plugin = plugin;
        this.walletItem = walletItem;
        this.bitcoinItem = bitcoinItem;
        this.balanceFile = new File(plugin.getDataFolder(), "wallet-balances.yml");
        loadBalances();
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("The Bitcoin Wallet can only be used by a player.");
            return true;
        }
        if (!hasWallet(player)) {
            player.sendMessage(ChatColor.RED + "You need a crafted Bitcoin Wallet in your inventory to access your account.");
            return true;
        }
        if (args.length == 0 || "help".equalsIgnoreCase(args[0])) {
            sendHelp(player);
            return true;
        }

        String action = args[0].toLowerCase(Locale.ROOT);
        switch (action) {
            case "balance", "bal" -> showBalance(player);
            case "deposit" -> deposit(player, args);
            case "withdraw" -> withdraw(player, args);
            case "pay", "transfer" -> transfer(player, args);
            default -> sendHelp(player);
        }
        return true;
    }

    private void sendHelp(Player player) {
        player.sendMessage(ChatColor.LIGHT_PURPLE + "Bitcoin Wallet " + ChatColor.DARK_GRAY + "» "
                + ChatColor.GRAY + "Unlimited persistent account storage");
        player.sendMessage(ChatColor.AQUA + "/walletname balance");
        player.sendMessage(ChatColor.AQUA + "/walletname deposit <amount> bitcoin");
        player.sendMessage(ChatColor.AQUA + "/walletname withdraw <amount> bitcoin");
        player.sendMessage(ChatColor.AQUA + "/walletname pay <player> <amount> bitcoin");
        player.sendMessage(ChatColor.GRAY + "Shortcut: /wallet or /btcwallet");
    }

    private void showBalance(Player player) {
        BigInteger balance = balance(player.getUniqueId());
        player.sendMessage(ChatColor.LIGHT_PURPLE + "Bitcoin Wallet " + ChatColor.DARK_GRAY + "» "
                + ChatColor.WHITE + format(balance) + ChatColor.LIGHT_PURPLE + " BTC");
        player.sendMessage(ChatColor.GRAY + "Storage capacity: " + ChatColor.GREEN + "Unlimited");
    }

    private void deposit(Player player, String[] args) {
        if (args.length != 3 || !isBitcoin(args[2])) {
            player.sendMessage(ChatColor.RED + "Usage: /wallet deposit <amount> bitcoin");
            return;
        }
        BigInteger amount = parseAmount(player, args[1]);
        if (amount == null) return;
        int physicalAmount = toInventoryAmount(player, amount);
        if (physicalAmount < 1) return;
        if (countBitcoinItems(player) < physicalAmount) {
            player.sendMessage(ChatColor.RED + "You do not have " + format(amount) + " Bitcoin tokens in your inventory.");
            return;
        }

        ItemStack[] inventoryBefore = cloneStorage(player);
        if (!removeBitcoinItems(player, physicalAmount)) {
            player.getInventory().setStorageContents(inventoryBefore);
            player.sendMessage(ChatColor.RED + "The Bitcoin tokens could not be collected safely. Nothing was deposited.");
            return;
        }
        BigInteger previous = balance(player.getUniqueId());
        balances.put(player.getUniqueId(), previous.add(amount));
        if (!saveBalances()) {
            balances.put(player.getUniqueId(), previous);
            player.getInventory().setStorageContents(inventoryBefore);
            player.sendMessage(ChatColor.RED + "Wallet storage failed. Your physical Bitcoin tokens were returned.");
            return;
        }
        player.sendMessage(ChatColor.GREEN + "Deposited " + format(amount) + " BTC. New balance: "
                + ChatColor.WHITE + format(balance(player.getUniqueId())) + ChatColor.GREEN + " BTC.");
    }

    private void withdraw(Player player, String[] args) {
        if (args.length != 3 || !isBitcoin(args[2])) {
            player.sendMessage(ChatColor.RED + "Usage: /wallet withdraw <amount> bitcoin");
            return;
        }
        BigInteger amount = parseAmount(player, args[1]);
        if (amount == null) return;
        BigInteger previous = balance(player.getUniqueId());
        if (previous.compareTo(amount) < 0) {
            player.sendMessage(ChatColor.RED + "Insufficient Bitcoin balance. Current balance: " + format(previous) + " BTC.");
            return;
        }
        int physicalAmount = toInventoryAmount(player, amount);
        if (physicalAmount < 1) return;
        if (!canFitBitcoinItems(player, physicalAmount)) {
            player.sendMessage(ChatColor.RED + "Your inventory does not have enough free space. Withdraw a smaller amount first.");
            return;
        }

        balances.put(player.getUniqueId(), previous.subtract(amount));
        if (!saveBalances()) {
            balances.put(player.getUniqueId(), previous);
            player.sendMessage(ChatColor.RED + "Wallet storage failed. Your balance has not changed.");
            return;
        }
        if (!addBitcoinItems(player, physicalAmount)) {
            balances.put(player.getUniqueId(), previous);
            saveBalances();
            player.sendMessage(ChatColor.RED + "Inventory delivery failed. Your wallet balance was restored.");
            return;
        }
        player.sendMessage(ChatColor.GREEN + "Withdrew " + format(amount) + " BTC. Remaining balance: "
                + ChatColor.WHITE + format(balance(player.getUniqueId())) + ChatColor.GREEN + " BTC.");
    }

    private void transfer(Player sender, String[] args) {
        if (args.length != 4 || !isBitcoin(args[3])) {
            sender.sendMessage(ChatColor.RED + "Usage: /wallet pay <player> <amount> bitcoin");
            return;
        }
        Player target = plugin.getServer().getPlayerExact(args[1]);
        if (target == null || !target.isOnline()) {
            sender.sendMessage(ChatColor.RED + "That player must be online to receive a Bitcoin transfer.");
            return;
        }
        if (target.getUniqueId().equals(sender.getUniqueId())) {
            sender.sendMessage(ChatColor.RED + "You cannot transfer Bitcoin to yourself.");
            return;
        }
        if (!hasWallet(target)) {
            sender.sendMessage(ChatColor.RED + target.getName() + " needs a Bitcoin Wallet before receiving a transfer.");
            return;
        }
        BigInteger amount = parseAmount(sender, args[2]);
        if (amount == null) return;

        BigInteger senderOld = balance(sender.getUniqueId());
        BigInteger targetOld = balance(target.getUniqueId());
        if (senderOld.compareTo(amount) < 0) {
            sender.sendMessage(ChatColor.RED + "Insufficient Bitcoin balance.");
            return;
        }
        balances.put(sender.getUniqueId(), senderOld.subtract(amount));
        balances.put(target.getUniqueId(), targetOld.add(amount));
        if (!saveBalances()) {
            balances.put(sender.getUniqueId(), senderOld);
            balances.put(target.getUniqueId(), targetOld);
            sender.sendMessage(ChatColor.RED + "Transfer failed because wallet data could not be saved.");
            return;
        }
        sender.sendMessage(ChatColor.GREEN + "Sent " + format(amount) + " BTC to " + target.getName() + ".");
        target.sendMessage(ChatColor.LIGHT_PURPLE + "Bitcoin Wallet " + ChatColor.DARK_GRAY + "» "
                + ChatColor.GREEN + "Received " + format(amount) + " BTC from " + sender.getName() + ".");
    }

    private BigInteger parseAmount(CommandSender sender, String raw) {
        if (raw == null || raw.length() > 80 || !raw.matches("[0-9]+")) {
            sender.sendMessage(ChatColor.RED + "Enter a positive whole-number Bitcoin amount.");
            return null;
        }
        try {
            BigInteger amount = new BigInteger(raw);
            if (amount.signum() <= 0) {
                sender.sendMessage(ChatColor.RED + "The amount must be greater than zero.");
                return null;
            }
            return amount;
        } catch (NumberFormatException exception) {
            sender.sendMessage(ChatColor.RED + "Invalid Bitcoin amount.");
            return null;
        }
    }

    private int toInventoryAmount(Player player, BigInteger amount) {
        try {
            int value = amount.intValueExact();
            if (value > 2304) {
                player.sendMessage(ChatColor.RED + "Your inventory cannot hold that many physical Bitcoin tokens at once. Withdraw up to 2304 per operation.");
                return -1;
            }
            return value;
        } catch (ArithmeticException exception) {
            player.sendMessage(ChatColor.RED + "That amount is too large for a single physical inventory withdrawal/deposit.");
            return -1;
        }
    }

    private boolean hasWallet(Player player) {
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && !stack.getType().isAir() && walletItem.isItem(stack)) return true;
        }
        return false;
    }

    private int countBitcoinItems(Player player) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack != null && !stack.getType().isAir() && bitcoinItem.isItem(stack)) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private boolean canFitBitcoinItems(Player player, int amount) {
        int maxStack = Math.max(1, bitcoinItem.getItem().getMaxStackSize());
        int free = 0;
        for (ItemStack stack : player.getInventory().getStorageContents()) {
            if (stack == null || stack.getType().isAir()) {
                free += maxStack;
            } else if (bitcoinItem.isItem(stack)) {
                free += Math.max(0, stack.getMaxStackSize() - stack.getAmount());
            }
            if (free >= amount) return true;
        }
        return free >= amount;
    }

    private boolean removeBitcoinItems(Player player, int amount) {
        int remaining = amount;
        ItemStack[] contents = cloneStorage(player);
        for (int slot = 0; slot < contents.length && remaining > 0; slot++) {
            ItemStack stack = contents[slot];
            if (stack == null || stack.getType().isAir() || !bitcoinItem.isItem(stack)) continue;
            int taken = Math.min(remaining, stack.getAmount());
            int left = stack.getAmount() - taken;
            if (left <= 0) contents[slot] = null;
            else stack.setAmount(left);
            remaining -= taken;
        }
        if (remaining != 0) return false;
        player.getInventory().setStorageContents(contents);
        return true;
    }

    private ItemStack[] cloneStorage(Player player) {
        ItemStack[] current = player.getInventory().getStorageContents();
        ItemStack[] copy = new ItemStack[current.length];
        for (int i = 0; i < current.length; i++) {
            copy[i] = current[i] == null ? null : current[i].clone();
        }
        return copy;
    }

    private boolean addBitcoinItems(Player player, int amount) {
        ItemStack[] current = player.getInventory().getStorageContents();
        ItemStack[] snapshot = new ItemStack[current.length];
        for (int i = 0; i < current.length; i++) snapshot[i] = current[i] == null ? null : current[i].clone();

        int remaining = amount;
        int maxStack = Math.max(1, bitcoinItem.getItem().getMaxStackSize());
        while (remaining > 0) {
            int stackAmount = Math.min(maxStack, remaining);
            ItemStack stack = bitcoinItem.getItem().clone();
            stack.setAmount(stackAmount);
            Map<Integer, ItemStack> leftovers = player.getInventory().addItem(stack);
            if (!leftovers.isEmpty()) {
                player.getInventory().setStorageContents(snapshot);
                return false;
            }
            remaining -= stackAmount;
        }
        return true;
    }

    private BigInteger balance(UUID uuid) {
        return balances.getOrDefault(uuid, ZERO);
    }

    private void loadBalances() {
        if (!balanceFile.exists()) return;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(balanceFile);
        ConfigurationSection section = yaml.getConfigurationSection("balances");
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            try {
                UUID uuid = UUID.fromString(id);
                String value = section.getString(id, "0");
                BigInteger amount = new BigInteger(value);
                if (amount.signum() >= 0) balances.put(uuid, amount);
            } catch (IllegalArgumentException ignored) {
                plugin.getLogger().warning("Skipped an invalid Bitcoin Wallet balance record: " + id);
            }
        }
    }

    private boolean saveBalances() {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("format-version", 1);
        for (Map.Entry<UUID, BigInteger> entry : balances.entrySet()) {
            yaml.set("balances." + entry.getKey(), entry.getValue().toString());
        }
        File temporary = new File(balanceFile.getParentFile(), balanceFile.getName() + ".tmp");
        try {
            if (!plugin.getDataFolder().exists() && !plugin.getDataFolder().mkdirs()) {
                throw new IOException("Could not create ACE data folder");
            }
            yaml.save(temporary);
            try {
                java.nio.file.Files.move(temporary.toPath(), balanceFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                java.nio.file.Files.move(temporary.toPath(), balanceFile.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (IOException exception) {
            plugin.getLogger().severe("Could not save Bitcoin Wallet balances: " + exception.getMessage());
            return false;
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    public void saveNow() {
        saveBalances();
    }

    private static boolean isBitcoin(String value) {
        return CURRENCY.equalsIgnoreCase(value) || "btc".equalsIgnoreCase(value);
    }

    private static String format(BigInteger amount) {
        return NumberFormat.getIntegerInstance(Locale.US).format(amount);
    }
}

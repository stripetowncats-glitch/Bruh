package com.arcforge.oroborus;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class OroborusGemPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {
    private static final TextColor BRIGHT_GREEN = TextColor.color(0x55F58B);
    private static final TextColor DARK_GREEN = TextColor.color(0x087D3B);
    private static final TextColor MYTHIC_GOLD = TextColor.color(0xFFD34E);
    private static final Particle.DustOptions VENOM_DUST = new Particle.DustOptions(Color.fromRGB(33, 230, 91), 1.35f);
    private static final Particle.DustOptions DEEP_DUST = new Particle.DustOptions(Color.fromRGB(4, 105, 47), 1.15f);

    private NamespacedKey gemMarker;
    private NamespacedKey itemModel;
    private final Map<UUID, Long> venomCloudCooldowns = new HashMap<>();
    private final Map<UUID, Long> coilCooldowns = new HashMap<>();
    // Players empowered by Ouroboros Coil can poison targets with melee hits.
    private final Map<UUID, Long> coilVenomEmpowerments = new HashMap<>();
    // Targets marked by Venom Cloud can heal its caster whenever they take damage.
    private final Map<UUID, PoisonMark> venomCloudMarks = new HashMap<>();

    private record PoisonMark(UUID casterId, long expiresAtMillis) { }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        migrateConfigIfNeeded();
        gemMarker = new NamespacedKey(this, "mythic_oroborus_gem");
        itemModel = new NamespacedKey("oroborus", "oroborus_gem");
        getServer().getPluginManager().registerEvents(this, this);

        PluginCommand command = getCommand("oroborus");
        if (command == null) {
            getLogger().severe("The /oroborus command is missing from plugin.yml.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        command.setExecutor(this);
        command.setTabCompleter(this);

        // Refresh the offhand passive and expire old Venom Cloud lifesteal marks once per second.
        Bukkit.getScheduler().runTaskTimer(this, this::applyOffhandPassive, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, this::cleanupVenomCloudMarks, 20L, 20L);
        getLogger().info("Oroborus Gem Mythic abilities enabled for Paper 1.21.11.");
    }

    @Override
    public void onDisable() {
        Bukkit.getScheduler().cancelTasks(this);
        venomCloudCooldowns.clear();
        coilCooldowns.clear();
        coilVenomEmpowerments.clear();
        venomCloudMarks.clear();
    }

    /**
     * Upgrade existing configs from the earlier Venom Cloud defaults without
     * overwriting custom values. Version 2 changes the default poison strength
     * and duration and introduces the Slowness II settings.
     */
    private void migrateConfigIfNeeded() {
        int configVersion = getConfig().getInt("config-version", 1);
        if (configVersion < 2) {
            // Replace only the previous shipped defaults; preserve other custom values.
            if (getConfig().getInt("venom-cloud-poison-level", 4) == 4) {
                getConfig().set("venom-cloud-poison-level", 3);
            }
            if (getConfig().getInt("venom-cloud-poison-seconds", 7) == 7) {
                getConfig().set("venom-cloud-poison-seconds", 30);
            }
            if (!getConfig().contains("venom-cloud-slowness-seconds")) {
                getConfig().set("venom-cloud-slowness-seconds", 30);
            }
            if (!getConfig().contains("venom-cloud-slowness-level")) {
                getConfig().set("venom-cloud-slowness-level", 2);
            }
        }

        if (configVersion < 3) {
            if (!getConfig().contains("ouroboros-coil-empowerment-seconds")) {
                getConfig().set("ouroboros-coil-empowerment-seconds", 5);
            }
            if (!getConfig().contains("ouroboros-coil-poison-seconds")) {
                getConfig().set("ouroboros-coil-poison-seconds", 5);
            }
            if (!getConfig().contains("ouroboros-coil-poison-level")) {
                getConfig().set("ouroboros-coil-poison-level", 1);
            }
        }

        if (configVersion < 3) {
            getConfig().set("config-version", 3);
            saveConfig();
        }
    }

    public ItemStack createGem() {
        ItemStack gem = new ItemStack(Material.EMERALD);
        ItemMeta meta = gem.getItemMeta();
        if (meta == null) return gem;

        Component name = Component.text("Oro", BRIGHT_GREEN)
                .append(Component.text("borus", DARK_GREEN))
                .append(Component.text(" Gem", BRIGHT_GREEN));
        meta.displayName(name);
        meta.lore(List.of(
                Component.text("✦ MYTHIC ✦", MYTHIC_GOLD),
                Component.text("An emerald bound to the endless cycle.", TextColor.color(0xA6D8B8)),
                Component.empty(),
                Component.text("PASSIVE  •  Serpent's Grace", BRIGHT_GREEN),
                Component.text("Offhand: Speed I and poison cleansing", NamedTextColor.GRAY),
                Component.empty(),
                Component.text("ABILITY  •  Venom Cloud", BRIGHT_GREEN),
                Component.text("Right-click: release heavy poisonous fog", NamedTextColor.GRAY),
                Component.text("Poison III for " + getConfig().getInt("venom-cloud-poison-seconds", 30) + "s", NamedTextColor.GRAY),
                Component.text("Slowness II for " + getConfig().getInt("venom-cloud-slowness-seconds", 30) + "s", NamedTextColor.GRAY),
                Component.text("Steals 50% of damage dealt to marked foes", NamedTextColor.GRAY),
                Component.text("Cooldown: " + getConfig().getInt("venom-cloud-cooldown-seconds", 14) + "s", NamedTextColor.DARK_GRAY),
                Component.empty(),
                Component.text("ABILITY  •  Ouroboros Coil", BRIGHT_GREEN),
                Component.text("Sneak + right-click: heal, shield and repel", NamedTextColor.GRAY),
                Component.text("For " + getConfig().getInt("ouroboros-coil-empowerment-seconds", 5)
                        + "s, melee hits inflict Poison "
                        + getConfig().getInt("ouroboros-coil-poison-level", 1) + " for "
                        + getConfig().getInt("ouroboros-coil-poison-seconds", 5) + "s", NamedTextColor.GRAY),
                Component.text("Cooldown: " + getConfig().getInt("ouroboros-coil-cooldown-seconds", 26) + "s", NamedTextColor.DARK_GRAY),
                Component.empty(),
                Component.text("Hold in offhand for the passive.", TextColor.color(0x65B98A))
        ));
        meta.setItemModel(itemModel);
        meta.setEnchantmentGlintOverride(true);
        meta.setMaxStackSize(1);
        meta.getPersistentDataContainer().set(gemMarker, PersistentDataType.BYTE, (byte) 1);
        gem.setItemMeta(meta);
        return gem;
    }

    private boolean isOroborusGem(ItemStack item) {
        if (item == null || item.getType() == Material.AIR || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(gemMarker, PersistentDataType.BYTE);
    }

    private void applyOffhandPassive() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!isOroborusGem(player.getInventory().getItemInOffHand())) continue;
            player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 40, 0, true, false, true), true);
            if (player.hasPotionEffect(PotionEffectType.POISON)) {
                player.removePotionEffect(PotionEffectType.POISON);
                player.sendActionBar(Component.text("Serpent's Grace cleanses the poison.", BRIGHT_GREEN));
                player.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
                        player.getLocation().add(0, 1.0, 0), 8, 0.35, 0.45, 0.35, 0.02);
            }
        }
    }

    @EventHandler
    public void onGemRightClick(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!isOroborusGem(event.getItem())) return;

        event.setCancelled(true);
        Player player = event.getPlayer();
        if (player.isSneaking()) {
            useOuroborosCoil(player);
        } else {
            useVenomCloud(player);
        }
    }

    /**
     * Releases a spreading, persistent fog cloud. Any living target inside the fog is
     * repeatedly afflicted with Poison III and Slowness II. Damage to a marked target
     * heals the player who released the cloud.
     */
    private void useVenomCloud(Player player) {
        int cooldown = Math.max(1, getConfig().getInt("venom-cloud-cooldown-seconds", 14));
        if (!beginCooldown(player, venomCloudCooldowns, cooldown, "Venom Cloud")) return;

        double maxRadius = Math.max(1.0, getConfig().getDouble("venom-cloud-radius", 6.0));
        int cloudSeconds = Math.max(1, getConfig().getInt("venom-cloud-duration-seconds", 5));
        int poisonTicks = Math.max(1, getConfig().getInt("venom-cloud-poison-seconds", 30)) * 20;
        int poisonLevel = Math.max(1, Math.min(10, getConfig().getInt("venom-cloud-poison-level", 3)));
        int poisonAmplifier = poisonLevel - 1; // Potion amplifiers are zero-based: level III = amplifier 2.
        int slownessTicks = Math.max(1, getConfig().getInt("venom-cloud-slowness-seconds", 30)) * 20;
        int slownessLevel = Math.max(1, Math.min(10, getConfig().getInt("venom-cloud-slowness-level", 2)));
        int slownessAmplifier = slownessLevel - 1; // Potion amplifiers are zero-based: level II = amplifier 1.
        int totalPulses = cloudSeconds * 4; // One fog pulse every five ticks.

        Location cloudCenter = player.getLocation().clone().add(0, 0.8, 0);
        World world = player.getWorld();
        UUID casterId = player.getUniqueId();
        Set<UUID> affectedTargets = new HashSet<>();

        world.playSound(cloudCenter, Sound.ENTITY_WITCH_THROW, 1.0f, 0.65f);
        player.sendActionBar(Component.text("☠ Venom Cloud released — breathe the green mist", BRIGHT_GREEN));

        new BukkitRunnable() {
            private int pulse;

            @Override
            public void run() {
                Player caster = Bukkit.getPlayer(casterId);
                if (caster == null || !caster.isOnline() || caster.isDead() || !caster.isValid()) {
                    cancel();
                    return;
                }
                if (pulse >= totalPulses) {
                    caster.sendActionBar(Component.text(
                            "Venom Cloud fades • " + affectedTargets.size() + " target(s) poisoned",
                            BRIGHT_GREEN));
                    cancel();
                    return;
                }

                double progress = (pulse + 1.0) / totalPulses;
                double currentRadius = Math.max(1.25, maxRadius * progress);
                spawnVenomFog(world, cloudCenter, currentRadius);

                long markExpiry = System.currentTimeMillis()
                        + Math.max(poisonTicks, slownessTicks) * 50L + 1_000L;
                for (Entity entity : world.getNearbyEntities(cloudCenter, currentRadius, 2.8, currentRadius)) {
                    if (!(entity instanceof LivingEntity target)) continue;
                    if (target == caster || target instanceof ArmorStand || target.isDead()) continue;
                    if (target instanceof Player && !getConfig().getBoolean("affect-players", true)) continue;

                    Location targetLocation = target.getLocation();
                    double dx = targetLocation.getX() - cloudCenter.getX();
                    double dz = targetLocation.getZ() - cloudCenter.getZ();
                    if (dx * dx + dz * dz > currentRadius * currentRadius) continue;
                    if (Math.abs(targetLocation.getY() - cloudCenter.getY()) > 2.8) continue;

                    target.addPotionEffect(new PotionEffect(
                            PotionEffectType.POISON, poisonTicks, poisonAmplifier, false, true, true), true);
                    target.addPotionEffect(new PotionEffect(
                            PotionEffectType.SLOWNESS, slownessTicks, slownessAmplifier, false, true, true), true);
                    venomCloudMarks.put(target.getUniqueId(), new PoisonMark(casterId, markExpiry));
                    affectedTargets.add(target.getUniqueId());
                }
                pulse++;
            }
        }.runTaskTimer(this, 0L, 5L);
    }

    private void spawnVenomFog(World world, Location center, double radius) {
        // Dense charcoal smoke gives the cloud body; green dust makes it visibly venomous.
        world.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, center, 24,
                radius * 0.48, 0.85, radius * 0.48, 0.006);
        world.spawnParticle(Particle.SMOKE, center, 30,
                radius * 0.48, 0.7, radius * 0.48, 0.008);
        world.spawnParticle(Particle.DUST, center, 24,
                radius * 0.44, 0.65, radius * 0.44, 0.01, VENOM_DUST);
        world.spawnParticle(Particle.DUST, center, 14,
                radius * 0.32, 0.45, radius * 0.32, 0.01, DEEP_DUST);
        spawnGroundRing(world, center, radius, DEEP_DUST, 36);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onVenomCloudMarkedTargetDamage(EntityDamageEvent event) {
        // Any damage to a still-poisoned target affected by this cloud feeds health back to its caster.
        if (!(event.getEntity() instanceof LivingEntity target)
                || !target.hasPotionEffect(PotionEffectType.POISON)) return;
        PoisonMark mark = venomCloudMarks.get(target.getUniqueId());
        if (mark == null) return;
        if (mark.expiresAtMillis() <= System.currentTimeMillis()) {
            venomCloudMarks.remove(target.getUniqueId());
            return;
        }

        Player caster = Bukkit.getPlayer(mark.casterId());
        if (caster == null || !caster.isOnline() || caster.isDead()) return;

        double lifestealPercent = Math.max(0.0, Math.min(100.0,
                getConfig().getDouble("venom-cloud-lifesteal-percent", 50.0)));
        double healing = event.getFinalDamage() * (lifestealPercent / 100.0);
        if (healing <= 0.0) return;

        double oldHealth = caster.getHealth();
        caster.setHealth(Math.min(caster.getMaxHealth(), oldHealth + healing));
        if (caster.getHealth() > oldHealth) {
            caster.getWorld().spawnParticle(Particle.HEART,
                    caster.getLocation().add(0, 1.0, 0), 1, 0.25, 0.3, 0.25, 0.0);
            caster.sendActionBar(Component.text(
                    "Venom Cloud siphons +" + Math.round((caster.getHealth() - oldHealth) * 10.0) / 10.0 + " HP",
                    BRIGHT_GREEN));
        }
    }

    private void cleanupVenomCloudMarks() {
        long now = System.currentTimeMillis();
        venomCloudMarks.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= now);
    }

    /**
     * During the short empowerment window after Ouroboros Coil is activated,
     * the player's direct melee hits apply the configured poison effect.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCoilEmpoweredMeleeHit(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof LivingEntity target)) return;
        if (event.getFinalDamage() <= 0.0) return;
        if (target == attacker || target instanceof ArmorStand || target.isDead()) return;
        if (target instanceof Player && !getConfig().getBoolean("affect-players", true)) return;

        Long empoweredUntil = coilVenomEmpowerments.get(attacker.getUniqueId());
        if (empoweredUntil == null) return;
        if (empoweredUntil <= System.currentTimeMillis()) {
            coilVenomEmpowerments.remove(attacker.getUniqueId());
            return;
        }

        int poisonSeconds = Math.max(1, getConfig().getInt("ouroboros-coil-poison-seconds", 5));
        int poisonLevel = Math.max(1, Math.min(10,
                getConfig().getInt("ouroboros-coil-poison-level", 1)));
        target.addPotionEffect(new PotionEffect(
                PotionEffectType.POISON, poisonSeconds * 20, poisonLevel - 1,
                false, true, true), true);
        target.getWorld().spawnParticle(Particle.DUST,
                target.getLocation().add(0, 1.0, 0), 10,
                0.3, 0.45, 0.3, 0.015, VENOM_DUST);
        attacker.sendActionBar(Component.text(
                "Ouroboros Coil • Venom Strike: Poison " + poisonLevel + " for " + poisonSeconds + "s",
                BRIGHT_GREEN));
    }

    private void useOuroborosCoil(Player player) {
        int cooldown = Math.max(1, getConfig().getInt("ouroboros-coil-cooldown-seconds", 26));
        if (!beginCooldown(player, coilCooldowns, cooldown, "Ouroboros Coil")) return;

        int empowermentSeconds = Math.max(1,
                getConfig().getInt("ouroboros-coil-empowerment-seconds", 5));
        coilVenomEmpowerments.put(player.getUniqueId(),
                System.currentTimeMillis() + empowermentSeconds * 1000L);
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 5 * 20, 1), true);
        player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 8 * 20, 0), true);
        player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 5 * 20, 0), true);
        player.setHealth(Math.min(player.getMaxHealth(), player.getHealth() + 4.0));

        double radius = Math.max(1.0, getConfig().getDouble("ouroboros-coil-radius", 4.5));
        Location center = player.getLocation();
        World world = player.getWorld();
        spawnGroundRing(world, center, radius, DEEP_DUST, 64);
        spawnGroundRing(world, center, radius * 0.62, VENOM_DUST, 48);
        spawnAscendingCoil(world, center);
        world.spawnParticle(Particle.ENCHANT, center.clone().add(0, 1.0, 0), 70,
                0.9, 0.8, 0.9, 0.8);
        world.playSound(center, Sound.ENTITY_ENDER_DRAGON_FLAP, 0.8f, 1.45f);

        for (LivingEntity target : getTargetsInRadius(player, radius)) {
            Vector away = target.getLocation().toVector().subtract(center.toVector());
            if (away.lengthSquared() < 0.01) away = new Vector(0, 0, 1);
            away.normalize().multiply(1.35).setY(0.48);
            target.setVelocity(away);
            target.getWorld().spawnParticle(Particle.DUST, target.getLocation().add(0, 0.8, 0),
                    10, 0.35, 0.35, 0.35, 0.02, DEEP_DUST);
        }
        player.sendActionBar(Component.text("✧ Ouroboros Coil • the serpent guards you", BRIGHT_GREEN));
    }

    private List<LivingEntity> getTargetsInRadius(Player player, double radius) {
        double radiusSquared = radius * radius;
        Location center = player.getLocation();
        List<LivingEntity> targets = new ArrayList<>();
        for (Entity entity : player.getNearbyEntities(radius, radius, radius)) {
            if (!(entity instanceof LivingEntity target)) continue;
            if (target == player || target instanceof ArmorStand || target.isDead()) continue;
            if (target instanceof Player && !getConfig().getBoolean("affect-players", true)) continue;
            if (target.getLocation().distanceSquared(center) > radiusSquared) continue;
            targets.add(target);
        }
        return targets;
    }

    private void spawnGroundRing(World world, Location playerLocation, double radius,
                                 Particle.DustOptions dust, int points) {
        Location origin = playerLocation.clone();
        origin.setY(Math.floor(origin.getY()) + 0.15);
        for (int i = 0; i < points; i++) {
            double angle = (Math.PI * 2.0 * i) / points;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            world.spawnParticle(Particle.DUST, origin.clone().add(x, 0, z), 1,
                    0.015, 0.015, 0.015, 0.0, dust);
        }
    }

    private void spawnAscendingCoil(World world, Location playerLocation) {
        Location origin = playerLocation.clone().add(0, 0.15, 0);
        for (int i = 0; i < 56; i++) {
            double progress = i / 55.0;
            double angle = progress * Math.PI * 5.0;
            double radius = 0.75 + progress * 0.35;
            double x = Math.cos(angle) * radius;
            double z = Math.sin(angle) * radius;
            double y = progress * 2.15;
            world.spawnParticle(Particle.DUST, origin.clone().add(x, y, z), 1,
                    0.01, 0.01, 0.01, 0.0, (i % 2 == 0) ? VENOM_DUST : DEEP_DUST);
        }
    }

    private boolean beginCooldown(Player player, Map<UUID, Long> cooldowns, int seconds, String ability) {
        long now = System.currentTimeMillis();
        long readyAt = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (readyAt > now) {
            long remaining = (long) Math.ceil((readyAt - now) / 1000.0);
            player.sendActionBar(Component.text(ability + " recharging: " + remaining + "s", NamedTextColor.RED));
            return false;
        }
        cooldowns.put(player.getUniqueId(), now + seconds * 1000L);
        return true;
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        venomCloudCooldowns.remove(id);
        coilCooldowns.remove(id);
        coilVenomEmpowerments.remove(id);
        venomCloudMarks.entrySet().removeIf(entry -> entry.getKey().equals(id)
                || entry.getValue().casterId().equals(id));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            sender.sendMessage(Component.text("Oroborus Gem — MYTHIC", BRIGHT_GREEN));
            sender.sendMessage(Component.text("/oroborus give <player> [amount]", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("/oroborus reload", NamedTextColor.GRAY));
            sender.sendMessage(Component.text("Offhand = passive • Right-click = Venom Cloud • Sneak + right-click = Ouroboros Coil", NamedTextColor.DARK_GRAY));
            return true;
        }

        if (!sender.hasPermission("oroborus.admin")) {
            sender.sendMessage(Component.text("You do not have permission.", NamedTextColor.RED));
            return true;
        }

        if (args[0].equalsIgnoreCase("give")) {
            if (args.length < 2) {
                sender.sendMessage(Component.text("Usage: /oroborus give <player> [amount]", NamedTextColor.RED));
                return true;
            }
            Player target = Bukkit.getPlayerExact(args[1]);
            if (target == null) {
                sender.sendMessage(Component.text("That player must be online.", NamedTextColor.RED));
                return true;
            }
            int amount = 1;
            if (args.length >= 3) {
                try {
                    amount = Integer.parseInt(args[2]);
                } catch (NumberFormatException exception) {
                    sender.sendMessage(Component.text("Amount must be a number from 1 to 64.", NamedTextColor.RED));
                    return true;
                }
            }
            if (amount < 1 || amount > 64) {
                sender.sendMessage(Component.text("Amount must be from 1 to 64.", NamedTextColor.RED));
                return true;
            }
            for (int i = 0; i < amount; i++) {
                Map<Integer, ItemStack> overflow = target.getInventory().addItem(createGem());
                for (ItemStack extra : overflow.values()) {
                    target.getWorld().dropItemNaturally(target.getLocation(), extra);
                }
            }
            sender.sendMessage(Component.text("Gave " + amount + " Mythic Oroborus Gem(s) to " + target.getName() + ".", BRIGHT_GREEN));
            return true;
        }

        if (args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            migrateConfigIfNeeded();
            sender.sendMessage(Component.text("Oroborus Gem configuration reloaded.", BRIGHT_GREEN));
            return true;
        }

        sender.sendMessage(Component.text("Unknown subcommand. Use /oroborus help", NamedTextColor.RED));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> options = new ArrayList<>();
        if (args.length == 1) {
            options.add("give");
            options.add("reload");
            options.add("help");
        } else if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            for (Player player : Bukkit.getOnlinePlayers()) options.add(player.getName());
        } else if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
            options.add("1");
            options.add("2");
            options.add("4");
        }
        String prefix = args[args.length - 1].toLowerCase();
        options.removeIf(option -> !option.toLowerCase().startsWith(prefix));
        return options;
    }
}

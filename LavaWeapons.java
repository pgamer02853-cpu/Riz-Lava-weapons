package com.rizgamer.lavaweapons;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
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
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Lava Weapons v2 (Lava Blade, Lava Hammer, Lava Spear) - made by RIZGAMER */
public final class LavaWeapons extends JavaPlugin {
    private static LavaWeapons inst;
    public Items items;
    public Cooldowns cd;
    public State st;
    public Abilities ab;

    public static LavaWeapons get() { return inst; }

    @Override
    public void onEnable() {
        inst = this;
        saveDefaultConfig();
        st = new State();
        items = new Items(this);
        cd = new Cooldowns(this);
        ab = new Abilities(this);
        Bukkit.getPluginManager().registerEvents(new Events(this), this);
        Cmd cmd = new Cmd(this);
        Bukkit.getPluginManager().registerEvents(cmd, this);
        PluginCommand pc = getCommand("lava");
        if (pc != null) { pc.setExecutor(cmd); pc.setTabCompleter(cmd); }
        new HeldFx(this);
        getLogger().info("LavaWeapons 2.0 enabled - made by RIZGAMER");
    }

    // =====================================================================
    public enum Weapon {
        LAVA_BLADE("lava_blade", "Lava Blade", "NETHERITE_SWORD"),
        LAVA_HAMMER("lava_hammer", "Lava Hammer", "MACE"),
        LAVA_SPEAR("lava_spear", "Lava Spear", "NETHERITE_SPEAR");

        public final String id, display, base;
        Weapon(String id, String display, String base) { this.id = id; this.display = display; this.base = base; }

        public static Weapon byId(String id) {
            if (id == null) return null;
            for (Weapon w : values()) if (w.id.equalsIgnoreCase(id)) return w;
            return null;
        }
    }

    // =====================================================================
    public static final class State {
        public final Map<UUID, Long> noFall = new HashMap<>();
        public final Map<UUID, Long> blastImmune = new HashMap<>();
        public final Map<UUID, Long> slamPending = new HashMap<>();
        public final Map<UUID, Long> totemPop = new HashMap<>();

        public boolean active(Map<UUID, Long> m, UUID id) {
            Long t = m.get(id);
            return t != null && t > System.currentTimeMillis();
        }
        public void put(Map<UUID, Long> m, UUID id, long millis) { m.put(id, System.currentTimeMillis() + millis); }
    }

    // =====================================================================
    public static final class Cooldowns {
        private final LavaWeapons pl;
        private final Map<UUID, Map<String, Long>> map = new HashMap<>();
        Cooldowns(LavaWeapons pl) { this.pl = pl; }

        public double seconds(String key) { return pl.getConfig().getDouble("cooldowns." + key, 10.0); }

        public static String fmtD(double sec) {
            if (sec < 1.0) return String.format(Locale.ROOT, "%.1fs", sec);
            long s = Math.round(sec);
            if (s >= 60) return (s / 60) + "m " + (s % 60) + "s";
            return s + "s";
        }

        public boolean tryUse(Player p, String key, String name) { return tryUse(p, key, name, true); }

        public boolean tryUse(Player p, String key, String name, boolean message) {
            long now = System.currentTimeMillis();
            Map<String, Long> m = map.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>());
            Long until = m.get(key);
            if (until != null && until > now) {
                if (message) {
                    long left = (until - now + 999) / 1000;
                    p.sendActionBar(Component.text(name + " cooldown: " + left + "s", NamedTextColor.RED));
                }
                return false;
            }
            m.put(key, now + (long) (seconds(key) * 1000.0));
            return true;
        }

        public void clear(UUID id) { map.remove(id); }
    }

    // =====================================================================
    public static final class Items {
        private final LavaWeapons pl;
        public final NamespacedKey KEY;
        private static final int COLOR = 0xFF6A1A;

        Items(LavaWeapons pl) { this.pl = pl; this.KEY = new NamespacedKey(pl, "weapon_id"); }

        private record Ab(String name, String trigger, String cd, String desc) {}

        private List<Ab> abilities(Weapon w) {
            return switch (w) {
                case LAVA_BLADE -> List.of(
                    new Ab("Molten Edge", "Every hit", null, "8 hearts, ignores armor, sets target on fire"),
                    new Ab("Meteor Storm", "Right-Click", "meteor_storm", "Meteors fall on every enemy nearby"));
                case LAVA_HAMMER -> List.of(
                    new Ab("Magma Crush", "Every hit", null, "8 hearts + fire, normal Mace smash + Wind Burst II"),
                    new Ab("Volcanic Leap", "Right-Click", "volcanic_leap", "Launch into the air (look up = straight up)"),
                    new Ab("Volcanic Slam", "Sneak + Left-Click while falling", "volcanic_slam", "10 block radius one-shot + crater"));
                case LAVA_SPEAR -> List.of(
                    new Ab("Ember Lunge", "Left-Click", "ember_lunge", "Free lunge forward"),
                    new Ab("Impale Charge", "Right-Click", "impale_charge", "Charge dash, no fall damage, huge damage"));
            };
        }

        private static Component line(String s, TextColor c) {
            return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
        }

        private List<Component> lore(Weapon w) {
            List<Component> l = new ArrayList<>();
            TextColor main = TextColor.color(COLOR);
            l.add(Component.empty());
            l.add(line("Powers", NamedTextColor.GRAY));
            int i = 1;
            for (Ab a : abilities(w)) {
                l.add(line(i + ". " + a.name() + "  [" + a.trigger() + "]", main));
                String cd = a.cd() == null ? "" : "  |  Cooldown: " + Cooldowns.fmtD(pl.getConfig().getDouble("cooldowns." + a.cd(), 0));
                l.add(line("   " + a.desc() + cd, NamedTextColor.GRAY));
                i++;
            }
            l.add(Component.empty());
            l.add(line("Made by RIZGAMER", NamedTextColor.DARK_GRAY));
            return l;
        }

        public ItemStack create(Weapon w) {
            Material m = Material.matchMaterial(w.base);
            if (m == null) m = Material.NETHERITE_SWORD;
            ItemStack it = new ItemStack(m);
            ItemMeta meta = it.getItemMeta();
            meta.displayName(Component.text(w.display, TextColor.color(COLOR), TextDecoration.BOLD)
                    .decoration(TextDecoration.ITALIC, false));
            meta.lore(lore(w));
            meta.setUnbreakable(true);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE, ItemFlag.HIDE_ENCHANTS);
            if (w == Weapon.LAVA_HAMMER) meta.addEnchant(Enchantment.WIND_BURST, 2, true);
            meta.setEnchantmentGlintOverride(true);
            NamespacedKey model = NamespacedKey.fromString("lavaweapons:" + w.id);
            if (model != null) meta.setItemModel(model);
            meta.getPersistentDataContainer().set(KEY, PersistentDataType.STRING, w.id);
            try { meta.setMaxStackSize(1); } catch (Throwable ignored) { }
            it.setItemMeta(meta);
            return it;
        }

        public Weapon of(ItemStack it) {
            if (it == null || it.getType().isAir() || !it.hasItemMeta()) return null;
            String id = it.getItemMeta().getPersistentDataContainer().get(KEY, PersistentDataType.STRING);
            return Weapon.byId(id);
        }
    }

    // =====================================================================
    public static final class Dmg {
        /** true while the plugin itself deals damage */
        public static boolean busy = false;
        private Dmg() {}

        public static void hurt(Player att, LivingEntity v, double dmg, boolean bypassArmor) {
            hurt(att, v, dmg, bypassArmor ? DamageType.MAGIC : DamageType.PLAYER_ATTACK);
        }

        public static void kill(Player att, LivingEntity v) { hurt(att, v, 100000, DamageType.MAGIC); }

        public static void hurt(Player att, LivingEntity v, double dmg, DamageType type) {
            LavaWeapons pl = LavaWeapons.get();
            if (v == att || v instanceof ArmorStand || !v.isValid() || v.isDead()) return;
            if (v instanceof Player vp) {
                if (vp.getGameMode() == GameMode.CREATIVE || vp.getGameMode() == GameMode.SPECTATOR) return;
            }
            DamageSource ds = DamageSource.builder(type).withCausingEntity(att).withDirectEntity(att).build();
            busy = true;
            try { v.damage(dmg, ds); } finally { busy = false; }
            if (v.isValid() && !v.isDead())
                v.setFireTicks(Math.max(v.getFireTicks(), pl.getConfig().getInt("fire-seconds", 5) * 20));
        }
    }

    // =====================================================================
    public static final class Abilities {
        private final LavaWeapons pl;
        private final Random rnd = new Random();

        Abilities(LavaWeapons pl) {
            this.pl = pl;
            new BukkitRunnable() { @Override public void run() { pendingSlams(); } }.runTaskTimer(pl, 2L, 2L);
        }

        private double cfg(String p, double d) { return pl.getConfig().getDouble(p, d); }
        private long now() { return System.currentTimeMillis(); }

        public void rightClick(Player p, Weapon w) {
            switch (w) {
                case LAVA_BLADE -> meteorStorm(p);
                case LAVA_HAMMER -> leap(p);
                case LAVA_SPEAR -> impale(p);
            }
        }

        public void leftClickAir(Player p, Weapon w) {
            if (w == Weapon.LAVA_HAMMER && p.isSneaking() && !p.isOnGround()) slam(p, null);
        }

        public void swing(Player p, Weapon w) {
            if (w != Weapon.LAVA_SPEAR || p.isSneaking()) return;
            if (!pl.cd.tryUse(p, "ember_lunge", "Ember Lunge", false)) return;
            Vector d = p.getLocation().getDirection().normalize();
            p.setVelocity(new Vector(d.getX() * 1.5, Math.max(d.getY() * 1.5, 0.2), d.getZ() * 1.5));
            pl.st.put(pl.st.noFall, p.getUniqueId(), 4000);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 1f, 1.4f);
            new BukkitRunnable() {
                int t = 0;
                @Override public void run() {
                    if (!p.isOnline() || t++ > 8) { cancel(); return; }
                    fx(p.getLocation().add(0, 1, 0), 6);
                }
            }.runTaskTimer(pl, 0L, 1L);
        }

        /** Called AFTER the vanilla hit was accepted. vanilla = damage the vanilla hit already dealt. */
        public void melee(Player p, LivingEntity v, Weapon w, double vanilla, boolean crit) {
            double mult = crit ? 1.5 : 1.0;
            v.setFireTicks(Math.max(v.getFireTicks(), pl.getConfig().getInt("fire-seconds", 5) * 20));
            switch (w) {
                case LAVA_BLADE -> follow(p, v, cfg("damage.lava-blade", 16) * mult - vanilla, true, false);
                case LAVA_HAMMER -> {
                    if (p.isSneaking() && !p.isOnGround() && p.getFallDistance() > 1)
                        Bukkit.getScheduler().runTask(pl, () -> slam(p, v));
                    else follow(p, v, cfg("damage.lava-hammer", 16) * mult - vanilla, false, false);
                }
                case LAVA_SPEAR -> {
                    if (p.getFallDistance() >= cfg("spear.oneshot-fall-distance", 15)) follow(p, v, 0, true, true);
                    else follow(p, v, cfg("damage.lava-spear", 16) * mult - vanilla, true, false);
                    pl.st.put(pl.st.noFall, p.getUniqueId(), 4000);
                }
            }
        }

        /** Extra damage one tick after the vanilla hit (crit / smash / wind burst stay normal). */
        private void follow(Player p, LivingEntity v, double extra, boolean bypass, boolean kill) {
            if (!kill && extra <= 0.5) return;
            final UUID vid = v.getUniqueId();
            Bukkit.getScheduler().runTask(pl, () -> {
                if (!v.isValid() || v.isDead() || !p.isOnline()) return;
                if (pl.st.active(pl.st.totemPop, vid)) return; // totem popped: victim survives
                v.setNoDamageTicks(0);
                if (kill) Dmg.kill(p, v); else Dmg.hurt(p, v, extra, bypass);
            });
        }

        private void fx(Location l, int n) {
            World w = l.getWorld();
            w.spawnParticle(Particle.FLAME, l, n, 0.25, 0.25, 0.25, 0.02);
            w.spawnParticle(Particle.LAVA, l, Math.max(1, n / 4), 0.25, 0.25, 0.25, 0);
        }

        private boolean valid(Player p, Entity e) {
            return e instanceof LivingEntity && e != p && !(e instanceof ArmorStand);
        }

        // ---- Volcanic Leap
        private void leap(Player p) {
            if (!pl.cd.tryUse(p, "volcanic_leap", "Volcanic Leap")) return;
            Location l = p.getLocation();
            Vector d = l.getDirection().normalize();
            Vector v = l.getPitch() < -55 ? new Vector(d.getX() * 0.35, 2.7, d.getZ() * 0.35)
                    : new Vector(d.getX() * 2.3, Math.max(d.getY() * 2.3, 0.9), d.getZ() * 2.3);
            p.setVelocity(v);
            pl.st.put(pl.st.noFall, p.getUniqueId(), 15000);
            p.getWorld().playSound(l, Sound.ENTITY_BLAZE_SHOOT, 1.5f, 0.6f);
            new BukkitRunnable() {
                int t = 0;
                @Override public void run() {
                    if (!p.isOnline() || t++ > 40) { cancel(); return; }
                    double a = t * 0.7;
                    Location b = p.getLocation();
                    for (int i = 0; i < 2; i++) {
                        double ang = a + i * Math.PI;
                        fx(b.clone().add(Math.cos(ang) * 1.1, 0.4 + (t % 12) * 0.12, Math.sin(ang) * 1.1), 3);
                    }
                }
            }.runTaskTimer(pl, 0L, 1L);
        }

        // ---- Volcanic Slam
        private void slam(Player p, LivingEntity hit) {
            if (!pl.cd.tryUse(p, "volcanic_slam", "Volcanic Slam")) return;
            if (hit != null) { slamAt(p, hit.getLocation()); return; }
            Vector d = p.getLocation().getDirection().normalize();
            p.setVelocity(new Vector(d.getX() * 0.4, -2.6, d.getZ() * 0.4));
            pl.st.put(pl.st.slamPending, p.getUniqueId(), 10000);
            pl.st.put(pl.st.noFall, p.getUniqueId(), 12000);
        }

        private void pendingSlams() {
            if (pl.st.slamPending.isEmpty()) return;
            Iterator<Map.Entry<UUID, Long>> it = pl.st.slamPending.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, Long> e = it.next();
                Player p = Bukkit.getPlayer(e.getKey());
                if (p == null || e.getValue() < now()) { it.remove(); continue; }
                if (p.isOnGround()) { it.remove(); slamAt(p, p.getLocation()); }
            }
        }

        private void slamAt(Player p, Location loc) {
            World w = loc.getWorld();
            double r = cfg("slam.radius", 10);
            pl.st.put(pl.st.blastImmune, p.getUniqueId(), 3000);
            pl.st.put(pl.st.noFall, p.getUniqueId(), 4000);
            for (Entity en : w.getNearbyEntities(loc, r, r, r)) {
                if (en instanceof LivingEntity le && valid(p, en)) {
                    pl.st.put(pl.st.blastImmune, le.getUniqueId(), 3000);
                    Dmg.kill(p, le);
                }
            }
            w.createExplosion(loc, (float) cfg("slam.explosion-power", 4), false,
                    pl.getConfig().getBoolean("slam.break-blocks", true), p);
            w.spawnParticle(Particle.EXPLOSION_EMITTER, loc, 1);
            w.spawnParticle(Particle.FLAME, loc, 150, r / 3, 0.5, r / 3, 0.15);
            w.spawnParticle(Particle.LAVA, loc, 60, r / 3, 0.5, r / 3, 0);
            w.playSound(loc, Sound.ENTITY_GENERIC_EXPLODE, 4f, 0.6f);
            w.playSound(loc, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 3f, 0.8f);
        }

        // ---- Impale Charge
        private void impale(Player p) {
            if (!pl.cd.tryUse(p, "impale_charge", "Impale Charge")) return;
            final double fall = p.getFallDistance();
            pl.st.put(pl.st.noFall, p.getUniqueId(), 6000);
            p.getWorld().playSound(p.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 1.5f, 0.5f);
            new BukkitRunnable() {
                int t = 0;
                final Set<UUID> hit = new HashSet<>();
                @Override public void run() {
                    if (!p.isOnline() || p.isDead() || t++ >= 25) { cancel(); return; }
                    Vector dir = p.getLocation().getDirection().normalize();
                    p.setVelocity(dir.clone().multiply(1.7));
                    Location front = p.getLocation().add(0, 1, 0).add(dir.clone().multiply(1.2));
                    fx(front, 8);
                    for (Entity en : p.getWorld().getNearbyEntities(front, 2.2, 2.2, 2.2)) {
                        if (!valid(p, en) || !hit.add(en.getUniqueId())) continue;
                        LivingEntity le = (LivingEntity) en;
                        if (fall >= cfg("spear.oneshot-fall-distance", 15)) Dmg.kill(p, le);
                        else Dmg.hurt(p, le, cfg("damage.impale-charge", 24), true);
                        le.setVelocity(dir.clone().multiply(1.0).setY(0.4));
                        p.getWorld().playSound(le.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.5f, 0.7f);
                    }
                }
            }.runTaskTimer(pl, 0L, 1L);
        }

        // ---- Meteor Storm
        private void meteorStorm(Player p) {
            if (!pl.cd.tryUse(p, "meteor_storm", "Meteor Storm")) return;
            double r = cfg("meteor.radius", 28);
            int max = (int) cfg("meteor.max-targets", 40);
            List<LivingEntity> targets = new ArrayList<>();
            for (Entity e : p.getNearbyEntities(r, r, r)) {
                if (valid(p, e)) { targets.add((LivingEntity) e); if (targets.size() >= max) break; }
            }
            World w = p.getWorld();
            w.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 1f, 0.6f);
            for (LivingEntity t : targets) launchMeteor(p, t, null, rnd.nextInt(30));
            for (int i = 0; i < 8; i++) {
                Location g = p.getLocation().add((rnd.nextDouble() - 0.5) * 36, 0, (rnd.nextDouble() - 0.5) * 36);
                g.setY(w.getHighestBlockYAt(g) + 1);
                launchMeteor(p, null, g, rnd.nextInt(40));
            }
        }

        private void launchMeteor(Player owner, LivingEntity target, Location fixed, int delay) {
            new BukkitRunnable() {
                @Override public void run() {
                    Location tgt0 = target != null ? target.getLocation() : fixed.clone();
                    World w = tgt0.getWorld();
                    Location cur = tgt0.clone().add((rnd.nextDouble() - 0.5) * 20, 45, (rnd.nextDouble() - 0.5) * 20);
                    ItemStack ms = new ItemStack(Material.STONE);
                    ItemMeta mm = ms.getItemMeta();
                    NamespacedKey model = NamespacedKey.fromString("lavaweapons:meteor");
                    if (model != null) mm.setItemModel(model);
                    ms.setItemMeta(mm);
                    ItemDisplay d = w.spawn(cur, ItemDisplay.class, disp -> {
                        disp.setItemStack(ms);
                        disp.setTransformation(new Transformation(new Vector3f(0, 0, 0), new AxisAngle4f(0, 0, 0, 1),
                                new Vector3f(3.2f, 3.2f, 3.2f), new AxisAngle4f(0, 0, 0, 1)));
                        disp.setTeleportDuration(2);
                        disp.setBrightness(new Display.Brightness(15, 15));
                        disp.setPersistent(false);
                    });
                    new BukkitRunnable() {
                        int ticks = 0;
                        @Override public void run() {
                            Location tl = (target != null && target.isValid()) ? target.getLocation() : tgt0;
                            Vector dir = tl.toVector().subtract(cur.toVector());
                            double dist = dir.length();
                            if (dist < 2.2 || ticks++ > 100) { impact(owner, tl); d.remove(); cancel(); return; }
                            cur.add(dir.normalize().multiply(1.9));
                            d.teleport(cur);
                            w.spawnParticle(Particle.FLAME, cur, 8, 0.5, 0.5, 0.5, 0.03);
                            w.spawnParticle(Particle.LARGE_SMOKE, cur, 3, 0.4, 0.4, 0.4, 0.01);
                            w.spawnParticle(Particle.LAVA, cur, 1, 0.3, 0.3, 0.3, 0);
                        }
                    }.runTaskTimer(pl, 0L, 1L);
                }
            }.runTaskLater(pl, delay);
        }

        private void impact(Player owner, Location l) {
            World w = l.getWorld();
            w.spawnParticle(Particle.EXPLOSION_EMITTER, l, 1);
            w.spawnParticle(Particle.FLAME, l, 80, 1.5, 0.5, 1.5, 0.12);
            w.spawnParticle(Particle.LAVA, l, 40, 1.5, 0.5, 1.5, 0);
            w.playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.7f);
            for (Entity en : w.getNearbyEntities(l, 3.5, 3.5, 3.5)) {
                if (!valid(owner, en)) continue;
                Dmg.hurt(owner, (LivingEntity) en, cfg("damage.meteor", 24), DamageType.MAGIC);
                ((LivingEntity) en).setFireTicks(160);
            }
        }
    }

    // =====================================================================
    public static final class Events implements Listener {
        private final LavaWeapons pl;
        Events(LavaWeapons pl) { this.pl = pl; }

        @EventHandler(priority = EventPriority.HIGH)
        public void onInteract(PlayerInteractEvent e) {
            if (e.getHand() != EquipmentSlot.HAND) return;
            Player p = e.getPlayer();
            Weapon w = pl.items.of(e.getItem());
            if (w == null) return;
            Action a = e.getAction();
            if (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK) {
                if (a == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null
                        && e.getClickedBlock().getType().isInteractable() && !p.isSneaking()) return;
                if (w != Weapon.LAVA_SPEAR) e.setCancelled(true); // spear keeps its normal charge
                pl.ab.rightClick(p, w);
            } else if (a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK) {
                pl.ab.leftClickAir(p, w);
            }
        }

        @EventHandler
        public void onSwing(PlayerAnimationEvent e) {
            if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
            Player p = e.getPlayer();
            Weapon w = pl.items.of(p.getInventory().getItemInMainHand());
            if (w != null) pl.ab.swing(p, w);
        }

        /** Vanilla hit stays untouched (crit, Mace smash, Wind Burst...). Our extra damage is added on top. */
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onMelee(EntityDamageByEntityEvent e) {
            if (Dmg.busy) return;
            if (!(e.getDamager() instanceof Player p)) return;
            if (!(e.getEntity() instanceof LivingEntity v)) return;
            if (e.getCause() != DamageCause.ENTITY_ATTACK) return;
            Weapon w = pl.items.of(p.getInventory().getItemInMainHand());
            if (w == null) return;
            pl.ab.melee(p, v, w, e.getFinalDamage(), e.isCritical());
        }

        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void onTotem(EntityResurrectEvent e) {
            pl.st.put(pl.st.totemPop, e.getEntity().getUniqueId(), 2000);
        }

        @EventHandler(priority = EventPriority.HIGHEST)
        public void onAnyDamage(EntityDamageEvent e) {
            Entity en = e.getEntity();
            UUID id = en.getUniqueId();
            DamageCause c = e.getCause();
            if (en instanceof Player && c == DamageCause.FALL && pl.st.active(pl.st.noFall, id)) {
                e.setCancelled(true);
                return;
            }
            if ((c == DamageCause.BLOCK_EXPLOSION || c == DamageCause.ENTITY_EXPLOSION)
                    && pl.st.active(pl.st.blastImmune, id)) e.setCancelled(true);
        }

        @EventHandler
        public void onItemSpawn(ItemSpawnEvent e) {
            Item it = e.getEntity();
            if (pl.items.of(it.getItemStack()) != null) {
                it.setInvulnerable(true);
                it.setUnlimitedLifetime(true);
            }
        }
    }

    // =====================================================================
    /** Lava flames around the hand while a Lava weapon is held. */
    public static final class HeldFx extends BukkitRunnable {
        private final LavaWeapons pl;
        private final Random rnd = new Random();

        HeldFx(LavaWeapons pl) {
            this.pl = pl;
            runTaskTimer(pl, 10L, 3L);
        }

        @Override
        public void run() {
            if (!pl.getConfig().getBoolean("held-fx", true)) return;
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (pl.items.of(p.getInventory().getItemInMainHand()) == null) continue;
                Location eye = p.getEyeLocation();
                Vector dir = eye.getDirection().normalize();
                Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
                if (right.lengthSquared() < 1.0e-4) right = new Vector(1, 0, 0); else right.normalize();
                Location h = eye.clone().add(dir.clone().multiply(0.9)).add(right.multiply(0.4)).add(0, -0.45, 0);
                World wd = p.getWorld();
                wd.spawnParticle(Particle.FLAME, h, 2, 0.10, 0.20, 0.10, 0.004);
                if (rnd.nextInt(3) == 0) wd.spawnParticle(Particle.DRIPPING_LAVA, h, 1, 0.12, 0.25, 0.12, 0);
                if (rnd.nextInt(6) == 0) wd.spawnParticle(Particle.LAVA, h, 1, 0.10, 0.20, 0.10, 0);
            }
        }
    }

    // =====================================================================
    public static final class Cmd implements CommandExecutor, TabCompleter, Listener {
        private final LavaWeapons pl;
        Cmd(LavaWeapons pl) { this.pl = pl; }

        private static final class MenuHolder implements InventoryHolder {
            @Override public Inventory getInventory() { return null; }
        }

        private void msg(CommandSender s, String t, NamedTextColor c) { s.sendMessage(Component.text(t, c)); }

        @Override
        public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
            if (!s.hasPermission("lavaweapons.admin")) { msg(s, "No permission!", NamedTextColor.RED); return true; }
            if (a.length == 0) { msg(s, "Use: /lava give <lava_blade|lava_hammer|lava_spear|all> [player] | /lava menu | /lava reload | /lava resetcd [player]", NamedTextColor.YELLOW); return true; }
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "give" -> {
                    if (a.length < 2) { msg(s, "Use: /lava give <weapon|all> [player]", NamedTextColor.YELLOW); return true; }
                    Player target = a.length >= 3 ? Bukkit.getPlayerExact(a[2]) : (s instanceof Player pp ? pp : null);
                    if (target == null) { msg(s, "Player not found.", NamedTextColor.RED); return true; }
                    List<Weapon> give = new ArrayList<>();
                    if (a[1].equalsIgnoreCase("all")) give.addAll(Arrays.asList(Weapon.values()));
                    else { Weapon w = Weapon.byId(a[1]); if (w == null) { msg(s, "Unknown weapon.", NamedTextColor.RED); return true; } give.add(w); }
                    for (Weapon w : give) {
                        Map<Integer, ItemStack> left = target.getInventory().addItem(pl.items.create(w));
                        left.values().forEach(i -> target.getWorld().dropItemNaturally(target.getLocation(), i));
                    }
                    msg(s, "Gave " + (give.size() == 1 ? give.get(0).display : "all weapons") + " to " + target.getName(), NamedTextColor.GREEN);
                }
                case "menu" -> {
                    if (!(s instanceof Player p)) { msg(s, "Players only.", NamedTextColor.RED); return true; }
                    Inventory inv = Bukkit.createInventory(new MenuHolder(), 9, Component.text("Lava Weapons - by RIZGAMER"));
                    int i = 2;
                    for (Weapon w : Weapon.values()) inv.setItem(i++, pl.items.create(w));
                    p.openInventory(inv);
                }
                case "reload" -> { pl.reloadConfig(); msg(s, "Config reloaded.", NamedTextColor.GREEN); }
                case "resetcd" -> {
                    Player t = a.length >= 2 ? Bukkit.getPlayerExact(a[1]) : (s instanceof Player pp ? pp : null);
                    if (t == null) { msg(s, "Player not found.", NamedTextColor.RED); return true; }
                    pl.cd.clear(t.getUniqueId());
                    msg(s, "Cooldowns reset for " + t.getName(), NamedTextColor.GREEN);
                }
                default -> msg(s, "Unknown subcommand.", NamedTextColor.RED);
            }
            return true;
        }

        @Override
        public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] a) {
            if (!s.hasPermission("lavaweapons.admin")) return List.of();
            List<String> out = new ArrayList<>();
            if (a.length == 1) out.addAll(List.of("give", "menu", "reload", "resetcd"));
            else if (a.length == 2 && a[0].equalsIgnoreCase("give")) { for (Weapon w : Weapon.values()) out.add(w.id); out.add("all"); }
            else if ((a.length == 3 && a[0].equalsIgnoreCase("give")) || (a.length == 2 && a[0].equalsIgnoreCase("resetcd")))
                for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
            String last = a[a.length - 1].toLowerCase(Locale.ROOT);
            out.removeIf(x -> !x.toLowerCase(Locale.ROOT).startsWith(last));
            return out;
        }

        @EventHandler
        public void onClick(InventoryClickEvent e) {
            if (!(e.getInventory().getHolder() instanceof MenuHolder)) return;
            e.setCancelled(true);
            ItemStack it = e.getCurrentItem();
            if (it == null || !(e.getWhoClicked() instanceof Player p)) return;
            Weapon w = pl.items.of(it);
            if (w != null) p.getInventory().addItem(pl.items.create(w));
        }
    }
}

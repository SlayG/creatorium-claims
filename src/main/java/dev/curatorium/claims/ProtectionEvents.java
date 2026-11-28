package dev.curatorium.claims;

import dev.curatorium.claims.data.Claim;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.fml.ModList;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SolidBucketItem;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.InteractionResult;

/** Hooks every vanilla/NeoForge way of changing or using things inside a claim. */
public final class ProtectionEvents {

    static void register(IEventBus bus) {
        bus.addListener(EventPriority.HIGH, BlockEvent.BreakEvent.class, ProtectionEvents::onBreak);
        bus.addListener(EventPriority.HIGH, BlockEvent.EntityPlaceEvent.class, ProtectionEvents::onPlace);
        bus.addListener(EventPriority.HIGH, PlayerInteractEvent.RightClickBlock.class, ProtectionEvents::onUseBlock);
        bus.addListener(EventPriority.HIGH, PlayerInteractEvent.EntityInteract.class, e -> onUseEntity(e, e.getTarget()));
        bus.addListener(EventPriority.HIGH, PlayerInteractEvent.EntityInteractSpecific.class, e -> onUseEntity(e, e.getTarget()));
        bus.addListener(EventPriority.HIGH, AttackEntityEvent.class, ProtectionEvents::onAttack);
        bus.addListener(ExplosionEvent.Detonate.class, ProtectionEvents::onExplosion);
        bus.addListener(EventPriority.HIGH, LivingIncomingDamageEvent.class, ProtectionEvents::onIncomingDamage);
        bus.addListener(MobEffectEvent.Applicable.class, ProtectionEvents::onEffect);
        bus.addListener(EntityMobGriefingEvent.class, ProtectionEvents::onMobGriefing);
        bus.addListener(EventPriority.HIGH, PistonEvent.Pre.class, ProtectionEvents::onPiston);
        bus.addListener(EventPriority.HIGH, PlayerInteractEvent.RightClickItem.class, ProtectionEvents::onUseItem);
        bus.addListener(ServerTickEvent.Post.class, e -> ClaimManager.get(e.getServer()).tick());
        bus.addListener(ServerStoppedEvent.class, e -> ClaimManager.reset());
        bus.addListener(net.neoforged.neoforge.event.RegisterCommandsEvent.class, e -> ClaimsCommands.register(e.getDispatcher()));
        bus.addListener(PlayerEvent.PlayerLoggedOutEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer sp) ClaimManager.get(sp.server).onLogout(sp);
        });
        bus.addListener(PlayerEvent.PlayerLoggedInEvent.class, e -> {
            if (e.getEntity() instanceof ServerPlayer sp) {
                ClaimManager m = ClaimManager.get(sp.server);
                m.syncTo(sp);
                m.onLogin(sp);
            }
        });
        if (ModList.get().isLoaded("createbigcannons")) dev.curatorium.claims.compat.CannonCompat.register(bus);
    }

    private static ClaimManager manager(Level level) {
        return level instanceof ServerLevel sl ? ClaimManager.get(sl.getServer()) : null;
    }

    private static void deny(Player player, Claim claim) {
        if (player instanceof ServerPlayer sp && !(player instanceof FakePlayer)) {
            sp.displayClientMessage(Component.translatable("message.creatorium_claims.protected", claim.ownerName), true);
        }
    }

    private static void onBreak(BlockEvent.BreakEvent e) {
        if (!(e.getLevel() instanceof Level level)) return;
        ClaimManager m = manager(level);
        if (m == null) return;
        Player player = e.getPlayer();
        // Only the owner (or an admin) may remove the stones themselves - disabled ones included,
        // even though they no longer protect the ground around them.
        if (ClaimsRegistry.isClaimStone(e.getState()) && player != null && !(player instanceof FakePlayer)) {
            Claim owning = m.claimWithStone(level, e.getPos());
            if (owning != null && !owning.owner.equals(player.getUUID()) && !m.isAdmin(player)) {
                e.setCanceled(true);
                deny(player, owning);
            }
            return;
        }
        Claim claim = m.claimAt(level, e.getPos());
        if (claim == null) return;
        if (!m.mayModify(level, e.getPos(), player, null)) {
            e.setCanceled(true);
            deny(player, claim);
        }
    }

    private static void onPlace(BlockEvent.EntityPlaceEvent e) {
        if (!(e.getLevel() instanceof ServerLevel level)) return;
        ClaimManager m = manager(level);
        Entity entity = e.getEntity();
        Claim claim = m.claimAt(level, e.getPos());
        if (claim != null && !m.mayModify(level, e.getPos(), entity, null)) {
            e.setCanceled(true);
            if (entity instanceof Player p) deny(p, claim);
            return;
        }
        if (e.getPlacedBlock().is(ClaimsRegistry.SIEGE_ENGINE.get())) {
            // Siege Engines only work from outside claims; refuse them inside any claim (projected out of ships).
            net.minecraft.world.phys.Vec3 w = dev.curatorium.claims.compat.SableCompat.toWorld(level, net.minecraft.world.phys.Vec3.atCenterOf(e.getPos()));
            if (m.claimAt(level.dimension(), net.minecraft.util.Mth.floor(w.x), net.minecraft.util.Mth.floor(w.z)) != null) {
                e.setCanceled(true);
                if (entity instanceof Player p) p.displayClientMessage(Component.translatable("message.creatorium_claims.engine_in_claim"), true);
                return;
            }
        }
        if (e.getPlacedBlock().is(ClaimsRegistry.CLAIM_STONE.get())) {
            if (!(entity instanceof ServerPlayer sp) || entity instanceof FakePlayer || !m.onStonePlaced(sp, level, e.getPos())) {
                e.setCanceled(true);
            }
        }
    }

    /** What a claim's "Doors & switches" setting covers. */
    private static boolean isSwitch(BlockState state) {
        return state.is(net.minecraft.tags.BlockTags.DOORS) || state.is(net.minecraft.tags.BlockTags.TRAPDOORS)
                || state.is(net.minecraft.tags.BlockTags.FENCE_GATES) || state.is(net.minecraft.tags.BlockTags.BUTTONS)
                || state.getBlock() instanceof net.minecraft.world.level.block.LeverBlock;
    }

    private static boolean isUsableAnywhere(BlockState state) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        List<? extends String> allowed = ClaimsConfig.USABLE_BLOCKS.get();
        for (String s : allowed) {
            if (s.startsWith("#")) {
                ResourceLocation tag = ResourceLocation.tryParse(s.substring(1));
                if (tag != null && state.is(TagKey.create(Registries.BLOCK, tag))) return true;
            } else if (s.equals(id.toString())) {
                return true;
            }
        }
        return false;
    }

    private static void onUseBlock(PlayerInteractEvent.RightClickBlock e) {
        Level level = e.getLevel();
        ClaimManager m = manager(level);
        if (m == null) return;
        BlockPos pos = e.getPos();
        Claim claim = m.claimAt(level, pos);
        // Placing against a block outside a claim can still put the block inside one; that
        // case is caught by onPlace. Here we only care about using the clicked block.
        if (claim == null) return;
        if (m.mayModify(level, pos, e.getEntity(), null)) return;
        // Anyone may open a Claim Stone: outsiders get its mailbox (and nothing else).
        if (ClaimsRegistry.isClaimStone(level.getBlockState(pos))) return;
        BlockState clicked = level.getBlockState(pos);
        // The config's usableBlocks (the Exchange terminal...): open to everyone, always.
        if (isUsableAnywhere(clicked)) return;
        // Doors, gates, buttons and levers: open to everyone unless the claim set Doors & switches to Members.
        if (claim.publicUse && isSwitch(clicked)) return;
        e.setCanceled(true);
        deny(e.getEntity(), claim);
        // The client already predicted the click; resync the blocks it may have changed.
        if (e.getEntity() instanceof ServerPlayer sp && !(sp instanceof FakePlayer)) {
            sp.connection.send(new ClientboundBlockUpdatePacket(level, pos));
            Direction face = e.getFace();
            if (face != null) sp.connection.send(new ClientboundBlockUpdatePacket(level, pos.relative(face)));
            sp.containerMenu.sendAllDataToRemote();
        }
    }

    /** Item frames, paintings, armour stands and chest minecarts/boats: always protected in claims. */
    private static boolean isDecorOrStorage(Entity target) {
        return target instanceof HangingEntity || target instanceof ArmorStand || target instanceof ContainerEntity;
    }

    /** Any non-hostile mob: animals, villagers, fish, bats, golems, allays, pets... */
    private static boolean isPassive(Entity target) {
        return target instanceof Mob && !(target instanceof Enemy);
    }

    /** Whether this entity is protected inside {@code claim} (which may be null). */
    private static boolean isProtectedEntity(Entity target, Claim claim) {
        if (claim == null) return false;
        return isDecorOrStorage(target) || (claim.protectPassives && isPassive(target));
    }

    private static <E extends PlayerInteractEvent & ICancellableEvent> void onUseEntity(E e, Entity target) {
        ClaimManager m = manager(e.getLevel());
        if (m == null) return;
        Claim claim = m.claimAt(e.getLevel(), target.blockPosition());
        // Interactions (shearing, leads, buckets, saddles...) are only blocked for animals, not
        // villagers, so outsiders can still trade.
        boolean guarded = claim != null && (isDecorOrStorage(target) || (claim.protectPassives && target instanceof Animal));
        if (guarded && !m.mayModify(e.getLevel(), target.blockPosition(), e.getEntity(), null)) {
            e.setCanceled(true);
            deny(e.getEntity(), claim);
        }
    }

    private static void onAttack(AttackEntityEvent e) {
        Entity target = e.getTarget();
        ClaimManager m = manager(target.level());
        if (m == null) return;
        Claim claim = m.claimAt(target.level(), target.blockPosition());
        if (isProtectedEntity(target, claim) && !m.mayModify(target.level(), target.blockPosition(), e.getEntity(), null)) {
            e.setCanceled(true);
            deny(e.getEntity(), claim);
        }
    }

    private static void onExplosion(ExplosionEvent.Detonate e) {
        ClaimManager m = manager(e.getLevel());
        if (m == null || !ClaimsConfig.BLOCK_EXPLOSIONS.get()) return;
        e.getAffectedBlocks().removeIf(p -> m.claimAt(e.getLevel(), p) != null);
        e.getAffectedEntities().removeIf(en -> isProtectedEntity(en, m.claimAt(e.getLevel(), en.blockPosition())));
    }

    /**
     * Catches every other way a player hurts a protected mob: arrows, tridents, thrown potions,
     * player-lit TNT, wolves... anything whose damage source traces back to a non-member.
     * Damage with no responsible player (lava, falling, hostile mobs) is left alone.
     */
    private static void onIncomingDamage(LivingIncomingDamageEvent e) {
        LivingEntity target = e.getEntity();
        ClaimManager m = manager(target.level());
        if (m == null || !(target instanceof Mob || isDecorOrStorage(target))) return;
        Claim claim = m.claimAt(target.level(), target.blockPosition());
        if (!isProtectedEntity(target, claim)) return;
        Entity attacker = e.getSource().getEntity();
        Player responsible = attacker instanceof Player p ? p
                : attacker instanceof OwnableEntity pet && pet.getOwner() instanceof Player owner ? owner : null;
        if (responsible == null) return;
        if (!m.mayModify(target.level(), target.blockPosition(), responsible, null)) {
            e.setCanceled(true);
            // Flame arrows (and similar) set the target alight before the hit lands; put that out
            // too, or it keeps taking burn damage with no attacker to block.
            if (!target.isInLava()) target.clearFire();
            deny(responsible, claim);
        }
    }

    /** Harmful potion effects (splash, lingering, tipped arrows) from non-members don't stick. */
    private static void onEffect(MobEffectEvent.Applicable e) {
        LivingEntity target = e.getEntity();
        Entity src = e.getEffectSource();
        if (!(src instanceof Player) && !(src instanceof Projectile)) return;
        if (e.getEffectInstance().getEffect().value().isBeneficial()) return;
        ClaimManager m = manager(target.level());
        if (m == null || !isPassive(target)) return;
        Claim claim = m.claimAt(target.level(), target.blockPosition());
        if (!isProtectedEntity(target, claim)) return;
        Player player = src instanceof Player p ? p : ((Projectile) src).getOwner() instanceof Player p2 ? p2 : null;
        if (player != null && !m.mayModify(target.level(), target.blockPosition(), player, null)) {
            e.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    private static void onMobGriefing(EntityMobGriefingEvent e) {
        Entity entity = e.getEntity();
        if (entity instanceof Player) return;
        ClaimManager m = manager(entity.level());
        if (m == null) return;
        Claim claim = m.claimAt(entity.level(), entity.blockPosition());
        if (claim == null) return;
        // Endermen follow the claim's own toggle; every other mob is blocked.
        if (entity instanceof EnderMan && claim.endermanGriefing) return;
        e.setCanGrief(false);
    }

    /**
     * Buckets work through "use item" (a raycast), not "use block", so they need their own
     * check: the targeted block and the block the fluid would go into must both be allowed.
     */
    private static void onUseItem(PlayerInteractEvent.RightClickItem e) {
        ItemStack stack = e.getItemStack();
        if (!(stack.getItem() instanceof BucketItem) && !(stack.getItem() instanceof SolidBucketItem)) return;
        Level level = e.getLevel();
        ClaimManager m = manager(level);
        if (m == null) return;
        Player player = e.getEntity();
        boolean empty = stack.is(Items.BUCKET);
        HitResult hit = player.pick(player.blockInteractionRange(), 1.0F, empty);
        if (!(hit instanceof BlockHitResult bhr) || hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = bhr.getBlockPos();
        BlockPos[] targets = {pos, pos.relative(bhr.getDirection())};
        for (BlockPos t : targets) {
            Claim claim = m.claimAt(level, t);
            if (claim != null && !m.mayModify(level, t, player, null)) {
                e.setCanceled(true);
                e.setCancellationResult(InteractionResult.FAIL);
                deny(player, claim);
                if (player instanceof ServerPlayer sp && !(sp instanceof FakePlayer)) {
                    sp.connection.send(new ClientboundBlockUpdatePacket(level, pos));
                    sp.connection.send(new ClientboundBlockUpdatePacket(level, targets[1]));
                    sp.inventoryMenu.sendAllDataToRemote();
                }
                return;
            }
        }
    }

    private static void onPiston(PistonEvent.Pre e) {
        if (!(e.getLevel() instanceof Level level)) return;
        ClaimManager m = manager(level);
        if (m == null) return;
        PistonStructureResolver resolver = e.getStructureHelper();
        if (resolver == null || !resolver.resolve()) return;
        Vec3 piston = Vec3.atCenterOf(e.getPos());
        Direction dir = e.getPistonMoveType().isExtend ? e.getDirection() : e.getDirection().getOpposite();
        for (BlockPos p : resolver.getToPush()) {
            if (!m.mayModify(level, p, null, piston) || !m.mayModify(level, p.relative(dir), null, piston)) { e.setCanceled(true); return; }
        }
        for (BlockPos p : resolver.getToDestroy()) {
            if (!m.mayModify(level, p, null, piston)) { e.setCanceled(true); return; }
        }
    }

    private ProtectionEvents() {}
}

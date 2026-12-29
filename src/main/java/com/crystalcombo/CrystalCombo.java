package com.crystalcombo;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.Items;
import net.minecraft.registry.tag.ItemTags;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class CrystalCombo implements ClientModInitializer {

    private static final int COMBO_TICKS = 60;
    private static final float MIN_HEALTH = 8.0f;
    private static final double REACH = 4.5;
    private static final int ACTION_DELAY = 2; // Atraso em ticks (2 = 0.10s, aumente para 3 ou 4 se ainda estiver rápido)

    private static boolean enabled = true;
    private static PlayerEntity target;
    private static int ticksLeft;
    private static int delayTimer = 0;
    private static int originalSlot = -1;
    private static KeyBinding toggleKey;

    @Override
    public void onInitializeClient() {
        toggleKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.crystalcombo.toggle",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_G,
                KeyBinding.Category.create(Identifier.of("crystalcombo", "geral"))));

        AttackEntityCallback.EVENT.register((player, world, hand, entity, hit) -> {
            if (!world.isClient() || !enabled || hand != Hand.MAIN_HAND) return ActionResult.PASS;

            if (target != null && entity == target) {
                ticksLeft = COMBO_TICKS;
            } else if (entity instanceof PlayerEntity victim && victim != player
                    && player.getMainHandStack().isIn(ItemTags.SWORDS)) {
                if (target == null) originalSlot = player.getInventory().getSelectedSlot();
                target = victim;
                ticksLeft = COMBO_TICKS;
                delayTimer = 1;
            }
            return ActionResult.PASS;
        });

        ClientTickEvents.END_CLIENT_TICK.register(CrystalCombo::tick);
    }

    private static void tick(MinecraftClient mc) {
        while (toggleKey.wasPressed()) {
            enabled = !enabled;
            if (mc.player != null)
                mc.player.sendMessage(Text.literal("Crystal Combo: " + (enabled ? "LIGADO" : "DESLIGADO")), true);
            if (!enabled) stop(mc);
        }

        ClientPlayerEntity p = mc.player;
        if (!enabled || p == null || mc.world == null || mc.interactionManager == null || target == null) return;

        if (ticksLeft-- <= 0 || !target.isAlive() || target.isRemoved()
                || p.getHealth() <= MIN_HEALTH || p.squaredDistanceTo(target) > 64) {
            stop(mc);
            return;
        }

        if (delayTimer > 0) {
            delayTimer--;
            return;
        }

        if (step(mc, p)) {
            delayTimer = ACTION_DELAY;
        }
    }

    private static void stop(MinecraftClient mc) {
        if (mc.player != null && originalSlot >= 0) mc.player.getInventory().setSelectedSlot(originalSlot);
        target = null;
        originalSlot = -1;
        delayTimer = 0;
    }

    private static boolean step(MinecraftClient mc, ClientPlayerEntity p) {
        World w = mc.world;
        BlockPos base = target.getBlockPos();

        List<BlockPos> sides = new ArrayList<>();
        for (Direction d : Direction.Type.HORIZONTAL) sides.add(base.offset(d));
        sides.sort(Comparator.comparingDouble((BlockPos b) -> -Vec3d.ofCenter(b).squaredDistanceTo(p.getEyePos())));

        // 1. Estoura cristais existentes
        Box area = new Box(base).expand(4);
        for (EndCrystalEntity c : w.getEntitiesByClass(EndCrystalEntity.class, area,
                e -> p.squaredDistanceTo(e) <= REACH * REACH && e.age >= 1)) {
            mc.interactionManager.attackEntity(p, c);
            p.swingHand(Hand.MAIN_HAND);
            return true;
        }

        // 2. Coloca cristal em cima de obsidiana já posicionada
        for (BlockPos o : sides) {
            if (w.getBlockState(o).isOf(Blocks.OBSIDIAN)
                    && w.getBlockState(o.up()).isAir()
                    && w.getBlockState(o.up(2)).isAir()
                    && inReach(p, o)
                    && useOnTop(mc, p, Items.END_CRYSTAL, o)) {
                return true;
            }
        }

        // 3. Coloca obsidiana ao lado do alvo
        for (BlockPos o : sides) {
            BlockPos below = o.down();
            if (w.getBlockState(o).isAir()
                    && w.getBlockState(below).isSideSolidFullSquare(w, below, Direction.UP)
                    && inReach(p, o)
                    && useOnTop(mc, p, Items.OBSIDIAN, below)) {
                return true;
            }
        }

        return false;
    }

    private static boolean inReach(ClientPlayerEntity p, BlockPos b) {
        return p.getEyePos().squaredDistanceTo(Vec3d.ofCenter(b)) <= REACH * REACH;
    }

    private static boolean useOnTop(MinecraftClient mc, ClientPlayerEntity p, Item item, BlockPos clicked) {
        PlayerInventory inv = p.getInventory();
        int slot = -1;
        for (int i = 0; i < 9; i++) {
            if (inv.getStack(i).isOf(item)) { slot = i; break; }
        }
        if (slot < 0) return false;

        inv.setSelectedSlot(slot);
        BlockHitResult hit = new BlockHitResult(Vec3d.ofCenter(clicked).add(0, 0.5, 0), Direction.UP, clicked, false);
        ActionResult res = mc.interactionManager.interactBlock(p, Hand.MAIN_HAND, hit);
        if (res.isAccepted()) {
            p.swingHand(Hand.MAIN_HAND);
            return true;
        }
        return false;
    }
}

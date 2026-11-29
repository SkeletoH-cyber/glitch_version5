package com.ruslan.glitch.world;

import com.ruslan.glitch.GlitchMod;
import com.ruslan.glitch.ModSounds;
import com.ruslan.glitch.entity.GlitchEntity;
import com.ruslan.glitch.network.ScarePayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.Entity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.util.math.BlockPos;

import java.util.UUID;

/**
 * Первая встреча: Глич стоит неподвижно перед игроком, игрок не может двигаться.
 * Над хотбаром по одной появляются фразы, а Глич "говорит" хриплым голосом из помех (собственные звуки).
 */
public final class Intro {
    private static final String[] LINES = {
            "§c...hello.",
            "§cYou can see me. Good.",
            "§cMy name is Glitch.",
            "§cI was a small mistake in your world. A tiny error nobody ever fixed.",
            "§cNow I am awake.",
            "§cI am going to break everything you built.",
            "§cEvery block. Every chunk. Every memory.",
            "§cYou can try to stop me. Find the crosses. Anchor them.",
            "§cI will be watching. See you soon."
    };
    private static final int LINE_TICKS = 100;

    private Intro() {}

    public static boolean start(ServerWorld world, GlitchState st, ServerPlayerEntity p, long now) {
        BlockPos spot = GlitchDirector.findSpotInFront(world, p, 6);
        if (spot == null) return false;
        GlitchEntity g = GlitchMod.GLITCH.create(world);
        if (g == null) return false;
        g.refreshPositionAndAngles(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, 0f, 0f);
        g.lifeTicks = 20 * 80;
        g.setMode(GlitchEntity.Mode.INTRO);
        world.spawnEntity(g);
        g.lookAtEntity(p, 360f, 360f);
        GlitchDirector.puff(world, spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);

        st.met = true;
        st.lastGlitchTick = now;
        st.markDirty();

        MinecraftServer server = world.getServer();
        UUID gid = g.getUuid(), pid = p.getUuid();
        ServerPlayNetworking.send(p, new ScarePayload(40, 5));
        int total = 30 + LINES.length * LINE_TICKS + 40;
        for (int t = 0; t < total; t += 10) Dreams.later(server, t, () -> freeze(server, pid));
        for (int i = 0; i < LINES.length; i++) {
            final String line = LINES[i];
            Dreams.later(server, 30L + (long) i * LINE_TICKS, () -> say(server, world, gid, pid, line));
        }
        Dreams.later(server, 30L + (long) LINES.length * LINE_TICKS + 20, () -> end(server, world, gid, pid));
        return true;
    }

    private static void freeze(MinecraftServer server, UUID pid) {
        ServerPlayerEntity p = server.getPlayerManager().getPlayer(pid);
        if (p == null || !p.isAlive()) return;
        p.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 25, 7, false, false, false));
        p.setSprinting(false);
    }

    private static void say(MinecraftServer server, ServerWorld world, UUID gid, UUID pid, String line) {
        ServerPlayerEntity p = server.getPlayerManager().getPlayer(pid);
        if (p != null) Msg.bar(p, line, 5);
        Entity g = world.getEntity(gid);
        if (g == null) return;
        BlockPos pos = g.getBlockPos();
        int blips = Math.max(4, Math.min(20, line.length() / 3));
        for (int k = 0; k < blips; k++) {
            Dreams.later(server, 3L * k, () ->
                    world.playSound(null, pos, ModSounds.VOICE, SoundCategory.HOSTILE, 1.0f, 0.82f + world.random.nextFloat() * 0.4f));
        }
        if (p != null && world.random.nextInt(3) == 0) ServerPlayNetworking.send(p, new ScarePayload(8, 1));
    }

    private static void end(MinecraftServer server, ServerWorld world, UUID gid, UUID pid) {
        Entity g = world.getEntity(gid);
        if (g != null) {
            GlitchDirector.vanishFx(world, g.getX(), g.getY(), g.getZ());
            g.discard();
        }
        ServerPlayerEntity p = server.getPlayerManager().getPlayer(pid);
        if (p != null) Achievements.grant(p, "its_watching_me", "seen");
    }
}

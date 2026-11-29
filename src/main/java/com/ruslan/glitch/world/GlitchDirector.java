package com.ruslan.glitch.world;

import com.ruslan.glitch.GlitchMod;
import com.ruslan.glitch.ModSounds;
import com.ruslan.glitch.block.ModBlocks;
import com.ruslan.glitch.entity.GlitchEntity;
import com.ruslan.glitch.network.ScarePayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.RedstoneTorchBlock;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LightningEntity;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleFadeS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.TypeFilter;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * "Режиссёр". До того как Глич "зайдёт" (после первого мира Глича) не происходит ничего: ни звуков, ни текстов.
 * Дальше все события начинаются со второго игрового дня и усиливаются по стадиям.
 */
public final class GlitchDirector {
    private GlitchDirector() {}

    private static final String[] STAGE_TEXT = {
            null,
            "§8§k||§r §7Something feels different...§r §8§k||",
            "§8The world trembles. Blocks vanish.",
            "§4§k|||§r §cGlitch is awake§r §4§k|||",
            "§4Chunks are crumbling...",
            "§4§lTHE WORLD IS COLLAPSING"
    };

    private static final String[] MESSAGES = {
            "§8§k||||§r §7Are you still there?§r §8§k||||",
            "§4§kXXX§r §cThis world is not real§r §4§kXXX",
            "§8Glitch is watching you",
            "§7Error: block not found",
            "§c0x0000FFFF §8- reality fault",
            "§8§k|||§r §7Don't turn around§r §8§k|||",
            "§7Something moved behind you.",
            "§8You feel like you're being counted.",
            "§7The air feels wrong.",
            "§8§kXX§r §7It remembers your name§r §8§kXX",
            "§7Did that tree always look like that?",
            "§8Nothing is following you. Keep walking."
    };

    private static final String[] LINES_EARLY = {"hi", "it's me", "can you hear me?", "hello?", "nice world",
            "i like it here", "is anyone there?", "i'm new here", "you can see me, right?"};
    private static final String[] LINES_MID = {"i can see you", "i'm watching you", "don't look away",
            "nice base. shame if it vanished", "did you hear that?", "i like what you built", "you're not alone",
            "why are you running?", "i'm closer than you think", "i know where you sleep", "i moved something. can you tell?"};
    private static final String[] LINES_LATE = {"you can't leave", "this world is mine now", "i'm right behind you",
            "you can't stop me", "run", "i'm still here", "it's almost over", "everything will fade",
            "you can't wake up", "there's nowhere left to hide", "look at what you've done"};
    private static final String[] WATCH_LINES = {"i'm watching you", "i can see you", "don't look away", "you can't hide"};

    // ------------------------------------------------------------------ речь Глича

    public static String lineFor(int stage, Random r) {
        String[] a = stage <= 1 ? LINES_EARLY : stage <= 3 ? LINES_MID : LINES_LATE;
        return a[r.nextInt(a.length)];
    }

    /** Глич пишет в общий чат от своего имени. */
    public static void say(MinecraftServer server, String msg) {
        server.getPlayerManager().broadcast(Text.literal("<§cGlitch§r> " + msg), false);
    }

    // ------------------------------------------------------------------ главный тик

    public static void tick(ServerWorld world) {
        if (world.getRegistryKey() != World.OVERWORLD) return;
        MinecraftServer server = world.getServer();
        GlitchState st = GlitchState.get(server);
        if (st.banished || st.destroyed) return;
        List<ServerPlayerEntity> players = world.getPlayers();
        if (players.isEmpty()) return;

        long now = world.getTime();
        if (!st.joined) { // до захода Глича мир молчит
            if (now % 20 == 0) Dreams.maybeForceFirst(server, world, players, now);
            return;
        }

        long dayTime = world.getTimeOfDay();
        long elapsed = Math.max(0, dayTime - st.startTick);
        int newStage = GlitchState.stageFor(elapsed);
        if (newStage != st.stage) {
            boolean up = newStage > st.stage;
            st.stage = newStage;
            st.markDirty();
            if (up) announceStage(players, newStage);
        }

        ChunkEraser.tick(world);

        if (st.ritualProgress >= GlitchState.ANCHORS_NEEDED) {
            ritual(world, st, players, now);
            return;
        }

        if (now % 20 != 0) return;
        long dayIdx = dayTime / GlitchState.DAY;
        if (dayIdx < 1) return; // манипуляции начинаются со второго дня
        secondly(world, st, players, now, dayIdx);
    }

    private static void secondly(ServerWorld world, GlitchState st, List<ServerPlayerEntity> players, long now, long dayIdx) {
        Random r = world.random;
        MinecraftServer server = world.getServer();
        ServerPlayerEntity p = players.get(r.nextInt(players.size()));
        int stage = st.stage;

        if (stage >= 5) {
            collapse(world, st, players, now);
            return;
        }
        if (stage < 1) return; // первые полдня после захода Глича: тишина

        // первая встреча: Глич стоит перед игроком и знакомится
        if (stage >= 2 && !st.met) {
            if (now - st.lastGlitchTick > 1200 && r.nextInt(25) == 0) Intro.start(world, st, p, now);
            return;
        }

        // Глич сам тянет игрока в свои миры
        if (stage >= 2 && st.visited < Locations.COUNT && dayIdx >= st.lastVisitDay + 1 && r.nextInt(600) == 0) {
            Dreams.pull(server, p);
        }

        if (st.crossesSpawned < GlitchState.MAX_CROSSES && now - st.lastCrossTick > 6000 && r.nextInt(4) == 0) {
            spawnCrossNear(world, st, p, now);
        }
        if (stage >= 2 && st.skyCrosses < 6 && now - st.lastDecoTick > 7000 && r.nextInt(8) == 0) {
            spawnDecoCross(world, st, p, now);
        }
        // постройки: редко и далеко друг от друга
        if (st.structuresSpawned < 6 && now - st.lastStructureTick > 18000 && r.nextInt(12) == 0) {
            spawnStructureNear(world, st, p, now);
        }
        // мир понемногу заражается: деревья и земля вокруг
        if (r.nextInt(Math.max(2, 7 - stage)) == 0) Infection.pass(world, p, 1 + stage / 2);

        // тряска экрана и помехи: чем дальше от спавна, тем чаще
        double fromSpawn = Math.sqrt(p.getX() * p.getX() + p.getZ() * p.getZ());
        int wobble = switch (stage) { case 1 -> 320; case 2 -> 200; case 3 -> 140; default -> 100; };
        if (fromSpawn > 400) wobble /= 2;
        if (r.nextInt(wobble) == 0) {
            ServerPlayNetworking.send(p, new ScarePayload(30 + r.nextInt(50), r.nextInt(3) == 0 ? 5 : 4));
        }

        int period = switch (stage) { case 1 -> 260; case 2 -> 160; case 3 -> 110; default -> 75; };
        if (r.nextInt(period) == 0) ambientEvent(world, st, p, dayIdx);

        int speakPeriod = switch (stage) { case 1 -> 420; case 2 -> 260; case 3 -> 180; default -> 110; };
        if (r.nextInt(speakPeriod) == 0) say(server, lineFor(stage, r));

        if (stage >= 2 && now - st.lastSkyTick > 6000 && r.nextInt(30) == 0) {
            if (spawnSkyWatcher(world, p)) {
                st.lastSkyTick = now;
                st.markDirty();
            }
        }
        if (stage >= 3) {
            long cooldown = stage == 3 ? 9000 : 5000;
            if (now - st.lastGlitchTick > cooldown && r.nextInt(8) == 0) appear(world, st, p, now);
        }
        if (stage >= 4 && now - st.lastEventTick > 1800 && r.nextInt(10) == 0) {
            eraseNearbyChunk(world, st, p, now);
        }
    }

    // ------------------------------------------------------------------ события

    private static void announceStage(List<ServerPlayerEntity> players, int stage) {
        if (stage >= STAGE_TEXT.length || STAGE_TEXT[stage] == null) return;
        for (ServerPlayerEntity p : players) {
            Msg.bar(p, STAGE_TEXT[stage], 9);
            if (stage >= 4) {
                ServerPlayNetworking.send(p, new ScarePayload(160, 9)); // чёрный экран, сирена и бегущий текст
            } else {
                ServerPlayNetworking.send(p, new ScarePayload(15, 1));
            }
        }
    }

    private static void ambientEvent(ServerWorld world, GlitchState st, ServerPlayerEntity p, long dayIdx) {
        Random r = world.random;
        int pool = st.stage >= 3 ? 10 : st.stage >= 2 ? 8 : 4;
        switch (r.nextInt(pool)) {
            case 0, 1 -> whisper(world, p);
            case 2 -> ServerPlayNetworking.send(p, new ScarePayload(10 + r.nextInt(10), 1));
            case 3 -> Msg.bar(p, MESSAGES[r.nextInt(MESSAGES.length)], 8);
            case 4 -> vanishLights(world, p);
            case 5 -> vanishBlocks(world, p, st.stage >= 4 ? 4 : 2);
            case 6 -> {
                p.addStatusEffect(new StatusEffectInstance(StatusEffects.DARKNESS, 100, 0));
                whisper(world, p);
            }
            case 7 -> ServerPlayNetworking.send(p, new ScarePayload(3 + r.nextInt(3), 0)); // кадр-вспышка
            case 8 -> scareEvent(p, r);
            default -> {
                // самый страшный скример: очень редко, не чаще раза в игровой день
                if (st.stage >= 4 && dayIdx > st.lastUltimateDay && r.nextInt(8) == 0) {
                    st.lastUltimateDay = dayIdx;
                    st.markDirty();
                    ServerPlayNetworking.send(p, new ScarePayload(100, 6));
                } else {
                    scareEvent(p, r);
                }
            }
        }
    }

    /** Обычные скримеры: лицо, ложная ошибка игры, глаза во тьме. */
    private static void scareEvent(ServerPlayerEntity p, Random r) {
        int roll = r.nextInt(100);
        if (roll < 55) ServerPlayNetworking.send(p, new ScarePayload(20 + r.nextInt(30), 0));
        else if (roll < 78) ServerPlayNetworking.send(p, new ScarePayload(50, 7));
        else ServerPlayNetworking.send(p, new ScarePayload(60, 8));
    }

    /** Редкие тихие "глитч-звуки": собственные, разные, с разной высотой и небольшой громкостью. */
    private static void whisper(ServerWorld world, ServerPlayerEntity p) {
        Random r = world.random;
        SoundEvent s = ModSounds.AMBIENT_POOL[r.nextInt(ModSounds.AMBIENT_POOL.length)];
        BlockPos at = p.getBlockPos().add(r.nextInt(17) - 8, 0, r.nextInt(17) - 8);
        world.playSound(null, at, s, SoundCategory.AMBIENT, 0.35f + r.nextFloat() * 0.35f, 0.75f + r.nextFloat() * 0.5f);
    }

    private static boolean underPlayer(ServerPlayerEntity p, BlockPos pos) {
        return Math.abs(pos.getX() - p.getBlockX()) <= 1
                && Math.abs(pos.getZ() - p.getBlockZ()) <= 1
                && pos.getY() < p.getBlockY() && pos.getY() >= p.getBlockY() - 3;
    }

    private static boolean protectedBlock(BlockState s) {
        return s.isAir() || s.isOf(Blocks.BEDROCK) || s.isOf(Blocks.NETHERRACK) || ModBlocks.ALL.contains(s.getBlock())
                || s.isOf(Blocks.CRYING_OBSIDIAN) || s.isOf(Blocks.REDSTONE_TORCH);
    }

    private static void vanishBlocks(ServerWorld world, ServerPlayerEntity p, int radius) {
        Random r = world.random;
        BlockPos c = p.getBlockPos().add(r.nextInt(25) - 12, r.nextInt(5) - 1, r.nextInt(25) - 12);
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dy * dy + dz * dz > radius * radius + 1) continue;
                    m.set(c.getX() + dx, c.getY() + dy, c.getZ() + dz);
                    if (underPlayer(p, m)) continue;
                    if (protectedBlock(world.getBlockState(m))) continue;
                    world.setBlockState(m, Blocks.AIR.getDefaultState(), ChunkEraser.FLAGS);
                }
            }
        }
        puff(world, c.getX() + 0.5, c.getY(), c.getZ() + 0.5);
    }

    private static void vanishLights(ServerWorld world, ServerPlayerEntity p) {
        Random r = world.random;
        BlockPos.Mutable m = new BlockPos.Mutable();
        int removed = 0;
        for (int i = 0; i < 60 && removed < 2; i++) {
            m.set(p.getBlockX() + r.nextInt(21) - 10, p.getBlockY() + r.nextInt(9) - 4, p.getBlockZ() + r.nextInt(21) - 10);
            BlockState s = world.getBlockState(m);
            if (s.getLuminance() > 0 && s.getFluidState().isEmpty() && !protectedBlock(s)) {
                world.setBlockState(m, Blocks.AIR.getDefaultState(), ChunkEraser.FLAGS);
                removed++;
            }
        }
    }

    public static void puff(ServerWorld w, double x, double y, double z) {
        w.spawnParticles(ParticleTypes.PORTAL, x, y + 1, z, 40, 0.4, 0.8, 0.4, 0.6);
        w.spawnParticles(ParticleTypes.SMOKE, x, y + 1, z, 12, 0.3, 0.6, 0.3, 0.02);
    }

    /** Исчезновение Глича: облако частиц, "рассыпание" и тихий собственный звук. */
    public static void vanishFx(ServerWorld w, double x, double y, double z) {
        puff(w, x, y, z);
        w.spawnParticles(ParticleTypes.REVERSE_PORTAL, x, y + 1, z, 70, 0.5, 1.0, 0.5, 0.18);
        w.spawnParticles(ParticleTypes.END_ROD, x, y + 1, z, 20, 0.4, 0.9, 0.4, 0.05);
        w.playSound(null, BlockPos.ofFloored(x, y, z), ModSounds.ENTITY_TELEPORT, SoundCategory.HOSTILE, 0.6f, 0.6f);
    }

    /** Косметическая молния (без урона и огня) возле игрока. */
    private static void lightning(ServerWorld world, ServerPlayerEntity p) {
        Random r = world.random;
        LightningEntity bolt = EntityType.LIGHTNING_BOLT.create(world);
        if (bolt == null) return;
        int x = p.getBlockX() + r.nextInt(41) - 20, z = p.getBlockZ() + r.nextInt(41) - 20;
        int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z);
        bolt.refreshPositionAfterTeleport(x + 0.5, y, z + 0.5);
        bolt.setCosmetic(true);
        world.spawnEntity(bolt);
    }

    // ------------------------------------------------------------------ кресты (парят в небе, без опоры)

    /** Ритуальные кресты: далеко (80-150 блоков) и высоко в небе, без земли под ними. */
    public static boolean spawnCrossNear(ServerWorld world, GlitchState st, ServerPlayerEntity p, long now) {
        Random r = world.random;
        for (int i = 0; i < 14; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            int d = 80 + r.nextInt(71);
            int x = p.getBlockX() + (int) (Math.cos(ang) * d);
            int z = p.getBlockZ() + (int) (Math.sin(ang) * d);
            if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) continue;
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos base = new BlockPos(x, y + 20 + r.nextInt(30), z);
            buildCross(world, base, r.nextBoolean());
            st.addCross(base.up(1));
            st.crossesSpawned++;
            st.lastCrossTick = now;
            st.markDirty();
            return true;
        }
        return false;
    }

    /** Перевёрнутый крест: балка 5 блоков, перекладина низко, сверху красный (редстоуновый) факел. Никакой опоры. */
    private static void buildCross(ServerWorld world, BlockPos base, boolean axisX) {
        BlockState rack = Blocks.NETHERRACK.getDefaultState();
        for (int dy = 0; dy < 5; dy++) world.setBlockState(base.up(dy), rack, 3);
        BlockPos center = base.up(1);
        world.setBlockState(center, Blocks.CRYING_OBSIDIAN.getDefaultState(), 3);
        world.setBlockState(axisX ? center.east() : center.south(), rack, 3);
        world.setBlockState(axisX ? center.west() : center.north(), rack, 3);
        world.setBlockState(base.up(5), Blocks.REDSTONE_TORCH.getDefaultState().with(RedstoneTorchBlock.LIT, true), 3);
    }

    /** Огромные декоративные кресты высоко в небе (ритуалу не помогают): просто смотрят сверху. */
    private static void spawnDecoCross(ServerWorld world, GlitchState st, ServerPlayerEntity p, long now) {
        Random r = world.random;
        for (int i = 0; i < 10; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            int d = 110 + r.nextInt(80);
            int x = p.getBlockX() + (int) (Math.cos(ang) * d);
            int z = p.getBlockZ() + (int) (Math.sin(ang) * d);
            if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) continue;
            int y = world.getTopY(Heightmap.Type.MOTION_BLOCKING_NO_LEAVES, x, z) + 55 + r.nextInt(25);
            boolean axisX = r.nextBoolean();
            BlockState rack = Blocks.NETHERRACK.getDefaultState();
            for (int dy = 0; dy < 11; dy++) world.setBlockState(new BlockPos(x, y + dy, z), rack, 3);
            for (int k = -3; k <= 3; k++) {
                world.setBlockState(new BlockPos(x + (axisX ? k : 0), y + 3, z + (axisX ? 0 : k)), rack, 3);
            }
            world.setBlockState(new BlockPos(x, y + 3, z), Blocks.CRYING_OBSIDIAN.getDefaultState(), 3);
            world.setBlockState(new BlockPos(x, y + 11, z), Blocks.REDSTONE_TORCH.getDefaultState().with(RedstoneTorchBlock.LIT, true), 3);
            st.skyCrosses++;
            st.lastDecoTick = now;
            st.markDirty();
            return;
        }
    }

    public static void eraseCross(ServerWorld world, BlockPos center) {
        for (int dy = -1; dy <= 4; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (Math.abs(dx) + Math.abs(dz) > 1) continue;
                    BlockPos p = center.add(dx, dy, dz);
                    BlockState s = world.getBlockState(p);
                    if (s.isOf(Blocks.NETHERRACK) || s.isOf(Blocks.CRYING_OBSIDIAN) || s.isOf(Blocks.REDSTONE_TORCH)) {
                        world.setBlockState(p, Blocks.AIR.getDefaultState(), 3);
                    }
                }
            }
        }
        puff(world, center.getX() + 0.5, center.getY(), center.getZ() + 0.5);
    }

    /** Постройки из блоков Глича: редко, далеко (60-130 блоков) и не ближе 200 блоков к уже построенным. */
    private static void spawnStructureNear(ServerWorld world, GlitchState st, ServerPlayerEntity p, long now) {
        Random r = world.random;
        for (int i = 0; i < 10; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            int d = 70 + r.nextInt(60);
            int x = p.getBlockX() + (int) (Math.cos(ang) * d);
            int z = p.getBlockZ() + (int) (Math.sin(ang) * d);
            if (!st.farFromStructures(x, z, 200)) continue;
            String name = Structures.NAMES[r.nextInt(Structures.NAMES.length)];
            if (Structures.placeAtSurface(world, x, z, name, r)) {
                st.structuresSpawned++;
                st.lastStructureTick = now;
                st.addStructure(x, z);
                return;
            }
        }
    }

    // ------------------------------------------------------------------ Глич

    private static void appear(ServerWorld world, GlitchState st, ServerPlayerEntity p, long now) {
        Random r = world.random;
        int roll = r.nextInt(100);
        GlitchEntity.Mode mode;
        if (st.stage == 3) {
            mode = roll < 30 ? GlitchEntity.Mode.WATCH : roll < 50 ? GlitchEntity.Mode.SKY
                    : roll < 80 ? GlitchEntity.Mode.STRIKE : GlitchEntity.Mode.HUNT;
        } else {
            mode = roll < 15 ? GlitchEntity.Mode.WATCH : roll < 30 ? GlitchEntity.Mode.SKY
                    : roll < 65 ? GlitchEntity.Mode.STRIKE : GlitchEntity.Mode.HUNT;
        }

        if (mode == GlitchEntity.Mode.SKY) {
            if (spawnSkyWatcher(world, p)) {
                st.lastGlitchTick = now;
                st.lastSkyTick = now;
                st.markDirty();
            }
            return;
        }

        BlockPos spot;
        if (mode == GlitchEntity.Mode.WATCH) {
            spot = findSpotInFront(world, p, 28 + r.nextInt(8));
            if (spot == null) spot = findSpotAround(world, p.getBlockPos(), 20, 32);
        } else {
            spot = findSpotInFront(world, p, 7 + r.nextInt(3));
        }
        if (spot == null) return;

        int life = mode == GlitchEntity.Mode.WATCH ? 20 * 45 : 20 * (30 + r.nextInt(30));
        GlitchEntity g = spawnGlitch(world, p, spot, mode, life);
        if (g == null) return;
        st.lastGlitchTick = now;
        if (mode != GlitchEntity.Mode.WATCH && now - st.lastScareTick > 3000) {
            st.lastScareTick = now;
            scareEvent(p, r);
        }
        if (mode == GlitchEntity.Mode.WATCH) say(world.getServer(), WATCH_LINES[r.nextInt(WATCH_LINES.length)]);
        else if (r.nextInt(3) == 0) say(world.getServer(), "hi");
        st.markDirty();
    }

    /** Глич висит высоко в небе и наблюдает: исчезает, когда на него посмотрят, или через минуту. */
    public static boolean spawnSkyWatcher(ServerWorld world, ServerPlayerEntity p) {
        Random r = world.random;
        for (int i = 0; i < 10; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            int d = 35 + r.nextInt(30);
            int x = p.getBlockX() + (int) (Math.cos(ang) * d);
            int z = p.getBlockZ() + (int) (Math.sin(ang) * d);
            int y = p.getBlockY() + 22 + r.nextInt(16);
            if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) continue;
            BlockPos pos = new BlockPos(x, y, z);
            if (!world.getBlockState(pos).isAir() || !world.getBlockState(pos.up()).isAir()) continue;
            return spawnGlitch(world, p, pos, GlitchEntity.Mode.SKY, 20 * 60) != null;
        }
        return false;
    }

    /** HUNT-Глич перед игроком (команды, ритуал, финал). */
    public static GlitchEntity spawnGlitchNear(ServerPlayerEntity player, int dist) {
        ServerWorld world = (ServerWorld) player.getWorld();
        BlockPos spot = findSpotInFront(world, player, dist);
        if (spot == null) return null;
        return spawnGlitch(world, player, spot, GlitchEntity.Mode.HUNT, 20 * 30 + world.random.nextInt(20 * 30));
    }

    public static GlitchEntity spawnGlitch(ServerWorld world, ServerPlayerEntity player, BlockPos spot,
                                           GlitchEntity.Mode mode, int life) {
        GlitchEntity g = GlitchMod.GLITCH.create(world);
        if (g == null) return null;
        g.refreshPositionAndAngles(spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5, world.random.nextFloat() * 360f, 0f);
        g.lifeTicks = life;
        g.setMode(mode);
        if (mode == GlitchEntity.Mode.HUNT || mode == GlitchEntity.Mode.STRIKE) g.setTarget(player);
        world.spawnEntity(g);
        g.lookAtEntity(player, 360f, 360f);
        puff(world, spot.getX() + 0.5, spot.getY(), spot.getZ() + 0.5);
        return g;
    }

    /** Когда убит игрок (или он ушёл), все Глич-сущности пропадают с эффектом. */
    public static void vanishAllGlitches(MinecraftServer server) {
        for (ServerWorld w : server.getWorlds()) {
            for (GlitchEntity g : w.getEntitiesByType(TypeFilter.instanceOf(GlitchEntity.class), e -> true)) {
                vanishFx(w, g.getX(), g.getY(), g.getZ());
                g.discard();
            }
        }
    }

    public static BlockPos findSpotInFront(ServerWorld world, ServerPlayerEntity p, int dist) {
        Random r = world.random;
        Vec3d look = p.getRotationVec(1.0f);
        double lx = look.x, lz = look.z;
        double len = Math.sqrt(lx * lx + lz * lz);
        if (len < 0.01) { lx = 1; lz = 0; len = 1; }
        lx /= len;
        lz /= len;
        BlockPos base = p.getBlockPos();
        for (int sign = 1; sign >= -1; sign -= 2) {
            for (int i = 0; i < 10; i++) {
                int d = Math.max(3, dist - i % 4);
                int x = base.getX() + (int) Math.round(lx * d * sign) + r.nextInt(3) - 1;
                int z = base.getZ() + (int) Math.round(lz * d * sign) + r.nextInt(3) - 1;
                BlockPos s = standableNear(world, x, base.getY(), z);
                if (s != null) return s;
            }
        }
        return null;
    }

    public static BlockPos findSpotAround(ServerWorld world, BlockPos center, int minD, int maxD) {
        Random r = world.random;
        for (int i = 0; i < 14; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            int d = minD + r.nextInt(Math.max(1, maxD - minD + 1));
            int x = center.getX() + (int) Math.round(Math.cos(ang) * d);
            int z = center.getZ() + (int) Math.round(Math.sin(ang) * d);
            BlockPos s = standableNear(world, x, center.getY(), z);
            if (s != null) return s;
        }
        return null;
    }

    private static BlockPos standableNear(ServerWorld world, int x, int y, int z) {
        if (!world.getChunkManager().isChunkLoaded(x >> 4, z >> 4)) return null;
        int[] dys = {0, 1, -1, 2, -2, 3, -3, 4, -4, 5, -5, 6, -6, 8, -8};
        for (int dy : dys) {
            BlockPos p = new BlockPos(x, y + dy, z);
            if (world.getBlockState(p).isAir() && world.getBlockState(p.up()).isAir()
                    && world.getBlockState(p.down()).isSolidBlock(world, p.down())) {
                return p;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ чанки и финал

    private static void eraseNearbyChunk(ServerWorld world, GlitchState st, ServerPlayerEntity p, long now) {
        Random r = world.random;
        ChunkPos c = p.getChunkPos();
        for (int i = 0; i < 10; i++) {
            int dx = r.nextInt(9) - 4, dz = r.nextInt(9) - 4;
            if (Math.abs(dx) < 2 && Math.abs(dz) < 2) continue;
            if (!world.getChunkManager().isChunkLoaded(c.x + dx, c.z + dz)) continue;
            ChunkEraser.enqueue(new ChunkPos(c.x + dx, c.z + dz));
            st.lastEventTick = now;
            st.markDirty();
            ServerPlayNetworking.send(p, new ScarePayload(20, 1));
            whisper(world, p);
            return;
        }
    }

    private static void seedChunks(ServerWorld world, List<ServerPlayerEntity> players, int radius) {
        List<ChunkPos> list = new ArrayList<>();
        for (ServerPlayerEntity p : players) {
            ChunkPos c = p.getChunkPos();
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dz * dz <= radius * radius) list.add(new ChunkPos(c.x + dx, c.z + dz));
                }
            }
        }
        list.sort(Comparator.comparingDouble((ChunkPos cp) -> -minDist2(cp, players)));
        for (ChunkPos cp : list) {
            if (world.getChunkManager().isChunkLoaded(cp.x, cp.z)) ChunkEraser.enqueue(cp);
        }
    }

    private static double minDist2(ChunkPos cp, List<ServerPlayerEntity> players) {
        double best = Double.MAX_VALUE;
        for (ServerPlayerEntity p : players) {
            ChunkPos c = p.getChunkPos();
            double dx = cp.x - c.x, dz = cp.z - c.z;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return best;
    }

    /** Финал: ночь и гроза, молнии, тряска, растущее заражение, счётчик стабильности мира, сирена и Глич рядом. */
    private static void collapse(ServerWorld world, GlitchState st, List<ServerPlayerEntity> players, long now) {
        Random r = world.random;
        MinecraftServer server = world.getServer();
        if (st.collapseStart < 0) {
            st.collapseStart = now;
            st.markDirty();
            world.setWeather(0, 20 * 60 * 12, true, true);
            world.setTimeOfDay((world.getTimeOfDay() / GlitchState.DAY) * GlitchState.DAY + 18000);
            for (ServerPlayerEntity p : players) {
                title(p, "§4§lTHE WORLD IS COLLAPSING", "§7Stop Glitch. Before it's too late.");
                ServerPlayNetworking.send(p, new ScarePayload(160, 9));  // чёрный экран, сирена, бегущий текст
            }
            say(server, "you can't stop me");
        }
        long t = now - st.collapseStart;
        ServerPlayerEntity p0 = players.get(r.nextInt(players.size()));

        if (t > 200 && t % 60 == 0) lightning(world, p0);
        if (t > 200 && t % 300 == 0) {
            for (ServerPlayerEntity p : players) ServerPlayNetworking.send(p, new ScarePayload(60, 5));
        }
        Infection.pass(world, p0, 8); // земля и деревья вокруг быстро заражаются
        if (t % 1200 == 0) world.setTimeOfDay((world.getTimeOfDay() / GlitchState.DAY) * GlitchState.DAY + 18000);
        if (t > 0 && t % 3600 == 0) {
            for (ServerPlayerEntity p : players) ServerPlayNetworking.send(p, new ScarePayload(160, 9));
        }

        // стабильность мира: 100% -> 0% за 6 минут
        double frac = Math.min(1.0, t / (20.0 * 60 * 6));
        int pct = (int) Math.round(100 * (1 - frac));
        if (t % 600 == 0) {
            for (ServerPlayerEntity p : players) {
                Msg.bar(p, "§4World stability: " + pct + "%  §7Anchors: " + st.ritualProgress + "/" + GlitchState.ANCHORS_NEEDED, 14);
            }
            if (pct <= 75 && pct > 60) say(server, "do you feel it? the ground is leaving");
            else if (pct <= 50 && pct > 35) say(server, "half of it is already mine");
            else if (pct <= 25 && pct > 10) say(server, "almost there");
            else if (pct <= 10) say(server, "listen. it's quiet now");
        }
        if (t % 800 == 0 && t > 0) say(server, lineFor(5, r));
        if (t % 200 == 0) seedChunks(world, players, 7);
        if (t % 600 == 0) {
            for (ServerPlayerEntity p : players) spawnGlitchNear(p, 6);
        }
        boolean erased = t > 1200 && !ChunkEraser.isBusy();
        if (erased || t > 20L * 60 * 6) finishWorld(server, st, players);
    }

    /** Плохая концовка: Глич прощается, чёрный экран, и мир больше не открыть. */
    private static void finishWorld(MinecraftServer server, GlitchState st, List<ServerPlayerEntity> players) {
        st.destroyed = true;
        st.markDirty();
        ChunkEraser.clear();
        Infection.active = false;
        for (ServerPlayerEntity p : players) ServerPlayNetworking.send(p, new ScarePayload(120, 6));
        say(server, "it's over.");
        Dreams.later(server, 60, () -> say(server, "thank you for building such a beautiful world."));
        Dreams.later(server, 130, () -> say(server, "it will be so much quieter now."));
        Dreams.later(server, 200, () -> say(server, "goodbye."));
        Dreams.later(server, 230, () -> {
            for (ServerPlayerEntity p : new ArrayList<>(server.getPlayerManager().getPlayerList()))
                ServerPlayNetworking.send(p, new ScarePayload(100, 2));
        });
        Dreams.later(server, 320, () -> {
            try {
                server.save(false, true, true);
            } catch (Exception ignored) {
            }
            Text msg = Text.literal("§4The world crumbled. Glitch won.\n§7You can never enter it again.");
            for (ServerPlayerEntity p : new ArrayList<>(server.getPlayerManager().getPlayerList())) {
                p.networkHandler.disconnect(msg);
            }
        });
    }

    // ------------------------------------------------------------------ ритуал и изгнание

    /** Хорошая концовка: четыре якоря, 13 секунд борьбы (Глич кричит, молнии, тряска), потом изгнание. */
    private static void ritual(ServerWorld world, GlitchState st, List<ServerPlayerEntity> players, long now) {
        MinecraftServer server = world.getServer();
        if (st.banishAtTick < 0) {
            st.banishAtTick = now + 260;
            st.markDirty();
            for (ServerPlayerEntity p : players) {
                title(p, "§5ANCHORS IN PLACE", "§7Glitch is resisting...");
                ServerPlayNetworking.send(p, new ScarePayload(260, 5));
                spawnGlitchNear(p, 7);
            }
            String[] lines = {"no", "NO.", "what have you done", "the anchors... they burn", "stop. please.", "i'll be back", "i'm always in the corners"};
            for (int i = 0; i < lines.length; i++) {
                final String line = lines[i];
                Dreams.later(server, 20L + i * 34L, () -> {
                    say(server, line);
                    for (ServerPlayerEntity p : new ArrayList<>(server.getOverworld().getPlayers())) {
                        lightning(server.getOverworld(), p);
                        ServerPlayNetworking.send(p, new ScarePayload(30, 5));
                    }
                });
            }
            return;
        }
        if (now % 10 == 0) {
            for (ServerPlayerEntity p : players) puff(world, p.getX(), p.getY(), p.getZ());
        }
        if (now >= st.banishAtTick) banish(server);
    }

    /** Глич навсегда изгнан из мира. Вызывается ритуалом или командой /glitch banish. */
    public static void banish(MinecraftServer server) {
        GlitchState st = GlitchState.get(server);
        st.banished = true;
        st.markDirty();
        Infection.active = false;
        ChunkEraser.clear();
        vanishAllGlitches(server);
        ServerWorld ow = server.getOverworld();
        ow.setWeather(0, 0, false, false);                      // гроза прекращается
        ow.setTimeOfDay((ow.getTimeOfDay() / GlitchState.DAY) * GlitchState.DAY + 23000); // рассвет
        for (ServerPlayerEntity p : ow.getPlayers()) {
            ServerPlayNetworking.send(p, new ScarePayload(60, 3));
            title(p, "§aGLITCH BANISHED", "§7The world is stable again... for now.");
            Achievements.grant(p, "reality_restored", "banished");
        }
        server.getPlayerManager().broadcast(Text.literal("Glitch left the game").formatted(Formatting.YELLOW), false);
    }

    public static void title(ServerPlayerEntity p, String title, String subtitle) {
        p.networkHandler.sendPacket(new TitleFadeS2CPacket(10, 100, 30));
        p.networkHandler.sendPacket(new SubtitleS2CPacket(Text.literal(subtitle)));
        p.networkHandler.sendPacket(new TitleS2CPacket(Text.literal(title)));
    }
}

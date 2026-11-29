package com.ruslan.glitch.world;

import com.ruslan.glitch.GlitchMod;
import com.ruslan.glitch.block.ModBlocks;
import com.ruslan.glitch.entity.GlitchEntity;
import com.ruslan.glitch.entity.GlitchMinionEntity;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ChestBlock;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.registry.RegistryKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.World;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * Строит миры Глича. Постройка идёт по шагам (не больше ~30 мс за тик), чтобы игра не зависала:
 * сначала область вокруг спавна, потом всё остальное. Пять миров холмистые, остальные плоские (залы, тоннели, арена).
 */
public final class LocationBuilder {
    private static final int F = Block.NOTIFY_LISTENERS | Block.FORCE_STATE;
    private static final int GROUND = 62;
    private static final int FLOOR = GROUND + 1;
    /** Сколько чанков от центра застраивается рельефом (радиус; 9 = примерно 300 блоков в поперечнике). */
    private static final int TERRAIN_RADIUS = 9;

    private static final Block[] COLORS = {
            Blocks.MAGENTA_CONCRETE, Blocks.CYAN_CONCRETE, Blocks.BLACK_CONCRETE,
            Blocks.WHITE_CONCRETE, Blocks.RED_CONCRETE, Blocks.PURPLE_CONCRETE, Blocks.ORANGE_CONCRETE
    };

    private static final class Job {
        final Deque<Runnable> steps = new ArrayDeque<>();
        final List<Runnable> done = new ArrayList<>();
    }

    private static final Map<RegistryKey<World>, Job> jobs = new HashMap<>();

    private LocationBuilder() {}

    // ------------------------------------------------------------------ управление постройкой

    /** Запускает постройку. Область спавна строится сразу. Возвращает true, если постройка ещё продолжается. */
    public static boolean start(ServerWorld w, int idx) {
        Job job = new Job();
        Random r = Random.create(9000L + idx);
        buildSteps(w, idx, r, job.steps);
        jobs.put(w.getRegistryKey(), job);
        int sync = hilly(idx) ? 9 : 3;
        for (int i = 0; i < sync && !job.steps.isEmpty(); i++) safe(job.steps.poll());
        if (job.steps.isEmpty()) {
            jobs.remove(w.getRegistryKey());
            return false;
        }
        return true;
    }

    public static void tick(MinecraftServer server) {
        if (jobs.isEmpty()) return;
        long deadline = System.nanoTime() + 30_000_000L;
        Iterator<Map.Entry<RegistryKey<World>, Job>> it = jobs.entrySet().iterator();
        List<Job> finished = new ArrayList<>();
        while (it.hasNext() && System.nanoTime() < deadline) {
            Job j = it.next().getValue();
            while (!j.steps.isEmpty() && System.nanoTime() < deadline) safe(j.steps.poll());
            if (j.steps.isEmpty()) {
                it.remove();
                finished.add(j);
            }
        }
        for (Job j : finished) for (Runnable r : j.done) safe(r);
    }

    public static void whenDone(ServerWorld w, Runnable r) {
        Job j = jobs.get(w.getRegistryKey());
        if (j == null) r.run();
        else j.done.add(r);
    }

    public static void clear() {
        jobs.clear();
    }

    private static void safe(Runnable r) {
        try {
            r.run();
        } catch (Exception e) {
            System.err.println("[glitchmod] build step failed: " + e);
        }
    }

    // ------------------------------------------------------------------ вспомогательное

    private static void set(ServerWorld w, int x, int y, int z, Block b) {
        w.setBlockState(new BlockPos(x, y, z), b.getDefaultState(), F);
    }

    private static void setState(ServerWorld w, int x, int y, int z, BlockState s) {
        w.setBlockState(new BlockPos(x, y, z), s, F);
    }

    private static void fill(ServerWorld w, int x1, int y1, int z1, int x2, int y2, int z2, Block b) {
        BlockState s = b.getDefaultState();
        BlockPos.Mutable m = new BlockPos.Mutable();
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++)
                    w.setBlockState(m.set(x, y, z), s, F);
    }

    private static Block color(Random r) {
        if (r.nextInt(5) < 2) {
            Block[] own = {ModBlocks.GLITCH_BLOCK, ModBlocks.ERROR_BLOCK, ModBlocks.CORRUPTED_STONE,
                    ModBlocks.STATIC_NOISE, ModBlocks.SCANLINE_BLOCK, ModBlocks.RUNE_BLOCK};
            return own[r.nextInt(own.length)];
        }
        return COLORS[r.nextInt(COLORS.length)];
    }

    private static void repeat(Deque<Runnable> steps, int total, int per, IntConsumer body) {
        for (int s = 0; s < total; s += per) {
            final int from = s, to = Math.min(total, s + per);
            steps.add(() -> {
                for (int i = from; i < to; i++) body.accept(i);
            });
        }
    }

    // ------------------------------------------------------------------ рельеф

    private static boolean hilly(int idx) {
        return idx == 0 || idx == 2 || idx == 4 || idx == 6 || idx == 8;
    }

    /** Высота рельефа относительно ровной земли (0 у спавна, до +-14 вдали). */
    private static int height(int idx, int x, int z) {
        if (!hilly(idx)) return 0;
        double ph = idx * 1.7;
        double n = 0.55 * Math.sin(x * 0.043 + ph) * Math.cos(z * 0.037 + ph * 0.6)
                + 0.30 * Math.sin((x + z) * 0.081 + ph)
                + 0.20 * Math.sin(x * 0.16 + ph) * Math.sin(z * 0.14);
        double d = Math.sqrt((double) x * x + (double) z * z);
        double f = Math.min(1.0, Math.max(0.0, (d - 20.0) / 35.0));
        double amp = switch (idx) { case 0 -> 11; case 2 -> 8; case 4 -> 14; case 6 -> 13; default -> 10; };
        return (int) Math.round(n * amp * f);
    }

    /** Y верхнего блока поверхности в точке x,z. */
    private static int gy(int idx, int x, int z) {
        return GROUND + height(idx, x, z);
    }

    private static int hashXZ(int idx, int x, int z) {
        int h = x * 73856093 ^ z * 19349663 ^ idx * 83492791;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return h & 0x7fffffff;
    }

    private static Block fillBlock(int idx) {
        return switch (idx) {
            case 0 -> Blocks.STONE;
            case 2 -> Blocks.DIRT;
            case 4 -> Blocks.RED_SANDSTONE;
            case 6 -> Blocks.SANDSTONE;
            default -> Blocks.BLACKSTONE;
        };
    }

    private static Block topBlock(int idx, int x, int z) {
        int pct = hashXZ(idx, x, z) % 100;
        return switch (idx) {
            case 0 -> pct < 3 ? ModBlocks.GLITCH_BLOCK : pct < 9 ? ModBlocks.CORRUPTED_STONE : pct < 12 ? ModBlocks.STATIC_NOISE : Blocks.LIGHT_GRAY_CONCRETE;
            case 2 -> pct < 6 ? ModBlocks.CORRUPTED_GRASS : pct < 10 ? ModBlocks.CORRUPTED_DIRT : Blocks.COARSE_DIRT;
            case 4 -> pct < 4 ? Blocks.NETHERRACK : pct < 6 ? ModBlocks.GLITCH_BLOCK : Blocks.RED_SAND;
            case 6 -> pct < 3 ? ModBlocks.SCANLINE_BLOCK : pct < 6 ? Blocks.CYAN_CONCRETE : pct < 8 ? Blocks.MAGENTA_CONCRETE : Blocks.SAND;
            default -> pct < 5 ? ModBlocks.CORRUPTED_STONE : pct < 8 ? ModBlocks.CORRUPTED_GRASS : pct < 20 ? Blocks.POLISHED_BLACKSTONE : Blocks.BLACKSTONE;
        };
    }

    private static void terrainChunk(ServerWorld w, int idx, int cx, int cz) {
        BlockPos.Mutable m = new BlockPos.Mutable();
        BlockState air = Blocks.AIR.getDefaultState();
        BlockState fill = fillBlock(idx).getDefaultState();
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = cx * 16 + lx, z = cz * 16 + lz;
                int h = height(idx, x, z);
                if (h == 0) continue;
                if (h > 0) {
                    for (int y = GROUND; y < GROUND + h; y++) w.setBlockState(m.set(x, y, z), fill, F);
                } else {
                    for (int y = GROUND + h + 1; y <= GROUND; y++) w.setBlockState(m.set(x, y, z), air, F);
                }
                w.setBlockState(m.set(x, GROUND + h, z), topBlock(idx, x, z).getDefaultState(), F);
            }
        }
    }

    /** Шаги рельефа по чанкам: от центра к краям. */
    private static void terrain(ServerWorld w, int idx, Deque<Runnable> steps) {
        List<int[]> chunks = new ArrayList<>();
        for (int cx = -TERRAIN_RADIUS; cx <= TERRAIN_RADIUS; cx++)
            for (int cz = -TERRAIN_RADIUS; cz <= TERRAIN_RADIUS; cz++)
                chunks.add(new int[]{cx, cz});
        chunks.sort(Comparator.comparingInt(c -> c[0] * c[0] + c[1] * c[1]));
        for (int[] c : chunks) steps.add(() -> terrainChunk(w, idx, c[0], c[1]));
    }

    // ------------------------------------------------------------------ планировщик

    private static void buildSteps(ServerWorld w, int idx, Random r, Deque<Runnable> steps) {
        switch (idx) {
            case 0 -> staticPlains(w, idx, r, steps);
            case 1 -> mirrorHall(w, r, steps);
            case 2 -> hollowVillage(w, idx, r, steps);
            case 3 -> torchCorridor(w, steps);
            case 4 -> redWasteland(w, idx, r, steps);
            case 5 -> platforms(w, steps);
            case 6 -> pixelDesert(w, idx, r, steps);
            case 7 -> library(w, r, steps);
            case 8 -> blackGarden(w, idx, r, steps);
            case 9 -> endlessCorridor(w, r, steps);
            default -> core(w, steps);
        }
        addStructures(w, idx, r, steps);
    }

    private static String spec(int idx) {
        return switch (idx) {
            case 0 -> "castle:2,obelisk:3,arch:2,well:2,totem:4,graveyard:2,shell_house:3,foundation_house:2";
            case 1 -> "ring:3,obelisk:2,shrine:2,totem:3";
            case 2 -> "ruin:3,graveyard:2,frame_house:3,totem:2";
            case 4 -> "tower:3,pit:2,obelisk:2,castle:2,gatehouse:2,shrine:2,skeleton_manor:1";
            case 6 -> "obelisk:2,arch:2,pit:2,totem:4,wall:3,foundation_house:2";
            case 8 -> "ring:2,tower:3,ruin:2,graveyard:3,castle:2,totem:3,frame_house:2,skeleton_manor:1";
            default -> "";
        };
    }

    private static void addStructures(ServerWorld w, int idx, Random r, Deque<Runnable> steps) {
        String spec = spec(idx);
        if (spec.isEmpty()) return;
        List<int[]> placed = new ArrayList<>();
        for (String part : spec.split(",")) {
            String name = part.split(":")[0];
            int count = Integer.parseInt(part.split(":")[1]);
            for (int n = 0; n < count; n++) {
                for (int attempt = 0; attempt < 14; attempt++) {
                    double ang = r.nextDouble() * Math.PI * 2;
                    int d = 28 + r.nextInt(105);
                    int x = (int) (Math.cos(ang) * d), z = (int) (Math.sin(ang) * d);
                    boolean ok = true;
                    for (int[] p : placed) {
                        if ((p[0] - x) * (p[0] - x) + (p[1] - z) * (p[1] - z) < 34 * 34) { ok = false; break; }
                    }
                    if (!ok) continue;
                    placed.add(new int[]{x, z});
                    final int fx = x, fz = z;
                    steps.add(() -> Structures.placeRaw(w, new BlockPos(fx, gy(idx, fx, fz) + 1, fz), name, r));
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ миры

    // 1. Static Plains: холмы, цветные пятна и столбы-помехи
    private static void staticPlains(ServerWorld w, int idx, Random r, Deque<Runnable> steps) {
        terrain(w, idx, steps);
        repeat(steps, 200, 25, i -> {
            int cx = r.nextInt(281) - 140, cz = r.nextInt(281) - 140, s = 1 + r.nextInt(3);
            Block b = color(r);
            for (int dx = 0; dx <= s; dx++)
                for (int dz = 0; dz <= s; dz++)
                    set(w, cx + dx, gy(idx, cx + dx, cz + dz), cz + dz, b);
        });
        repeat(steps, 110, 20, i -> {
            int x = r.nextInt(261) - 130, z = r.nextInt(261) - 130;
            if (Math.abs(x) < 6 && Math.abs(z) < 6) return;
            int g = gy(idx, x, z);
            fill(w, x, g + 1, z, x, g + 3 + r.nextInt(9), z, color(r));
        });
    }

    // 2. Mirror Hall: огромный шахматный зал, колонны и стеклянные "зеркала"
    private static void mirrorHall(ServerWorld w, Random r, Deque<Runnable> steps) {
        List<Integer> bands = new ArrayList<>();
        for (int z0 = -100; z0 <= 100; z0 += 10) bands.add(z0);
        bands.sort(Comparator.comparingInt(z0 -> Math.abs(z0 + 5)));
        for (int z0 : bands) {
            steps.add(() -> {
                for (int x = -100; x <= 100; x++)
                    for (int z = z0; z < z0 + 10 && z <= 100; z++)
                        set(w, x, GROUND, z, ((x + z) & 1) == 0 ? Blocks.WHITE_CONCRETE : Blocks.BLACK_CONCRETE);
            });
        }
        for (int gx = -70; gx <= 70; gx += 10) {
            final int fx = gx;
            steps.add(() -> {
                for (int gz = -70; gz <= 70; gz += 10) {
                    if (fx == 0 && gz == 0) continue;
                    fill(w, fx, FLOOR, gz, fx, FLOOR + 8, gz, r.nextInt(4) == 0 ? ModBlocks.GLITCH_PILLAR : Blocks.QUARTZ_PILLAR);
                }
            });
        }
        repeat(steps, 44, 11, i -> {
            int x = r.nextInt(141) - 70, z = r.nextInt(141) - 70;
            if (Math.abs(x) < 6 && Math.abs(z) < 6) return;
            Block pane = r.nextInt(3) == 0 ? ModBlocks.VOID_GLASS : Blocks.GRAY_STAINED_GLASS;
            if (r.nextBoolean()) fill(w, x, FLOOR, z, x + 9, FLOOR + 7, z, pane);
            else fill(w, x, FLOOR, z, x, FLOOR + 7, z + 9, pane);
        });
    }

    // 3. Hollow Village: холмы, кольца домов, колодцы и фонари
    private static void hollowVillage(ServerWorld w, int idx, Random r, Deque<Runnable> steps) {
        terrain(w, idx, steps);
        int[] counts = {10, 8, 6};
        int[] radii = {40, 70, 100};
        for (int ring = 0; ring < 3; ring++) {
            for (int i = 0; i < counts[ring]; i++) {
                double ang = i * Math.PI * 2 / counts[ring] + ring * 0.3;
                final int hx = (int) Math.round(Math.cos(ang) * radii[ring]), hz = (int) Math.round(Math.sin(ang) * radii[ring]);
                steps.add(() -> house(w, idx, hx, hz));
            }
        }
        for (int i = 0; i < 8; i++) {
            double ang = i * Math.PI / 4 + 0.2;
            final int x = (int) Math.round(Math.cos(ang) * 26), z = (int) Math.round(Math.sin(ang) * 26);
            steps.add(() -> Structures.placeRaw(w, new BlockPos(x, gy(idx, x, z) + 1, z), "well", r));
        }
        repeat(steps, 24, 12, i -> {
            double ang = i * Math.PI / 12;
            int x = (int) Math.round(Math.cos(ang) * 30), z = (int) Math.round(Math.sin(ang) * 30);
            int g = gy(idx, x, z);
            fill(w, x, g + 1, z, x, g + 3, z, Blocks.OAK_FENCE);
            set(w, x, g + 4, z, Blocks.SOUL_LANTERN);
        });
    }

    private static void house(ServerWorld w, int idx, int hx, int hz) {
        int y0 = gy(idx, hx, hz) + 1;
        fill(w, hx - 5, y0, hz - 5, hx + 5, y0 + 7, hz + 5, Blocks.AIR);
        BlockPos.Mutable m = new BlockPos.Mutable();
        BlockState dirt = Blocks.DIRT.getDefaultState();
        for (int x = hx - 4; x <= hx + 4; x++)
            for (int z = hz - 4; z <= hz + 4; z++)
                for (int dy = 1; dy <= 12; dy++) {
                    m.set(x, y0 - dy, z);
                    BlockState s = w.getBlockState(m);
                    if (s.isAir() || !s.getFluidState().isEmpty()) w.setBlockState(m, dirt, F);
                    else break;
                }
        fill(w, hx - 4, y0 - 1, hz - 4, hx + 4, y0 - 1, hz + 4, Blocks.OAK_PLANKS);
        fill(w, hx - 4, y0, hz - 4, hx + 4, y0 + 4, hz + 4, Blocks.OAK_PLANKS);
        fill(w, hx - 3, y0, hz - 3, hx + 3, y0 + 3, hz + 3, Blocks.AIR);
        fill(w, hx - 4, y0 + 5, hz - 4, hx + 4, y0 + 5, hz + 4, Blocks.SPRUCE_PLANKS);
        if (Math.abs(hx) >= Math.abs(hz)) {
            int wx = hx + (hx > 0 ? -4 : 4);
            fill(w, wx, y0, hz, wx, y0 + 1, hz, Blocks.AIR);
        } else {
            int wz = hz + (hz > 0 ? -4 : 4);
            fill(w, hx, y0, wz, hx, y0 + 1, wz, Blocks.AIR);
        }
        set(w, hx + 1, y0 + 3, hz + 4, Blocks.GLASS);
        set(w, hx - 1, y0 + 3, hz - 4, Blocks.GLASS);
        set(w, hx, y0, hz, ModBlocks.GLITCH_LAMP);
    }

    // ------------------------------------------------------------------ тоннели

    private static void tunnelSegment(ServerWorld w, int z1, int z2, int clearFrom, int clearTo, Block wall) {
        fill(w, -5, FLOOR, z1, 5, FLOOR + 6, z2, wall);
        fill(w, -4, FLOOR, clearFrom, 4, FLOOR + 5, clearTo, Blocks.AIR);
    }

    private static void hall(ServerWorld w, int zc, Block wall) {
        fill(w, -14, FLOOR, zc - 14, 14, FLOOR + 10, zc + 14, wall);
        fill(w, -13, FLOOR, zc - 13, 13, FLOOR + 9, zc + 13, Blocks.AIR);
        for (int sx = -8; sx <= 8; sx += 16)
            for (int sz = -8; sz <= 8; sz += 16)
                fill(w, sx, FLOOR, zc + sz, sx, FLOOR + 8, zc + sz, ModBlocks.GLITCH_PILLAR);
        set(w, 0, FLOOR + 9, zc, ModBlocks.GLITCH_LAMP);
    }

    // 4. Torchlit Corridor: тоннель 520 блоков с красными факелами и двумя залами
    private static void torchCorridor(ServerWorld w, Deque<Runnable> steps) {
        final int len = 520;
        BlockState torch = Blocks.REDSTONE_WALL_TORCH.getDefaultState();
        for (int z1 = -6; z1 < len; z1 += 40) {
            final int a = z1, b = Math.min(len, z1 + 39);
            steps.add(() -> {
                tunnelSegment(w, a, b, a == -6 ? -4 : a, b == len ? len - 1 : b, Blocks.DEEPSLATE_BRICKS);
                for (int z = a; z <= b; z++) {
                    if (Math.floorMod(z, 6) == 4 && z < len - 2) {
                        boolean left = (Math.floorDiv(z, 6) & 1) == 0;
                        if (left) setState(w, -4, FLOOR + 2, z, torch.with(HorizontalFacingBlock.FACING, Direction.EAST));
                        else setState(w, 4, FLOOR + 2, z, torch.with(HorizontalFacingBlock.FACING, Direction.WEST));
                    }
                    if (Math.floorMod(z, 24) == 0 && z > 4) {
                        fill(w, -3, FLOOR, z, -3, FLOOR + 5, z, ModBlocks.GLITCH_PILLAR);
                        fill(w, 3, FLOOR, z, 3, FLOOR + 5, z, ModBlocks.GLITCH_PILLAR);
                    }
                }
            });
        }
        for (int zc : new int[]{170, 350}) {
            steps.add(() -> {
                hall(w, zc, Blocks.DEEPSLATE_BRICKS);
                for (int z = zc - 12; z <= zc + 12; z += 4) {
                    setState(w, -13, FLOOR + 3, z, torch.with(HorizontalFacingBlock.FACING, Direction.EAST));
                    setState(w, 13, FLOOR + 3, z, torch.with(HorizontalFacingBlock.FACING, Direction.WEST));
                }
            });
        }
    }

    // 10. Endless Corridor: 700 блоков, свет в потолке
    private static void endlessCorridor(ServerWorld w, Random r, Deque<Runnable> steps) {
        final int len = 700;
        for (int z1 = -6; z1 < len; z1 += 50) {
            final int a = z1, b = Math.min(len, z1 + 49);
            steps.add(() -> {
                tunnelSegment(w, a, b, a == -6 ? -4 : a, b == len ? len - 1 : b, Blocks.STONE_BRICKS);
                for (int z = a; z <= b; z++) {
                    if (Math.floorMod(z, 14) == 6 && z < len - 2) set(w, 0, FLOOR + 5, z, Blocks.GLOWSTONE);
                    if (Math.floorMod(z, 17) == 3 && z > 6) {
                        set(w, 4, FLOOR + 1, z, Blocks.CRACKED_STONE_BRICKS);
                        set(w, -4, FLOOR + 2, z, r.nextInt(3) == 0 ? ModBlocks.ERROR_BLOCK : Blocks.CRACKED_STONE_BRICKS);
                    }
                }
            });
        }
        for (int zc : new int[]{240, 470}) steps.add(() -> hall(w, zc, Blocks.STONE_BRICKS));
    }

    // ------------------------------------------------------------------ остальные миры

    private static void bigCross(ServerWorld w, int x, int y0, int z, int height, int barY, int barHalf, boolean axisX) {
        fill(w, x, y0, z, x, y0 + height - 1, z, Blocks.NETHERRACK);
        for (int d = -barHalf; d <= barHalf; d++) {
            if (axisX) set(w, x + d, y0 + barY, z, Blocks.NETHERRACK);
            else set(w, x, y0 + barY, z + d, Blocks.NETHERRACK);
        }
        set(w, x, y0 + barY, z, Blocks.CRYING_OBSIDIAN);
    }

    // 5. Red Wasteland: холмы, перевёрнутые кресты, красные кубы
    private static void redWasteland(ServerWorld w, int idx, Random r, Deque<Runnable> steps) {
        terrain(w, idx, steps);
        repeat(steps, 60, 10, i -> {
            double ang = r.nextDouble() * Math.PI * 2;
            int d = 30 + r.nextInt(100);
            int x = (int) (Math.cos(ang) * d), z = (int) (Math.sin(ang) * d);
            bigCross(w, x, gy(idx, x, z) + 1, z, 7 + r.nextInt(4), 2, 2, r.nextBoolean());
        });
        repeat(steps, 160, 40, i -> {
            int x = r.nextInt(281) - 140, z = r.nextInt(281) - 140;
            if (Math.abs(x) < 4 && Math.abs(z) < 4) return;
            int g = gy(idx, x, z);
            fill(w, x, g + 1, z, x + r.nextInt(2), g + 1 + r.nextInt(2), z + r.nextInt(2),
                    r.nextInt(6) == 0 ? ModBlocks.GLITCH_BLOCK : Blocks.REDSTONE_BLOCK);
        });
    }

    // 6. Floating Platforms: длинная дорожка из 28 парящих островов
    private static void platforms(ServerWorld w, Deque<Runnable> steps) {
        for (int i = 0; i < 28; i++) {
            final int fi = i;
            steps.add(() -> {
                int cx = fi == 0 ? 0 : (int) Math.round(Math.sin(fi * 1.3) * 9), cz = fi * 10;
                int rad = fi == 0 ? 6 : (fi % 5 == 4 ? 10 : 4 + (fi % 3));
                Random pr = Random.create(500L + fi);
                for (int dx = -rad; dx <= rad; dx++)
                    for (int dz = -rad; dz <= rad; dz++)
                        if (dx * dx + dz * dz <= rad * rad)
                            set(w, cx + dx, GROUND, cz + dz, pr.nextInt(7) == 0 ? ModBlocks.VOID_BLOCK : Blocks.OBSIDIAN);
                set(w, cx, GROUND, cz, Blocks.CRYING_OBSIDIAN);
                if (fi % 10 == 4) Structures.placeRaw(w, new BlockPos(cx, FLOOR, cz), "ring", pr);
                else if (fi % 10 == 9) Structures.placeRaw(w, new BlockPos(cx, FLOOR, cz), "shrine", pr);
                else if (fi % 4 == 3) {
                    fill(w, cx, FLOOR, cz, cx, FLOOR + 4, cz, ModBlocks.GLITCH_PILLAR);
                    set(w, cx, FLOOR + 5, cz, ModBlocks.GLITCH_LAMP);
                }
            });
        }
    }

    // 7. Pixel Desert: дюны и монолиты из цветных блоков
    private static void pixelDesert(ServerWorld w, int idx, Random r, Deque<Runnable> steps) {
        terrain(w, idx, steps);
        repeat(steps, 130, 20, i -> {
            int x = r.nextInt(281) - 140, z = r.nextInt(281) - 140;
            if (Math.abs(x) < 6 && Math.abs(z) < 6) return;
            int g = gy(idx, x, z);
            if (r.nextBoolean()) fill(w, x, g + 1, z, x + 2, g + 3, z + 2, color(r));
            else fill(w, x, g + 1, z, x, g + 3 + r.nextInt(12), z, color(r));
        });
        repeat(steps, 100, 25, i -> {
            int x = r.nextInt(281) - 140, z = r.nextInt(281) - 140;
            Block b = color(r);
            for (int dx = 0; dx <= 2; dx++)
                for (int dz = 0; dz <= 2; dz++)
                    set(w, x + dx, gy(idx, x + dx, z + dz), z + dz, b);
        });
    }

    // 8. Endless Library: зал 121x121, 16 рядов полок, сундуки с листками и тетрадью
    private static void library(ServerWorld w, Random r, Deque<Runnable> steps) {
        steps.add(() -> fill(w, -60, GROUND, -60, 60, GROUND, 60, Blocks.DARK_OAK_PLANKS));
        steps.add(() -> {
            fill(w, -60, FLOOR, -60, 60, FLOOR + 18, -60, Blocks.DARK_OAK_PLANKS);
            fill(w, -60, FLOOR, 60, 60, FLOOR + 18, 60, Blocks.DARK_OAK_PLANKS);
            fill(w, -60, FLOOR, -60, -60, FLOOR + 18, 60, Blocks.DARK_OAK_PLANKS);
            fill(w, 60, FLOOR, -60, 60, FLOOR + 18, 60, Blocks.DARK_OAK_PLANKS);
        });
        steps.add(() -> fill(w, -60, FLOOR + 18, -60, 60, FLOOR + 18, 60, Blocks.DARK_OAK_PLANKS));
        for (int z : new int[]{-54, -48, -42, -36, -30, -24, -18, -12, 12, 18, 24, 30, 36, 42, 48, 54}) {
            steps.add(() -> {
                for (int x = -56; x <= 56; x++) {
                    if (Math.abs(x) <= 1 || Math.abs(x) % 12 == 0) continue; // проходы
                    for (int dy = 0; dy < 6; dy++)
                        set(w, x, FLOOR + dy, z, r.nextInt(40) == 0 ? ModBlocks.ERROR_BLOCK : Blocks.BOOKSHELF);
                }
            });
        }
        steps.add(() -> {
            for (int x = -56; x <= 56; x += 8)
                for (int z = -56; z <= 56; z += 8)
                    set(w, x, FLOOR + 18, z, r.nextInt(5) == 0 ? ModBlocks.GLITCH_LAMP : Blocks.SEA_LANTERN);
        });
        steps.add(() -> { // сундуки с найденными листками
            BlockState chest = Blocks.CHEST.getDefaultState().with(ChestBlock.FACING, Direction.SOUTH);
            int[] xs = {-48, -36, -24, -12, 12, 24, 36, 48};
            for (int i = 0; i < xs.length; i++) {
                int z = i % 2 == 0 ? 6 : -6;
                setState(w, xs[i], FLOOR, z, chest);
                Lore.fillChest(w, new BlockPos(xs[i], FLOOR, z), 0, r);
            }
            setState(w, 0, FLOOR, 9, chest);
            Lore.fillChest(w, new BlockPos(0, FLOOR, 9), 1, r); // тетрадь Глича
            for (int sx = -2; sx <= 2; sx += 4) {
                fill(w, sx, FLOOR, 9, sx, FLOOR + 2, 9, ModBlocks.GLITCH_PILLAR);
                set(w, sx, FLOOR + 3, 9, ModBlocks.GLITCH_LAMP);
            }
        });
    }

    // 9. Black Garden: холмы, мёртвые деревья с плачущим обсидианом
    private static void blackGarden(ServerWorld w, int idx, Random r, Deque<Runnable> steps) {
        terrain(w, idx, steps);
        repeat(steps, 240, 24, i -> {
            int x = r.nextInt(281) - 140, z = r.nextInt(281) - 140;
            if (Math.abs(x) < 6 && Math.abs(z) < 6) return;
            int base = gy(idx, x, z) + 1;
            int h = 5 + r.nextInt(6);
            fill(w, x, base, z, x, base + h - 1, z, Blocks.DARK_OAK_LOG);
            set(w, x + 1, base + h - 3, z, Blocks.DARK_OAK_LOG);
            set(w, x - 1, base + h - 2, z, Blocks.DARK_OAK_LOG);
            set(w, x, base + h - 4, z + 1, Blocks.DARK_OAK_LOG);
            set(w, x, base + h, z, Blocks.CRYING_OBSIDIAN);
            if (r.nextInt(3) == 0) set(w, x + 1, base + h - 3, z + 1, ModBlocks.GLITCH_BLOCK);
        });
    }

    // 11. The Core: арена радиуса 60, колонны и огромный крест
    private static void core(ServerWorld w, Deque<Runnable> steps) {
        List<Integer> bands = new ArrayList<>();
        for (int z0 = -60; z0 <= 60; z0 += 10) bands.add(z0);
        bands.sort(Comparator.comparingInt(z0 -> Math.abs(z0 + 57))); // сначала участок у точки появления (z = -52)
        for (int z0 : bands) {
            steps.add(() -> {
                for (int dz = z0; dz < z0 + 10 && dz <= 60; dz++)
                    for (int dx = -60; dx <= 60; dx++) {
                        int d2 = dx * dx + dz * dz;
                        if (d2 <= 3600) set(w, dx, GROUND, dz, d2 >= 3364 ? Blocks.CRYING_OBSIDIAN : Blocks.OBSIDIAN);
                    }
            });
        }
        steps.add(() -> {
            for (int i = 0; i < 14; i++) {
                double ang = i * Math.PI * 2 / 14;
                int x = (int) Math.round(Math.cos(ang) * 46), z = (int) Math.round(Math.sin(ang) * 46);
                fill(w, x, FLOOR, z, x, FLOOR + 15, z, i % 3 == 0 ? ModBlocks.GLITCH_PILLAR : Blocks.OBSIDIAN);
                set(w, x, FLOOR + 16, z, i % 2 == 0 ? Blocks.CRYING_OBSIDIAN : ModBlocks.GLITCH_LAMP);
            }
            bigCross(w, 0, FLOOR, 24, 26, 8, 7, true);
            fill(w, -1, FLOOR + 26, 24, 1, FLOOR + 26, 24, Blocks.REDSTONE_BLOCK);
        });
    }

    // ------------------------------------------------------------------ население

    private static BlockPos spotFor(ServerWorld lw, int idx, int minR, int maxR) {
        if (!hilly(idx)) return GlitchDirector.findSpotAround(lw, new BlockPos(0, FLOOR, 0), minR, maxR);
        Random r = lw.random;
        for (int i = 0; i < 20; i++) {
            double ang = r.nextDouble() * Math.PI * 2;
            int d = minR + r.nextInt(Math.max(1, maxR - minR));
            int x = (int) (Math.cos(ang) * d), z = (int) (Math.sin(ang) * d);
            BlockPos p = new BlockPos(x, gy(idx, x, z) + 1, z);
            if (lw.getBlockState(p).isAir() && lw.getBlockState(p.up()).isAir() && lw.getBlockState(p.down()).isSolidBlock(lw, p.down())) return p;
        }
        return null;
    }

    public static void populate(ServerWorld lw, int idx, ServerPlayerEntity p, long visitTicks) {
        Locations.Loc loc = Locations.get(idx);
        for (int i = 0; i < loc.minions(); i++) {
            BlockPos s = spotFor(lw, idx, 12, loc.area());
            if (s == null) continue;
            GlitchMinionEntity m = GlitchMod.MINION.create(lw);
            if (m == null) continue;
            m.refreshPositionAndAngles(s.getX() + 0.5, s.getY(), s.getZ() + 0.5, lw.random.nextFloat() * 360f, 0f);
            lw.spawnEntity(m);
        }
        if (loc.glitch() != null) {
            long delay = loc.glitch() == GlitchEntity.Mode.WATCH ? 40 : 100 + lw.random.nextInt(100);
            Dreams.scheduleGlitch(p, lw, loc.glitch(), delay, (int) visitTicks + 200);
        }
    }
}

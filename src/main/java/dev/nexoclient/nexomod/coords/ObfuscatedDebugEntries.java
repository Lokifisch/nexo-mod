package dev.nexoclient.nexomod.coords;

import java.util.List;
import java.util.Locale;

import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;

import net.minecraft.client.Minecraft;
//#if >=26.1
import net.minecraft.client.gui.components.debug.DebugEntryLookingAt;
//#endif
import net.minecraft.client.gui.components.debug.DebugEntryPosition;
import net.minecraft.client.gui.components.debug.DebugEntrySectionPosition;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.core.BlockPos;
//#if >=26.4
import net.minecraft.resources.ResourceKey;
import net.minecraft.client.gui.components.debug.DebugGroups;
//#endif
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;

/**
 * Replaces the vanilla F3 entries that print absolute world coordinates with
 * versions that apply {@link CoordObfuscator}'s per-session X/Z offset. The
 * debug screen resolves entries through {@link DebugScreenEntries}' mutable
 * registry on every frame, so re-registering under the vanilla ids swaps the
 * implementation without touching any rendering code. Every printed value
 * (XYZ, block, chunk, region file, section-relative, targeted block/fluid) is
 * derived from the same shifted position, so the fake numbers stay
 * self-consistent. When the toggle is off, the untouched vanilla entries run.
 *
 * The targeted block/fluid entries (and their tag entries) additionally lie
 * about deep blocks when the bedrock-floor disguise is on, so F3 reports
 * exactly what the disguised chunk meshes show instead of contradicting them.
 *
 * The other position-adjacent entries (heightmap, light, biome, local
 * difficulty) only use the player's position as a lookup key and never print
 * X/Z, so they don't need replacing.
 */
public final class ObfuscatedDebugEntries {
	private ObfuscatedDebugEntries() {
	}

//#if >=26.4
	/**
	 * Called from {@code DebugScreenEntriesMixin} for each entry vanilla registers at
	 * bootstrap (26.4 made the entry list a frozen registry, so entries are swapped
	 * on the way in rather than re-registered afterwards).
	 */
	public static DebugScreenEntry replace(ResourceKey<DebugScreenEntry> key, DebugScreenEntry vanilla) {
		if (key == DebugScreenEntries.PLAYER_POSITION) return mark("PLAYER_POSITION", new ObscuredPosition());
		if (key == DebugScreenEntries.PLAYER_SECTION_POSITION) return mark("PLAYER_SECTION_POSITION", new ObscuredSectionPosition());
		if (key == DebugScreenEntries.LOOKING_AT_BLOCK_STATE) return mark("LOOKING_AT_BLOCK_STATE", new ObscuredTargetedBlock());
		if (key == DebugScreenEntries.LOOKING_AT_FLUID_STATE) return mark("LOOKING_AT_FLUID_STATE", new ObscuredTargetedFluid());
		if (key == DebugScreenEntries.LOOKING_AT_BLOCK_TAGS) return mark("LOOKING_AT_BLOCK_TAGS", new ObscuredTargetedBlockTags());
		if (key == DebugScreenEntries.LOOKING_AT_FLUID_TAGS) return mark("LOOKING_AT_FLUID_TAGS", new ObscuredTargetedFluidTags());
		return vanilla;
//#elseif >=26.1
	static void install() {
		DebugScreenEntries.register(DebugScreenEntries.PLAYER_POSITION, mark("PLAYER_POSITION", new ObscuredPosition()));
		DebugScreenEntries.register(DebugScreenEntries.PLAYER_SECTION_POSITION, mark("PLAYER_SECTION_POSITION", new ObscuredSectionPosition()));
		DebugScreenEntries.register(DebugScreenEntries.LOOKING_AT_BLOCK_STATE, mark("LOOKING_AT_BLOCK_STATE", new ObscuredTargetedBlock()));
		DebugScreenEntries.register(DebugScreenEntries.LOOKING_AT_FLUID_STATE, mark("LOOKING_AT_FLUID_STATE", new ObscuredTargetedFluid()));
		DebugScreenEntries.register(DebugScreenEntries.LOOKING_AT_BLOCK_TAGS, mark("LOOKING_AT_BLOCK_TAGS", new ObscuredTargetedBlockTags()));
		DebugScreenEntries.register(DebugScreenEntries.LOOKING_AT_FLUID_TAGS, mark("LOOKING_AT_FLUID_TAGS", new ObscuredTargetedFluidTags()));
//#else
	static void install() {
		DebugScreenEntries.register(DebugScreenEntries.PLAYER_POSITION, mark("PLAYER_POSITION", new ObscuredPosition()));
		DebugScreenEntries.register(DebugScreenEntries.PLAYER_SECTION_POSITION, mark("PLAYER_SECTION_POSITION", new ObscuredSectionPosition()));
		DebugScreenEntries.register(DebugScreenEntries.LOOKING_AT_BLOCK, mark("LOOKING_AT_BLOCK_STATE", new ObscuredLookingAt(false)));
		DebugScreenEntries.register(DebugScreenEntries.LOOKING_AT_FLUID, mark("LOOKING_AT_FLUID_STATE", new ObscuredLookingAt(true)));
//#endif
	}

	/** How many of the position-printing entries were replaced by the obscuring ones. */
	private static final java.util.Set<String> swapped = java.util.concurrent.ConcurrentHashMap.newKeySet();
//#if >=26.1
	private static final int EXPECTED = 6;
//#else
	private static final int EXPECTED = 4;
//#endif

	private static DebugScreenEntry mark(String key, DebugScreenEntry entry) {
		swapped.add(key);
		return entry;
	}

	/**
	 * False when the replacement did not happen (a mixin that no longer applies, a registration that
	 * moved), which would leave vanilla's F3 printing real coordinates. Checked on joining a world.
	 * It counts distinct keys handed to the registry; it does not look at what other mods print
	 * (F3+C, their own F3 lines), so "true" is not "F3 is safe".
	 */
	public static boolean allInstalled() {
		return swapped.size() == EXPECTED;
	}

	/** Port of {@link DebugEntryPosition} with the offset applied to X/Z everywhere. */
	private static final class ObscuredPosition implements DebugScreenEntry {
		private final DebugScreenEntry vanilla = new DebugEntryPosition();

		@Override
		public void display(DebugScreenDisplayer displayer, Level serverOrClientLevel, LevelChunk clientChunk, LevelChunk serverChunk) {
			if (!CoordObfuscator.active()) {
				vanilla.display(displayer, serverOrClientLevel, clientChunk, serverChunk);
				return;
			}
			Minecraft minecraft = Minecraft.getInstance();
			Entity entity = minecraft.getCameraEntity();
			if (entity == null) {
				return;
			}
			BlockPos feetPos = CoordObfuscator.obscure(entity.blockPosition());
			ChunkPos chunkPos = ChunkPos.containing(feetPos);
			Direction direction = entity.getDirection();
			String faceString = switch (direction) {
				case NORTH -> "Towards negative Z";
				case SOUTH -> "Towards positive Z";
				case WEST -> "Towards negative X";
				case EAST -> "Towards positive X";
				default -> "Invalid";
			};
			LongSet chunks = serverOrClientLevel instanceof ServerLevel serverLevel ? serverLevel.getForceLoadedChunks() : LongSets.EMPTY_SET;
			displayer.addToGroup(
//#if >=26.4
					DebugGroups.POSITION,
//#else
					DebugEntryPosition.GROUP,
//#endif
					List.of(
							String.format(Locale.ROOT, "XYZ: %.3f / %.5f / %.3f",
									CoordObfuscator.obscureX(entity.getX()), entity.getY(), CoordObfuscator.obscureZ(entity.getZ())),
							String.format(Locale.ROOT, "Block: %d %d %d", feetPos.getX(), feetPos.getY(), feetPos.getZ()),
							String.format(Locale.ROOT, "Chunk: %d %d %d [%d %d in r.%d.%d.mca]",
									chunkPos.x(),
									SectionPos.blockToSectionCoord(feetPos.getY()),
									chunkPos.z(),
									chunkPos.getRegionLocalX(),
									chunkPos.getRegionLocalZ(),
									chunkPos.getRegionX(),
									chunkPos.getRegionZ()),
							String.format(Locale.ROOT, "Facing: %s (%s) (%.1f / %.1f)",
									direction, faceString, Mth.wrapDegrees(entity.getYRot()), Mth.wrapDegrees(entity.getXRot())),
							minecraft.level.dimension().identifier() + " FC: " + chunks.size()));
		}
	}

	/**
	 * Port of {@link DebugEntrySectionPosition}. The vanilla line only prints the
	 * position mod 16, but it must be derived from the shifted position anyway so
	 * it agrees with the fake Block/Chunk lines above it.
	 */
	private static final class ObscuredSectionPosition implements DebugScreenEntry {
		private final DebugScreenEntry vanilla = new DebugEntrySectionPosition();

		@Override
		public void display(DebugScreenDisplayer displayer, Level serverOrClientLevel, LevelChunk clientChunk, LevelChunk serverChunk) {
			if (!CoordObfuscator.active()) {
				vanilla.display(displayer, serverOrClientLevel, clientChunk, serverChunk);
				return;
			}
			Entity entity = Minecraft.getInstance().getCameraEntity();
			if (entity == null) {
				return;
			}
			BlockPos feetPos = CoordObfuscator.obscure(entity.blockPosition());
			displayer.addToGroup(
//#if >=26.4
					DebugGroups.POSITION,
//#else
					DebugEntryPosition.GROUP,
//#endif
					String.format(Locale.ROOT, "Section-relative: %02d %02d %02d", feetPos.getX() & 15, feetPos.getY() & 15, feetPos.getZ() & 15));
		}

		@Override
		public boolean isAllowed(boolean reducedDebugInfo) {
			return true;
		}
	}

//#if <26.1
	/**
	 * Before 26.1 vanilla has one entry per target kind and no hook to subclass, so this runs the
	 * vanilla entry into a buffer, then prints the buffer with the coordinate header shifted. With
	 * the bedrock floor on, a target at or below it reports bedrock (or nothing, for fluid), as
	 * the disguised chunk meshes do.
	 */
	private static final class ObscuredLookingAt implements DebugScreenEntry {
		private final DebugScreenEntry vanilla;
		private final boolean fluid;

		ObscuredLookingAt(boolean fluid) {
			this.fluid = fluid;
			this.vanilla = fluid ? new net.minecraft.client.gui.components.debug.DebugEntryLookingAtFluid()
					: new net.minecraft.client.gui.components.debug.DebugEntryLookingAtBlock();
		}

		@Override
		public void display(DebugScreenDisplayer displayer, Level level, LevelChunk clientChunk, LevelChunk serverChunk) {
			net.minecraft.world.phys.HitResult hit = null;
			Entity camera = Minecraft.getInstance().getCameraEntity();
			if (camera != null) hit = camera.pick(20.0, 0.0F, fluid);
			if (!(hit instanceof net.minecraft.world.phys.BlockHitResult block)
					|| hit.getType() != net.minecraft.world.phys.HitResult.Type.BLOCK) {
				vanilla.display(displayer, level, clientChunk, serverChunk);
				return;
			}
			BlockPos pos = block.getBlockPos();
			boolean lie = CoordObfuscator.bedrockFloorActive() && pos.getY() <= CoordObfuscator.BEDROCK_FLOOR_MAX_Y;
			List<String> lines = new java.util.ArrayList<>();
			vanilla.display(new DebugScreenDisplayer() {
				@Override public void addPriorityLine(String line) { lines.add(line); }
				@Override public void addLine(String line) { lines.add(line); }
				@Override public void addToGroup(net.minecraft.resources.Identifier group, java.util.Collection<String> all) { lines.addAll(all); }
				@Override public void addToGroup(net.minecraft.resources.Identifier group, String line) { lines.add(line); }
			}, level, clientChunk, serverChunk);
			if (lines.isEmpty()) return;
			// Fails closed: a header this cannot rewrite is not printed, whatever it says.
			if (CoordObfuscator.active() && !lines.get(0).contains(": ")) return;
			obscureTargetHeader(lines, 0, pos);
			if (lie) {
				String header = lines.get(0);
				lines.clear();
				lines.add(header);
				if (!fluid && !disguiseBlock(level.getBlockState(pos), pos).isAir()) lines.add("minecraft:bedrock");
			}
			lines.forEach(displayer::addLine);
		}
	}
//#else
	private static final class ObscuredTargetedBlock extends DebugEntryLookingAt.BlockStateInfo {
		@Override
//#if >=26.4
		public void extractInfo(DebugScreenDisplayer displayer, List<String> result, Level level, BlockPos pos) {
//#else
		public void extractInfo(List<String> result, Level level, BlockPos pos) {
//#endif
			int headerIndex = result.size();
//#if >=26.4
			super.extractInfo(displayer, result, level, pos);
//#else
			super.extractInfo(result, level, pos);
//#endif
			obscureTargetHeader(result, headerIndex, pos);
		}

		@Override
		public BlockState getInstance(Level level, BlockPos pos) {
			return disguiseBlock(super.getInstance(level, pos), pos);
		}
	}

	private static final class ObscuredTargetedFluid extends DebugEntryLookingAt.FluidStateInfo {
		@Override
//#if >=26.4
		public void extractInfo(DebugScreenDisplayer displayer, List<String> result, Level level, BlockPos pos) {
//#else
		public void extractInfo(List<String> result, Level level, BlockPos pos) {
//#endif
			int headerIndex = result.size();
//#if >=26.4
			super.extractInfo(displayer, result, level, pos);
//#else
			super.extractInfo(result, level, pos);
//#endif
			obscureTargetHeader(result, headerIndex, pos);
		}

		@Override
		public FluidState getInstance(Level level, BlockPos pos) {
			return disguiseFluid(super.getInstance(level, pos), pos);
		}
	}

	/** Vanilla tag entries print no coordinates, so these only exist for the bedrock lie. */
	private static final class ObscuredTargetedBlockTags extends DebugEntryLookingAt.BlockTagInfo {
		@Override
		public BlockState getInstance(Level level, BlockPos pos) {
			return disguiseBlock(super.getInstance(level, pos), pos);
		}
	}

	private static final class ObscuredTargetedFluidTags extends DebugEntryLookingAt.FluidTagInfo {
		@Override
		public FluidState getInstance(Level level, BlockPos pos) {
			return disguiseFluid(super.getInstance(level, pos), pos);
		}
	}
//#endif

	/** Mirrors {@code BedrockFloorDisguiseMixin} so F3 matches the disguised chunk meshes. */
	private static BlockState disguiseBlock(BlockState real, BlockPos pos) {
		if (CoordObfuscator.bedrockFloorActive()
				&& pos.getY() <= CoordObfuscator.BEDROCK_FLOOR_MAX_Y
				&& !real.isAir()) {
			return Blocks.BEDROCK.defaultBlockState();
		}
		return real;
	}

	private static FluidState disguiseFluid(FluidState real, BlockPos pos) {
		if (CoordObfuscator.bedrockFloorActive() && pos.getY() <= CoordObfuscator.BEDROCK_FLOOR_MAX_Y) {
			return Fluids.EMPTY.defaultFluidState();
		}
		return real;
	}

	/**
	 * Rewrites the "Targeted Block: x, y, z" header the superclass just appended.
	 * The real position still does the block-state lookup — only the printed
	 * coordinates are shifted.
	 */
	private static void obscureTargetHeader(List<String> result, int headerIndex, BlockPos realPos) {
		if (!CoordObfuscator.active() || headerIndex >= result.size()) {
			return;
		}
		String header = result.get(headerIndex);
		int colon = header.indexOf(": ");
		if (colon < 0) {
			return;
		}
		BlockPos fake = CoordObfuscator.obscure(realPos);
		result.set(headerIndex, header.substring(0, colon) + ": " + fake.getX() + ", " + fake.getY() + ", " + fake.getZ());
	}
}

//#if <26.1
package dev.nexoclient.nexomod.hotload;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Live loading needs java.lang.classfile (Java 24+); the Java 21 build installs on the next start only. */
public final class HotLoader {
	private HotLoader() {}

	public record Muted(int silenced, int left) {}

	public static boolean unloaded(Path mod) { return false; }
	public static boolean dirty() { return false; }
	public static CompletableFuture<Void> load(Path mod, String sha512) {
		return CompletableFuture.failedFuture(new UnsupportedOperationException("Live loading needs Minecraft 26.1 or newer"));
	}
	public static boolean unload(Path mod) { return false; }
	public static Muted mute(Path mod) { return null; }
	public static void checkSet(List<Path> jars) {}
	public static String wrongPlatform(Path jar) { return null; }
}
//#else
package dev.nexoclient.nexomod.hotload;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.classfile.Annotation;
import java.lang.classfile.AnnotationElement;
import java.lang.classfile.AnnotationValue;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.constant.ClassDesc;
import java.lang.instrument.ClassDefinition;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessFlag;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.jar.JarFile;
import java.util.jar.JarInputStream;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.ModDependency;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;

import dev.nexoclient.nexomod.NexoMod;
import dev.nexoclient.nexomod.store.NexoModStoreScreen;

/**
 * Adds a Fabric mod to the running client: puts it on the classpath, has Mixin prepare its
 * changes, rewrites them into what a running JVM accepts, then registers and starts it.
 *
 * <p>Cheap refusals come first and leave the game untouched; the jar then loads on the next start.
 * A failure later than that leaves Mixin or the classpath half set up: {@link #dirty()}. Written from public JVM and loader behaviour.
 *
 * <p>ponytail: leans on private Fabric and Mixin internals, so a loader update can break it.
 * Lifecycle events that already fired are not replayed. Refuses access wideners.
 * In a world, objects that already exist do not run a mixin's field initialisers.
 */
public final class HotLoader {
	/** What a live load did that can be taken back. */
	private static final class Live {
		final Set<Class<?>> companions = new HashSet<>();
		final List<ClassDefinition> originals = new ArrayList<>();
		final List<Path> jars = new ArrayList<>();
		final List<KeyMapping> keys = new ArrayList<>();
	}

	private static final Map<String, Live> live = new HashMap<>();
	/**
	 * Classes an unload put back. Its mixin configs stay registered with Mixin, so transforming one
	 * of these again would bring the removed mod's patches back.
	 */
	private static final Set<String> restored = new HashSet<>();
	/** Interfaces running classes could not gain, from every load so far. */
	private static final Set<ClassDesc> moved = java.util.concurrent.ConcurrentHashMap.newKeySet();
	/** Files taken back this session: still registered with Fabric, but no longer working. */
	private static final Set<String> unloaded = new HashSet<>();

	public static boolean unloaded(Path mod) {
		return unloaded.contains(mod.getFileName().toString().replace(".disabled", ""));
	}

	private record Prepared(Class<?> target, byte[] before, Hoist.Result result, Set<ClassDesc> gained) {
	}

	private static volatile boolean dirty;
	/** Every jar loaded live, for finding the interfaces their mixins add. */
	private static final List<Path> jars = new ArrayList<>();

	/** True once a load failed halfway: the player should restart, and nothing more is loaded. */
	public static boolean dirty() {
		return dirty;
	}

	private HotLoader() {
	}

	/**
	 * Completes when the mod is running; fails with the reason it has to wait for a restart.
	 * The jar must still have the SHA-512 its source published.
	 */
	public static CompletableFuture<Void> load(Path mod, String sha512) {
		CompletableFuture<Void> done = new CompletableFuture<>();
		// Attaching waits on a helper process, so it happens off the game thread; the rest on it,
		// where no world can open or close while Mixin is being steered.
		Thread.ofPlatform().daemon().name("nexo-hotload").start(() -> {
			try {
				Instrumentation inst = HotInstrumentation.get();
				Minecraft.getInstance().execute(() -> {
					try {
						// Done only after the reload, so a following load does not meet its overlay.
						run(mod, sha512, inst).whenComplete((ok, error) -> {
							if (error == null) done.complete(null);
							else done.completeExceptionally(error);
						});
					} catch (Throwable e) {
						done.completeExceptionally(e);
					}
				});
			} catch (Throwable e) {
				done.completeExceptionally(e);
			}
		});
		return done;
	}

	/** Game thread only. */
	private static CompletableFuture<?> run(Path mod, String sha512, Instrumentation inst) throws Exception {
		if (dirty) throw refuse("an earlier load failed; restart first");
		Minecraft client = Minecraft.getInstance();
		// A settled menu or a settled world; never while one is being joined, left or started.
		Screen screen = client.gui.screen();
		boolean menu = client.level == null && client.gui.overlay() == null && client.getConnection() == null && client.getSingleplayerServer() == null
				&& (screen instanceof TitleScreen || screen instanceof NexoModStoreScreen);
		boolean playing = client.level != null && client.player != null && client.gui.overlay() == null
				&& (screen == null || screen instanceof NexoModStoreScreen);
		if (!menu && !playing) throw refuse("close other screens, or finish joining the world, first");
		// Checked again here: the file has sat on disk since the download.
		String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-512").digest(Files.readAllBytes(mod)));
		if (!actual.equals(sha512)) throw refuse("the file changed after it was verified");
		Object loader = loader();
		Class<?> described = Class.forName("net.fabricmc.loader.impl.metadata.LoaderModMetadata", false,
				ClassLoader.getSystemClassLoader());
		// Everything is checked before anything is touched. Bundled mods go first, as the parent uses them.
		List<Unit> units = new ArrayList<>();
		List<Path> libraries = new ArrayList<>();
		unpack(loader, mod, units, libraries, new HashSet<>());
		List<Unit> ready = new ArrayList<>();
		Map<String, Version> coming = new HashMap<>();
		List<Unit> waiting = new ArrayList<>(units);
		while (!waiting.isEmpty()) {
			// The first whose dependencies are met; if none is, check() on the first says what is missing.
			Unit unit = waiting.stream().filter(u -> met((ModMetadata) u.metadata(), coming)).findFirst().orElse(waiting.get(0));
			waiting.remove(unit);
			ModMetadata info = (ModMetadata) unit.metadata();
			check(unit.jar(), info, coming);
			coming.put(info.getId(), info.getVersion());
			info.getProvides().forEach(id -> coming.put(id, info.getVersion()));
			List<?> configs = new ArrayList<>((Collection<?>) described.getMethod("getMixinConfigs", EnvType.class)
					.invoke(unit.metadata(), EnvType.CLIENT));
			Set<String> targets = targets(unit.jar(), configs);
			if (!Collections.disjoint(targets, restored)) {
				throw refuse("it changes a class that a switched-off mod also changed; restart first");
			}
			ready.add(new Unit(unit.jar(), unit.metadata(), configs, targets));
		}
		dirty = true;
		addToClassPath(libraries);
		Live record = new Live();
		// Recorded first: a load that fails halfway can still be taken back.
		live.put(mod.getFileName().toString(), record);
		apply(client, loader, ready, inst, record);
		CompletableFuture<?> reload = client.reloadResourcePacks();
		dirty = false;
		return reload;
	}

	/**
	 * Takes a live load back as far as a running game allows: patched classes get their earlier
	 * code, and the mod's Fabric event listeners and keys go. Its threads, registrations elsewhere
	 * and classes first loaded after it stay until a restart. Game thread only.
	 *
	 * @return false if this loader did not load that file
	 */
	public static boolean unload(Path mod) throws Exception {
		Live record = live.get(mod.getFileName().toString());
		if (record == null) return false;
		for (Live other : live.values()) {
			if (other != record && other.originals.stream().anyMatch(o -> record.originals.stream()
					.anyMatch(mine -> mine.getDefinitionClass() == o.getDefinitionClass()))) {
				// Putting the old code back would undo the other mod too.
				return false;
			}
		}
		Instrumentation inst = HotInstrumentation.get();
		boolean wasDirty = dirty;
		inst.redefineClasses(record.originals.toArray(ClassDefinition[]::new));
		live.remove(mod.getFileName().toString());
		// Its file is about to be renamed or deleted; later loads must not look in it.
		jars.removeAll(record.jars);
		record.originals.forEach(o -> restored.add(o.getDefinitionClass().getName()));
		HoistDispatch.remove(record.companions);
		unloaded.add(mod.getFileName().toString());
		// Anything failing from here leaves the mod half taken back.
		dirty = true;
		Set<Path> jars = new HashSet<>();
		for (Path jar : record.jars) jars.add(jar.toRealPath());
		removeListeners(inst, jars);
		Minecraft client = Minecraft.getInstance();
		List<KeyMapping> keys = new ArrayList<>(List.of(client.options.keyMappings));
		keys.removeAll(record.keys);
		Field field = client.options.getClass().getField("keyMappings");
		field.setAccessible(true);
		field.set(client.options, keys.toArray(KeyMapping[]::new));
		KeyMapping.resetMapping();
		dirty = wasDirty;
		// Renderers built while the mod ran still hold its layers; a reload builds them again.
		client.reloadResourcePacks();
		NexoMod.LOGGER.info("[nexomod] Hotload: took back {} ({} classes restored).", mod.getFileName(), record.originals.size());
		return true;
	}

	/** What silencing a mod left behind: injections that replace game code cannot simply be skipped. */
	public record Muted(int silenced, int left) {
	}

	/**
	 * Switches off a mod that was loaded at startup, as far as that goes: its {@code @Inject}
	 * handlers return at once and its Fabric listeners are removed. Other kinds of injection, its
	 * threads and its registrations stay until a restart, and so does switching it back on. Call
	 * while the jar still has its startup name. Game thread only.
	 *
	 * @return null if nothing of it could be silenced
	 */
	public static Muted mute(Path mod) throws Exception {
		// A live-loaded mod is taken back by unload or not at all.
		if (dirty || live.containsKey(mod.getFileName().toString())) return null;
		Instrumentation inst = HotInstrumentation.get();
		Minecraft client = Minecraft.getInstance();
		Set<String> packages = new HashSet<>();
		List<String> configs = new ArrayList<>();
		try (JarFile jar = new JarFile(mod.toFile())) {
			JsonObject own = json(jar, "fabric.mod.json");
			if (own.has("mixins")) {
				for (JsonElement config : own.getAsJsonArray("mixins")) {
					String name = config.isJsonObject() ? config.getAsJsonObject().get("config").getAsString() : config.getAsString();
					configs.add(name);
					packages.add(json(jar, name).get("package").getAsString() + ".");
				}
			}
		}
		Set<String> targets = configs.isEmpty() ? Set.of() : targets(mod, configs);
		ClassFile file = HoistInterfaces.classFile();
		List<ClassDefinition> definitions = new ArrayList<>();
		int silenced = 0, left = 0;
		for (Class<?> type : inst.getAllLoadedClasses()) {
			if (type.getClassLoader() != HotLoader.class.getClassLoader() || !targets.contains(type.getName())) continue;
			ClassModel model = file.parse(capture(inst, type));
			Set<MethodModel> mine = new HashSet<>();
			for (MethodModel method : model.methods()) {
				if (!mergedFrom(method, packages)) continue;
				String name = method.methodName().stringValue();
				if (name.startsWith("handler$") && method.methodType().stringValue().endsWith(")V")) mine.add(method);
				else if (name.matches("(redirect|modify|wrapOperation|wrapMethod|wrapWithCondition)\\w*\\$.*")) left++;
			}
			if (mine.isEmpty()) continue;
			silenced += mine.size();
			definitions.add(new ClassDefinition(type, file.transformClass(model, (builder, element) -> {
				if (element instanceof MethodModel m && mine.contains(m)) {
					builder.withMethodBody(m.methodName(), m.methodType(), m.flags().flagsMask(), code -> code.return_());
				} else {
					builder.with(element);
				}
			})));
		}
		if (definitions.isEmpty()) return null;
		inst.redefineClasses(definitions.toArray(ClassDefinition[]::new));
		// A later live load would rebuild these from scratch and bring the handlers back.
		definitions.forEach(d -> restored.add(d.getDefinitionClass().getName()));
		unloaded.add(mod.getFileName().toString());
		removeListeners(inst, Set.of(mod.toRealPath()));
		client.reloadResourcePacks();
		NexoMod.LOGGER.info("[nexomod] Hotload: silenced {} ({} handlers, {} left).", mod.getFileName(), silenced, left);
		return new Muted(silenced, left);
	}

	private static boolean mergedFrom(MethodModel method, Set<String> packages) {
		return method.findAttribute(java.lang.classfile.Attributes.runtimeVisibleAnnotations()).stream()
				.flatMap(a -> a.annotations().stream())
				.filter(a -> a.className().stringValue().endsWith("/MixinMerged;"))
				.flatMap(a -> a.elements().stream())
				.anyMatch(e -> e.name().equalsString("mixin")
						&& e.value() instanceof java.lang.classfile.AnnotationValue.OfString text
						&& packages.stream().anyMatch(text.stringValue()::startsWith));
	}

	/** Drops every listener whose class came from one of {@code jars} from Fabric's events. */
	private static void removeListeners(Instrumentation inst, Set<Path> jars) throws Exception {
		Class<?> backed = Class.forName("net.fabricmc.fabric.impl.base.event.ArrayBackedEvent", false,
				HotLoader.class.getClassLoader());
		Field handlers = field(backed, "handlers"), lock = field(backed, "lock"), phases = field(backed, "sortedPhases");
		Method update = method(backed, "update");
		for (Class<?> type : inst.getAllLoadedClasses()) {
			if (!type.getName().startsWith("net.fabricmc.fabric.api.")) continue;
			try {
				for (Field f : type.getDeclaredFields()) {
					if (!Modifier.isStatic(f.getModifiers()) || !f.getType().getName().equals("net.fabricmc.fabric.api.event.Event")) {
						continue;
					}
					f.setAccessible(true);
					Object event = f.get(null);
					if (!backed.isInstance(event)) continue;
					synchronized (lock.get(event)) {
						List<Object> kept = new ArrayList<>();
						for (Object phase : (List<?>) phases.get(event)) {
							Field listeners = field(phase.getClass(), "listeners");
							Object[] before = (Object[]) listeners.get(phase);
							Object[] after = java.util.Arrays.stream(before).filter(l -> !from(l, jars))
									.toArray(n -> (Object[]) java.lang.reflect.Array.newInstance(before.getClass().getComponentType(), n));
							listeners.set(phase, after);
							Collections.addAll(kept, after);
						}
						Class<?> component = handlers.get(event).getClass().getComponentType();
						handlers.set(event, kept.toArray((Object[]) java.lang.reflect.Array.newInstance(component, kept.size())));
						update.invoke(event);
					}
				}
			} catch (ReflectiveOperationException | LinkageError e) {
				NexoMod.LOGGER.warn("[nexomod] Hotload: could not clear listeners in {}.", type.getName(), e);
			}
		}
	}

	private static boolean from(Object listener, Set<Path> jars) {
		var source = listener.getClass().getProtectionDomain().getCodeSource();
		if (source == null || source.getLocation() == null) return false;
		try {
			return jars.contains(Path.of(source.getLocation().toURI()).toRealPath());
		} catch (Exception e) {
			return false;
		}
	}

	private static Field field(Class<?> type, String name) throws NoSuchFieldException {
		Field f = type.getDeclaredField(name);
		f.setAccessible(true);
		return f;
	}

	private record Unit(Path jar, Object metadata, List<?> configs, Set<String> targets) {
	}

	/** The mod and the mods nested in it, innermost first; plain libraries are listed apart. */
	private static void unpack(Object loader, Path mod, List<Unit> units, List<Path> libraries, Set<String> seen)
			throws Exception {
		for (Path nested : nested(mod)) {
			boolean isMod;
			boolean active = false;
			try (JarFile jar = new JarFile(nested.toFile())) {
				isMod = jar.getEntry("fabric.mod.json") != null;
				if (isMod) {
					JsonObject own = json(jar, "fabric.mod.json");
					// Already in the game, or bundled twice.
					String id = own.get("id").getAsString();
					if (FabricLoader.getInstance().isModLoaded(id) || !seen.add(id)) continue;
					// Fabric would not load a server-only mod on a client.
					if (own.has("environment") && own.get("environment").getAsString().equals("server")) continue;
					active = own.has("mixins") || own.has("entrypoints") || own.has("accessWidener")
							|| jar.getEntry("META-INF/jars/") != null;
				}
			}
			if (active) unpack(loader, nested, units, libraries, seen);
			else libraries.add(nested);
		}
		units.add(new Unit(mod, metadata(loader, mod), List.of(), Set.of()));
	}

	private static void addToClassPath(List<Path> jars) throws Exception {
		ClassLoader system = ClassLoader.getSystemClassLoader();
		Class<?> base = Class.forName("net.fabricmc.loader.impl.launch.FabricLauncherBase", false, system);
		Object launcher = base.getMethod("getLauncher").invoke(null);
		Method add = method(Class.forName("net.fabricmc.loader.impl.launch.FabricLauncher", false, system),
				"addToClassPath", Path.class, String[].class);
		for (Path jar : jars) add.invoke(launcher, jar, new String[0]);
	}

	/**
	 * Puts a whole set in at once, so a class that several of them change is redefined one time
	 * with all of their changes.
	 */
	private static void apply(Minecraft client, Object loader, List<Unit> units, Instrumentation inst, Live record)
			throws Exception {
		ClassLoader game = HotLoader.class.getClassLoader();
		ClassLoader system = ClassLoader.getSystemClassLoader();
		List<Object> configs = new ArrayList<>();
		Set<String> targets = new LinkedHashSet<>();
		for (Unit unit : units) {
			addToClassPath(List.of(unit.jar()));
			jars.add(unit.jar());
			record.jars.add(unit.jar());
			configs.addAll(unit.configs());
			targets.addAll(unit.targets());
		}

		List<Prepared> prepared = configs.isEmpty() ? List.of() : prepare(configs, targets, game, system, inst);

		// Known in full before anything is rewritten: any of these classes may call through any of them.
		for (Prepared p : prepared) moved.addAll(p.gained());
		redirect(inst, game, moved);
		List<ClassDefinition> definitions = new ArrayList<>();
		Map<Prepared, Class<?>> companions = new LinkedHashMap<>();
		for (Prepared p : prepared) {
			Class<?> companion = MethodHandles.privateLookupIn(p.target(), MethodHandles.lookup())
					.defineClass(HoistInterfaces.rewrite(p.result().companion(), moved));
			// Verify before anything is redefined, not at first use.
			Class.forName(companion.getName(), true, companion.getClassLoader());
			HoistFields.defaults(p.target(), p.result().defaults());
			companions.put(p, companion);
			definitions.add(new ClassDefinition(p.target(), HoistInterfaces.rewrite(p.result().target(), moved)));
		}
		if (!moved.isEmpty()) {
			// Rehearsed before anything is redefined, so a class that cannot be rewritten stops the load.
			for (Unit unit : units) {
				try (JarFile jar = new JarFile(unit.jar().toFile())) {
					for (var entry : Collections.list(jar.entries())) {
						if (!entry.getName().endsWith(".class")) continue;
						try (InputStream in = jar.getInputStream(entry)) {
							HoistInterfaces.rewrite(in.readAllBytes(), moved);
						}
					}
				}
			}
		}
		inst.redefineClasses(definitions.toArray(ClassDefinition[]::new));
		// Only once the targets really are changed.
		companions.forEach((p, companion) -> {
			for (ClassDesc added : p.gained()) {
				String d = added.descriptorString();
				HoistDispatch.add(d.substring(1, d.length() - 1).replace('/', '.'), p.target(), companion);
				record.companions.add(companion);
			}
		});
		for (Prepared p : prepared) record.originals.add(new ClassDefinition(p.target(), p.before()));

		// All registered before any starts, as at startup.
		List<String> ids = new ArrayList<>();
		for (Unit unit : units) {
			register(loader, unit.metadata(), unit.jar());
			ids.add(((ModMetadata) unit.metadata()).getId());
		}
		for (String id : ids) {
			for (var entry : FabricLoader.getInstance().getEntrypointContainers("main", ModInitializer.class)) {
				if (entry.getProvider().getMetadata().getId().equals(id)) entry.getEntrypoint().onInitialize();
			}
		}
		Set<KeyMapping> keysBefore = Set.of(client.options.keyMappings);
		lateKeys(client, inst, () -> {
			for (String id : ids) {
				for (var entry : FabricLoader.getInstance().getEntrypointContainers("client", ClientModInitializer.class)) {
					if (entry.getProvider().getMetadata().getId().equals(id)) entry.getEntrypoint().onInitializeClient();
				}
			}
		});
		for (KeyMapping key : client.options.keyMappings) {
			if (!keysBefore.contains(key)) record.keys.add(key);
		}
		NexoMod.LOGGER.info("[nexomod] Hotload: {} is running ({} classes changed).", String.join(", ", ids), definitions.size());
	}

	private static UnsupportedOperationException refuse(String why) {
		return new UnsupportedOperationException(why);
	}

	private static Method method(Class<?> type, String name, Class<?>... parameters) throws ReflectiveOperationException {
		Method m = type.getDeclaredMethod(name, parameters);
		m.setAccessible(true);
		return m;
	}

	private static Object read(Object owner, String name) throws ReflectiveOperationException {
		Field f = owner.getClass().getDeclaredField(name);
		f.setAccessible(true);
		return f.get(owner);
	}

	private static Object loader() throws ReflectiveOperationException {
		return Class.forName("net.fabricmc.loader.impl.FabricLoaderImpl", true, ClassLoader.getSystemClassLoader())
				.getField("INSTANCE").get(null);
	}

	private static Object metadata(Object loader, Path mod) throws Exception {
		ClassLoader system = ClassLoader.getSystemClassLoader();
		Class<?> overrides = Class.forName("net.fabricmc.loader.impl.metadata.VersionOverrides", true, system);
		Class<?> depends = Class.forName("net.fabricmc.loader.impl.metadata.DependencyOverrides", true, system);
		try (JarFile jar = new JarFile(mod.toFile()); InputStream in = jar.getInputStream(entry(jar, "fabric.mod.json"))) {
			Method parse = Class.forName("net.fabricmc.loader.impl.metadata.ModMetadataParser", true, system).getMethod(
					"parseMetadata", InputStream.class, String.class, List.class, overrides, depends, boolean.class);
			return parse.invoke(null, in, mod.toString(), List.of(), overrides.getConstructor().newInstance(),
					depends.getConstructor(Path.class).newInstance(FabricLoader.getInstance().getConfigDir()), false);
		}
	}

	private static java.util.zip.ZipEntry entry(JarFile jar, String name) {
		var found = jar.getEntry(name);
		if (found == null) throw refuse("no " + name + " in " + jar.getName());
		return found;
	}

	private static JsonObject json(JarFile jar, String name) throws IOException {
		try (InputStream in = jar.getInputStream(entry(jar, name))) {
			return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
		}
	}

	/**
	 * Refuses a set of new jars that would stop the next start: every dependency must be met by a
	 * loaded mod or by the set itself, and nothing may break anything else. Errs on refusing.
	 */
	public static void checkSet(List<Path> jars) throws Exception {
		Object loader = loader();
		List<ModMetadata> added = new ArrayList<>();
		Map<String, Version> present = new HashMap<>();
		Set<String> bundled = new HashSet<>();
		for (var mod : FabricLoader.getInstance().getAllMods()) {
			present.put(mod.getMetadata().getId(), mod.getMetadata().getVersion());
			mod.getMetadata().getProvides().forEach(id -> present.put(id, mod.getMetadata().getVersion()));
		}
		for (Path jar : jars) {
			ModMetadata metadata = (ModMetadata) metadata(loader, jar);
			if (present.put(metadata.getId(), metadata.getVersion()) != null) throw refuse(metadata.getId() + " is there twice");
			metadata.getProvides().forEach(id -> present.put(id, metadata.getVersion()));
			added.add(metadata);
			try (JarFile file = new JarFile(jar.toFile())) {
				for (var nested : Collections.list(file.entries())) {
					if (!nested.getName().startsWith("META-INF/jars/") || !nested.getName().endsWith(".jar")) continue;
					try (JarInputStream in = new JarInputStream(file.getInputStream(nested))) {
						for (var inner = in.getNextEntry(); inner != null; inner = in.getNextEntry()) {
							if (inner.getName().equals("fabric.mod.json")) {
								bundled.add(JsonParser.parseString(new String(in.readNBytes(1 << 20), StandardCharsets.UTF_8))
										.getAsJsonObject().get("id").getAsString());
							}
						}
					}
				}
			}
		}
		List<ModMetadata> all = new ArrayList<>(added);
		FabricLoader.getInstance().getAllMods().forEach(mod -> all.add(mod.getMetadata()));
		for (ModMetadata mod : all) {
			boolean fresh = added.contains(mod);
			for (ModDependency dependency : mod.getDependencies()) {
				Version version = present.get(dependency.getModId());
				boolean matches = version != null && dependency.matches(version);
				if (fresh && dependency.getKind() == ModDependency.Kind.DEPENDS && !matches
						&& !(version == null && bundled.contains(dependency.getModId()))) {
					throw refuse(mod.getId() + " needs " + dependency.getModId());
				}
				boolean involvesNew = fresh || added.stream().anyMatch(m -> m.getId().equals(dependency.getModId()));
				if (involvesNew && dependency.getKind() == ModDependency.Kind.BREAKS && matches) {
					throw refuse(mod.getId() + " breaks " + dependency.getModId());
				}
			}
		}
	}

	private static boolean met(ModMetadata mod, Map<String, Version> coming) {
		return mod.getDependencies().stream().filter(d -> d.getKind() == ModDependency.Kind.DEPENDS).allMatch(d -> {
			Version version = version(d.getModId(), coming);
			return version != null && d.matches(version);
		});
	}

	private static Version version(String id, Map<String, Version> coming) {
		return FabricLoader.getInstance().getModContainer(id).map(c -> c.getMetadata().getVersion()).orElse(coming.get(id));
	}

	/** What the loader would have checked at startup, plus what this loader cannot do. */
	/** "minecraft", "java" or "fabricloader" if this jar was built for another one, else null. */
	public static String wrongPlatform(Path jar) {
		try {
			ModMetadata metadata = (ModMetadata) metadata(loader(), jar);
			for (ModDependency dependency : metadata.getDependencies()) {
				String id = dependency.getModId();
				if (dependency.getKind() != ModDependency.Kind.DEPENDS || !List.of("minecraft", "java", "fabricloader").contains(id)) {
					continue;
				}
				Version have = version(id, Map.of());
				if (have != null && !dependency.matches(have)) return id;
			}
		} catch (Exception e) {
			NexoMod.LOGGER.warn("[nexomod] Could not read the requirements of {}.", jar.getFileName(), e);
		}
		return null;
	}

	private static void check(Path mod, ModMetadata metadata, Map<String, Version> coming) throws IOException {
		FabricLoader loader = FabricLoader.getInstance();
		if (loader.isModLoaded(metadata.getId())) throw refuse(metadata.getId() + " is already loaded");
		for (ModDependency dependency : metadata.getDependencies()) {
			Version other = version(dependency.getModId(), coming);
			boolean matches = other != null && dependency.matches(other);
			if (dependency.getKind() == ModDependency.Kind.DEPENDS && !matches) throw refuse("needs " + dependency.getModId());
			if (dependency.getKind() == ModDependency.Kind.BREAKS && matches) throw refuse("breaks " + dependency.getModId());
		}
		try (JarFile jar = new JarFile(mod.toFile())) {
			JsonObject own = json(jar, "fabric.mod.json");
			if (own.has("accessWidener")) throw refuse(metadata.getId() + " uses an access widener");
			if (own.has("entrypoints") && own.getAsJsonObject("entrypoints").has("preLaunch")) {
				throw refuse(metadata.getId() + " has a preLaunch entrypoint");
			}
		}
	}

	private static boolean fabricModule(String entry) {
		return entry.substring(entry.lastIndexOf('/') + 1).startsWith("fabric-");
	}

	/** Libraries nested in the mod, except Fabric API modules the game already has. */
	private static List<Path> nested(Path mod) throws IOException {
		Path dir = Files.createTempDirectory("nexo-hotload-libs");
		dir.toFile().deleteOnExit();
		List<Path> found = new ArrayList<>();
		try (JarFile jar = new JarFile(mod.toFile())) {
			for (var entry : Collections.list(jar.entries())) {
				if (!entry.getName().startsWith("META-INF/jars/") || !entry.getName().endsWith(".jar")
						|| fabricModule(entry.getName())) continue;
				// A name of our own: nothing from the jar decides where this is written.
				Path out = dir.resolve("lib" + found.size() + ".jar");
				try (InputStream in = jar.getInputStream(entry)) {
					Files.copy(in, out);
				}
				out.toFile().deleteOnExit();
				found.add(out);
			}
		}
		return found;
	}

	/** Has Mixin produce each loaded target's new bytes and rewrites them. Changes no game class. */
	private static List<Prepared> prepare(List<?> configs, Set<String> targets, ClassLoader game,
			ClassLoader system, Instrumentation inst)
			throws Exception {
		Class<?> mixins = Class.forName("org.spongepowered.asm.mixin.Mixins", true, system);
		// Before the configs are added: a class loaded after that already has the mixin.
		Map<String, Class<?>> loaded = new HashMap<>();
		for (Class<?> c : inst.getAllLoadedClasses()) {
			if (c.getClassLoader() == game && targets.contains(c.getName())) loaded.put(c.getName(), c);
		}
		Class<?> service = Class.forName("net.fabricmc.loader.impl.launch.knot.MixinServiceKnot", true, system);
		Object transformer = method(service, "getTransformer").invoke(null);
		Method apply = method(Class.forName("org.spongepowered.asm.mixin.transformer.IMixinTransformer", false, system),
				"transformClassBytes", String.class, String.class, byte[].class);
		// Mixin stops selecting new configs once it has transformed a class; reset that count.
		Object processor = read(transformer, "processor");
		Field count = processor.getClass().getDeclaredField("transformedCount");
		count.setAccessible(true);
		count.setInt(processor, 0);
		Object delegate = read(game, "delegate");
		Method preMixin = method(delegate.getClass(), "getPreMixinClassByteArray", String.class, boolean.class);

		// Mixin refuses late mixins on loaded classes. Answer "not loaded" while it prepares them.
		byte[] honest = capture(inst, service);
		ClassFile file = HoistInterfaces.classFile();
		byte[] blind = file.transformClass(file.parse(honest), (builder, element) -> {
			if (element instanceof MethodModel m && m.methodName().equalsString("isClassLoaded")) {
				builder.withMethodBody(m.methodName(), m.methodType(), m.flags().flagsMask(), code -> code.iconst_0().ireturn());
			} else {
				builder.with(element);
			}
		});
		inst.redefineClasses(new ClassDefinition(service, blind));
		try {
			// Only now: the next class to load, even one of ours, makes Mixin prepare these.
			for (Object config : configs) {
				mixins.getMethod("addConfiguration", String.class).invoke(null, config);
			}
			List<Prepared> prepared = new ArrayList<>();
			for (String name : targets) {
				// Loading it here would run the late mixin on it and spoil the "live" bytes.
				// Classes not loaded yet get the mixin the ordinary way when they do.
				Class<?> target = loaded.get(name);
				if (target == null) continue;
				byte[] live = capture(inst, target);
				byte[] next = (byte[]) apply.invoke(transformer, name, name, preMixin.invoke(delegate, name, true));
				Set<ClassDesc> gained = new LinkedHashSet<>();
				Set<String> exposed = exposed(live, next, gained);
				leaveToSuperclass(target, targets, next, gained, exposed);
				// A moved method cannot override: game code would keep reaching the old one.
				for (Class<?> type = target; type != null; type = type.getSuperclass()) {
					for (Method m : type.getDeclaredMethods()) {
						String key = m.getName() + MethodType.methodType(m.getReturnType(), m.getParameterTypes()).descriptorString();
						if (!Modifier.isPrivate(m.getModifiers()) && exposed.contains(key)) {
							throw refuse("interface method overrides " + type.getSimpleName() + "." + m.getName());
						}
					}
				}
				prepared.add(new Prepared(target, live, Hoist.hoist(live, withDefaults(withoutInheritedGetters(live, next, game), gained), exposed), gained));
			}
			return prepared;
		} finally {
			inst.redefineClasses(new ClassDefinition(service, honest));
		}
	}

	/**
	 * Gives the class its own copy of each default method it would have inherited from a gained
	 * interface, since it cannot gain that.
	 */
	private static byte[] withDefaults(byte[] next, Set<ClassDesc> gained) throws IOException {
		ClassFile cf = HoistInterfaces.classFile();
		ClassModel target = cf.parse(next);
		Set<String> declared = new HashSet<>();
		target.methods().forEach(m -> declared.add(m.methodName().stringValue() + m.methodType().stringValue()));
		Map<ClassDesc, ClassModel> types = new HashMap<>();
		for (ClassDesc iface : gained) {
			String d = iface.descriptorString();
			types.put(iface, cf.parse(ownClass(d.substring(1, d.length() - 1) + ".class")));
		}
		Map<String, MethodModel> picked = new LinkedHashMap<>();
		Map<String, ClassDesc> from = new HashMap<>();
		for (ClassDesc iface : gained) {
			for (MethodModel m : types.get(iface).methods()) {
				String key = m.methodName().stringValue() + m.methodType().stringValue();
				if (m.code().isEmpty() || m.flags().has(AccessFlag.STATIC) || m.flags().has(AccessFlag.PRIVATE)
						|| declared.contains(key)) {
					continue;
				}
				// As Java does: the more derived interface's default wins; unrelated ones are ambiguous.
				ClassDesc other = from.get(key);
				if (other != null && extendsInterface(types, other, iface)) continue;
				if (other != null && !extendsInterface(types, iface, other)) throw refuse("two defaults for " + key);
				from.put(key, iface);
				picked.put(key, m);
			}
		}
		// A private interface method stays on the interface, out of the moved code's reach.
		for (MethodModel m : picked.values()) {
			for (var element : m.code().orElseThrow()) {
				if (element instanceof java.lang.classfile.instruction.InvokeInstruction call
						&& types.containsKey(call.owner().asSymbol())
						&& types.get(call.owner().asSymbol()).methods().stream().anyMatch(p -> p.flags().has(AccessFlag.PRIVATE)
								&& p.methodName().equalsString(call.name().stringValue())
								&& p.methodType().equalsString(call.type().stringValue()))) {
					throw refuse("a default method calls a private one: " + call.name().stringValue());
				}
			}
		}
		List<MethodModel> missing = new ArrayList<>(picked.values());
		if (missing.isEmpty()) return next;
		return cf.transformClass(target, ClassTransform.endHandler(out -> missing.forEach(m -> out.transformMethod(m,
				(builder, element) -> builder.with(element)))));
	}

	private static boolean extendsInterface(Map<ClassDesc, ClassModel> types, ClassDesc child, ClassDesc parent) {
		ClassModel type = types.get(child);
		return type != null && type.interfaces().stream()
				.anyMatch(i -> i.asSymbol().equals(parent) || extendsInterface(types, i.asSymbol(), parent));
	}

	/**
	 * Drops added getters that do exactly what the inherited method already does, such as a
	 * mixin spelling out {@code getUUID()}: without them dispatch reaches the same code.
	 */
	private static byte[] withoutInheritedGetters(byte[] live, byte[] next, ClassLoader game) throws IOException {
		ClassFile cf = HoistInterfaces.classFile();
		Set<String> had = new HashSet<>();
		cf.parse(live).methods().forEach(m -> had.add(m.methodName().stringValue() + m.methodType().stringValue()));
		ClassModel after = cf.parse(next);
		Set<String> same = new HashSet<>();
		for (MethodModel method : after.methods()) {
			String key = method.methodName().stringValue() + method.methodType().stringValue();
			String body = getter(method);
			if (had.contains(key) || body == null) continue;
			var parent = after.superclass().orElse(null);
			while (parent != null) {
				ClassModel type;
				try (InputStream in = game.getResourceAsStream(parent.asInternalName() + ".class")) {
					if (in == null) break;
					type = cf.parse(in.readAllBytes());
				}
				var inherited = type.methods().stream()
						.filter(m -> key.equals(m.methodName().stringValue() + m.methodType().stringValue())).findFirst();
				if (inherited.isPresent()) {
					if (body.equals(getter(inherited.get()))) same.add(key);
					break;
				}
				parent = type.superclass().orElse(null);
			}
		}
		if (same.isEmpty()) return next;
		return cf.transformClass(after, ClassTransform.dropping(e -> e instanceof MethodModel m
				&& same.contains(m.methodName().stringValue() + m.methodType().stringValue())));
	}

	/** The field a plain {@code return this.field} reads, or null for any other method. */
	private static String getter(MethodModel method) {
		if (method.code().isEmpty() || method.flags().has(AccessFlag.STATIC)) return null;
		List<java.lang.classfile.Instruction> code = new ArrayList<>();
		method.code().get().forEach(e -> {
			if (e instanceof java.lang.classfile.Instruction i) code.add(i);
		});
		return code.size() == 3 && code.get(0).opcode() == java.lang.classfile.Opcode.ALOAD_0
				&& code.get(1) instanceof java.lang.classfile.instruction.FieldInstruction read
				&& read.opcode() == java.lang.classfile.Opcode.GETFIELD
				&& code.get(2) instanceof java.lang.classfile.instruction.ReturnInstruction
						? read.name().stringValue() + read.type().stringValue() : null;
	}

	/** Each mixin class's declared targets, read from its {@code @Mixin} annotation. */
	private static Set<String> targets(Path mod, List<?> configs) throws IOException {
		Set<String> found = new LinkedHashSet<>();
		try (JarFile jar = new JarFile(mod.toFile())) {
			for (Object config : configs) {
				JsonObject json = json(jar, (String) config);
				if (json.has("plugin") && !addsNoMixins(jar, json.get("plugin").getAsString())) {
					throw refuse("has a mixin plugin that can add targets");
				}
				String pack = json.get("package").getAsString();
				for (String side : new String[] {"mixins", "client"}) {
					if (!json.has(side)) continue;
					for (JsonElement name : json.getAsJsonArray(side)) {
						String path = (pack + "." + name.getAsString()).replace('.', '/') + ".class";
						try (InputStream in = jar.getInputStream(entry(jar, path))) {
							ClassModel mixin = HoistInterfaces.classFile().parse(in.readAllBytes());
							Set<String> own = new LinkedHashSet<>();
							targets(mixin, own);
							found.addAll(own);
						}
					}
				}
			}
		}
		return found;
	}

	/**
	 * Whether the plugin's {@code getMixins} plainly returns null. A plugin may also only veto
	 * mixins, which leaves the targets read here a superset.
	 */
	private static boolean addsNoMixins(JarFile jar, String plugin) throws IOException {
		var entry = jar.getEntry(plugin.replace('.', '/') + ".class");
		if (entry == null) return false;
		try (InputStream in = jar.getInputStream(entry)) {
			for (MethodModel method : HoistInterfaces.classFile().parse(in.readAllBytes()).methods()) {
				if (!method.methodName().equalsString("getMixins") || method.code().isEmpty()) continue;
				List<java.lang.classfile.Opcode> body = new ArrayList<>();
				method.code().get().forEach(e -> {
					if (e instanceof java.lang.classfile.Instruction i) body.add(i.opcode());
				});
				return body.equals(List.of(java.lang.classfile.Opcode.ACONST_NULL, java.lang.classfile.Opcode.ARETURN));
			}
		}
		return false;
	}

	private static void targets(ClassModel mixin, Set<String> found) {
		List<Annotation> annotations = new ArrayList<>();
		mixin.findAttribute(Attributes.runtimeInvisibleAnnotations()).ifPresent(x -> annotations.addAll(x.annotations()));
		mixin.findAttribute(Attributes.runtimeVisibleAnnotations()).ifPresent(x -> annotations.addAll(x.annotations()));
		for (Annotation annotation : annotations) {
			if (!annotation.className().stringValue().endsWith("/Mixin;")) continue;
			for (AnnotationElement element : annotation.elements()) {
				if (!(element.value() instanceof AnnotationValue.OfArray array)) continue;
				for (AnnotationValue value : array.values()) {
					if (value instanceof AnnotationValue.OfClass c) {
						String d = c.className().stringValue();
						found.add(d.substring(1, d.length() - 1).replace('/', '.'));
					} else if (value instanceof AnnotationValue.OfString s) {
						found.add(s.stringValue().replace('/', '.'));
					}
				}
			}
		}
	}

	/** An added interface and the ones it extends: their methods, and that the target now "has" each. */
	private static void lineage(ClassDesc iface, Set<ClassDesc> gained, Set<String> methods) throws IOException {
		String d = iface.descriptorString();
		String name = d.substring(1, d.length() - 1);
		// Callers outside the live-loaded jars would never be rewritten.
		byte[] bytes = ownClass(name + ".class");
		if (bytes == null) throw refuse("gains a foreign interface " + name);
		ClassModel type = HoistInterfaces.classFile().parse(bytes);
		gained.add(iface);
		type.methods().stream()
				.filter(m -> !m.flags().has(AccessFlag.STATIC) && !m.flags().has(AccessFlag.PRIVATE))
				.forEach(m -> methods.add(m.methodName().stringValue() + m.methodType().stringValue()));
		for (var parent : type.interfaces()) lineage(parent.asSymbol(), gained, methods);
	}

	private static byte[] ownClass(String name) throws IOException {
		for (Path path : jars) {
			// Renamed or deleted since, by the player or the launcher.
			if (!Files.exists(path)) continue;
			try (JarFile jar = new JarFile(path.toFile())) {
				var entry = jar.getEntry(name);
				if (entry != null) return jar.getInputStream(entry).readAllBytes();
			}
		}
		return null;
	}

	/**
	 * A mixin may declare an interface again on a subclass of another target without adding any
	 * method there. The superclass's moved methods serve it, so nothing is promised here.
	 */
	private static void leaveToSuperclass(Class<?> target, Set<String> targets, byte[] next, Set<ClassDesc> gained,
			Set<String> exposed) throws IOException {
		boolean below = false;
		for (Class<?> type = target.getSuperclass(); type != null; type = type.getSuperclass()) {
			below |= targets.contains(type.getName());
		}
		if (!below) return;
		Set<String> declared = new HashSet<>();
		HoistInterfaces.classFile().parse(next).methods()
				.forEach(m -> declared.add(m.methodName().stringValue() + m.methodType().stringValue()));
		for (ClassDesc iface : List.copyOf(gained)) {
			Set<ClassDesc> family = new HashSet<>();
			Set<String> methods = new HashSet<>();
			lineage(iface, family, methods);
			if (Collections.disjoint(declared, methods)) {
				gained.remove(iface);
				exposed.removeAll(methods);
			}
		}
	}

	/** Methods of the interfaces this transform adds, read from the mod's own jar. */
	private static Set<String> exposed(byte[] live, byte[] next, Set<ClassDesc> gained) throws IOException {
		Set<String> had = new HashSet<>(), methods = new HashSet<>();
		HoistInterfaces.classFile().parse(live).interfaces().forEach(i -> had.add(i.asInternalName()));
		for (var added : HoistInterfaces.classFile().parse(next).interfaces()) {
			if (!had.contains(added.asInternalName())) lineage(added.asSymbol(), gained, methods);
		}
		return methods;
	}

	private static boolean redirecting;

	/**
	 * Classes loaded from now on, the mod's and the game's alike, go through
	 * {@link HoistInterfaces} if they name an interface in {@code moved}.
	 */
	private static void redirect(Instrumentation inst, ClassLoader game, Set<ClassDesc> moved) {
		if (redirecting) return;
		redirecting = true;
		inst.addTransformer(new ClassFileTransformer() {
			@Override
			public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] bytes) {
				if (loader != game || redefined != null || name == null || moved.isEmpty()
						|| name.startsWith("dev/nexoclient/nexomod/hotload/")) return null;
				try {
					return HoistInterfaces.mentions(bytes, moved) ? HoistInterfaces.rewrite(bytes, moved) : null;
				} catch (Throwable e) {
					NexoMod.LOGGER.error("[nexomod] Hotload: could not rewrite {}.", name, e);
					return null;
				}
			}
		});
	}

	private static byte[] capture(Instrumentation inst, Class<?> target) throws UnmodifiableClassException {
		byte[][] seen = new byte[1][];
		ClassFileTransformer reader = new ClassFileTransformer() {
			@Override
			public byte[] transform(ClassLoader loader, String name, Class<?> redefined, ProtectionDomain domain, byte[] bytes) {
				if (redefined == target) seen[0] = bytes.clone();
				return null;
			}
		};
		inst.addTransformer(reader, true);
		try {
			inst.retransformClasses(target);
		} finally {
			inst.removeTransformer(reader);
		}
		if (seen[0] == null) throw refuse("no live bytes for " + target.getName());
		return seen[0];
	}

	/** Gives the mod a container, which is where Fabric finds its resources, and its entrypoints. */
	private static void register(Object loader, Object metadata, Path mod) throws Exception {
		ClassLoader system = ClassLoader.getSystemClassLoader();
		Class<?> candidate = Class.forName("net.fabricmc.loader.impl.discovery.ModCandidateImpl", true, system);
		Object created = method(candidate, "createPlain", List.class,
				Class.forName("net.fabricmc.loader.impl.metadata.LoaderModMetadata", false, system), boolean.class, Collection.class)
				.invoke(null, List.of(mod), metadata, false, List.of());
		method(loader.getClass(), "addMod", candidate).invoke(loader, created);

		Object container = FabricLoader.getInstance().getModContainer(((ModMetadata) metadata).getId()).orElseThrow();
		Object storage = read(loader, "entrypointStorage");
		Object adapters = read(loader, "adapterMap");
		Method add = null;
		for (Method m : storage.getClass().getMethods()) {
			if (m.getName().equals("add")) add = m;
		}
		Class<?> described = Class.forName("net.fabricmc.loader.impl.metadata.LoaderModMetadata", false, system);
		for (Object key : (Collection<?>) described.getMethod("getEntrypointKeys").invoke(metadata)) {
			for (Object point : (List<?>) described.getMethod("getEntrypoints", String.class).invoke(metadata, key)) {
				add.invoke(storage, container, key, point, adapters);
			}
		}
	}

	/**
	 * Fabric refuses new keys once the options exist. While {@code start} runs, make its check
	 * see no options; afterwards append the keys the way it would have at startup.
	 */
	private static void lateKeys(Minecraft client, Instrumentation inst, Runnable start) throws Exception {
		Class<?> registry = Class.forName("net.fabricmc.fabric.impl.client.keymapping.KeyMappingRegistryImpl", true,
				HotLoader.class.getClassLoader());
		// Unsaved changes would be lost to the load() below.
		client.options.save();
		byte[] honest = capture(inst, registry);
		ClassFile file = HoistInterfaces.classFile();
		byte[] open = file.transformClass(file.parse(honest), ClassTransform.transformingMethodBodies(
				m -> m.methodName().equalsString("registerKeyMapping"), (code, element) -> {
					if (element instanceof FieldInstruction f && f.name().equalsString("options")) code.pop().aconst_null();
					else code.with(element);
				}));
		inst.redefineClasses(new ClassDefinition(registry, open));
		try {
			start.run();
		} finally {
			inst.redefineClasses(new ClassDefinition(registry, honest));
		}
		Field keys = client.options.getClass().getField("keyMappings");
		keys.setAccessible(true);
		keys.set(client.options, registry.getMethod("process", keys.getType()).invoke(null, keys.get(client.options)));
		KeyMapping.resetMapping();
		// Picks up bindings the player saved earlier.
		client.options.load();
	}
}

//#endif

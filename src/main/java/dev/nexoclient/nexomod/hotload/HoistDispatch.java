//#only >=26.1
package dev.nexoclient.nexomod.hotload;

import java.lang.invoke.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Calls through an interface that running classes could not gain. See {@link HoistInterfaces}. */
public final class HoistDispatch {
	private record Gained(Class<?> target, Class<?> companion) {
	}

	private static final Map<String, List<Gained>> GAINED = new ConcurrentHashMap<>();

	private HoistDispatch() {
	}

	/** {@code target} "has" the interface through {@code companion}. */
	public static void add(String iface, Class<?> target, Class<?> companion) {
		GAINED.computeIfAbsent(iface, k -> new CopyOnWriteArrayList<>()).add(new Gained(target, companion));
	}

	/** Call sites already linked keep their choice; a taken-back mod's own code no longer runs from the game. */
	public static void remove(java.util.Set<Class<?>> companions) {
		GAINED.values().forEach(list -> list.removeIf(g -> companions.contains(g.companion())));
	}

	public static CallSite is(MethodHandles.Lookup caller, String name, MethodType type, String iface)
			throws ReflectiveOperationException {
		Class<?> real = Class.forName(iface, false, caller.lookupClass().getClassLoader());
		MethodHandle test = MethodHandles.lookup().findStatic(HoistDispatch.class, "test",
				MethodType.methodType(boolean.class, Class.class, String.class, Object.class));
		return new ConstantCallSite(MethodHandles.insertArguments(test, 0, real, iface).asType(type));
	}

	private static boolean test(Class<?> real, String iface, Object object) {
		return real.isInstance(object)
				|| object != null && GAINED.getOrDefault(iface, List.of()).stream().anyMatch(g -> g.target().isInstance(object));
	}

	/** {@code type} is (Object receiver, arguments...). */
	public static CallSite call(MethodHandles.Lookup caller, String name, MethodType type, String iface)
			throws ReflectiveOperationException {
		Class<?> real = Class.forName(iface, false, caller.lookupClass().getClassLoader());
		MethodHandle direct = caller.findVirtual(real, name, type.dropParameterTypes(0, 1)).asType(type);
		// Which method an object needs depends only on its class.
		ClassValue<MethodHandle> byClass = new ClassValue<>() {
			@Override
			protected MethodHandle computeValue(Class<?> receiver) {
				if (real.isAssignableFrom(receiver)) return direct;
				// The most specific target, and of equal ones the newest.
				Gained best = null;
				for (Gained gained : GAINED.getOrDefault(iface, List.of())) {
					if (gained.target().isAssignableFrom(receiver)
							&& (best == null || best.target().isAssignableFrom(gained.target()))) {
						best = gained;
					}
				}
				if (best != null) {
					Gained gained = best;
					try {
						return MethodHandles.lookup().findStatic(gained.companion(), name, type).asType(type);
					} catch (ReflectiveOperationException e) {
						throw new IncompatibleClassChangeError(e.toString());
					}
				}
				throw new ClassCastException(receiver.getName() + " is not a " + iface);
			}
		};
		MethodHandle pick = MethodHandles.lookup().findStatic(HoistDispatch.class, "pick",
				MethodType.methodType(MethodHandle.class, ClassValue.class, Object.class));
		MethodHandle chooser = MethodHandles.insertArguments(pick, 0, byClass).asType(MethodType.methodType(MethodHandle.class, Object.class));
		// chooser(receiver) is then invoked with all the arguments.
		return new ConstantCallSite(MethodHandles.foldArguments(MethodHandles.exactInvoker(type),
				chooser.asType(chooser.type().changeParameterType(0, type.parameterType(0)))));
	}

	private static MethodHandle pick(ClassValue<MethodHandle> byClass, Object receiver) {
		return byClass.get(receiver.getClass());
	}
}

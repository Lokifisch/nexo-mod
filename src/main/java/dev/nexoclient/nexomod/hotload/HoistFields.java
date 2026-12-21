//#only >=26.1
package dev.nexoclient.nexomod.hotload;

import java.lang.invoke.*;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.Map;

/**
 * Storage for fields a transform added: a running class cannot grow, so values
 * live beside their object. Objects that already existed read zero or null,
 * because their constructors are not run again; a repeatable initialiser is run on first read.
 *
 * <p>ponytail: one global lock and a map lookup per access; a value that refers
 * back to its object keeps it alive. Both need work before hot per-frame use.
 */
public final class HoistFields {
	/** Weak and by identity: Minecraft classes override equals. */
	private static final class Key extends WeakReference<Object> {
		private final int hash;

		Key(Object object, ReferenceQueue<Object> queue) {
			super(object, queue);
			hash = System.identityHashCode(object);
		}

		@Override
		public int hashCode() {
			return hash;
		}

		@Override
		public boolean equals(Object other) {
			return this == other || other instanceof Key k && get() != null && get() == k.get();
		}
	}

	/** Type included: a later load may change it and must not read the old value. */
	private record Field(Class<?> owner, String name, Class<?> type) {
	}

	private static final ReferenceQueue<Object> DEAD = new ReferenceQueue<>();
	private static final Map<Key, Map<Field, Object>> INSTANCES = new HashMap<>();
	private static final Map<Field, Object> STATICS = new HashMap<>();
	private static final Map<Field, java.util.function.Supplier<Object>> DEFAULTS = new HashMap<>();

	/** Before the redefinition: what an object that existed, or a static, reads until written. */
	public static synchronized void defaults(Class<?> owner, Map<String, Object> byField) throws ReflectiveOperationException {
		for (var entry : byField.entrySet()) {
			int split = entry.getKey().indexOf(' ');
			String name = entry.getKey().substring(0, split);
			Class<?> type = MethodType.fromMethodDescriptorString("()" + entry.getKey().substring(split + 1), owner.getClassLoader())
					.returnType();
			Object value = entry.getValue();
			java.util.function.Supplier<Object> supply;
			if (value instanceof java.lang.constant.ClassDesc made) {
				String binary = made.descriptorString().substring(1, made.descriptorString().length() - 1).replace('/', '.');
				var constructor = Class.forName(binary, false, owner.getClassLoader()).getDeclaredConstructor();
				constructor.setAccessible(true);
				supply = () -> {
					try {
						return constructor.newInstance();
					} catch (ReflectiveOperationException e) {
						throw new IllegalStateException(e);
					}
				};
			} else {
				// An int constant stands for the smaller types too.
				Object boxed = value instanceof Integer i && type == boolean.class ? (Object) (i != 0)
						: value instanceof Integer i && type == byte.class ? (Object) i.byteValue()
						: value instanceof Integer i && type == short.class ? (Object) i.shortValue()
						: value instanceof Integer i && type == char.class ? (Object) (char) i.intValue()
						: value;
				supply = () -> boxed;
			}
			DEFAULTS.put(new Field(owner, name, type), supply);
		}
	}

	private static Object read(Map<Field, Object> values, Field field, Object zero) {
		if (values.containsKey(field)) return values.get(field);
		var supply = DEFAULTS.get(field);
		if (supply == null) return zero;
		Object value = supply.get();
		values.put(field, value);
		return value;
	}

	private static Map<Field, Object> of(Object object) {
		for (Object dead; (dead = DEAD.poll()) != null;) {
			INSTANCES.remove(dead);
		}
		Map<Field, Object> values = INSTANCES.get(new Key(object, null));
		if (values == null) {
			values = new HashMap<>();
			INSTANCES.put(new Key(object, DEAD), values);
		}
		return values;
	}

	private static synchronized Object get(Field field, Object zero, Object object) {
		java.util.Objects.requireNonNull(object);
		return read(of(object), field, zero);
	}

	private static synchronized void put(Field field, Object object, Object value) {
		java.util.Objects.requireNonNull(object);
		of(object).put(field, value);
	}

	private static synchronized Object getStatic(Field field, Object zero) {
		return read(STATICS, field, zero);
	}

	private static synchronized void putStatic(Field field, Object value) {
		STATICS.put(field, value);
	}

	/** The call site's type says which of the four it is: (owner?)T reads, (owner?, T)void writes. */
	public static CallSite bootstrap(MethodHandles.Lookup caller, String name, MethodType type, Class<?> owner, int isStatic)
			throws ReflectiveOperationException {
		Class<?> asks = caller.lookupClass();
		if (!caller.hasFullPrivilegeAccess() || asks != owner && (asks.getClassLoader() != owner.getClassLoader()
				|| !asks.getName().startsWith(owner.getName() + "$$Hoisted"))) {
			throw new IllegalAccessException("not " + owner.getName() + " or its companion");
		}
		MethodHandles.Lookup own = MethodHandles.lookup();
		boolean read = type.returnType() != void.class;
		Field field = new Field(owner, name, read ? type.returnType() : type.parameterType(type.parameterCount() - 1));
		MethodHandle handle;
		if (read) {
			Class<?> value = type.returnType();
			// The boxed zero of a primitive, null for everything else.
			Object zero = value.isPrimitive() ? java.lang.reflect.Array.get(java.lang.reflect.Array.newInstance(value, 1), 0) : null;
			handle = isStatic != 0
					? own.findStatic(HoistFields.class, "getStatic", MethodType.methodType(Object.class, Field.class, Object.class))
					: own.findStatic(HoistFields.class, "get", MethodType.methodType(Object.class, Field.class, Object.class, Object.class));
			handle = MethodHandles.insertArguments(handle, 0, field, zero);
		} else {
			handle = isStatic != 0
					? own.findStatic(HoistFields.class, "putStatic", MethodType.methodType(void.class, Field.class, Object.class))
					: own.findStatic(HoistFields.class, "put", MethodType.methodType(void.class, Field.class, Object.class, Object.class));
			handle = MethodHandles.insertArguments(handle, 0, field);
		}
		return new ConstantCallSite(handle.asType(type));
	}
}

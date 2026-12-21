//#only >=26.1
package dev.nexoclient.nexomod.hotload;

import java.lang.invoke.*;

/** Gives moved code the private access it had while it lived in the target. */
public final class HoistAccess {
	static final int GET = 0, PUT = 1, GET_STATIC = 2, PUT_STATIC = 3, CALL = 4, CALL_STATIC = 5, CALL_VIRTUAL = 6;

	public static CallSite bootstrap(MethodHandles.Lookup caller, String name, MethodType type, Class<?> owner, int kind)
			throws ReflectiveOperationException {
		// This hands out private access, so only the owner's own companion may ask.
		// ponytail: a name check, not a security boundary; code in the same package could imitate it.
		if (!caller.hasFullPrivilegeAccess() || caller.lookupClass().getClassLoader() != owner.getClassLoader()
				|| !caller.lookupClass().getName().startsWith(owner.getName() + "$$Hoisted")) {
			throw new IllegalAccessException("not a companion of " + owner.getName());
		}
		MethodHandles.Lookup inside = MethodHandles.privateLookupIn(owner, caller);
		MethodHandle handle = switch (kind) {
			case GET -> inside.findGetter(owner, name, type.returnType());
			case PUT -> inside.findSetter(owner, name, type.parameterType(1));
			case GET_STATIC -> inside.findStaticGetter(owner, name, type.returnType());
			case PUT_STATIC -> inside.findStaticSetter(owner, name, type.parameterType(0));
			case CALL -> inside.findSpecial(owner, name, type.dropParameterTypes(0, 1), owner);
			case CALL_STATIC -> inside.findStatic(owner, name, type);
			// Inherited, possibly protected: dispatches as the original invokevirtual did.
			case CALL_VIRTUAL -> inside.findVirtual(owner, name, type.dropParameterTypes(0, 1));
			default -> throw new IllegalArgumentException("kind " + kind);
		};
		return new ConstantCallSite(handle.asType(type));
	}
}

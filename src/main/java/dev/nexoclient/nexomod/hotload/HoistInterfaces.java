//#only >=26.1
package dev.nexoclient.nexomod.hotload;

import java.lang.classfile.*;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.classfile.instruction.*;
import java.lang.constant.*;
import java.util.Set;

/**
 * A running class cannot gain an interface. Rewrites code that uses such an interface so that
 * {@link HoistDispatch} decides per object: one that really implements it, or one whose class
 * had the methods moved into a companion. Generic signatures and reflection through the
 * interface are not handled; method references are refused.
 */
public final class HoistInterfaces {
	private static final DirectMethodHandleDesc CALL = bootstrap("call");
	private static final DirectMethodHandleDesc IS = bootstrap("is");

	private static DirectMethodHandleDesc bootstrap(String name) {
		return MethodHandleDesc.ofMethod(DirectMethodHandleDesc.Kind.STATIC, ClassDesc.of(HoistDispatch.class.getName()), name,
				MethodTypeDesc.ofDescriptor(
						"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/String;)Ljava/lang/invoke/CallSite;"));
	}

	/**
	 * Rebuilding code needs the superclasses of the types it mentions, and the game's and other
	 * mods' classes are only visible through the game's loader.
	 */
	static ClassFile classFile() {
		ClassHierarchyResolver resolver = ClassHierarchyResolver.ofResourceParsing(HoistInterfaces.class.getClassLoader())
				.orElse(ClassHierarchyResolver.defaultResolver())
				// An absent optional dependency; if the guess is wrong the JVM's verifier refuses the class.
				.orElse(type -> ClassHierarchyResolver.ClassHierarchyInfo.ofClass(ConstantDescs.CD_Object));
		return ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(resolver));
	}

	/** Cheap test on the constant pool, so classes that name none of them are left alone. */
	public static boolean mentions(byte[] bytes, Set<ClassDesc> interfaces) {
		for (PoolEntry entry : HoistInterfaces.classFile().parse(bytes).constantPool()) {
			if (entry instanceof ClassEntry type && interfaces.contains(type.asSymbol())) return true;
		}
		return false;
	}

	public static byte[] rewrite(byte[] original, Set<ClassDesc> interfaces) {
		ClassFile cf = HoistInterfaces.classFile();
		CodeTransform calls = (code, element) -> {
			if (element instanceof TypeCheckInstruction check && interfaces.contains(check.type().asSymbol())) {
				// A cast is dropped: the verifier treats interface types as Object, and a call
				// on a wrong object still fails, at the call.
				if (check.opcode() == Opcode.INSTANCEOF) {
					code.invokedynamic(DynamicCallSiteDesc.of(IS, "is",
							MethodTypeDesc.of(ConstantDescs.CD_boolean, ConstantDescs.CD_Object), binary(check.type().asSymbol())));
				}
			} else if (element instanceof InvokeInstruction call && interfaces.contains(call.owner().asSymbol())
					// A static method, such as an accessor's, lives on the interface itself and stays.
					&& call.opcode() != Opcode.INVOKESTATIC) {
				// A super call has no receiver to decide on.
				if (call.opcode() != Opcode.INVOKEINTERFACE) {
					throw new UnsupportedOperationException(call.opcode() + " on " + call.owner().asInternalName());
				}
				code.invokedynamic(DynamicCallSiteDesc.of(CALL, call.name().stringValue(),
						call.typeSymbol().insertParameterTypes(0, ConstantDescs.CD_Object), binary(call.owner().asSymbol())));
			} else {
				if (element instanceof InvokeDynamicInstruction indy) {
					for (ConstantDesc arg : indy.bootstrapArgs()) {
						if (arg instanceof DirectMethodHandleDesc h && interfaces.contains(h.owner())) {
							throw new UnsupportedOperationException("method reference through " + h.owner().displayName());
						}
					}
				}
				code.with(element);
			}
		};
		return cf.transformClass(cf.parse(original), ClassTransform.transformingMethodBodies(calls));
	}

	private static String binary(ClassDesc type) {
		String d = type.descriptorString();
		return d.substring(1, d.length() - 1).replace('/', '.');
	}
}

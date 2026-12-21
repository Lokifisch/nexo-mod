//#only >=26.1
package dev.nexoclient.nexomod.hotload;

import java.lang.classfile.*;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.instruction.*;
import java.lang.constant.*;
import java.lang.reflect.AccessFlag;
import java.util.*;

/**
 * A running JVM rejects redefinitions that add methods. This moves the methods a
 * transform added into a static companion class and points their callers there.
 *
 * <p>Stage 1 refuses, before anything is defined, whatever it cannot move
 * faithfully: only added private, non-synchronized methods are accepted. Method
 * references to the target's existing private members are refused, and members of
 * other classes are not checked yet.
 */
public final class Hoist {
	/** {@code defaults}: for objects whose initialisers never ran, by field name and descriptor. */
	public record Result(byte[] target, byte[] companion, Map<String, Object> defaults) {
	}

	private final Map<String, Object> defaults = new HashMap<>();

	private static final java.util.concurrent.atomic.AtomicInteger GENERATION = new java.util.concurrent.atomic.AtomicInteger();
	private final ClassDesc owner, side;
	private final Map<String, MethodModel> added = new LinkedHashMap<>();
	/** The target's own members that a non-nestmate in its package may use. */
	private final Set<String> reachable = new HashSet<>();
	private final Set<String> finals = new HashSet<>();
	/** The target's existing private members, which moved code reaches through {@link HoistAccess}. */
	private final Set<String> hidden = new HashSet<>();

	/** Classes whose private members the target may use but its companion may not. */
	private final Set<ClassDesc> nest = new HashSet<>();

	/** Fields the transform added, kept in {@link HoistFields} instead. */
	private final Set<String> addedFields = new HashSet<>();

	private static String key(MethodModel m) {
		return m.methodName().stringValue() + m.methodType().stringValue();
	}

	private static UnsupportedOperationException no(String why) {
		return new UnsupportedOperationException(why);
	}

	/** Name and type of the added interfaces' methods: public, and called from outside. */
	private final Set<String> exposed;

	private Hoist(ClassModel before, ClassModel after, Set<String> exposed) {
		this.exposed = exposed;
		owner = after.thisClass().asSymbol();
		// A class name can be defined once per loader, so every load gets its own.
		side = ClassDesc.of(owner.packageName(), owner.displayName() + "$$Hoisted" + GENERATION.incrementAndGet());
		// Nestmates reach each other's private members; the companion is outside the nest.
		after.findAttribute(Attributes.nestHost()).ifPresent(a -> nest.add(a.nestHost().asSymbol()));
		after.findAttribute(Attributes.nestMembers()).ifPresent(a -> a.nestMembers().forEach(c -> nest.add(c.asSymbol())));
		// The JVM would reject it too, but only after the companion had been defined.
		if (!before.superclass().map(ClassEntry::asInternalName).equals(after.superclass().map(ClassEntry::asInternalName))) {
			throw no("changed superclass");
		}
		if (!names(after.interfaces()).containsAll(names(before.interfaces()))) throw no("removed interfaces");
		List<String> kept = fields(before);
		if (!fields(after).containsAll(kept)) throw no("changed or removed fields");
		Set<String> existing = new HashSet<>();
		before.fields().forEach(f -> existing.add(f.fieldName().stringValue() + f.fieldType().stringValue()));
		for (FieldModel f : after.fields()) {
			String field = f.fieldName().stringValue() + f.fieldType().stringValue();
			if (existing.contains(field)) continue;
			// Other classes' accesses are not rewritten, and a constant's initial value would be lost.
			if (!f.flags().has(AccessFlag.PRIVATE)) throw no("cannot add field " + field);
			// A constant moves to the side storage with the rest, so its value goes along.
			f.findAttribute(Attributes.constantValue()).ifPresent(c -> defaults.put(
					f.fieldName().stringValue() + " " + f.fieldType().stringValue(), c.constant().constantValue()));
			// A clone would not carry stored values. Cloneable inherited from a superclass is not seen.
			if (!f.flags().has(AccessFlag.STATIC) && names(after.interfaces()).contains("java/lang/Cloneable")) {
				throw no("field on a cloneable class: " + field);
			}
			addedFields.add(field);
		}
		// Existing objects never run the new initialisers, so each must be one that can be repeated.
		for (MethodModel m : after.methods()) {
			if (!m.methodName().stringValue().startsWith("<") || m.code().isEmpty()) continue;
			List<Instruction> code = new ArrayList<>();
			for (CodeElement e : m.code().get()) {
				if (e instanceof Instruction i) code.add(i);
			}
			for (int at = 0; at < code.size(); at++) {
				if (!(code.get(at) instanceof FieldInstruction w) || w.opcode() != Opcode.PUTFIELD && w.opcode() != Opcode.PUTSTATIC
						|| !w.owner().asSymbol().equals(owner)) continue;
				String field = w.name().stringValue() + w.type().stringValue();
				if (!addedFields.contains(field)) continue;
				Object value = initialiser(code, at);
				if (value == UNKNOWN) throw no("added field has an initialiser: " + w.name().stringValue());
				if (value != null) defaults.put(w.name().stringValue() + " " + w.type().stringValue(), value);
			}
		}
		Set<String> old = new HashSet<>(), now = new HashSet<>();
		before.methods().forEach(m -> old.add(key(m)));
		after.methods().forEach(m -> now.add(key(m)));
		if (!now.containsAll(old)) {
			Set<String> gone = new TreeSet<>(old);
			gone.removeAll(now);
			throw no("removed methods: " + gone);
		}
		for (MethodModel m : after.methods()) {
			if (old.contains(key(m))) {
				(m.flags().has(AccessFlag.PRIVATE) ? hidden : reachable).add(key(m));
				continue;
			}
			// Anything else can be reached by dispatch or from other classes, which are not rewritten.
			// Except Mixin's injector handlers: their generated names are only called from this class.
			boolean ownOnly = m.flags().has(AccessFlag.PRIVATE) || m.methodName().stringValue().startsWith("handler$")
					// Renamed by Mixin to a name of its own; nothing outside can know it.
					|| m.methodName().stringValue().contains("$md$")
					|| exposed.contains(key(m));
			if (!ownOnly || m.flags().has(AccessFlag.SYNCHRONIZED) || m.code().isEmpty()
					|| m.methodName().stringValue().startsWith("<") || m.methodName().equalsString("$deserializeLambda$")) {
				throw no("cannot move " + key(m));
			}
			added.put(key(m), m);
		}
		after.fields().forEach(f -> {
			String field = f.fieldName().stringValue() + f.fieldType().stringValue();
			if (addedFields.contains(field)) return;
			(f.flags().has(AccessFlag.PRIVATE) ? hidden : reachable).add(field);
			if (f.flags().has(AccessFlag.FINAL)) finals.add(field);
		});
	}

	private static final Object UNKNOWN = new Object();

	/**
	 * The value stored by the instruction at {@code put}: null for zero or null, a constant, a
	 * ClassDesc to construct without arguments, or {@link #UNKNOWN}.
	 */
	private static Object initialiser(List<Instruction> code, int put) {
		if (put >= 1 && code.get(put - 1) instanceof ConstantInstruction constant) {
			ConstantDesc value = constant.constantValue();
			if (value == ConstantDescs.NULL || value instanceof Number n && n.doubleValue() == 0) return null;
			return value instanceof String || value instanceof Number ? value : UNKNOWN;
		}
		if (put >= 3 && code.get(put - 1) instanceof InvokeInstruction init && init.name().equalsString("<init>")
				&& init.type().equalsString("()V") && code.get(put - 2) instanceof StackInstruction dup && dup.opcode() == Opcode.DUP
				&& code.get(put - 3) instanceof NewObjectInstruction made) {
			return made.className().asSymbol();
		}
		return UNKNOWN;
	}

	private static String outer(ClassDesc c) {
		return c.displayName().split("\\$", 2)[0];
	}

	private static List<String> names(List<ClassEntry> classes) {
		return classes.stream().map(ClassEntry::asInternalName).sorted().toList();
	}

	private static List<String> fields(ClassModel c) {
		return c.fields().stream().map(f -> f.fieldName().stringValue() + f.fieldType().stringValue() + f.flags().flagsMask()).sorted().toList();
	}

	/** A static method may share name and type with an instance one, so the name says which it was. */
	private static String movedName(MethodModel m) {
		return m.methodName().stringValue() + (m.flags().has(AccessFlag.STATIC) ? "$s" : "$i");
	}

	private MethodTypeDesc movedType(MethodModel m) {
		MethodTypeDesc type = m.methodTypeSymbol();
		return m.flags().has(AccessFlag.STATIC) ? type : type.insertParameterTypes(0, owner);
	}

	/** Method handles: method references and lambda bodies. */
	private ConstantDesc constant(ConstantDesc value) {
		if (value instanceof DirectMethodHandleDesc h && h.owner().equals(owner)) {
			if (addedFields.contains(h.methodName() + h.lookupDescriptor())) throw no("method handle to an added field");
			MethodModel m = added.get(h.methodName() + h.lookupDescriptor());
			if (m != null) return MethodHandleDesc.ofMethod(DirectMethodHandleDesc.Kind.STATIC, side, movedName(m), movedType(m));
		}
		if (value instanceof DynamicConstantDesc<?> d) {
			for (ConstantDesc arg : d.bootstrapArgsList()) {
				if (arg != constant(arg)) throw no("moved handle inside a dynamic constant");
			}
		}
		return value;
	}

	private void redirect(CodeBuilder code, CodeElement element) {
		switch (element) {
			case FieldInstruction f when f.owner().asSymbol().equals(owner)
					&& addedFields.contains(f.name().stringValue() + f.type().stringValue()) -> stored(code, f);
			case InvokeInstruction call when call.owner().asSymbol().equals(owner)
					&& added.containsKey(call.name().stringValue() + call.type().stringValue()) -> {
				MethodModel m = added.get(call.name().stringValue() + call.type().stringValue());
				code.invokestatic(side, movedName(m), movedType(m));
			}
			case InvokeDynamicInstruction indy -> code.invokedynamic(DynamicCallSiteDesc.of(indy.bootstrapMethod(),
					indy.name().stringValue(), indy.typeSymbol(),
					indy.bootstrapArgs().stream().map(this::constant).toArray(ConstantDesc[]::new)));
			case ConstantInstruction.LoadConstantInstruction load -> {
				ConstantDesc value = load.constantValue(), moved = constant(value);
				if (moved == value) code.with(element);
				else code.ldc(moved);
			}
			default -> code.with(element);
		}
	}

	private void stored(CodeBuilder code, FieldInstruction f) {
		ClassDesc value = f.typeSymbol();
		boolean isStatic = f.opcode() == Opcode.GETSTATIC || f.opcode() == Opcode.PUTSTATIC;
		MethodTypeDesc type = switch (f.opcode()) {
			case GETFIELD -> MethodTypeDesc.of(value, owner);
			case PUTFIELD -> MethodTypeDesc.of(ConstantDescs.CD_void, owner, value);
			case GETSTATIC -> MethodTypeDesc.of(value);
			default -> MethodTypeDesc.of(ConstantDescs.CD_void, value);
		};
		DirectMethodHandleDesc bootstrap = MethodHandleDesc.ofMethod(DirectMethodHandleDesc.Kind.STATIC,
				ClassDesc.of(HoistFields.class.getName()), "bootstrap", MethodTypeDesc.ofDescriptor(
						"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/Class;I)Ljava/lang/invoke/CallSite;"));
		code.invokedynamic(DynamicCallSiteDesc.of(bootstrap, f.name().stringValue(), type, owner, isStatic ? 1 : 0));
	}

	private boolean ownPrivate(ClassDesc of, String name, String member) {
		return of.equals(owner) && hidden.contains(member) && !name.startsWith("<");
	}

	/** For moved code only: the target itself may still touch its private members directly. */
	private void moved(CodeBuilder code, CodeElement element) {
		if (element instanceof FieldInstruction f && (inherited(f) || ownPrivate(f.owner().asSymbol(), f.name().stringValue(),
				f.name().stringValue() + f.type().stringValue()))) {
			String name = f.name().stringValue();
			ClassDesc type = f.typeSymbol();
			switch (f.opcode()) {
				case GETFIELD -> access(code, name, MethodTypeDesc.of(type, owner), HoistAccess.GET);
				case PUTFIELD -> access(code, name, MethodTypeDesc.of(ConstantDescs.CD_void, owner, type), HoistAccess.PUT);
				case GETSTATIC -> access(code, name, MethodTypeDesc.of(type), HoistAccess.GET_STATIC);
				default -> access(code, name, MethodTypeDesc.of(ConstantDescs.CD_void, type), HoistAccess.PUT_STATIC);
			}
		} else if (element instanceof InvokeInstruction i && ownPrivate(i.owner().asSymbol(), i.name().stringValue(),
				i.name().stringValue() + i.type().stringValue())) {
			boolean isStatic = i.opcode() == Opcode.INVOKESTATIC;
			access(code, i.name().stringValue(), isStatic ? i.typeSymbol() : i.typeSymbol().insertParameterTypes(0, owner),
					isStatic ? HoistAccess.CALL_STATIC : HoistAccess.CALL);
		} else if (element instanceof InvokeInstruction i && inherited(i)) {
			access(code, i.name().stringValue(), i.typeSymbol().insertParameterTypes(0, owner), HoistAccess.CALL_VIRTUAL);
		} else {
			redirect(code, element);
		}
	}

	/** A field named through the target that it does not declare itself, so possibly protected. */
	private boolean inherited(FieldInstruction f) {
		String field = f.name().stringValue() + f.type().stringValue();
		return f.owner().asSymbol().equals(owner) && !addedFields.contains(field) && !reachable.contains(field)
				&& !hidden.contains(field);
	}

	/** A virtual call on the target to a method it does not declare itself. */
	private boolean inherited(InvokeInstruction i) {
		String member = i.name().stringValue() + i.type().stringValue();
		return i.opcode() == Opcode.INVOKEVIRTUAL && i.owner().asSymbol().equals(owner)
				&& !added.containsKey(member) && !reachable.contains(member) && !hidden.contains(member);
	}

	private void access(CodeBuilder code, String name, MethodTypeDesc type, int kind) {
		DirectMethodHandleDesc bootstrap = MethodHandleDesc.ofMethod(DirectMethodHandleDesc.Kind.STATIC,
				ClassDesc.of(HoistAccess.class.getName()), "bootstrap", MethodTypeDesc.ofDescriptor(
						"(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/Class;I)Ljava/lang/invoke/CallSite;"));
		code.invokedynamic(DynamicCallSiteDesc.of(bootstrap, name, type, owner, kind));
	}

	/** What an added body may not do once it lives outside the target. */
	private void checkMovable(MethodModel from) {
		for (CodeElement e : from.code().orElseThrow()) {
			if (e instanceof InvokeInstruction i) {
				String member = i.name().stringValue() + i.type().stringValue();
				boolean moved = i.owner().asSymbol().equals(owner) && added.containsKey(member);
				boolean own = ownPrivate(i.owner().asSymbol(), i.name().stringValue(), member);
				if (i.opcode() == Opcode.INVOKESPECIAL && !i.name().equalsString("<init>") && !moved && !own) {
					throw no(key(from) + " calls a private or super method");
				}
				if (i.owner().asInternalName().equals("java/lang/invoke/MethodHandles")) throw no(key(from) + " is caller sensitive");
				if (!own && !inherited(i)) member(from, i.owner().asSymbol(), member);
			} else if (e instanceof FieldInstruction f) {
				String field = f.name().stringValue() + f.type().stringValue();
				// Added fields live outside the class, final or not.
				if (f.owner().asSymbol().equals(owner) && addedFields.contains(field)) continue;
				if (!ownPrivate(f.owner().asSymbol(), f.name().stringValue(), field) && !inherited(f)) member(from, f.owner().asSymbol(), field);
				if ((f.opcode() == Opcode.PUTFIELD || f.opcode() == Opcode.PUTSTATIC)
						&& f.owner().asSymbol().equals(owner) && finals.contains(field)) {
					throw no(key(from) + " writes a final field");
				}
			} else if (e instanceof InvokeDynamicInstruction indy) {
				for (ConstantDesc arg : indy.bootstrapArgs()) {
					if (arg instanceof DirectMethodHandleDesc h) member(from, h.owner(), h.methodName() + h.lookupDescriptor());
				}
			}
		}
	}

	private void member(MethodModel from, ClassDesc of, String member) {
		// ponytail: refuses any nestmate member; reading their flags would allow the non-private ones.
		// A nested class only names its host, so siblings are recognised by the shared outer name.
		if (!nest.isEmpty() && !of.equals(owner) && of.packageName().equals(owner.packageName())
				&& outer(of).equals(outer(owner))) {
			throw no(key(from) + " uses a nestmate member: " + member);
		}
		if (of.equals(owner) && !added.containsKey(member) && !reachable.contains(member)) {
			throw no(key(from) + " uses a private or inherited member: " + member);
		}
	}

	private static final java.util.regex.Pattern BRIDGE = java.util.regex.Pattern.compile("(.*mixinextras\\$bridge(?:\\$.*)?)\\$\\d+");

	/** The name without its number and Mixin's per-run tag such as {@code $bcl000$}. */
	private static String stem(java.util.regex.Matcher match) {
		return match.group(1).replaceAll("\\$[a-z]{3}\\d{3}\\$", "\\$\\$");
	}

	/** MixinExtras numbers its bridges afresh on every run; give existing ones their live names back. */
	private static byte[] renumber(ClassModel before, byte[] transformed) {
		ClassFile cf = HoistInterfaces.classFile();
		ClassModel after = cf.parse(transformed);
		ClassDesc self = after.thisClass().asSymbol();
		Map<String, String> live = new HashMap<>(), names = new HashMap<>();
		for (MethodModel m : before.methods()) {
			var match = BRIDGE.matcher(m.methodName().stringValue());
			if (match.matches() && live.put(stem(match) + m.methodType().stringValue(), m.methodName().stringValue()) != null) {
				return transformed;
			}
		}
		for (MethodModel m : after.methods()) {
			var match = BRIDGE.matcher(m.methodName().stringValue());
			if (!match.matches()) continue;
			String old = live.get(stem(match) + m.methodType().stringValue());
			if (old == null) continue;
			// Two new bridges for one live name would produce a duplicate method.
			if (names.containsValue(old)) return transformed;
			names.put(key(m), old);
		}
		if (names.isEmpty()) return transformed;
		java.util.function.UnaryOperator<ConstantDesc> handle = value -> {
			if (value instanceof DirectMethodHandleDesc h && h.owner().equals(self)) {
				String old = names.get(h.methodName() + h.lookupDescriptor());
				if (old != null) {
					return MethodHandleDesc.ofMethod(h.kind(), self, old, MethodTypeDesc.ofDescriptor(h.lookupDescriptor()));
				}
			}
			return value;
		};
		CodeTransform calls = (code, element) -> {
			if (element instanceof InvokeInstruction i && i.owner().asSymbol().equals(self)
					&& names.containsKey(i.name().stringValue() + i.type().stringValue())) {
				code.invoke(i.opcode(), self, names.get(i.name().stringValue() + i.type().stringValue()), i.typeSymbol(), i.isInterface());
			} else if (element instanceof InvokeDynamicInstruction indy) {
				code.invokedynamic(DynamicCallSiteDesc.of(indy.bootstrapMethod(), indy.name().stringValue(), indy.typeSymbol(),
						indy.bootstrapArgs().stream().map(handle).toArray(ConstantDesc[]::new)));
			} else if (element instanceof ConstantInstruction.LoadConstantInstruction load
					&& handle.apply(load.constantValue()) != load.constantValue()) {
				code.ldc(handle.apply(load.constantValue()));
			} else {
				code.with(element);
			}
		};
		return cf.build(self, out -> {
			for (ClassElement element : after) {
				if (element instanceof MethodModel m) {
					out.withMethod(names.getOrDefault(key(m), m.methodName().stringValue()), m.methodTypeSymbol(), m.flags().flagsMask(),
							method -> m.forEach(part -> {
								if (part instanceof CodeModel body) method.transformCode(body, calls);
								else method.with(part);
							}));
				} else {
					out.with(element);
				}
			}
		});
	}

	/**
	 * Another mod's MixinExtras wrappers get new numbers when the class is mixed again. A class
	 * may not lose methods, so the old ones stay as they were; the new code calls the new ones.
	 */
	private static byte[] keepGenerated(ClassModel before, byte[] transformed) {
		ClassFile cf = HoistInterfaces.classFile();
		ClassModel after = cf.parse(transformed);
		Set<String> present = new HashSet<>();
		after.methods().forEach(m -> present.add(key(m)));
		List<MethodModel> gone = before.methods().stream()
				.filter(m -> m.methodName().stringValue().contains("mixinextras$") && !present.contains(key(m)))
				.toList();
		if (gone.isEmpty()) return transformed;
		return cf.transformClass(after, ClassTransform.endHandler(out -> gone.forEach(m -> out.transformMethod(m,
				(builder, element) -> builder.with(element)))));
	}

	public static Result hoist(byte[] original, byte[] transformed) {
		return hoist(original, transformed, Set.of());
	}

	/** {@code exposed}: name and descriptor of each method of the interfaces the transform adds. */
	public static Result hoist(byte[] original, byte[] transformed, Set<String> exposed) {
		ClassFile cf = HoistInterfaces.classFile();
		ClassModel live = cf.parse(original);
		ClassModel after = cf.parse(keepGenerated(live, renumber(live, transformed)));
		Hoist h = new Hoist(live, after, exposed);
		Set<ClassDesc> gained = new HashSet<>();
		after.interfaces().forEach(i -> gained.add(i.asSymbol()));
		live.interfaces().forEach(i -> gained.remove(i.asSymbol()));
		// Every promised method needs a forwarder; one the class already had would get none.
		if (!h.added.keySet().containsAll(exposed)) {
			Set<String> missing = new TreeSet<>(exposed);
			missing.removeAll(h.added.keySet());
			throw no("interface method without a forwarder in " + h.owner.displayName() + ": " + missing);
		}
		h.added.values().forEach(h::checkMovable);
		CodeTransform redirect = h::redirect;

		byte[] target = cf.build(h.owner, out -> {
			for (ClassElement element : after) {
				if (element instanceof Interfaces interfaces) {
					out.withInterfaces(interfaces.interfaces().stream().filter(i -> !gained.contains(i.asSymbol())).toList());
				} else if (element instanceof MethodModel m) {
					if (!h.added.containsKey(key(m))) out.transformMethod(m, MethodTransform.transformingCode(redirect));
				} else if (!(element instanceof FieldModel f
						&& h.addedFields.contains(f.fieldName().stringValue() + f.fieldType().stringValue()))) {
					out.with(element);
				}
			}
		});

		byte[] companion = cf.build(h.side, out -> {
			// Package private, since these were private methods, unless an interface exposed some.
			out.withVersion(after.majorVersion(), 0).withFlags(ClassFile.ACC_FINAL | ClassFile.ACC_SYNTHETIC
					| (h.exposed.isEmpty() ? 0 : ClassFile.ACC_PUBLIC));
			// The public face of each interface method, under its own name, taking the receiver as Object.
			for (MethodModel m : h.added.values()) {
				if (!h.exposed.contains(key(m))) continue;
				MethodTypeDesc type = m.methodTypeSymbol();
				out.withMethod(m.methodName().stringValue(), type.insertParameterTypes(0, ConstantDescs.CD_Object),
						ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, method -> method.withCode(code -> {
							code.aload(0).checkcast(h.owner);
							int slot = 1;
							for (ClassDesc parameter : type.parameterList()) {
								TypeKind kind = TypeKind.from(parameter);
								code.loadLocal(kind, slot);
								slot += kind.slotSize();
							}
							code.invokestatic(h.side, movedName(m), h.movedType(m)).return_(TypeKind.from(type.returnType()));
						}));
			}
			for (MethodModel m : h.added.values()) {
				// `this` stays in local 0, so the body needs no renumbering.
				out.withMethod(movedName(m), h.movedType(m), ClassFile.ACC_STATIC, method -> method.withCode(code -> {
					if (!m.flags().has(AccessFlag.STATIC)) {
						// A null receiver must still throw.
						code.aload(0).invokevirtual(ConstantDescs.CD_Object, "getClass", MethodTypeDesc.of(ConstantDescs.CD_Class)).pop();
					}
					m.code().orElseThrow().forEach(e -> h.moved(code, e));
				}));
			}
		});
		return new Result(target, companion, h.defaults);
	}
}

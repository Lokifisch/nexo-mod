import dev.nexoclient.nexomod.hotload.*;
import java.lang.instrument.*;
import java.lang.invoke.MethodHandles;
import java.nio.file.*;

public class HoistCheck {
	static Instrumentation inst;

	public static void premain(String args, Instrumentation instrumentation) {
		inst = instrumentation;
	}

	public static void main(String[] args) throws Exception {
		Target running = new Target();
		check(running.tick().equals("vanilla"));
		byte[] original = Files.readAllBytes(Path.of(args[0], "Target.class"));
		Hoist.Result result = Hoist.hoist(original, Files.readAllBytes(Path.of(args[1], "Target.class")));
		MethodHandles.lookup().defineClass(result.companion());
		HoistFields.defaults(Target.class, result.defaults());
		inst.redefineClasses(new ClassDefinition(Target.class, result.target()));
		// The tail is private state read and written from moved code.
		// Then fields that did not exist: an object that did starts at zero and null, and keeps what it is given.
		check(running.tick().equals("vanilla+hook1+up+static|421,15null1"));
		check(running.tick().endsWith(",210x2"));
		check(new Target().tick().endsWith(",115null1"));
		refused(original, args[2], "private or inherited member");
		refused(original, args[3], "has an initialiser");
		byte[] nested = Files.readAllBytes(Path.of(args[4], "Target.class"));
		refused(nested, args[5], "uses a nestmate member");
		Hoist.hoist(nested, Files.readAllBytes(Path.of(args[6], "Target.class")));
		// A renumbered bridge keeps its live name, and calls to it follow.
		byte[] numbered = Files.readAllBytes(Path.of(args[7], "Target.class"));
		Hoist.Result renamed = Hoist.hoist(numbered, Files.readAllBytes(Path.of(args[8], "Target.class")));
		String text = new String(renamed.target(), java.nio.charset.StandardCharsets.ISO_8859_1);
		check(text.contains("a$mixinextras$bridge$1") && !text.contains("a$mixinextras$bridge$2"));
		interfaces(args[9]);
		System.out.println("hoist-check OK");
	}

	/** A running class "gains" an interface; a caller loaded afterwards uses it. */
	static void interfaces(String dir) throws Exception {
		var loader = new java.net.URLClassLoader(new java.net.URL[] {Path.of(dir, "live").toUri().toURL()}, ClassLoader.getSystemClassLoader());
		Class<?> live = loader.loadClass("Host");
		Object running = live.getConstructor().newInstance();
		Hoist.Result result = Hoist.hoist(Files.readAllBytes(Path.of(dir, "live", "Host.class")),
				Files.readAllBytes(Path.of(dir, "next", "Host.class")), java.util.Set.of("greet(I)Ljava/lang/String;"));
		Class<?> companion = MethodHandles.privateLookupIn(live, MethodHandles.lookup()).defineClass(result.companion());
		inst.redefineClasses(new ClassDefinition(live, result.target()));
		byte[] caller = HoistInterfaces.rewrite(Files.readAllBytes(Path.of(dir, "next", "Caller.class")),
				java.util.Set.of(java.lang.constant.ClassDesc.of("Greets")));
		HoistDispatch.add("Greets", live, companion);
		// The interface has to be visible to the caller, as it is in the game.
		MethodHandles.privateLookupIn(live, MethodHandles.lookup()).defineClass(Files.readAllBytes(Path.of(dir, "next", "Greets.class")));
		Class<?> user = MethodHandles.privateLookupIn(live, MethodHandles.lookup()).defineClass(caller);
		var use = user.getDeclaredMethod("use", Object.class);
		use.setAccessible(true);
		check(use.invoke(null, running).equals("hi7"));
		check(use.invoke(null, "other").equals("no"));
	}

	static void refused(byte[] original, String dir, String why) throws Exception {
		try {
			Hoist.hoist(original, Files.readAllBytes(Path.of(dir, "Target.class")));
			throw new AssertionError("not refused: " + why);
		} catch (UnsupportedOperationException expected) {
			check(expected.getMessage().contains(why));
		}
	}

	static void check(boolean ok) {
		if (!ok) throw new AssertionError();
	}
}

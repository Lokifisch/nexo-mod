//#only >=26.1
package dev.nexoclient.nexomod.hotload;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/** Gets {@link Instrumentation} for the running JVM, with no startup flag. */
public final class HotInstrumentation {
	private static Instrumentation instance;

	private HotInstrumentation() {
	}

	public static synchronized Instrumentation get() throws IOException, InterruptedException {
		if (instance != null) {
			return instance;
		}
		// Owner-only directory: whatever is loaded from this jar gets full rights over the game.
		Path dir = Files.createTempDirectory("nexo-hotload");
		Path jar = dir.resolve("agent.jar");
		Path log = dir.resolve("agent.log");
		try {
			Manifest manifest = new Manifest();
			Attributes main = manifest.getMainAttributes();
			main.put(Attributes.Name.MANIFEST_VERSION, "1.0");
			main.putValue("Agent-Class", HotAgent.class.getName());
			main.putValue("Can-Redefine-Classes", "true");
			main.putValue("Can-Retransform-Classes", "true");
			String entry = HotAgent.class.getName().replace('.', '/') + ".class";
			try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar), manifest);
					InputStream in = HotAgent.class.getClassLoader().getResourceAsStream(entry)) {
				out.putNextEntry(new JarEntry(entry));
				in.transferTo(out);
			}
			Process helper = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
					"-cp", jar.toString(), HotAgent.class.getName(), String.valueOf(ProcessHandle.current().pid()), jar.toString())
					.redirectErrorStream(true).redirectOutput(log.toFile()).start();
			if (!helper.waitFor(30, TimeUnit.SECONDS)) {
				helper.destroyForcibly();
				throw new IOException("The attach helper did not finish.");
			}
			Object found = System.getProperties().remove(HotAgent.KEY);
			if (helper.exitValue() != 0 || !(found instanceof Instrumentation inst)) {
				throw new IOException("This Java cannot attach: " + Files.readString(log).strip());
			}
			return instance = inst;
		} finally {
			// Windows keeps the loaded jar locked; it stays in the temp directory there.
			for (Path file : new Path[] {log, jar, dir}) {
				try {
					Files.deleteIfExists(file);
				} catch (IOException ignored) {
					file.toFile().deleteOnExit();
				}
			}
		}
	}
}

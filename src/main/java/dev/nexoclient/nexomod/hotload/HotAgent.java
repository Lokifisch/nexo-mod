//#only >=26.1
package dev.nexoclient.nexomod.hotload;

import java.lang.instrument.Instrumentation;

import com.sun.tools.attach.VirtualMachine;

/**
 * Copied alone into a temporary agent jar, so it must not reference any other class of the mod.
 * A JVM may not attach to itself without a startup flag, so {@link #main} runs as its own
 * process and attaches back; {@link #agentmain} hands the game its instrumentation.
 */
public final class HotAgent {
	public static final String KEY = "nexomod.hotload.instrumentation";

	public static void agentmain(String args, Instrumentation instrumentation) {
		System.getProperties().put(KEY, instrumentation);
	}

	/** Arguments: the game's process id, this jar. */
	public static void main(String[] args) throws Exception {
		VirtualMachine vm = VirtualMachine.attach(args[0]);
		try {
			vm.loadAgent(args[1]);
		} finally {
			vm.detach();
		}
	}
}

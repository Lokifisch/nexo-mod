import dev.nexoclient.nexomod.hotload.HotInstrumentation;

/** Attaches the mod's own agent to this throwaway JVM only. */
public class AttachCheck {
	public static void main(String[] args) throws Exception {
		if (!HotInstrumentation.get().isRedefineClassesSupported()) throw new AssertionError("attach failed");
		System.out.println("attach-check OK");
	}
}

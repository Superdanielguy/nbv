package dev.servercontrol.mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Started (as its own small Java process) when the game closes, to put downloaded updates in place: Windows keeps
 * the game's jars locked until it has fully exited, so this waits for each old jar to come free, removes it and
 * renames the downloaded one to its final name. Arguments: old jar, downloaded jar, final name, repeated.
 * Only uses the JDK, so it can run from a copy of this one class.
 */
public final class Swap {
	public static void main(String[] a) throws InterruptedException {
		for (int i = 0; i + 2 < a.length; i += 3) {
			Path old = Path.of(a[i]), pending = Path.of(a[i + 1]), fresh = Path.of(a[i + 2]);
			boolean gone = false;
			for (int t = 0; t < 120 && !gone; t++) {
				try { Files.deleteIfExists(old); gone = true; }
				catch (Exception e) { Thread.sleep(500); }
			}
			if (!gone) continue;
			try { Files.move(pending, fresh, StandardCopyOption.REPLACE_EXISTING); } catch (Exception ignored) {}
		}
	}
}

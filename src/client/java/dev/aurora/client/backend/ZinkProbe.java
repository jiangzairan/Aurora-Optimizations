package dev.aurora.client.backend;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Standalone WGL probe used as a pre-flight check for the Mesa OpenGL runtime.
 *
 * <p>Two properties matter here and both come from the 2.1.5 failure mode:
 * Mesa's WGL frontend can block forever inside {@code wglMakeCurrent} while it
 * creates a Vulkan swapchain for the window. Injecting that runtime into the
 * game process therefore freezes the game with no way back. This class runs in
 * a <em>separate JVM</em>, reports progress for every step on stdout and is
 * killed by its parent when the deadline passes, so a broken runtime can only
 * cost one short timeout instead of an unkillable game.</p>
 *
 * <p>It deliberately depends on nothing but the JDK: the parent starts it with
 * {@code -cp <mod jar>}, which only works while verification never touches
 * Minecraft or Fabric classes.</p>
 *
 * <p>Protocol (one record per line, prefix {@value #PREFIX}):</p>
 * <pre>
 * AURORA_PROBE runtime=&lt;dir&gt;
 * AURORA_PROBE phase=&lt;step&gt;
 * AURORA_PROBE renderer=&lt;GL_RENDERER&gt; version=&lt;GL_VERSION&gt; vendor=&lt;GL_VENDOR&gt;
 * AURORA_PROBE core32=&lt;renderer&gt; version=&lt;GL_VERSION&gt;
 * AURORA_PROBE result=OK|HANG|FAIL profile=&lt;id&gt; phase=&lt;step&gt; code=&lt;n&gt; millis=&lt;n&gt;
 * </pre>
 */
public final class ZinkProbe {
	public static final String PREFIX = "AURORA_PROBE ";
	public static final int EXIT_OK = 0;
	public static final int EXIT_HANG = 3;
	public static final int EXIT_LOAD_FAILED = 4;
	public static final int EXIT_CONTEXT_FAILED = 5;

	private static final int WS_OVERLAPPEDWINDOW = 0x00CF0000;
	private static final int SW_SHOW = 5;
	private static final int PM_REMOVE = 1;
	private static final int PFD_DOUBLEBUFFER = 0x00000001;
	private static final int PFD_DRAW_TO_WINDOW = 0x00000004;
	private static final int PFD_SUPPORT_OPENGL = 0x00000020;
	private static final int GL_VENDOR = 0x1F00;
	private static final int GL_RENDERER = 0x1F01;
	private static final int GL_VERSION = 0x1F02;
	private static final int WGL_CONTEXT_MAJOR_VERSION = 0x2091;
	private static final int WGL_CONTEXT_MINOR_VERSION = 0x2092;
	private static final int WGL_CONTEXT_PROFILE_MASK = 0x9126;
	private static final int WGL_CONTEXT_CORE_PROFILE_BIT = 0x00000001;

	private static volatile String phase = "start";
	private static MethodHandle getLastError;

	private ZinkProbe() {
	}

	private static void emit(String message) {
		System.out.println(PREFIX + message);
		System.out.flush();
	}

	private static void at(String next) {
		phase = next;
		emit("phase=" + next);
	}

	private static String win32Error() {
		try {
			return "code=" + (int) getLastError.invokeExact();
		} catch (Throwable throwable) {
			return "code=unknown";
		}
	}

	public static void main(String[] args) throws Throwable {
		if (args.length < 2) {
			emit("result=FAIL phase=args code=" + EXIT_LOAD_FAILED);
			Runtime.getRuntime().halt(EXIT_LOAD_FAILED);
			return;
		}
		Path runtime = Path.of(args[0]).toAbsolutePath();
		int timeoutSeconds = Integer.parseInt(args[1]);
		String flags = args.length > 2 ? args[2] : "";
		String profile = args.length > 3 ? args[3] : "unknown";
		long startedAt = System.nanoTime();

		Thread watchdog = new Thread(() -> {
			try {
				Thread.sleep(Math.max(1, timeoutSeconds) * 1000L);
			} catch (InterruptedException interrupted) {
				return;
			}
			emit("result=HANG profile=" + profile + " phase=" + phase + " code=" + EXIT_HANG
					+ " millis=" + elapsedMillis(startedAt));
			System.out.flush();
			Runtime.getRuntime().halt(EXIT_HANG);
		}, "aurora-zink-probe-watchdog");
		watchdog.setDaemon(true);
		watchdog.start();

		emit("runtime=" + runtime);
		emit("profile=" + profile);

		boolean showWindowFirst = flags.contains("show");
		int windowWidth = flags.contains("big") ? 854 : 320;
		int windowHeight = flags.contains("big") ? 480 : 240;

		Linker linker = Linker.nativeLinker();
		Arena arena = Arena.ofShared();

		SymbolLookup kernel32 = SymbolLookup.libraryLookup("kernel32", arena);
		SymbolLookup user32 = SymbolLookup.libraryLookup("user32", arena);
		SymbolLookup gdi32 = SymbolLookup.libraryLookup("gdi32", arena);

		getLastError = linker.downcallHandle(kernel32.find("GetLastError").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT));

		Path openglDll = runtime.resolve("opengl32.dll");
		if (!Files.isRegularFile(openglDll)) {
			emit("result=FAIL profile=" + profile + " phase=missing-runtime code=" + EXIT_LOAD_FAILED
					+ " millis=" + elapsedMillis(startedAt));
			Runtime.getRuntime().halt(EXIT_LOAD_FAILED);
			return;
		}

		MethodHandle setDllDirectory = linker.downcallHandle(
				kernel32.find("SetDllDirectoryW").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
		MethodHandle addDllDirectory = linker.downcallHandle(
				kernel32.find("AddDllDirectory").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle setDefaultDllDirectories = linker.downcallHandle(
				kernel32.find("SetDefaultDllDirectories").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
		MethodHandle loadLibrary = linker.downcallHandle(
				kernel32.find("LoadLibraryW").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle getModuleHandle = linker.downcallHandle(
				kernel32.find("GetModuleHandleW").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle createWindowEx = linker.downcallHandle(
				user32.find("CreateWindowExW").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
						ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
						ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
						ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle getDC = linker.downcallHandle(user32.find("GetDC").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle showWindow = linker.downcallHandle(user32.find("ShowWindow").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT));
		MethodHandle updateWindow = linker.downcallHandle(user32.find("UpdateWindow").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
		MethodHandle peekMessage = linker.downcallHandle(user32.find("PeekMessageW").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
						ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
		MethodHandle dispatchMessage = linker.downcallHandle(user32.find("DispatchMessageW").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle destroyWindow = linker.downcallHandle(user32.find("DestroyWindow").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
		MethodHandle choosePixelFormat = linker.downcallHandle(gdi32.find("ChoosePixelFormat").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle setPixelFormat = linker.downcallHandle(gdi32.find("SetPixelFormat").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
						ValueLayout.ADDRESS));

		at("dll-path");
		int ignored = (int) setDefaultDllDirectories.invokeExact(0x00000200 | 0x00000800 | 0x00001000);
		MemorySegment runtimeWide = arena.allocateFrom(runtime.toString(), StandardCharsets.UTF_16LE);
		ignored = (int) setDllDirectory.invokeExact(runtimeWide);
		MemorySegment cookie = (MemorySegment) addDllDirectory.invokeExact(runtimeWide);

		at("preload-opengl32");
		MemorySegment openglWide = arena.allocateFrom(openglDll.toString(), StandardCharsets.UTF_16LE);
		MemorySegment module = (MemorySegment) loadLibrary.invokeExact(openglWide);
		if (module.address() == 0L) {
			emit("result=FAIL profile=" + profile + " phase=preload-opengl32 " + win32Error()
					+ " millis=" + elapsedMillis(startedAt));
			Runtime.getRuntime().halt(EXIT_LOAD_FAILED);
			return;
		}

		SymbolLookup gl = SymbolLookup.libraryLookup(openglDll, arena);
		MethodHandle wglCreateContext = linker.downcallHandle(
				gl.find("wglCreateContext").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle wglMakeCurrent = linker.downcallHandle(
				gl.find("wglMakeCurrent").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle wglGetProcAddress = linker.downcallHandle(
				gl.find("wglGetProcAddress").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS));
		MethodHandle glGetString = linker.downcallHandle(
				gl.find("glGetString").orElseThrow(),
				FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT));

		at("create-window");
		MemorySegment className = arena.allocateFrom("STATIC", StandardCharsets.UTF_16LE);
		MemorySegment title = arena.allocateFrom("Aurora Zink probe", StandardCharsets.UTF_16LE);
		MemorySegment instance = (MemorySegment) getModuleHandle.invokeExact(MemorySegment.NULL);
		MemorySegment hwnd = (MemorySegment) createWindowEx.invokeExact(0, className, title, WS_OVERLAPPEDWINDOW,
				0, 0, windowWidth, windowHeight, MemorySegment.NULL, MemorySegment.NULL, instance,
				MemorySegment.NULL);
		if (hwnd.address() == 0L) {
			emit("result=FAIL profile=" + profile + " phase=create-window " + win32Error()
					+ " millis=" + elapsedMillis(startedAt));
			Runtime.getRuntime().halt(EXIT_LOAD_FAILED);
			return;
		}
		if (showWindowFirst) {
			at("show-window");
			ignored = (int) showWindow.invokeExact(hwnd, SW_SHOW);
			ignored = (int) updateWindow.invokeExact(hwnd);
		}
		MemorySegment hdc = (MemorySegment) getDC.invokeExact(hwnd);

		at("pixel-format");
		MemorySegment format = arena.allocate(40);
		format.set(ValueLayout.JAVA_SHORT, 0, (short) 40);
		format.set(ValueLayout.JAVA_SHORT, 2, (short) 1);
		format.set(ValueLayout.JAVA_INT, 4, PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER);
		format.set(ValueLayout.JAVA_BYTE, 8, (byte) 0);
		format.set(ValueLayout.JAVA_BYTE, 9, (byte) 32);
		format.set(ValueLayout.JAVA_BYTE, 16, (byte) 8);
		format.set(ValueLayout.JAVA_BYTE, 23, (byte) 24);
		format.set(ValueLayout.JAVA_BYTE, 24, (byte) 8);
		int chosen = (int) choosePixelFormat.invokeExact(hdc, format);
		if (chosen == 0 || (int) setPixelFormat.invokeExact(hdc, chosen, format) == 0) {
			emit("result=FAIL profile=" + profile + " phase=pixel-format " + win32Error()
					+ " millis=" + elapsedMillis(startedAt));
			Runtime.getRuntime().halt(EXIT_LOAD_FAILED);
			return;
		}

		at("wglCreateContext");
		MemorySegment context = (MemorySegment) wglCreateContext.invokeExact(hdc);
		if (context.address() == 0L) {
			emit("result=FAIL profile=" + profile + " phase=wglCreateContext " + win32Error()
					+ " millis=" + elapsedMillis(startedAt));
			Runtime.getRuntime().halt(EXIT_CONTEXT_FAILED);
			return;
		}

		at("wglMakeCurrent");
		if ((int) wglMakeCurrent.invokeExact(hdc, context) == 0) {
			emit("result=FAIL profile=" + profile + " phase=wglMakeCurrent " + win32Error()
					+ " millis=" + elapsedMillis(startedAt));
			Runtime.getRuntime().halt(EXIT_CONTEXT_FAILED);
			return;
		}

		at("glGetString");
		String vendor = readString(glGetString, GL_VENDOR);
		String renderer = readString(glGetString, GL_RENDERER);
		String version = readString(glGetString, GL_VERSION);
		emit("renderer=" + renderer + " version=" + version + " vendor=" + vendor);

		// Minecraft asks GLFW for a 3.2 core context, so the probe has to prove
		// that this exact request also works on the candidate runtime.
		at("core-3.2-context");
		MemorySegment procName = arena.allocateFrom("wglCreateContextAttribsARB");
		MemorySegment proc = (MemorySegment) wglGetProcAddress.invokeExact(procName);
		if (proc.address() == 0L) {
			emit("core32=none");
		} else {
			MethodHandle createAttribs = linker.downcallHandle(proc,
					FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
							ValueLayout.ADDRESS));
			MemorySegment attribs = arena.allocate(ValueLayout.JAVA_INT, 7);
			attribs.set(ValueLayout.JAVA_INT, 0, WGL_CONTEXT_MAJOR_VERSION);
			attribs.set(ValueLayout.JAVA_INT, 4, 3);
			attribs.set(ValueLayout.JAVA_INT, 8, WGL_CONTEXT_MINOR_VERSION);
			attribs.set(ValueLayout.JAVA_INT, 12, 2);
			attribs.set(ValueLayout.JAVA_INT, 16, WGL_CONTEXT_PROFILE_MASK);
			attribs.set(ValueLayout.JAVA_INT, 20, WGL_CONTEXT_CORE_PROFILE_BIT);
			attribs.set(ValueLayout.JAVA_INT, 24, 0);
			MemorySegment core = (MemorySegment) createAttribs.invokeExact(hdc, MemorySegment.NULL, attribs);
			if (core.address() == 0L) {
				emit("core32=refused");
			} else if ((int) wglMakeCurrent.invokeExact(hdc, core) != 0) {
				emit("core32=" + readString(glGetString, GL_RENDERER) + " version=" + readString(glGetString, GL_VERSION));
			} else {
				emit("core32=make-current-failed");
			}
		}

		// A 3.2 context only proves that WGL works. Measured on Mesa 26.3.1 +
		// Intel D3D12: the driver happily creates the context, then Minecraft
		// dies with a native error during the first resource upload. Asking for
		// a 4.6 core context is a deliberately conservative smoke test, so a
		// runtime that cannot even reach the modern GL level is never injected.
		at("core-4.6-context");
		if (proc.address() == 0L) {
			emit("core46=none");
		} else {
			MethodHandle createAttribs = linker.downcallHandle(proc,
					FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
							ValueLayout.ADDRESS));
			MemorySegment attribs = arena.allocate(ValueLayout.JAVA_INT, 7);
			attribs.set(ValueLayout.JAVA_INT, 0, WGL_CONTEXT_MAJOR_VERSION);
			attribs.set(ValueLayout.JAVA_INT, 4, 4);
			attribs.set(ValueLayout.JAVA_INT, 8, WGL_CONTEXT_MINOR_VERSION);
			attribs.set(ValueLayout.JAVA_INT, 12, 6);
			attribs.set(ValueLayout.JAVA_INT, 16, WGL_CONTEXT_PROFILE_MASK);
			attribs.set(ValueLayout.JAVA_INT, 20, WGL_CONTEXT_CORE_PROFILE_BIT);
			attribs.set(ValueLayout.JAVA_INT, 24, 0);
			MemorySegment core46 = (MemorySegment) createAttribs.invokeExact(hdc, MemorySegment.NULL, attribs);
			if (core46.address() == 0L) {
				emit("core46=refused");
			} else if ((int) wglMakeCurrent.invokeExact(hdc, core46) != 0) {
				emit("core46=" + readString(glGetString, GL_RENDERER) + " version=" + readString(glGetString, GL_VERSION));
			} else {
				emit("core46=make-current-failed");
			}
		}

		at("cleanup");
		ignored = (int) wglMakeCurrent.invokeExact(hdc, MemorySegment.NULL);
		MemorySegment msg = arena.allocate(64);
		for (int i = 0; i < 8; i++) {
			if ((int) peekMessage.invokeExact(msg, MemorySegment.NULL, 0, 0, PM_REMOVE) == 0) {
				break;
			}
			MemorySegment dispatched = (MemorySegment) dispatchMessage.invokeExact(msg);
		}
		ignored = (int) destroyWindow.invokeExact(hwnd);

		emit("result=OK profile=" + profile + " phase=cleanup code=" + EXIT_OK
				+ " millis=" + elapsedMillis(startedAt) + " renderer=" + renderer);
		System.out.flush();
		Runtime.getRuntime().halt(EXIT_OK);
	}

	private static long elapsedMillis(long startedAt) {
		return (System.nanoTime() - startedAt) / 1_000_000L;
	}

	private static String readString(MethodHandle glGetString, int name) throws Throwable {
		MemorySegment pointer = (MemorySegment) glGetString.invokeExact(name);
		if (pointer.address() == 0L) {
			return "null";
		}
		String value = pointer.reinterpret(4096).getString(0, StandardCharsets.US_ASCII);
		String trimmed = value.replace('\n', ' ').replace('\r', ' ').trim();
		return trimmed.isEmpty() ? "empty" : trimmed;
	}
}

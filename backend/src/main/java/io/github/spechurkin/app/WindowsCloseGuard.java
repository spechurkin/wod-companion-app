package io.github.spechurkin.app;

import build.krema.core.webview.WebViewCLibEngine;
import io.github.spechurkin.bridge.KremaBridge.NativeCloseControl;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Keeps the WebView alive until its pending saves have completed.
 */
@SuppressWarnings("restricted")
final class WindowsCloseGuard implements NativeCloseControl, AutoCloseable {

    private static final Logger LOG = LoggerFactory.getLogger(WindowsCloseGuard.class);
    private static final int WM_CLOSE = 0x0010;
    private static final long SUBCLASS_ID = 0x574F44L;
    private static final Linker LINKER = Linker.nativeLinker();
    private final Arena arena = Arena.ofShared();
    private final WebViewCLibEngine engine;
    private final MemorySegment hwnd;
    private final MemorySegment callback;
    private final MethodHandle removeSubclass;
    private final MethodHandle defaultProcedure;
    private final MethodHandle postMessage;
    private final AtomicBoolean ready = new AtomicBoolean();
    private final AtomicBoolean requested = new AtomicBoolean();
    private final AtomicBoolean approved = new AtomicBoolean();

    WindowsCloseGuard(WebViewCLibEngine engine) {
        this.engine = engine;
        this.hwnd = engine.getNativeWindow();
        try {
            SymbolLookup controls = SymbolLookup.libraryLookup("comctl32.dll", arena);
            SymbolLookup user = SymbolLookup.libraryLookup("user32.dll", arena);
            MethodHandle setSubclass = downcall(controls, "SetWindowSubclass",
                    FunctionDescriptor.of(
                            ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                            ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
            removeSubclass = downcall(controls, "RemoveWindowSubclass", FunctionDescriptor.of(
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                    ValueLayout.JAVA_LONG));
            defaultProcedure = downcall(controls, "DefSubclassProc", FunctionDescriptor.of(
                    ValueLayout.JAVA_LONG, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
            postMessage = downcall(user, "PostMessageW", FunctionDescriptor.of(
                    ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG));
            MethodHandle handler = MethodHandles.lookup()
                    .findVirtual(WindowsCloseGuard.class, "handleMessage",
                            MethodType.methodType(long.class, MemorySegment.class, int.class,
                                    long.class,
                                    long.class, long.class, long.class)).bindTo(this);
            callback = LINKER.upcallStub(handler, FunctionDescriptor.of(ValueLayout.JAVA_LONG,
                    ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG,
                    ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG, ValueLayout.JAVA_LONG), arena);
            int installed = (int) setSubclass.invokeExact(hwnd, callback, SUBCLASS_ID, 0L);
            if (installed == 0) {
                throw new IllegalStateException("Failed to install native close handler");
            }
        } catch (Throwable e) {
            arena.close();
            throw new IllegalStateException("Failed to initialize native close handler", e);
        }
    }

    private static MethodHandle downcall(SymbolLookup library, String name,
            FunctionDescriptor descriptor) {
        return LINKER.downcallHandle(library.find(name).orElseThrow(), descriptor);
    }

    @SuppressWarnings("unused")
    private long handleMessage(MemorySegment window, int message, long wParam, long lParam,
            long subclassId, long reference) {
        try {
            if (message == WM_CLOSE && ready.get() && !approved.get()) {
                if (requested.compareAndSet(false, true)) {
                    engine.eval("window.dispatchEvent(new Event('wod-native-close'))");
                }
                return 0;
            }
            return (long) defaultProcedure.invokeExact(window, message, wParam, lParam);
        } catch (Throwable e) {
            LOG.error("Native close handler failed", e);
            if (message == WM_CLOSE && ready.get() && !approved.get()) {
                requested.set(false);
                return 0;
            }
            try {
                return (long) defaultProcedure.invokeExact(window, message, wParam, lParam);
            } catch (Throwable failure) {
                LOG.error("Native window procedure failed", failure);
                return 0;
            }
        }
    }

    @Override
    public void activate() {
        ready.set(true);
    }

    @Override
    public void cancel() {
        requested.set(false);
    }

    @Override
    public void confirm() {
        if (!requested.get()) {
            throw new IllegalStateException("No native close request is pending");
        }
        approved.set(true);
        try {
            int posted = (int) postMessage.invokeExact(hwnd, WM_CLOSE, 0L, 0L);
            if (posted == 0) {
                throw new IllegalStateException("Failed to close native window");
            }
        } catch (Throwable e) {
            approved.set(false);
            throw new IllegalStateException("Failed to close native window", e);
        }
    }

    @Override
    public void close() {
        try {
            int ignored = (int) removeSubclass.invokeExact(hwnd, callback, SUBCLASS_ID);
        } catch (Throwable e) {
            LOG.debug("Native close handler already removed", e);
        } finally {
            arena.close();
        }
    }
}

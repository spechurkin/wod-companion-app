package io.github.spechurkin.app;

import build.krema.core.webview.WebViewCLibEngine;
import java.io.IOException;
import java.io.InputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Applies the packaged application icon to the native Win32 window (titlebar and taskbar).
 */
@SuppressWarnings("restricted")
final class WindowsWindowIcon implements AutoCloseable {

    static final String ICON_RESOURCE = "/icons/icon.ico";

    private static final Logger LOG = LoggerFactory.getLogger(WindowsWindowIcon.class);
    private static final int WM_SETICON = 0x0080;
    private static final long ICON_SMALL = 0L;
    private static final long ICON_BIG = 1L;
    private static final int ICON_VERSION = 0x00030000;
    private static final int LR_DEFAULTCOLOR = 0;
    private static final int SM_CXICON = 11;
    private static final int SM_CYICON = 12;
    private static final int SM_CXSMICON = 49;
    private static final int SM_CYSMICON = 50;
    private static final int ICO_HEADER_BYTES = 6;
    private static final int ICO_ENTRY_BYTES = 16;
    private static final Linker LINKER = Linker.nativeLinker();

    private final Arena arena;
    private final MemorySegment hwnd;
    private final MethodHandle sendMessage;
    private final MethodHandle destroyIcon;
    private final MemorySegment smallIcon;
    private final MemorySegment bigIcon;
    private final MemorySegment previousSmallIcon;
    private final MemorySegment previousBigIcon;
    private final AtomicBoolean closed = new AtomicBoolean();

    private WindowsWindowIcon(Arena arena, MemorySegment hwnd, MethodHandle sendMessage,
            MethodHandle destroyIcon, MemorySegment smallIcon, MemorySegment bigIcon,
            MemorySegment previousSmallIcon, MemorySegment previousBigIcon) {
        this.arena = arena;
        this.hwnd = hwnd;
        this.sendMessage = sendMessage;
        this.destroyIcon = destroyIcon;
        this.smallIcon = smallIcon;
        this.bigIcon = bigIcon;
        this.previousSmallIcon = previousSmallIcon;
        this.previousBigIcon = previousBigIcon;
    }

    static WindowsWindowIcon apply(WebViewCLibEngine engine) {
        byte[] icoBytes = loadIconBytes();
        if (icoBytes == null) {
            LOG.warn("Bundled window icon resource not found: {}", ICON_RESOURCE);
            return null;
        }
        return apply(engine.getNativeWindow(), icoBytes);
    }

    static WindowsWindowIcon apply(MemorySegment hwnd, byte[] icoBytes) {
        if (hwnd == null || hwnd.address() == 0L) {
            return null;
        }
        Arena arena = Arena.ofShared();
        MemorySegment smallIcon = MemorySegment.NULL;
        MemorySegment bigIcon = MemorySegment.NULL;
        try {
            SymbolLookup user = SymbolLookup.libraryLookup("user32.dll", arena);
            MethodHandle sendMessage = downcall(user, "SendMessageW", FunctionDescriptor.of(
                    ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
                    ValueLayout.JAVA_LONG, ValueLayout.ADDRESS));
            MethodHandle createIcon = downcall(user, "CreateIconFromResourceEx",
                    FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS,
                            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                            ValueLayout.JAVA_INT, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            MethodHandle destroyIcon = downcall(user, "DestroyIcon",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            MethodHandle getSystemMetrics = downcall(user, "GetSystemMetrics",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
            MethodHandle getDpiForWindow = optionalDowncall(user, "GetDpiForWindow",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            MethodHandle getSystemMetricsForDpi = optionalDowncall(user, "GetSystemMetricsForDpi",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_INT,
                            ValueLayout.JAVA_INT));

            int dpi = queryWindowDpi(getDpiForWindow, hwnd);
            int smallWidth = queryMetric(getSystemMetrics, getSystemMetricsForDpi, SM_CXSMICON,
                    dpi, 16);
            int smallHeight = queryMetric(getSystemMetrics, getSystemMetricsForDpi, SM_CYSMICON,
                    dpi, 16);
            int bigWidth = queryMetric(getSystemMetrics, getSystemMetricsForDpi, SM_CXICON,
                    dpi, 32);
            int bigHeight = queryMetric(getSystemMetrics, getSystemMetricsForDpi, SM_CYICON,
                    dpi, 32);

            smallIcon = createIconFromIco(arena, createIcon, icoBytes, smallWidth, smallHeight);
            bigIcon = createIconFromIco(arena, createIcon, icoBytes, bigWidth, bigHeight);
            if (smallIcon.address() == 0L || bigIcon.address() == 0L) {
                throw new IllegalStateException("CreateIconFromResourceEx returned null handle");
            }

            MemorySegment previousSmall = (MemorySegment) sendMessage.invokeExact(
                    hwnd, WM_SETICON, ICON_SMALL, smallIcon);
            MemorySegment previousBig = (MemorySegment) sendMessage.invokeExact(
                    hwnd, WM_SETICON, ICON_BIG, bigIcon);
            return new WindowsWindowIcon(arena, hwnd, sendMessage, destroyIcon, smallIcon, bigIcon,
                    previousSmall, previousBig);
        } catch (Throwable e) {
            destroyQuietly(arena, smallIcon);
            destroyQuietly(arena, bigIcon);
            arena.close();
            LOG.warn("Failed to apply native Windows window icon", e);
            return null;
        }
    }

    static IcoEntry selectIcoEntry(byte[] data, int targetWidth, int targetHeight) {
        if (data == null || data.length < ICO_HEADER_BYTES) {
            throw new IllegalArgumentException("ICO payload is too short");
        }
        int reserved = readU16(data, 0);
        int type = readU16(data, 2);
        int count = readU16(data, 4);
        if (reserved != 0 || type != 1 || count <= 0) {
            throw new IllegalArgumentException("Invalid ICO header");
        }
        int target = Math.max(targetWidth, targetHeight);
        IcoEntry best = null;
        int bestRank = Integer.MAX_VALUE;
        int bestMaxDim = -1;
        for (int i = 0; i < count; i++) {
            int entryPos = ICO_HEADER_BYTES + i * ICO_ENTRY_BYTES;
            if (entryPos + ICO_ENTRY_BYTES > data.length) {
                throw new IllegalArgumentException("Truncated ICO directory entry");
            }
            int width = data[entryPos] & 0xFF;
            int height = data[entryPos + 1] & 0xFF;
            if (width == 0) {
                width = 256;
            }
            if (height == 0) {
                height = 256;
            }
            long size = readU32(data, entryPos + 8);
            long offset = readU32(data, entryPos + 12);
            if (size <= 0 || offset < 0 || offset + size > data.length) {
                throw new IllegalArgumentException("ICO image entry points out of bounds");
            }
            int maxDim = Math.max(width, height);
            boolean fits = maxDim >= target;
            int rank = fits ? (maxDim - target) : (100_000 + (target - maxDim));
            boolean better = best == null
                    || rank < bestRank
                    || (rank == bestRank && maxDim > bestMaxDim)
                    || (rank == bestRank && maxDim == bestMaxDim && size > best.size());
            if (better) {
                best = new IcoEntry((int) offset, (int) size, width, height);
                bestRank = rank;
                bestMaxDim = maxDim;
            }
        }
        return best;
    }

    private static byte[] loadIconBytes() {
        try (InputStream stream = WindowsWindowIcon.class.getResourceAsStream(ICON_RESOURCE)) {
            return stream == null ? null : stream.readAllBytes();
        } catch (IOException e) {
            LOG.warn("Failed to read bundled window icon resource {}", ICON_RESOURCE, e);
            return null;
        }
    }

    private static MemorySegment createIconFromIco(Arena arena, MethodHandle createIcon,
            byte[] icoBytes, int targetWidth, int targetHeight) throws Throwable {
        IcoEntry entry = selectIcoEntry(icoBytes, targetWidth, targetHeight);
        MemorySegment buffer = arena.allocate(entry.size());
        MemorySegment.copy(icoBytes, entry.offset(), buffer, ValueLayout.JAVA_BYTE, 0,
                entry.size());
        return (MemorySegment) createIcon.invokeExact(buffer, entry.size(), 1, ICON_VERSION,
                targetWidth, targetHeight, LR_DEFAULTCOLOR);
    }

    private static int queryWindowDpi(MethodHandle getDpiForWindow, MemorySegment hwnd) {
        if (getDpiForWindow == null) {
            return 0;
        }
        try {
            int dpi = (int) getDpiForWindow.invokeExact(hwnd);
            return dpi > 0 ? dpi : 0;
        } catch (Throwable e) {
            LOG.debug("GetDpiForWindow failed", e);
            return 0;
        }
    }

    private static int queryMetric(MethodHandle getSystemMetrics,
            MethodHandle getSystemMetricsForDpi, int index, int dpi, int fallback) {
        try {
            int value = (getSystemMetricsForDpi != null && dpi > 0)
                    ? (int) getSystemMetricsForDpi.invokeExact(index, dpi)
                    : (int) getSystemMetrics.invokeExact(index);
            return value > 0 ? value : fallback;
        } catch (Throwable e) {
            LOG.debug("Failed to query system metric {}", index, e);
            return fallback;
        }
    }

    private static int readU16(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    private static long readU32(byte[] data, int offset) {
        return (data[offset] & 0xFFL)
                | ((data[offset + 1] & 0xFFL) << 8)
                | ((data[offset + 2] & 0xFFL) << 16)
                | ((data[offset + 3] & 0xFFL) << 24);
    }

    private static MethodHandle downcall(SymbolLookup library, String name,
            FunctionDescriptor descriptor) {
        return LINKER.downcallHandle(library.find(name).orElseThrow(), descriptor);
    }

    private static MethodHandle optionalDowncall(SymbolLookup library, String name,
            FunctionDescriptor descriptor) {
        Optional<MemorySegment> symbol = library.find(name);
        return symbol.map(segment -> LINKER.downcallHandle(segment, descriptor)).orElse(null);
    }

    private static void destroyQuietly(Arena arena, MemorySegment icon) {
        if (icon == null || icon.address() == 0L) {
            return;
        }
        try {
            SymbolLookup user = SymbolLookup.libraryLookup("user32.dll", arena);
            MethodHandle destroy = downcall(user, "DestroyIcon",
                    FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS));
            int ignored = (int) destroy.invokeExact(icon);
        } catch (Throwable e) {
            LOG.debug("Failed to release native icon handle", e);
        }
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        try {
            MemorySegment ignoredSmall = (MemorySegment) sendMessage.invokeExact(
                    hwnd, WM_SETICON, ICON_SMALL, previousSmallIcon);
            MemorySegment ignoredBig = (MemorySegment) sendMessage.invokeExact(
                    hwnd, WM_SETICON, ICON_BIG, previousBigIcon);
        } catch (Throwable e) {
            LOG.debug("Native window already closed while restoring icon", e);
        }
        try {
            int ignoredSmall = (int) destroyIcon.invokeExact(smallIcon);
            int ignoredBig = (int) destroyIcon.invokeExact(bigIcon);
        } catch (Throwable e) {
            LOG.debug("Failed to destroy native window icons", e);
        } finally {
            arena.close();
        }
    }

    record IcoEntry(int offset, int size, int width, int height) {
    }
}

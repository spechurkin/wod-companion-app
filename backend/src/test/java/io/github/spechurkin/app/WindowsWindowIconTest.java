package io.github.spechurkin.app;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.spechurkin.app.WindowsWindowIcon.IcoEntry;
import java.io.IOException;
import java.io.InputStream;
import org.junit.jupiter.api.Test;

final class WindowsWindowIconTest {

    @Test
    void selectsMatchingOrNextLargerEntriesFromBundledIco() throws IOException {
        byte[] icoBytes;
        try (InputStream stream = WindowsWindowIcon.class.getResourceAsStream(
                WindowsWindowIcon.ICON_RESOURCE)) {
            assertNotNull(stream, "packaging/icon.ico must be bundled at /icons/icon.ico");
            icoBytes = stream.readAllBytes();
        }

        IcoEntry exactSmall = WindowsWindowIcon.selectIcoEntry(icoBytes, 16, 16);
        assertEquals(16, exactSmall.width());
        assertEquals(16, exactSmall.height());

        IcoEntry scaledSmall = WindowsWindowIcon.selectIcoEntry(icoBytes, 20, 20);
        assertEquals(24, scaledSmall.width());
        assertEquals(24, scaledSmall.height());

        IcoEntry exactBig = WindowsWindowIcon.selectIcoEntry(icoBytes, 32, 32);
        assertEquals(32, exactBig.width());
        assertEquals(32, exactBig.height());

        IcoEntry scaledBig = WindowsWindowIcon.selectIcoEntry(icoBytes, 40, 40);
        assertEquals(48, scaledBig.width());
        assertEquals(48, scaledBig.height());
    }

    @Test
    void rejectsMalformedIcoData() {
        assertThrows(IllegalArgumentException.class,
                () -> WindowsWindowIcon.selectIcoEntry(new byte[4], 16, 16));
        assertThrows(IllegalArgumentException.class,
                () -> WindowsWindowIcon.selectIcoEntry(new byte[] {0, 0, 2, 0, 1, 0}, 16, 16));
    }
}

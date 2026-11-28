package com.earthgps.bookmark;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BookmarkManagerTest {
    @Test
    void persistsReloadsUpdatesAndRemovesBookmarks(@TempDir Path worldDir) {
        UUID playerId = UUID.randomUUID();
        BookmarkManager writer = new BookmarkManager();

        BookmarkManager.AddResult added = writer.addAt(worldDir, playerId,
                new BookmarkManager.Bookmark("Home", 100, -200, 55.75, 37.61, "Tverskaya"));
        assertEquals(BookmarkManager.AddResult.ADDED, added);

        BookmarkManager.AddResult updated = writer.addAt(worldDir, playerId,
                new BookmarkManager.Bookmark("home", 120, -210, 55.751, 37.611, "Arbat"));
        assertEquals(BookmarkManager.AddResult.UPDATED, updated);

        BookmarkManager reader = new BookmarkManager();
        List<BookmarkManager.Bookmark> loaded = reader.listAt(worldDir, playerId);
        assertEquals(1, loaded.size());
        assertEquals(120, loaded.get(0).x());
        assertEquals("Arbat", loaded.get(0).address());

        assertTrue(reader.removeAt(worldDir, playerId, "HOME"));
        assertFalse(reader.removeAt(worldDir, playerId, "HOME"));
        assertTrue(reader.listAt(worldDir, playerId).isEmpty());
    }

    @Test
    void enforcesMaxBookmarksLimit(@TempDir Path worldDir) {
        UUID playerId = UUID.randomUUID();
        BookmarkManager manager = new BookmarkManager();

        for (int i = 0; i < BookmarkManager.MAX_BOOKMARKS_PER_PLAYER; i++) {
            assertEquals(BookmarkManager.AddResult.ADDED,
                    manager.addAt(worldDir, playerId, new BookmarkManager.Bookmark("Spot " + i, i, i, 55.0, 37.0, "")));
        }

        assertEquals(BookmarkManager.AddResult.LIMIT_REACHED,
                manager.addAt(worldDir, playerId, new BookmarkManager.Bookmark("Overflow", 0, 0, 55.0, 37.0, "")));
    }
}

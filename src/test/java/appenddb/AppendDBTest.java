package appenddb;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

public class AppendDBTest {
    @Test
    void setThenGetReturnsValue() {
        AppendDB db = new AppendDB();
        db.set("a", "1");
        assertEquals("1", db.get("a"));
    }

    @Test
    void getMissingKeyReturnsNull() {
        assertNull(new AppendDB().get("missing"));
    }

    @Test
    void deleteReportsWhetherKeyExisted() {
        AppendDB db = new AppendDB();
        db.set("a", "1");
        assertTrue(db.delete("a"));
        assertFalse(db.delete("a"));
        assertNull(db.get("a"));
    }

    @Test
    void nullKeyIsRejected() {
        AppendDB db = new AppendDB();
        assertThrows(NullPointerException.class, () -> db.set(null, "x"));
        assertThrows(NullPointerException.class, () -> db.get(null));
        assertThrows(NullPointerException.class, () -> db.delete(null));
    }
}

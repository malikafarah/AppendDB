package appenddb;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class CommandTest {

    @TempDir
    Path dir;

    private String run(String input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        // A fresh log per call, so one run never sees another's data.
        try (AppendDB db = new AppendDB(Files.createTempFile(dir, "cmd", ".log"))) {
            Main.run(new BufferedReader(new StringReader(input)), new PrintStream(bytes), db);
        }
        return bytes.toString();
    }

    @Test
    void valueWithSpacesStaysWhole() throws IOException {
        assertTrue(run("SET city New Delhi\nGET city\nEXIT\n").contains("New Delhi"));
    }

    @Test
    void emptyAndBlankLinesDoNotCrash() throws IOException {
        assertDoesNotThrow(() -> run("\n   \n\t\nEXIT\n"));
    }

    @Test
    void endOfInputWithoutExitDoesNotCrash() throws IOException {
        assertDoesNotThrow(() -> run("SET a 1\n"));
        assertDoesNotThrow(() -> run(""));
    }

    @Test
    void unknownCommandGivesMessage() throws IOException {
        assertTrue(run("FOO bar\nEXIT\n").contains("unknown command 'FOO'"));
    }

    @Test
    void missingArgumentsGiveUsage() throws IOException {
        String out = run("SET\nSET a\nGET\nDEL\nEXIT\n");
        assertTrue(out.contains("usage: SET key value"));
        assertTrue(out.contains("usage: GET key"));
        assertTrue(out.contains("usage: DEL key"));
    }

    @Test
    void getMissingAndDeleteWork() throws IOException {
        String out = run("GET x\nSET x 1\nDEL x\nDEL x\nGET x\nEXIT\n");
        assertEquals(3, out.split("\\(not found\\)", -1).length - 1);
    }

    @Test
    void compactCommandKeepsData() throws IOException {
        String out = run("SET a 1\nSET a 2\nCOMPACT\nGET a\nCOMPACT now\nEXIT\n");
        assertTrue(out.contains("OK (freed "));
        assertTrue(out.contains("> 2"));
        assertTrue(out.contains("usage: COMPACT"));
    }

    @Test
    void commandsAreCaseInsensitive() throws IOException {
        assertTrue(run("set a hello\nget a\nexit\n").contains("hello"));
    }
}

package gr.tuc.distributed.examples.loggrep;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LogGrepMapperTest {

    private LogGrepMapper mapper;
    private List<String[]> emitted;

    @BeforeEach
    void setUp() {
        mapper = new LogGrepMapper();
        emitted = new ArrayList<>();
    }

    @Test
    void emitsRecognizedLogLevels() {
        mapper.map("log.txt", "INFO service started", (k, v) -> emitted.add(new String[]{k, v}));

        assertEquals(1, emitted.size());
        assertEquals("INFO", emitted.get(0)[0]);
        assertEquals("1", emitted.get(0)[1]);
    }

    @Test
    void ignoresUnknownLines() {
        mapper.map("log.txt", "service started", (k, v) -> emitted.add(new String[]{k, v}));

        assertTrue(emitted.isEmpty());
    }
}
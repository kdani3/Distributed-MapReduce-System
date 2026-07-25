package gr.tuc.distributed.examples.loggrep;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LogGrepReducerTest {

    private LogGrepReducer reducer;
    private List<String[]> emitted;

    @BeforeEach
    void setUp() {
        reducer = new LogGrepReducer();
        emitted = new ArrayList<>();
    }

    @Test
    void sumsLogCounts() {
        reducer.reduce("INFO", List.of("1", "1", "1"), (k, v) -> emitted.add(new String[]{k, v}));

        assertEquals(1, emitted.size());
        assertEquals("INFO", emitted.get(0)[0]);
        assertEquals("3", emitted.get(0)[1]);
    }
}
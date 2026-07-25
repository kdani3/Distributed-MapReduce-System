package gr.tuc.distributed.examples.arraylookup;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ArrayLookupReducerTest {

    private ArrayLookupReducer reducer;
    private List<String[]> emitted;

    @BeforeEach
    void setUp() {
        reducer = new ArrayLookupReducer();
        emitted = new ArrayList<>();
    }

    @Test
    void sortsIndexedEntries() {
        reducer.reduce("inventory", List.of("2=cherries", "0=apples", "1=bananas"),
                (k, v) -> emitted.add(new String[]{k, v}));

        assertEquals(1, emitted.size());
        assertEquals("inventory", emitted.get(0)[0]);
        assertEquals("0=apples,1=bananas,2=cherries", emitted.get(0)[1]);
    }
}
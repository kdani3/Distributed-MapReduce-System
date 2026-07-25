package gr.tuc.distributed.examples.arraylookup;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArrayLookupMapperTest {

    private ArrayLookupMapper mapper;
    private List<String[]> emitted;

    @BeforeEach
    void setUp() {
        mapper = new ArrayLookupMapper();
        emitted = new ArrayList<>();
    }

    @Test
    void emitsIndexedValues() {
        mapper.map("arrays.txt", "inventory,0,apples", (k, v) -> emitted.add(new String[]{k, v}));

        assertEquals(1, emitted.size());
        assertEquals("inventory", emitted.get(0)[0]);
        assertEquals("0=apples", emitted.get(0)[1]);
    }

    @Test
    void ignoresMalformedLines() {
        mapper.map("arrays.txt", "inventory,0", (k, v) -> emitted.add(new String[]{k, v}));

        assertTrue(emitted.isEmpty());
    }
}
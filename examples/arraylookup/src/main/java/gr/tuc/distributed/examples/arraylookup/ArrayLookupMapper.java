package gr.tuc.distributed.examples.arraylookup;

import gr.tuc.distributed.common.api.Mapper;

import java.util.function.BiConsumer;

public class ArrayLookupMapper implements Mapper {

    @Override
    public void map(String inputKey, String line, BiConsumer<String, String> emit) {
        if (line == null || line.isBlank()) {
            return;
        }

        String[] parts = line.split(",", 3);
        if (parts.length < 3) {
            return;
        }

        String arrayId = parts[0].trim();
        String index = parts[1].trim();
        String value = parts[2].trim();

        if (!arrayId.isEmpty() && !index.isEmpty() && !value.isEmpty()) {
            emit.accept(arrayId, index + "=" + value);
        }
    }
}
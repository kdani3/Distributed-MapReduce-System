package gr.tuc.distributed.examples.arraylookup;

import gr.tuc.distributed.common.api.Reducer;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

public class ArrayLookupReducer implements Reducer {

    @Override
    public void reduce(String key, List<String> values, BiConsumer<String, String> emit) {
        Map<Integer, String> ordered = new LinkedHashMap<>();

        values.stream()
                .map(String::trim)
                .map(value -> value.split("=", 2))
                .filter(parts -> parts.length == 2)
                .forEach(parts -> {
                    try {
                        ordered.putIfAbsent(Integer.parseInt(parts[0].trim()), parts[1].trim());
                    } catch (NumberFormatException ignored) {
                        // skip malformed indices
                    }
                });

        String result = ordered.entrySet().stream()
                .sorted(Comparator.comparingInt(Map.Entry::getKey))
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .reduce((left, right) -> left + "," + right)
                .orElse("");

        emit.accept(key, result);
    }
}
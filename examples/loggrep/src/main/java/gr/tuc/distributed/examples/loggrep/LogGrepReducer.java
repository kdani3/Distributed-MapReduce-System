package gr.tuc.distributed.examples.loggrep;

import gr.tuc.distributed.common.api.Reducer;

import java.util.List;
import java.util.function.BiConsumer;

public class LogGrepReducer implements Reducer {

    @Override
    public void reduce(String key, List<String> values, BiConsumer<String, String> emit) {
        long count = values.stream()
                .mapToLong(value -> {
                    try {
                        return Long.parseLong(value.trim());
                    } catch (NumberFormatException ignored) {
                        return 0L;
                    }
                })
                .sum();

        emit.accept(key, String.valueOf(count));
    }
}
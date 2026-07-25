package gr.tuc.distributed.examples.loggrep;

import gr.tuc.distributed.common.api.Mapper;

import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;

public class LogGrepMapper implements Mapper {

    private static final Set<String> LEVELS = Set.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR", "FATAL");

    @Override
    public void map(String inputKey, String line, BiConsumer<String, String> emit) {
        if (line == null || line.isBlank()) {
            return;
        }

        String[] tokens = line.trim().split("\\s+", 2);
        if (tokens.length == 0) {
            return;
        }

        String level = tokens[0].toUpperCase(Locale.ROOT);
        if (LEVELS.contains(level)) {
            emit.accept(level, "1");
        }
    }
}
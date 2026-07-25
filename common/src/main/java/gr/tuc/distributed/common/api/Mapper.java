package gr.tuc.distributed.common.api;

import java.util.function.BiConsumer;

/**
 * Interface that user-supplied .jar files must implement.
 */
public interface Mapper {

    /**
     * @param inputKey the MinIO object key of the source file
     * @param line     one line of text from that file
     * @param emit     callback to emit (key, value) pairs
     */
    void map(String inputKey, String line, BiConsumer<String, String> emit);
}

package gr.tuc.distributed.common.api;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * Interface that user-supplied .jar files must implement.
 *   META-INF/services/gr.tuc.distributed.common.api.Reducer
 */
public interface Reducer {

    /**
     * @param key    the intermediate key
     * @param values all values associated with this key
     * @param emit   callback to emit the final (key, value) pair
     */
    void reduce(String key, List<String> values, BiConsumer<String, String> emit);
}

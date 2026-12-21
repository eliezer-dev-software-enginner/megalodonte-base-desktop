package megalodonte.utils;

/**
 * A {@link java.util.function.Supplier} variant that allows checked exceptions.
 *
 * @param <T> the return type
 */
@FunctionalInterface
public interface ThrowingSupplier<T> {
    /**
     * Produces a value.
     *
     * @return the produced value
     * @throws Exception any failure while producing the value
     */
    T get() throws Exception;
}
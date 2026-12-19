package studio.sunnyart.common;

/** A per-user limit was reached; reported as 429. */
public class LimitExceededException extends RuntimeException {

    public LimitExceededException(String message) {
        super(message);
    }
}

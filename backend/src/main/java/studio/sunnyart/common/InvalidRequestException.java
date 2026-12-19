package studio.sunnyart.common;

/** A request value that bean validation cannot express, reported as 400 for one field. */
public class InvalidRequestException extends RuntimeException {

    private final String field;

    public InvalidRequestException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
